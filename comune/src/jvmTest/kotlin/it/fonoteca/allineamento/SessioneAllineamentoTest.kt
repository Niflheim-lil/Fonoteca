package it.fonoteca.allineamento

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import kotlin.random.Random

/** L'apertura delle sessioni e il canale cifrato (Z5), su coppie di socket locali. */
class SessioneAllineamentoTest {
    private val chiave = ByteArray(32).also { SecureRandom().nextBytes(it) }

    /** PC e telefono abbinati fra loro con [chiave]. */
    private fun archivi(chiavePc: ByteArray = chiave, chiaveTelefono: ByteArray = chiave) =
        ArchivioInMemoria().apply { salva(Abbinamento(identitaTelefono.id, "Redmi 12", chiavePc)) } to
            ArchivioInMemoria().apply { salva(Abbinamento(identitaPc.id, "PC di casa", chiaveTelefono)) }

    private fun apri(
        archivioPc: ArchivioAbbinamenti,
        archivioTelefono: ArchivioAbbinamenti,
        tubi: Pair<TuboAllineamento, TuboAllineamento> = coppiaDiTubi(),
        idAtteso: String? = identitaTelefono.id,
    ): Pair<Result<CanaleSicuro>, Result<CanaleSicuro>> {
        val (pc, telefono) = inParallelo(
            tubi.first, tubi.second,
            { SessioneAllineamento.chiama(tubi.first, identitaPc, archivioPc, idAtteso) },
            { RisponditoreAllineamento.rispondi(tubi.second, identitaTelefono, archivioTelefono, null, { error("non si abbina") }) },
        )
        return pc to telefono.map { (it as CollegamentoRicevuto.Sessione).canale }
    }

    private fun blocco(testo: String) = MessaggioAllineamento(MessaggioAllineamento.BLOCCO, buildJsonObject { put("testo", testo) })

    @Test
    fun `sessione aperta - i messaggi passano nei due versi`() {
        val (archivioPc, archivioTelefono) = archivi()
        val (pc, telefono) = apri(archivioPc, archivioTelefono).let { it.first.getOrThrow() to it.second.getOrThrow() }
        assertEquals(identitaTelefono.id, pc.idAltro)
        assertEquals("Redmi 12", pc.nomeAltro)
        assertEquals(identitaPc.id, telefono.idAltro)
        assertEquals(ProtocolloAllineamento.VERSIONE, pc.versione)
        repeat(50) { i ->
            pc.invia(blocco("dal PC $i"))
            telefono.invia(blocco("dal telefono $i"))
            assertEquals(blocco("dal PC $i"), telefono.ricevi())
            assertEquals(blocco("dal telefono $i"), pc.ricevi())
        }
        pc.close()
        telefono.close()
    }

    @Test
    fun `messaggio quasi da 8 MB passa, i dati ripetuti viaggiano compressi`() {
        val (archivioPc, archivioTelefono) = archivi()
        Intermediario().use { intermediario ->
            val (pc, telefono) = apri(archivioPc, archivioTelefono, intermediario.tuboPc to intermediario.tuboTelefono)
                .let { it.first.getOrThrow() to it.second.getOrThrow() }
            // Byte a caso in Base64: non si comprimono, circa 7,5 MB di JSON.
            val grande = MessaggioAllineamento(MessaggioAllineamento.BLOCCO, JsonPrimitive(Base64.encode(Random(1).nextBytes(5_600_000))))
            pc.invia(grande)
            assertEquals(grande, telefono.ricevi())
            val ripetuto = blocco("Bohemian Rhapsody ".repeat(300_000))
            telefono.invia(ripetuto)
            assertEquals(ripetuto, pc.ricevi())
            assertTrue("compressione: ${intermediario.versoPc.last().size} byte", intermediario.versoPc.last().size < 100_000)
            pc.close()
            telefono.close()
        }
    }

    @Test
    fun `messaggio oltre 8 MB - respinto da chi manda, il canale resta buono`() {
        val (archivioPc, archivioTelefono) = archivi()
        val (pc, telefono) = apri(archivioPc, archivioTelefono).let { it.first.getOrThrow() to it.second.getOrThrow() }
        val troppo = MessaggioAllineamento("prova", JsonPrimitive("x".repeat(ProtocolloAllineamento.LIMITE_MESSAGGIO)))
        val errore = runCatching { pc.invia(troppo) }
        assertEquals(MotivoAllineamento.TROPPO_GRANDE, errore.motivo())
        pc.invia(blocco("dopo"))
        assertEquals(blocco("dopo"), telefono.ricevi())
        pc.close()
        telefono.close()
    }

    @Test
    fun `pacchetto annunciato oltre 8 MB o che si gonfia oltre 8 MB - respinto da chi riceve`() {
        val (canalePc, socketTelefono) = canaleControUnSocket()
        // Solo i 4 byte della lunghezza: il PC respinge senza aspettare né allocare il resto.
        val lunghezza = ProtocolloAllineamento.LIMITE_MESSAGGIO + 1
        socketTelefono.getOutputStream().write(byteArrayOf((lunghezza ushr 24).toByte(), (lunghezza ushr 16).toByte(), (lunghezza ushr 8).toByte(), lunghezza.toByte()))
        assertEquals(MotivoAllineamento.TROPPO_GRANDE, runCatching { canalePc.ricevi() }.motivo())
        socketTelefono.close()

        val (altroPc, altroSocket) = canaleControUnSocket()
        val altroTelefono = TuboSocket(altroSocket)
        // 9 MB di cifre uguali compressi in pochi KB, cifrati con la chiave giusta: la decompressione si ferma a 8 MB.
        val bomba = CifrarioAllineamento.comprimi(ByteArray(9 * 1024 * 1024) { '1'.code.toByte() })
        assertTrue(bomba.size < 100_000)
        altroTelefono.scriviPacchetto(
            CifrarioAllineamento.cifra(CifrarioAllineamento.nuovoAesGcm(), javax.crypto.spec.SecretKeySpec(CHIAVE_VERSO_PC, "AES"), 0, bomba),
        )
        assertEquals(MotivoAllineamento.TROPPO_GRANDE, runCatching { altroPc.ricevi() }.motivo())
        altroTelefono.close()
    }

    @Test
    fun `messaggio che non e un blocco oltre 64 KB - respinto prima di decodificare il JSON`() {
        // 1 MB di [0,0,0,...] in un messaggio JSON valido di tipo "prova": se si decodificasse, passerebbe.
        val json = ("{\"tipo\":\"prova\",\"dati\":[" + "0,".repeat(500_000) + "0]}").encodeToByteArray()
        assertTrue(json.size > 1_000_000)
        val (canalePc, socketTelefono) = canaleControUnSocket()
        val telefono = TuboSocket(socketTelefono)
        telefono.scriviPacchetto(
            CifrarioAllineamento.cifra(CifrarioAllineamento.nuovoAesGcm(), javax.crypto.spec.SecretKeySpec(CHIAVE_VERSO_PC, "AES"), 0, CifrarioAllineamento.comprimi(json)),
        )
        assertEquals(MotivoAllineamento.TROPPO_GRANDE, runCatching { canalePc.ricevi() }.motivo())
        telefono.close()

        // Lo stesso contenuto con tipo "blocco" passa il controllo sui byte, ma ha 500.000 valori: oltre
        // LIMITE_VALORI non si decodifica nemmeno (Z4). Con meno valori e sempre oltre 64 KB si decodifica.
        fun bloccoDa(valori: Int): MotivoAllineamento? {
            val (altroPc, altroSocket) = canaleControUnSocket()
            val altroTelefono = TuboSocket(altroSocket)
            val blocco = "{\"tipo\":\"blocco\",\"dati\":[" + "0,".repeat(valori - 1) + "0]}"
            altroTelefono.scriviPacchetto(
                CifrarioAllineamento.cifra(
                    CifrarioAllineamento.nuovoAesGcm(), javax.crypto.spec.SecretKeySpec(CHIAVE_VERSO_PC, "AES"), 0,
                    CifrarioAllineamento.comprimi(blocco.encodeToByteArray()),
                ),
            )
            val esito = runCatching { altroPc.ricevi() }
            altroTelefono.close()
            if (esito.isSuccess) assertEquals(MessaggioAllineamento.BLOCCO, esito.getOrThrow().tipo)
            return esito.exceptionOrNull()?.let { (it as? ErroreAllineamento)?.motivo ?: throw it }
        }
        assertEquals(MotivoAllineamento.TROPPO_GRANDE, bloccoDa(500_001))
        assertEquals(null, bloccoDa(100_000))
    }

    @Test
    fun `messaggio che non e un blocco oltre 64 KB - respinto anche da chi manda`() {
        val (archivioPc, archivioTelefono) = archivi()
        val (pc, telefono) = apri(archivioPc, archivioTelefono).let { it.first.getOrThrow() to it.second.getOrThrow() }
        val troppo = MessaggioAllineamento("prova", JsonPrimitive("x".repeat(ProtocolloAllineamento.LIMITE_MESSAGGIO_NON_BLOCCO)))
        assertEquals(MotivoAllineamento.TROPPO_GRANDE, runCatching { pc.invia(troppo) }.motivo())
        pc.invia(blocco("dopo"))
        assertEquals(blocco("dopo"), telefono.ricevi())
        pc.close()
        telefono.close()
    }

    @Test
    fun `dispositivo non abbinato - respinto`() {
        // Il telefono non conosce il PC.
        val (archivioPc, _) = archivi()
        val (pc, telefono) = apri(archivioPc, ArchivioInMemoria())
        assertEquals(MotivoAllineamento.NON_ABBINATO, pc.motivo())
        assertEquals(MotivoAllineamento.NON_ABBINATO, telefono.motivo())

        // Il PC non conosce il telefono che risponde.
        val (_, archivioTelefono) = archivi()
        val (pc2, telefono2) = apri(ArchivioInMemoria(), archivioTelefono)
        assertEquals(MotivoAllineamento.NON_ABBINATO, pc2.motivo())
        assertEquals(MotivoAllineamento.NON_ABBINATO, telefono2.motivo())

        // Chi conosce l'id del PC ma non la chiave: le prove non tornano.
        val falsa = ByteArray(32) { 7 }
        val (pc3, telefono3) = apri(archivi(chiavePc = falsa).first, archivioTelefono)
        assertEquals(MotivoAllineamento.ALTERATO, pc3.motivo())
        assertEquals(MotivoAllineamento.ALTERATO, telefono3.motivo())

        // Un telefono con un altro id da quello trovato in rete.
        val (pc4, telefono4) = apri(archivi().first, archivi().second, idAtteso = "ffff")
        assertEquals(MotivoAllineamento.NON_ABBINATO, pc4.motivo())
        assertEquals(MotivoAllineamento.NON_ABBINATO, telefono4.motivo())
    }

    @Test
    fun `intermediario che cambia un bit dell'apertura - nessuna sessione`() {
        val caso = Random(11)
        val (archivioPc, archivioTelefono) = archivi()
        for (messaggio in 0 until 4) {
            repeat(15) {
                val verso = if (messaggio % 2 == 0) Verso.VERSO_TELEFONO else Verso.VERSO_PC
                Intermediario { v, i, p -> listOf(if (v == verso && i == messaggio / 2) cambiaUnBit(p, caso) else p) }.use { intermediario ->
                    val (pc, telefono) = apri(archivioPc, archivioTelefono, intermediario.tuboPc to intermediario.tuboTelefono)
                    assertTrue("messaggio $messaggio cambiato ma il PC ha aperto la sessione", pc.isFailure)
                    // L'ultimo messaggio è del telefono: lì solo il PC può accorgersene.
                    if (messaggio < 3) assertTrue(telefono.isFailure)
                    telefono.getOrNull()?.close()
                }
            }
        }
    }

    @Test
    fun `intermediario che cambia, ripete, toglie o scambia i messaggi cifrati - il canale si chiude`() {
        val (archivioPc, archivioTelefono) = archivi()
        // Le aperture sono i pacchetti 0 e 1 verso il telefono; dal 2 i messaggi cifrati.
        val casi: List<(Int, ByteArray, MutableList<ByteArray>) -> List<ByteArray>> = listOf(
            { i, p, _ -> listOf(if (i == 3) cambiaUnBit(p, Random(i)) else p) },
            { i, p, _ -> if (i == 3) listOf(p, p) else listOf(p) },
            { i, p, _ -> if (i == 3) emptyList() else listOf(p) },
            { i, p, tenuti -> if (i == 3) { tenuti += p; emptyList() } else if (i == 4) listOf(p) + tenuti else listOf(p) },
        )
        casi.forEachIndexed { numero, cambia ->
            val tenuti = ArrayList<ByteArray>()
            Intermediario { v, i, p -> if (v == Verso.VERSO_TELEFONO) cambia(i, p, tenuti) else listOf(p) }.use { intermediario ->
                val (pc, telefono) = apri(archivioPc, archivioTelefono, intermediario.tuboPc to intermediario.tuboTelefono)
                    .let { it.first.getOrThrow() to it.second.getOrThrow() }
                (0 until 4).forEach { pc.invia(blocco("messaggio $it")) }
                assertEquals(blocco("messaggio 0"), telefono.ricevi())
                val errore = runCatching { repeat(3) { telefono.ricevi() } }
                assertEquals("caso $numero", MotivoAllineamento.ALTERATO, errore.motivo())
                assertTrue(runCatching { telefono.ricevi() }.isFailure)
                pc.close()
            }
        }
    }

    @Test
    fun `sessione registrata e rimandata - fallisce sui due lati`() {
        val (archivioPc, archivioTelefono) = archivi()
        val (versoTelefono, versoPc) = Intermediario().use { intermediario ->
            val (pc, telefono) = apri(archivioPc, archivioTelefono, intermediario.tuboPc to intermediario.tuboTelefono)
                .let { it.first.getOrThrow() to it.second.getOrThrow() }
            pc.invia(blocco("togli il cuore a Yesterday"))
            telefono.ricevi()
            telefono.invia(blocco("fatto"))
            pc.ricevi()
            pc.close()
            telefono.close()
            intermediario.versoTelefono.toList() to intermediario.versoPc.toList()
        }

        // Rimandata al telefono: risponde con numeri nuovi e la vecchia prova del PC non torna più.
        val (finto, vero) = coppiaDiTubi()
        val (_, telefono) = inParallelo(
            finto, vero,
            {
                finto.scriviPacchetto(versoTelefono[0])
                finto.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA)
                finto.scriviPacchetto(versoTelefono[1])
                finto.scriviPacchetto(versoTelefono[2])
            },
            { RisponditoreAllineamento.rispondi(vero, identitaTelefono, archivioTelefono, null, { null }) },
        )
        assertEquals(MotivoAllineamento.ALTERATO, telefono.motivo())
        finto.close()
        vero.close()

        // Rimandata al PC da un finto telefono: la vecchia risposta non torna con il saluto nuovo.
        val (veroPc, fintoTelefono) = coppiaDiTubi()
        val (pc, _) = inParallelo(
            veroPc, fintoTelefono,
            { SessioneAllineamento.chiama(veroPc, identitaPc, archivioPc, identitaTelefono.id) },
            {
                fintoTelefono.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA)
                fintoTelefono.scriviPacchetto(versoPc[0])
                fintoTelefono.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA)
                fintoTelefono.scriviPacchetto(versoPc[1])
                fintoTelefono.scriviPacchetto(versoPc[2])
            },
        )
        assertEquals(MotivoAllineamento.ALTERATO, pc.motivo())
        veroPc.close()
        fintoTelefono.close()
    }

    @Test
    fun `versione troppo vecchia - rifiuto con la versione, i campi nuovi si ignorano`() {
        val (pc, telefono) = coppiaDiTubi()
        val (risposta, esitoTelefono) = inParallelo(
            pc, telefono,
            {
                pc.scriviPacchetto("""{"protocollo":0,"scopo":"sessione","id":"abc"}""".encodeToByteArray())
                leggiJson<Risposta>(pc.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA))
            },
            { RisponditoreAllineamento.rispondi(telefono, identitaTelefono, ArchivioInMemoria(), null, { null }) },
        )
        assertEquals("versione", risposta.getOrThrow().esito)
        assertEquals(ProtocolloAllineamento.VERSIONE, risposta.getOrThrow().protocollo)
        val errore = esitoTelefono.exceptionOrNull() as ErroreAllineamento
        assertEquals(MotivoAllineamento.VERSIONE, errore.motivo)
        assertEquals(0, errore.versioneAltro)
        pc.close()
        telefono.close()

        // Una versione dopo, con un campo che oggi non esiste: si legge lo stesso.
        val futuro = leggiJson<Saluto>("""{"protocollo":7,"scopo":"sessione","id":"abc","colore":"blu","casuale":"AA=="}""".encodeToByteArray())
        assertEquals(7, futuro.protocollo)
        assertEquals("AA==", futuro.casuale)
    }

    /** Un canale del PC con chiavi note e, dall'altra parte, un socket da cui scrivere byte a mano. */
    private fun canaleControUnSocket(): Pair<CanaleSicuro, java.net.Socket> {
        val (a, b) = coppiaDiSocket()
        val canale = CanaleSicuro(TuboSocket(a), identitaTelefono.id, "Redmi 12", 1, chiaveUscita = ByteArray(32), chiaveIngresso = CHIAVE_VERSO_PC)
        return canale to b
    }

    private companion object {
        val CHIAVE_VERSO_PC = ByteArray(32) { 3 }
    }
}
