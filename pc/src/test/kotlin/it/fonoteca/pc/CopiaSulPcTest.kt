package it.fonoteca.pc

import it.fonoteca.dati.Copia
import it.fonoteca.dati.CopiaDao
import it.fonoteca.dati.EsitoRipristino
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.ImmaginiPlaylist
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.pc.ui.conEstensioneJson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * La copia di sicurezza sul PC senza interfaccia: CopiaPc sopra la Copia del comune, in cartelle temporanee (mai
 * %APPDATA%\Brotify). La copia vera della libreria di Claudio (copia-F12.json, salvata dal telefono nella fase 1) si
 * legge dal suo posto accanto al repository e non entra mai nel repository: se manca, le prove che la usano si saltano.
 */
class CopiaSulPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private val aperti = mutableListOf<AutoCloseable>()

    @After fun chiudi() = aperti.reversed().forEach { it.close() }

    companion object {
        /** fase1-strumenti\dati-emulatore\copia-F12.json, accanto al repository (le prove girano nella cartella pc). */
        private val COPIA_VERA = File(System.getProperty("user.dir"), "../../fase1-strumenti/dati-emulatore/copia-F12.json").canonicalFile

        /** serviziDiProva crea un MotoreHome: la rete si blocca prima, qualunque sia l'ordine delle prove. */
        @BeforeClass @JvmStatic fun bloccaRete() = ReteBloccata.installa()
    }

    /** Un PC appena installato: la sua cartella dei dati e il suo database vuoto, come ServiziPc. */
    private inner class PcNuovo(nome: String) {
        val dati: File = cartelle.newFolder(nome)
        val db: FonotecaDb = apriDatabasePc(File(dati, "fonoteca.db")).also { aperti += AutoCloseable { it.close() } }
        val copia = CopiaPc({ db }, dati, VERSIONE_PC)
    }

    private fun copiaVera(): File {
        if (!COPIA_VERA.isFile) println("Prova saltata: manca la copia vera $COPIA_VERA")
        assumeTrue("Manca la copia vera $COPIA_VERA", COPIA_VERA.isFile)
        return COPIA_VERA
    }

    /** Tutto ciò che la copia porta deve coincidere, tranne i file scaricati, gli id degli ascolti e le immagini (a parte). */
    private suspend fun stessaLibreria(a: CopiaDao, b: CopiaDao) {
        assertEquals(a.brani().sortedBy { it.chiave }, b.brani().sortedBy { it.chiave })
        assertEquals(a.catalogo().map { Triple(it.fnt, it.chiaveBrano, it.rimossoIl) }, b.catalogo().map { Triple(it.fnt, it.chiaveBrano, it.rimossoIl) })
        assertEquals(a.playlist().map { it.copy(copertina = null) }, b.playlist().map { it.copy(copertina = null) })
        assertEquals(a.vociPlaylist(), b.vociPlaylist())
        assertEquals(a.preferitiBrani().toSet(), b.preferitiBrani().toSet())
        assertEquals(a.album(), b.album())
        assertEquals(a.preferitiAlbum(), b.preferitiAlbum())
        assertEquals(a.abbinamenti().sortedBy { it.chiaveSpotify }, b.abbinamenti().sortedBy { it.chiaveSpotify })
        assertEquals(a.ascolti().map { Triple(it.chiaveBrano, it.inizio, it.saltato) }, b.ascolti().map { Triple(it.chiaveBrano, it.inizio, it.saltato) })
    }

    @Test fun laCopiaVeraDelTelefonoSiRipristinaSulPcNuovo() = runBlocking {
        val file = copiaVera()
        val pc = PcNuovo("pc")
        // I numeri contenuti davvero nel file: 1939 brani, 19 playlist (tutte seguite da SoundCloud), nessun preferito,
        // 35 brani archiviati sul telefono (circa 95 MB, che sul PC non si riscaricano), 72 ascolti.
        val esito = pc.copia.ripristina(file)
        assertEquals(EsitoRipristino.Fatto(brani = 1939, playlist = 19, preferiti = 0, daRiscaricare = 35, mbDaRiscaricare = 95), esito)
        val testo = TestiCopiaPc.ripristino(esito)
        assertEquals(EsitoCopia(true, "Libreria ripristinata: 1939 brani, 19 playlist, 0 preferiti."), testo)

        // Quello che la Libreria del PC legge: le stesse viste della schermata.
        assertEquals(19, pc.db.playlistViste().tutte().first().size)
        assertEquals(0, pc.db.preferiti().brani().first().size)
        assertEquals(0, pc.db.preferiti().albumPreferiti().first().size)
        assertEquals(NumeriLibreria(brani = 1939, playlist = 19), pc.copia.numeri())
        assertEquals(72, pc.db.ascolti().quanti())
        // I brani archiviati tengono il loro numero ma nessun file: sul PC sono brani in streaming.
        val archiviati = pc.db.catalogo().archiviati().first()
        assertEquals((1..35).toList(), archiviati.map { it.fnt }.sorted())
        assertTrue(archiviati.all { it.file == null })
        assertEquals(0L, pc.db.catalogo().byteOccupati().first())
        // Le copertine delle playlist seguite restano quelle di SoundCloud; nessuna immagine scelta a mano.
        assertTrue(pc.db.copia().playlist().all { it.copertina?.startsWith("https://") == true })
        assertFalse(ImmaginiPlaylist.cartella(pc.dati).exists())
    }

    @Test fun laCopiaVeraFaIlGiroCompletoSenzaCambiare() = runBlocking {
        val file = copiaVera()
        val primo = PcNuovo("primo")
        assertTrue(primo.copia.ripristina(file) is EsitoRipristino.Fatto)
        val salvata = File(cartelle.newFolder("chiavetta"), "brotify-copia.json")
        assertEquals(EsitoSalvataggio.Fatto(salvata), primo.copia.salva(salvata))

        val secondo = PcNuovo("secondo")
        assertEquals(EsitoRipristino.Fatto(brani = 1939, playlist = 19, preferiti = 0, daRiscaricare = 35, mbDaRiscaricare = 0), secondo.copia.ripristina(salvata))
        stessaLibreria(primo.db.copia(), secondo.db.copia())
    }

    @Test fun salvaERipristinaInUnAltraCartellaDaGliStessiContenuti() = runBlocking {
        // Il PC di partenza: il database di prova del comune (2000 brani, playlist, preferiti, ascolti, abbinamenti)
        // e un'immagine scelta a mano per la playlist 1.
        val partenza = serviziDiProva(cartelle.newFolder("partenza")).also { aperti += it }
        val jpeg = ByteArray(5000) { (it * 7 % 251).toByte() }
        partenza.libreria.cambiaImmagine(1, jpeg).join()
        val copiaPartenza = CopiaPc(partenza)
        val file = File(cartelle.newFolder("copie"), Copia.nomeFile())
        assertEquals(EsitoSalvataggio.Fatto(file), copiaPartenza.salva(file))
        assertEquals(VERSIONE_PC, Copia.leggi(file.readText()).first!!.app)
        assertEquals(EsitoCopia(true, "Copia salvata in ${file.name}: tienila al sicuro, serve per ritrovare tutto su un altro computer."),
            TestiCopiaPc.salvataggio(EsitoSalvataggio.Fatto(file)))

        val arrivo = PcNuovo("arrivo")
        val esito = arrivo.copia.ripristina(file)
        assertTrue("$esito", esito is EsitoRipristino.Fatto)
        stessaLibreria(partenza.db.copia(), arrivo.db.copia())
        assertEquals(copiaPartenza.numeri(), arrivo.copia.numeri())

        // L'immagine è nella cartella dei dati del PC di arrivo, dove la cerca la sua Libreria, con gli stessi byte.
        val immagine = ImmaginiPlaylist.file(arrivo.db.playlist().copertina(1), arrivo.dati)
        assertNotNull(immagine)
        assertTrue(jpeg.contentEquals(immagine!!.readBytes()))
        assertEquals(ImmaginiPlaylist.cartella(arrivo.dati).canonicalFile, immagine.parentFile.canonicalFile)
    }

    @Test fun suUnaLibreriaNonVuotaSiRifiuta() = runBlocking {
        val pc = serviziDiProva(cartelle.newFolder("pieno")).also { aperti += it }
        val copia = CopiaPc(pc)
        val file = File(cartelle.newFolder("copie"), "copia.json")
        assertTrue(copia.salva(file) is EsitoSalvataggio.Fatto)
        val prima = copia.numeri()
        val esito = copia.ripristina(file)
        assertEquals(EsitoRipristino.LibreriaNonVuota, esito)
        assertEquals(EsitoCopia(false, TestiCopiaPc.LIBRERIA_NON_VUOTA), TestiCopiaPc.ripristino(esito))
        assertEquals(prima, copia.numeri())
    }

    @Test fun unFileNonValidoDiceIlMotivoENonToccaNiente() = runBlocking {
        val pc = PcNuovo("pc")
        val cartella = cartelle.newFolder("file")
        val rovinato = File(cartella, "rovinato.json").apply { writeText("ciao") }
        assertEquals(
            EsitoCopia(false, "Il file non è una copia di Brotify, oppure è rovinato."),
            TestiCopiaPc.ripristino(pc.copia.ripristina(rovinato)),
        )
        assertEquals("Non riesco a leggere il file.", TestiCopiaPc.ripristino(pc.copia.ripristina(File(cartella, "manca.json"))).testo)
        assertEquals("Non riesco a leggere il file.", TestiCopiaPc.ripristino(pc.copia.ripristina(cartella)).testo)

        // Dati incoerenti (una voce di playlist senza il suo brano): il motivo del comune, con il PC al posto del telefono.
        val buona = File(cartella, "buona.json")
        serviziDiProva(cartelle.newFolder("sorgente")).also { aperti += it }.let { CopiaPc(it).salva(buona) }
        val testo = buona.readText()
        val altro = File(cartella, "altro.json").apply { writeText(testo.replace("\"formato\":\"fonoteca-copia\"", "\"formato\":\"altro\"")) }
        assertEquals("Il file non è una copia di Brotify.", TestiCopiaPc.ripristino(pc.copia.ripristina(altro)).testo)
        val voci =testo.indexOf("\"vociPlaylist\":[{")
        val chiave = Regex("\"chiaveBrano\":\"[^\"]+\"").find(testo, voci)!!
        assertTrue(voci >= 0 && chiave.range.first < testo.indexOf(']', voci))
        val incoerente = File(cartella, "incoerente.json").apply {
            writeText(testo.replaceRange(chiave.range, "\"chiaveBrano\":\"yt:inesistente\""))
        }
        val esito = TestiCopiaPc.ripristino(pc.copia.ripristina(incoerente))
        assertEquals(EsitoCopia(false, "La copia non si può ripristinare (dati incoerenti): sul PC non è cambiato niente."), esito)
        assertEquals(NumeriLibreria(0, 0), pc.copia.numeri())
        assertFalse(ImmaginiPlaylist.cartella(pc.dati).list().orEmpty().isNotEmpty())
        // Dopo i rifiuti la copia buona entra.
        assertTrue(pc.copia.ripristina(buona) is EsitoRipristino.Fatto)
    }

    @Test fun unaCopiaInterrottaNonRovinaIlFileCheCera() = runBlocking {
        val cartella = cartelle.newFolder("copie")
        val esistente = File(cartella, "brotify-copia.json").apply { writeText("la copia di ieri") }

        // La scrittura si ferma a metà: il file di ieri resta com'era e non resta nessun pezzo accanto.
        val errore = runCatching {
            scriviSicuro(esistente) { it.write("{\"formato\":\"fonoteca-copia\",".toByteArray()); throw IOException("disco pieno") }
        }.exceptionOrNull()
        assertEquals("disco pieno", errore?.message)
        assertEquals("la copia di ieri", esistente.readText())
        assertEquals(listOf("brotify-copia.json"), cartella.list()!!.toList())

        // Il database non si legge (chiuso): la copia non si salva e il file di ieri resta.
        val pc = PcNuovo("pc")
        pc.db.close()
        val esito = pc.copia.salva(esistente)
        assertTrue("$esito", esito is EsitoSalvataggio.NonRiuscito)
        assertTrue(TestiCopiaPc.salvataggio(esito).testo.startsWith("Copia non salvata: "))
        assertFalse(TestiCopiaPc.salvataggio(esito).riuscita)
        assertEquals("la copia di ieri", esistente.readText())
        assertEquals(listOf("brotify-copia.json"), cartella.list()!!.toList())

        // Una cartella che non c'è: nessun file, un motivo.
        assertTrue(PcNuovo("altro").copia.salva(File(cartella, "manca/copia.json")) is EsitoSalvataggio.NonRiuscito)

        // Una scrittura che riesce sostituisce il file di ieri.
        scriviSicuro(esistente) { it.write("la copia di oggi".toByteArray()) }
        assertEquals("la copia di oggi", esistente.readText())
        assertEquals(listOf("brotify-copia.json"), cartella.list()!!.toList())
    }

    @Test fun leParoleDelPcNonParlanoDelTelefono() {
        val testi = listOf(
            TestiCopiaPc.NOTA, TestiCopiaPc.LIBRERIA_NON_VUOTA, TestiCopiaPc.IN_CORSO,
            TestiCopiaPc.ripristino(EsitoRipristino.Fatto(1, 2, 3, daRiscaricare = 35, mbDaRiscaricare = 95)).testo,
            TestiCopiaPc.salvataggio(EsitoSalvataggio.Fatto(File("brotify-copia-2026-12-03.json"))).testo,
        )
        for (t in testi) for (vietata in listOf("telefono", "Tocca", "tocca", "MB", "scaric", "Fonoteca", "FNT")) {
            assertFalse("\"$vietata\" in: $t", t.contains(vietata))
        }
        assertEquals("Libreria ripristinata: 1 brano, 2 playlist, 3 preferiti.", testi[3])
    }

    @Test fun ilNomeDelFileFinisceSempreConJson() {
        assertEquals(File("C:\\Documenti", "brotify-copia-2026-12-03.json"), conEstensioneJson(File("C:\\Documenti", "brotify-copia-2026-12-03")))
        assertEquals(File("C:\\Documenti", "copia.JSON"), conEstensioneJson(File("C:\\Documenti", "copia.JSON")))
        assertEquals(File("C:\\Documenti", "copia.txt.json"), conEstensioneJson(File("C:\\Documenti", "copia.txt")))
        assertEquals("brotify-copia-2026-12-03.json", Copia.nomeFile(java.time.LocalDate.of(2026, 12, 3)))
    }
}
