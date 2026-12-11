package it.fonoteca.allineamento

import it.fonoteca.Registro
import org.bouncycastle.crypto.CryptoException
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKEPrimeOrderGroups
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.util.BigIntegers
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.math.BigInteger
import java.net.SocketTimeoutException
import java.security.SecureRandom

/**
 * L'abbinamento con il codice di 6 cifre: J-PAKE classico di Bouncy Castle sul gruppo NIST a 3072 bit con SHA-256
 * (decisione della Z0b: tutta API pubblica, niente riflessione). Chi non conosce il codice ha un solo tentativo per
 * collegamento e non può provare i codici dopo, con calma, nemmeno registrando tutto il traffico.
 *
 * I quattro messaggi:
 * 1. PC → telefono, [Saluto]: versione, id, nome, primo giro del PC;
 * 2. telefono → PC, [Risposta] (dopo che sul telefono hanno scritto il codice): id, nome, primo e secondo giro;
 * 3. PC → telefono, [Prova]: secondo giro del PC e la sua prova di avere la chiave;
 * 4. telefono → PC, [Prova]: la prova del telefono, oppure il motivo del rifiuto.
 *
 * La chiave dell'abbinamento (32 byte) viene dal materiale di J-PAKE con HKDF, salata con l'impronta dei primi due
 * messaggi: se qualcuno cambia un id o un nome strada facendo, le prove non tornano.
 */
object AbbinamentoAllineamento {
    private const val CHIAMANTE = "chiamante"
    private const val RISPONDITORE = "risponditore"
    private val gruppo = JPAKEPrimeOrderGroups.NIST_3072
    private const val BYTE_GRUPPO = 384

    /**
     * Il PC: si abbina al telefono dall'altra parte di [tubo] con [codice] e salva la chiave in [archivio] solo se le
     * due prove tornano. Aspetta la risposta finché il codice vale (sul telefono lo stanno scrivendo). Il [codice] serve
     * una volta sola: dopo qualunque errore, e anche se la connessione cade, ne serve uno nuovo; riusarlo dà
     * [MotivoAllineamento.CODICE_SCADUTO].
     */
    fun chiama(
        tubo: TuboAllineamento,
        io: IdentitaDispositivo,
        codice: CodiceAbbinamento,
        archivio: ArchivioAbbinamenti,
        adesso: () -> Long = System::currentTimeMillis,
        random: SecureRandom = SecureRandom(),
    ): Abbinamento = registraEsito("abbinamento") {
        if (!codice.valido(adesso()) || !codice.consuma()) throw ErroreAllineamento(MotivoAllineamento.CODICE_SCADUTO)
        val jpake = JPAKEParticipant(CHIAMANTE, codice.cifre.toCharArray(), gruppo, SHA256Digest(), random)
        val saluto = scriviJson(
            Saluto(
                ProtocolloAllineamento.VERSIONE, SCOPO_ABBINA, io.id, io.nome,
                giro1 = inBase64(giro1InByte(conBouncyCastle { jpake.createRound1PayloadToSend() })),
            ),
        )
        tubo.scriviPacchetto(saluto)
        tubo.fissaScadenza((codice.scadenza - adesso()).coerceAtLeast(1))
        // La scadenza della lettura è la fine del codice: se scatta, il motivo vero è il codice scaduto.
        val rispostaByte = try {
            tubo.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA)
        } catch (e: SocketTimeoutException) {
            if (!codice.valido(adesso())) throw ErroreAllineamento(MotivoAllineamento.CODICE_SCADUTO, causa = e)
            throw e
        }
        val risposta = leggiJson<Risposta>(rispostaByte)
        controllaRisposta(risposta, io)
        // Da qui il telefono aspetta la nostra prova: se qualcosa non va glielo diciamo, invece di lasciarlo in attesa.
        val chiavi = try {
            if (!codice.valido(adesso())) throw ErroreAllineamento(MotivoAllineamento.CODICE_SCADUTO)
            // Un id già abbinato si abbina di nuovo (11/12, Claudio): il codice scritto sul telefono dice che chi usa i due
            // dispositivi lo vuole, e la chiave nuova prende il posto della vecchia su tutti e due. Prima si fermava, e
            // un PC che non si collegava restava in un vicolo cieco. Le versioni fino alla 0.11 rifiutano ancora (gia).
            if (archivio.attivo(risposta.id)) Registro.i(ETICHETTA_ALLINEAMENTO, "abbinamento di nuovo con «${risposta.nome}»: la chiave nuova sostituisce la vecchia")
            // Bouncy Castle vuole il proprio secondo giro creato prima di validare quello dell'altro.
            val giro2 = conBouncyCastle {
                jpake.validateRound1PayloadReceived(giro1DaByte(daBase64(risposta.giro1), RISPONDITORE))
                jpake.createRound2PayloadToSend().also {
                    jpake.validateRound2PayloadReceived(giro2DaByte(daBase64(risposta.giro2), RISPONDITORE))
                }
            }
            val chiavi = deriva(conBouncyCastle { jpake.calculateKeyingMaterial() }, CifrarioAllineamento.impronta(saluto, rispostaByte))
            tubo.scriviPacchetto(
                scriviJson(Prova(ESITO_OK, giro2 = inBase64(giro2InByte(giro2)), prova = inBase64(CifrarioAllineamento.hmac(chiavi.conferma, CHIAMANTE)))),
            )
            chiavi
        } catch (e: ErroreAllineamento) {
            rifiutaProva(tubo, e.motivo)
            throw e
        }
        tubo.fissaScadenza(ProtocolloAllineamento.ATTESA_GIRO_MS)
        val fine = leggiJson<Prova>(tubo.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA))
        if (fine.esito != ESITO_OK) throw ErroreAllineamento(MotivoAllineamento.daParola(fine.esito))
        if (!CifrarioAllineamento.uguali(daBase64(fine.prova), CifrarioAllineamento.hmac(chiavi.conferma, RISPONDITORE))) {
            throw ErroreAllineamento(MotivoAllineamento.ALTERATO)
        }
        Abbinamento(risposta.id, risposta.nome, chiavi.chiave).also {
            archivio.salva(it)
            Registro.i(ETICHETTA_ALLINEAMENTO, "abbinato con «${it.nomeAltro}»")
        }
    }

    /** Cosa aspetta il PC in quel momento: serve a mandargli il rifiuto giusto. */
    private enum class Attesa { RISPOSTA, PROVA, NIENTE }

    /**
     * Il telefono, dopo il [saluto] con scopo "abbina" (lo legge [RisponditoreAllineamento]). Chiede il codice con
     * [chiediCodice] solo se lo sportello è aperto e il primo giro del PC è ben formato (le prove di Schnorr si
     * controllano dopo, a codice scritto: se non tornano l'esito è ALTERATO e non conta come errore); null vuol dire
     * annullato. Mentre aspetta non c'è nessun limite di tempo e lo sportello resta occupato: [chiediCodice] deve
     * restituire (null compreso) entro [ProtocolloAllineamento.DURATA_CODICE_MS], quando il codice del PC è scaduto
     * comunque. Ogni rifiuto arriva al PC con il suo motivo.
     */
    internal fun rispondi(
        tubo: TuboAllineamento,
        io: IdentitaDispositivo,
        saluto: Saluto,
        salutoByte: ByteArray,
        sportello: SportelloAbbinamento?,
        chiediCodice: (nomeAltro: String) -> String?,
        archivio: ArchivioAbbinamenti,
        random: SecureRandom,
    ): Abbinamento {
        var attesa = Attesa.RISPOSTA
        try {
            if (sportello == null) throw ErroreAllineamento(MotivoAllineamento.ABBINAMENTO_CHIUSO)
            sportello.occupa()?.let { throw ErroreAllineamento(it) }
            try {
                val giro1Pc = giro1DaByte(daBase64(saluto.giro1), CHIAMANTE)
                tubo.fissaScadenza(null)
                val cifre = chiediCodice(saluto.nome) ?: throw ErroreAllineamento(MotivoAllineamento.ANNULLATO)
                if (!CodiceAbbinamento.benFormato(cifre)) throw ErroreAllineamento(sportello.errore())
                val jpake = JPAKEParticipant(RISPONDITORE, cifre.toCharArray(), gruppo, SHA256Digest(), random)
                val (giro1, giro2) = conBouncyCastle {
                    val giro1 = jpake.createRound1PayloadToSend()
                    jpake.validateRound1PayloadReceived(giro1Pc)
                    giro1 to jpake.createRound2PayloadToSend()
                }
                val rispostaByte = scriviJson(
                    Risposta(
                        ProtocolloAllineamento.VERSIONE, id = io.id, nome = io.nome,
                        giro1 = inBase64(giro1InByte(giro1)), giro2 = inBase64(giro2InByte(giro2)),
                    ),
                )
                tubo.scriviPacchetto(rispostaByte)
                attesa = Attesa.NIENTE
                tubo.fissaScadenza(ProtocolloAllineamento.ATTESA_GIRO_MS)
                val prova = leggiJson<Prova>(tubo.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA))
                if (prova.esito != ESITO_OK) throw ErroreAllineamento(MotivoAllineamento.daParola(prova.esito))
                attesa = Attesa.PROVA
                conBouncyCastle { jpake.validateRound2PayloadReceived(giro2DaByte(daBase64(prova.giro2), CHIAMANTE)) }
                val chiavi = deriva(conBouncyCastle { jpake.calculateKeyingMaterial() }, CifrarioAllineamento.impronta(salutoByte, rispostaByte))
                // Qui si vede il codice sbagliato: la prova del PC viene da un'altra chiave. Conta come errore anche un
                // messaggio cambiato strada facendo, perché da qui un intermediario potrebbe tirare a indovinare.
                if (!CifrarioAllineamento.uguali(daBase64(prova.prova), CifrarioAllineamento.hmac(chiavi.conferma, CHIAMANTE))) {
                    throw ErroreAllineamento(sportello.errore())
                }
                // Un id già abbinato si abbina di nuovo (11/12): con il codice giusto la chiave nuova sostituisce la vecchia,
                // come per uno tolto e non ancora avvisato (Z8b).
                if (archivio.attivo(saluto.id)) Registro.i(ETICHETTA_ALLINEAMENTO, "abbinamento di nuovo con «${saluto.nome}»: la chiave nuova sostituisce la vecchia")
                val abbinamento = Abbinamento(saluto.id, saluto.nome, chiavi.chiave)
                archivio.salva(abbinamento)
                sportello.chiudi()
                tubo.scriviPacchetto(scriviJson(Prova(ESITO_OK, prova = inBase64(CifrarioAllineamento.hmac(chiavi.conferma, RISPONDITORE)))))
                Registro.i(ETICHETTA_ALLINEAMENTO, "abbinato con «${abbinamento.nomeAltro}»")
                return abbinamento
            } finally {
                sportello.libera()
            }
        } catch (e: ErroreAllineamento) {
            when (attesa) {
                Attesa.RISPOSTA -> rifiutaRisposta(tubo, e.motivo)
                Attesa.PROVA -> rifiutaProva(tubo, e.motivo)
                Attesa.NIENTE -> Unit
            }
            throw e
        }
    }

    private class ChiaviAbbinamento(val chiave: ByteArray, val conferma: ByteArray)

    /** Dal materiale di J-PAKE (sempre 384 byte) la chiave da salvare e quella delle due prove, legate ai primi messaggi. */
    private fun deriva(materiale: BigInteger, impronta: ByteArray): ChiaviAbbinamento {
        val tutto = CifrarioAllineamento.hkdf(BigIntegers.asUnsignedByteArray(BYTE_GRUPPO, materiale), impronta, "brotify abbinamento 1", 64)
        return ChiaviAbbinamento(tutto.copyOfRange(0, 32), tutto.copyOfRange(32, 64))
    }

    /** I controlli di J-PAKE su dati che arrivano dalla rete: una prova di Schnorr sbagliata è un messaggio alterato. */
    private inline fun <T> conBouncyCastle(blocco: () -> T): T = try {
        blocco()
    } catch (e: CryptoException) {
        throw ErroreAllineamento(MotivoAllineamento.ALTERATO, causa = e)
    } catch (e: IllegalArgumentException) {
        throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
    } catch (e: ArithmeticException) {
        throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
    }

    // I giri di J-PAKE in byte: numeri senza segno con la loro lunghezza; i nomi dei partecipanti non viaggiano,
    // perché ognuno sa già chi è l'altro (chiamante o risponditore).

    private const val BYTE_NUMERO_MASSIMI = BYTE_GRUPPO + 1

    private fun scrivi(blocco: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { DataOutputStream(it).use(blocco) }.toByteArray()

    private fun <T> leggi(byte: ByteArray, blocco: DataInputStream.() -> T): T = try {
        val ingresso = ByteArrayInputStream(byte)
        DataInputStream(ingresso).blocco().also { if (ingresso.available() != 0) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO) }
    } catch (e: ErroreAllineamento) {
        throw e
    } catch (e: IOException) {
        throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
    }

    private fun DataOutputStream.numero(n: BigInteger) = BigIntegers.asUnsignedByteArray(n).let { writeShort(it.size); write(it) }
    private fun DataOutputStream.prova(p: Array<BigInteger>) {
        writeByte(p.size)
        p.forEach { numero(it) }
    }

    private fun DataInputStream.numero(): BigInteger {
        val lunghezza = readUnsignedShort()
        if (lunghezza > BYTE_NUMERO_MASSIMI) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
        return BigInteger(1, ByteArray(lunghezza).also { readFully(it) })
    }

    /** La prova di Schnorr di J-PAKE: sempre due numeri in Bouncy Castle 1.87. */
    private fun DataInputStream.prova(): Array<BigInteger> {
        if (readUnsignedByte() != 2) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
        return arrayOf(numero(), numero())
    }

    private fun giro1InByte(p: JPAKERound1Payload) =
        scrivi { numero(p.gx1); numero(p.gx2); prova(p.knowledgeProofForX1); prova(p.knowledgeProofForX2) }

    private fun giro1DaByte(byte: ByteArray, id: String) = leggi(byte) { JPAKERound1Payload(id, numero(), numero(), prova(), prova()) }

    private fun giro2InByte(p: JPAKERound2Payload) = scrivi { numero(p.a); prova(p.knowledgeProofForX2s) }

    private fun giro2DaByte(byte: ByteArray, id: String) = leggi(byte) { JPAKERound2Payload(id, numero(), prova()) }
}
