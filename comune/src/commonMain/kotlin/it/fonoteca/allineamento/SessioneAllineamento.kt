package it.fonoteca.allineamento

import java.io.IOException
import java.security.SecureRandom
import javax.crypto.spec.SecretKeySpec

/**
 * L'apertura di ogni collegamento fra due dispositivi già abbinati (piano 3.3):
 * 1. PC → telefono, [Saluto]: versione, id, 32 byte a caso e una chiave ECDH P-256 nuova;
 * 2. telefono → PC, [Risposta]: lo stesso dal telefono, o il rifiuto se il PC non è abbinato;
 * 3. PC → telefono, [Prova]: la prova del PC di avere la chiave dell'abbinamento;
 * 4. telefono → PC, [Prova]: quella del telefono.
 *
 * Le chiavi di sessione vengono con HKDF-SHA256 dal segreto ECDH insieme alla chiave dell'abbinamento, salate con
 * l'impronta dei primi due messaggi: un messaggio cambiato fa fallire le prove, una sessione registrata e rimandata
 * non torna perché l'altro sceglie numeri e chiave ECDH nuovi, e chi un giorno trovasse la chiave dell'abbinamento non
 * legge comunque le sessioni registrate prima.
 */
object SessioneAllineamento {
    private const val CHIAMANTE = "chiamante"
    private const val RISPONDITORE = "risponditore"
    private const val BYTE_CASUALI = 32

    /**
     * Il PC apre la sessione con il telefono dall'altra parte di [tubo]. Con [idAtteso] (il telefono trovato in rete)
     * respinge chi risponde con un altro id. Tutto entro [ProtocolloAllineamento.ATTESA_PROVA_MS].
     */
    fun chiama(
        tubo: TuboAllineamento,
        io: IdentitaDispositivo,
        archivio: ArchivioAbbinamenti,
        idAtteso: String? = null,
        random: SecureRandom = SecureRandom(),
    ): CanaleSicuro = registraEsito("sessione") {
        tubo.fissaScadenza(ProtocolloAllineamento.ATTESA_PROVA_MS)
        val ecdh = CifrarioAllineamento.nuovaChiaveEcdh(random)
        val saluto = scriviJson(
            Saluto(
                ProtocolloAllineamento.VERSIONE, SCOPO_SESSIONE, io.id, io.nome,
                casuale = inBase64(CifrarioAllineamento.casuali(random, BYTE_CASUALI)), ecdh = inBase64(ecdh.pubblica),
            ),
        )
        tubo.scriviPacchetto(saluto)
        val rispostaByte = tubo.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA)
        val risposta = leggiJson<Risposta>(rispostaByte)
        controllaRisposta(risposta, io)
        // Il telefono ha già risposto e aspetta la nostra prova: se non andiamo avanti glielo diciamo.
        val (abbinamento, chiavi) = try {
            if (idAtteso != null && risposta.id != idAtteso) throw ErroreAllineamento(MotivoAllineamento.NON_ABBINATO)
            val abbinamento = archivio.trova(risposta.id) ?: throw ErroreAllineamento(MotivoAllineamento.NON_ABBINATO)
            controllaCasuali(risposta.casuale)
            abbinamento to derivaChiavi(CifrarioAllineamento.segretoEcdh(ecdh, daBase64(risposta.ecdh)), abbinamento, saluto, rispostaByte)
        } catch (e: ErroreAllineamento) {
            rifiutaProva(tubo, e.motivo)
            throw e
        }
        tubo.scriviPacchetto(scriviJson(Prova(ESITO_OK, prova = inBase64(CifrarioAllineamento.hmac(chiavi.provaChiamante, CHIAMANTE)))))
        val prova = leggiJson<Prova>(tubo.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA))
        if (prova.esito != ESITO_OK) throw ErroreAllineamento(MotivoAllineamento.daParola(prova.esito))
        if (!CifrarioAllineamento.uguali(daBase64(prova.prova), CifrarioAllineamento.hmac(chiavi.provaRisponditore, RISPONDITORE))) {
            throw ErroreAllineamento(MotivoAllineamento.ALTERATO)
        }
        tubo.fissaScadenza(null)
        CanaleSicuro(
            tubo, abbinamento.idAltro, risposta.nome, minOf(ProtocolloAllineamento.VERSIONE, risposta.protocollo),
            chiaveUscita = chiavi.versoRisponditore, chiaveIngresso = chiavi.versoChiamante,
        )
    }

    /** Il telefono, dopo il [saluto] con scopo "sessione" (lo legge [RisponditoreAllineamento], che ha già fissato la scadenza). */
    internal fun rispondi(
        tubo: TuboAllineamento,
        io: IdentitaDispositivo,
        saluto: Saluto,
        salutoByte: ByteArray,
        archivio: ArchivioAbbinamenti,
        random: SecureRandom,
    ): CanaleSicuro {
        val abbinamento = archivio.trova(saluto.id)
        if (abbinamento == null) {
            rifiutaRisposta(tubo, MotivoAllineamento.NON_ABBINATO)
            throw ErroreAllineamento(MotivoAllineamento.NON_ABBINATO)
        }
        val ecdh = CifrarioAllineamento.nuovaChiaveEcdh(random)
        val segreto = try {
            controllaCasuali(saluto.casuale)
            CifrarioAllineamento.segretoEcdh(ecdh, daBase64(saluto.ecdh))
        } catch (e: ErroreAllineamento) {
            rifiutaRisposta(tubo, e.motivo)
            throw e
        }
        val rispostaByte = scriviJson(
            Risposta(
                ProtocolloAllineamento.VERSIONE, id = io.id, nome = io.nome,
                casuale = inBase64(CifrarioAllineamento.casuali(random, BYTE_CASUALI)), ecdh = inBase64(ecdh.pubblica),
            ),
        )
        tubo.scriviPacchetto(rispostaByte)
        val chiavi = derivaChiavi(segreto, abbinamento, salutoByte, rispostaByte)
        val prova = leggiJson<Prova>(tubo.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA))
        if (prova.esito != ESITO_OK) throw ErroreAllineamento(MotivoAllineamento.daParola(prova.esito))
        if (!CifrarioAllineamento.uguali(daBase64(prova.prova), CifrarioAllineamento.hmac(chiavi.provaChiamante, CHIAMANTE))) {
            rifiutaProva(tubo, MotivoAllineamento.ALTERATO)
            throw ErroreAllineamento(MotivoAllineamento.ALTERATO)
        }
        tubo.scriviPacchetto(scriviJson(Prova(ESITO_OK, prova = inBase64(CifrarioAllineamento.hmac(chiavi.provaRisponditore, RISPONDITORE)))))
        tubo.fissaScadenza(null)
        return CanaleSicuro(
            tubo, abbinamento.idAltro, saluto.nome, minOf(ProtocolloAllineamento.VERSIONE, saluto.protocollo),
            chiaveUscita = chiavi.versoChiamante, chiaveIngresso = chiavi.versoRisponditore,
        )
    }

    private fun controllaCasuali(casuale: String?) {
        if (daBase64(casuale).size != BYTE_CASUALI) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
    }

    /** Quattro chiavi da 32 byte: una per verso per i messaggi cifrati, una per ciascuna prova. */
    private class ChiaviSessione(tutte: ByteArray) {
        val versoRisponditore: ByteArray = tutte.copyOfRange(0, 32)
        val versoChiamante: ByteArray = tutte.copyOfRange(32, 64)
        val provaChiamante: ByteArray = tutte.copyOfRange(64, 96)
        val provaRisponditore: ByteArray = tutte.copyOfRange(96, 128)
    }

    private fun derivaChiavi(segretoEcdh: ByteArray, abbinamento: Abbinamento, saluto: ByteArray, risposta: ByteArray) =
        ChiaviSessione(
            CifrarioAllineamento.hkdf(segretoEcdh + abbinamento.chiave(), CifrarioAllineamento.impronta(saluto, risposta), "brotify sessione 1", 128),
        )
}

/**
 * La sessione aperta: ogni messaggio diventa JSON, poi compresso, poi cifrato con AES-256-GCM e un numero che cresce
 * di uno a ogni messaggio (il nonce). Un messaggio cambiato, ripetuto, saltato o fuori ordine non si decifra: il
 * canale si chiude. Si può scrivere da un thread e leggere da un altro.
 */
class CanaleSicuro internal constructor(
    private val tubo: TuboAllineamento,
    /** L'id dell'altro, quello dell'abbinamento. */
    val idAltro: String,
    /** Il nome che l'altro usa adesso (può averlo cambiato dopo l'abbinamento); fa parte di ciò che le prove legano. */
    val nomeAltro: String,
    /** La versione del protocollo comune ai due: il motore sceglie i messaggi in base a questa. */
    val versione: Int,
    chiaveUscita: ByteArray,
    chiaveIngresso: ByteArray,
) : AutoCloseable {
    private val chiaveUscita = SecretKeySpec(chiaveUscita, "AES")
    private val chiaveIngresso = SecretKeySpec(chiaveIngresso, "AES")
    private val cifrarioUscita = CifrarioAllineamento.nuovoAesGcm()
    private val cifrarioIngresso = CifrarioAllineamento.nuovoAesGcm()
    private val bloccoUscita = Any()
    private val bloccoIngresso = Any()
    private var numeroUscita = 0L
    private var numeroIngresso = 0L

    @Volatile
    private var chiuso = false

    /** Manda un messaggio. Oltre [ProtocolloAllineamento.LIMITE_MESSAGGIO] lo respinge senza mandare niente. */
    fun invia(messaggio: MessaggioAllineamento) = synchronized(bloccoUscita) {
        if (chiuso) throw IOException("canale chiuso")
        val json = scriviJson(messaggio)
        if (!lunghezzaAmmessa(json) || !valoriEntro(json, ProtocolloAllineamento.LIMITE_VALORI)) {
            throw ErroreAllineamento(MotivoAllineamento.TROPPO_GRANDE)
        }
        val compresso = CifrarioAllineamento.comprimi(json)
        // GCM aggiunge 16 byte: il controllo va fatto prima di cifrare, perché un numero usato non si riusa.
        if (compresso.size + 16 > ProtocolloAllineamento.LIMITE_MESSAGGIO) throw ErroreAllineamento(MotivoAllineamento.TROPPO_GRANDE)
        aChiusuraSeFallisce {
            tubo.scriviPacchetto(CifrarioAllineamento.cifra(cifrarioUscita, chiaveUscita, numeroUscita++, compresso))
        }
    }

    /** Aspetta il messaggio seguente. Qualunque errore chiude il canale. */
    fun ricevi(): MessaggioAllineamento = synchronized(bloccoIngresso) {
        if (chiuso) throw IOException("canale chiuso")
        aChiusuraSeFallisce {
            val pacchetto = tubo.leggiPacchetto(ProtocolloAllineamento.LIMITE_MESSAGGIO)
            val compresso = CifrarioAllineamento.decifra(cifrarioIngresso, chiaveIngresso, numeroIngresso++, pacchetto)
            val json = CifrarioAllineamento.decomprimi(compresso, ProtocolloAllineamento.LIMITE_MESSAGGIO)
            // Prima della lettura del JSON: un messaggio che non è un blocco e supera 64 KB, o che ha troppi valori, non si
            // decodifica nemmeno.
            if (!lunghezzaAmmessa(json) || !valoriEntro(json, ProtocolloAllineamento.LIMITE_VALORI)) {
                throw ErroreAllineamento(MotivoAllineamento.TROPPO_GRANDE)
            }
            leggiJson<MessaggioAllineamento>(json)
        }
    }

    private inline fun <T> aChiusuraSeFallisce(blocco: () -> T): T = try {
        blocco()
    } catch (e: IOException) {
        close()
        throw e
    }

    override fun close() {
        chiuso = true
        tubo.close()
    }
}
