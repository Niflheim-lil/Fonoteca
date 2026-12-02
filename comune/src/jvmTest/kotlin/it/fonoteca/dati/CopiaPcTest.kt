package it.fonoteca.dati

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * La copia di sicurezza sul PC: la transazione è quella del PC (useWriterConnection), quindi qui si prova di nuovo
 * il "tutto o niente" di CopiaTest. In più una copia vera, salvata dal telefono con la versione di prima del modulo
 * comune, si legge e si ripristina con tutto quello che contiene.
 */
class CopiaPcTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<FonotecaDb>()

    private fun apri(nome: String) = apriDatabasePc(cartella.root.resolve(nome)).also { aperti += it }
    @After fun chiudi() = aperti.forEach { it.close() }

    private val vecchio by lazy { apri("vecchio.db") }
    private val nuovo by lazy { apri("nuovo.db") }
    /** Le cartelle dei dati dei due "telefoni", dove stanno le immagini delle playlist scelte a mano. */
    private val datiVecchio by lazy { cartella.newFolder("dati-vecchio") }
    private val datiNuovo by lazy { cartella.newFolder("dati-nuovo") }

    /** Il telefono vecchio: 30 brani, 10 scaricati (uno tolto: il suo numero resta riservato), 2 playlist, preferiti, ascolti. */
    private suspend fun riempiVecchio() {
        vecchio.brani().salvaTutti((1..30).map(::branoDiProva))
        val fnt = vecchio.catalogo().archiviaTutti((1..10).map { "yt:id$it" }, 1000)
        fnt.forEachIndexed { i, n -> vecchio.catalogo().registraFile(n, "/data/archivio/%05d.m4a".format(n), 4_000_000L + i, "m4a") }
        vecchio.catalogo().segnaRimosso(fnt[4], 2000)
        val p1 = vecchio.playlist().crea(PlaylistEntita(nome = "Palestra", origine = "fonoteca", creataIl = 1, modificataIl = 1))
        val p2 = vecchio.playlist().crea(PlaylistEntita(nome = "Da Spotify", origine = "spotify", creataIl = 2, modificataIl = 2, seguita = true, autore = "Autore"))
        vecchio.playlist().impostaBrani(p1, listOf("yt:id7", "yt:id3", "yt:id12", "yt:id3"), 3)
        vecchio.playlist().impostaBrani(p2, (20..30).map { "yt:id$it" }.reversed(), 4)
        vecchio.copia().mettiPreferitiBrani(listOf(PreferitoBrano("yt:id1", 5), PreferitoBrano("yt:id15", 6)))
        vecchio.copia().mettiAlbum(listOf(AlbumEntita("MPREb_x", "Album", "Artista", "UC1", "2021", "Album", null)))
        vecchio.copia().mettiPreferitiAlbum(listOf(PreferitoAlbum("MPREb_x", 7)))
        vecchio.ascolti().registraTutti((1..40).map { Ascolto(chiaveBrano = "yt:id${it % 30 + 1}", inizio = it * 1000L, secondi = 180, saltato = it % 7 == 0) })
        vecchio.copia().mettiAbbinamenti(listOf(AbbinamentoSpotify("sp:abc", "Brano 1", "Artista", "yt:id1", "CERTO", 0.97, 8)))
    }

    /** Tutto ciò che la copia porta deve coincidere, tranne i file scaricati e gli id degli ascolti. */
    private suspend fun stessaLibreria(a: CopiaDao, b: CopiaDao) {
        assertEquals(a.brani().sortedBy { it.chiave }, b.brani().sortedBy { it.chiave })
        assertEquals(a.catalogo().map { Triple(it.fnt, it.chiaveBrano, it.rimossoIl) }, b.catalogo().map { Triple(it.fnt, it.chiaveBrano, it.rimossoIl) })
        assertTrue(b.catalogo().all { it.file == null && it.byte == 0L && it.formato == null })
        assertEquals(a.playlist(), b.playlist())
        assertEquals(a.vociPlaylist(), b.vociPlaylist())
        assertEquals(a.preferitiBrani().toSet(), b.preferitiBrani().toSet())
        assertEquals(a.album(), b.album())
        assertEquals(a.preferitiAlbum(), b.preferitiAlbum())
        assertEquals(a.abbinamenti().sortedBy { it.chiaveSpotify }, b.abbinamenti().sortedBy { it.chiaveSpotify })
        assertEquals(a.ascolti().map { Triple(it.chiaveBrano, it.inizio, it.saltato) }, b.ascolti().map { Triple(it.chiaveBrano, it.inizio, it.saltato) })
    }

    @Test fun andataERitornoSuUnPcNuovo() = runTest {
        riempiVecchio()
        val esito = Copia.ripristina(nuovo, Copia.esporta(vecchio, "0.8.2", datiVecchio), datiNuovo)
        assertTrue("$esito", esito is EsitoRipristino.Fatto)
        esito as EsitoRipristino.Fatto
        assertEquals(30, esito.brani); assertEquals(2, esito.playlist); assertEquals(2, esito.preferiti)
        assertEquals("tolto uno dei 10", 9, esito.daRiscaricare)
        stessaLibreria(vecchio.copia(), nuovo.copia())
        // Un nuovo brano archiviato prende il numero dopo l'ultimo della copia, non uno già usato.
        nuovo.brani().salva(branoDiProva(31))
        assertEquals(vecchio.copia().catalogo().maxOf { it.fnt } + 1, nuovo.catalogo().archivia("yt:id31", 9))
    }

    @Test fun suUnaLibreriaNonVuotaSiRifiuta() = runTest {
        riempiVecchio()
        val file = Copia.esporta(vecchio, "0.8.2", datiVecchio)
        nuovo.brani().salva(branoDiProva(1))
        nuovo.copia().mettiPreferitiBrani(listOf(PreferitoBrano("yt:id1", 1)))
        assertEquals(EsitoRipristino.LibreriaNonVuota, Copia.ripristina(nuovo, file, datiNuovo))
        assertEquals(1, nuovo.copia().brani().size)
    }

    @Test fun unFileRovinatoOIncoerenteNonToccaNiente() = runTest {
        riempiVecchio()
        val file = Copia.esporta(vecchio, "0.8.2", datiVecchio)
        for (rovinato in listOf(file.take(file.length / 2), "ciao", """{"formato":"altro","versione":1}""", file.replace("\"versione\":1", "\"versione\":99"))) {
            assertTrue(Copia.ripristina(nuovo, rovinato, datiNuovo) is EsitoRipristino.FileNonValido)
        }
        // Dati incoerenti (una playlist che punta a un brano che non c'è): la transazione si annulla tutta, anche i
        // brani e il catalogo già inseriti prima dell'errore.
        val incoerente = file.replace("\"chiaveBrano\":\"yt:id7\",", "\"chiaveBrano\":\"yt:inesistente\",")
        assertNotEquals(file, incoerente)
        assertTrue(Copia.ripristina(nuovo, incoerente, datiNuovo) is EsitoRipristino.FileNonValido)
        val b = nuovo.copia()
        assertEquals(0, b.brani().size + b.catalogo().size + b.playlist().size + b.preferitiBrani().size + b.ascolti().size)
        // Dopo il rifiuto il database funziona e la copia buona entra.
        assertTrue(Copia.ripristina(nuovo, file, datiNuovo) is EsitoRipristino.Fatto)
    }

    /**
     * copia-0.8.json: salvata con Impostazioni > Salva una copia dalla variante misura 0.1.0-misura (commit 00e87bf)
     * sugli stessi dati finti di fonoteca.db. Il ripristino deve dare la libreria di quel database.
     */
    @Test fun laCopiaDelTelefonoSiLeggeESiRipristina() = runTest {
        val testo = copiaDiProva("copia-0.8.json", cartella.root).readText()
        val (copia, motivo) = Copia.leggi(testo)
        assertNotNull(motivo, copia)
        copia!!
        assertEquals(CopiaLibreria.FORMATO, copia.formato)
        assertEquals("0.1.0-misura", copia.app)

        // Una copia di prima della patch 0.9: niente immagini delle playlist, che restano automatiche.
        assertEquals(emptyList<ImmaginePlaylist>(), copia.immaginiPlaylist)
        val esito = Copia.ripristina(nuovo, testo, datiNuovo)
        assertEquals(EsitoRipristino.Fatto(brani = 2000, playlist = 2, preferiti = 3, daRiscaricare = 1998, mbDaRiscaricare = 7992), esito)
        assertEquals(listOf(null, "https://esempio.invalid/copertina/playlist.jpg"), nuovo.copia().playlist().map { it.copertina })
        assertTrue(!ImmaginiPlaylist.cartella(datiNuovo).exists())

        val d = nuovo.copia()
        assertEquals(listOf(7, 2000), d.catalogo().filter { it.rimossoIl != null }.map { it.fnt })
        val seguita = d.playlist().single { it.seguita }
        assertEquals("Autore di prova", seguita.autore)
        assertEquals("VLprova-seguita", seguita.idEsterno)
        assertEquals("fonoteca", d.playlist().single { !it.seguita }.origine)
        assertEquals(listOf("yt:prova4", "yt:prova2", "yt:prova9", "yt:prova5"), nuovo.playlist().voci(1).map { it.chiaveBrano })
        assertEquals(setOf("yt:prova1", "yt:prova2", "yt:prova3"), d.preferitiBrani().map { it.chiaveBrano }.toSet())
        assertEquals(listOf("MPREb_prova-album"), d.preferitiAlbum().map { it.albumId })
        assertEquals(8, d.ascolti().size)
        assertEquals(
            mapOf("spotify:track:prova1" to "CERTO", "spotify:track:prova2" to "INCERTO", "spotify:track:prova3" to "NESSUNO", "album|album di prova|mina" to "CERTO"),
            d.abbinamenti().associate { it.chiaveSpotify to it.esito },
        )
        // Il numero tolto più alto (2000) resta riservato anche dopo il ripristino.
        nuovo.brani().salva(branoDiProva(1))
        assertEquals(2001, nuovo.catalogo().archivia("yt:id1", 1))
    }

    @Test fun laCopiaDelTelefonoDaLaLibreriaDelSuoDatabase() = runTest {
        copiaDiProva("fonoteca.db-wal", cartella.root)
        copiaDiProva("fonoteca.db-shm", cartella.root)
        copiaDiProva("fonoteca.db", cartella.root)
        val telefono = apri("fonoteca.db")
        assertTrue(Copia.ripristina(nuovo, copiaDiProva("copia-0.8.json", cartella.root).readText(), datiNuovo) is EsitoRipristino.Fatto)
        stessaLibreria(telefono.copia(), nuovo.copia())
    }

    /** Un JPEG finto riconoscibile: alla copia interessano solo i byte, che devono tornare identici. */
    private fun jpegDiProva(n: Int) = ByteArray(5000) { (it * n % 251).toByte() }

    /** Sul vecchio telefono: la playlist 1 con un'immagine scelta a mano, la 2 con l'immagine importata da Spotify. */
    private suspend fun immaginiSulVecchio(): ByteArray {
        val jpeg = jpegDiProva(7)
        vecchio.playlist().cambiaCopertina(1, ImmaginiPlaylist.scrivi(datiVecchio, 1, jpeg), 10)
        vecchio.playlist().cambiaCopertina(2, "https://image-cdn.esempio.invalid/playlist.jpg", 10)
        return jpeg
    }

    @Test fun leImmaginiScelteAManoTornanoSulTelefonoNuovo() = runTest {
        riempiVecchio()
        val jpeg = immaginiSulVecchio()
        val testo = Copia.esporta(vecchio, "0.9.0", datiVecchio)

        // Nella copia l'immagine sta dentro il file; la playlist ha copertina null, così le versioni di prima
        // (che ignorano immaginiPlaylist) la mostrano automatica invece di cercare un file del telefono vecchio.
        val copia = Copia.leggi(testo).first!!
        assertEquals(listOf(1L), copia.immaginiPlaylist.map { it.playlistId })
        assertEquals(listOf(null, "https://image-cdn.esempio.invalid/playlist.jpg"), copia.playlist.map { it.copertina })

        assertTrue(Copia.ripristina(nuovo, testo, datiNuovo) is EsitoRipristino.Fatto)
        val (p1, p2) = nuovo.copia().playlist()
        val file = ImmaginiPlaylist.file(p1.copertina, datiNuovo)
        assertNotNull("l'immagine sta nella cartella del telefono nuovo: ${p1.copertina}", file)
        assertTrue(jpeg.contentEquals(file!!.readBytes()))
        assertEquals("https://image-cdn.esempio.invalid/playlist.jpg", p2.copertina)
        // Il resto della playlist è identico.
        assertEquals(vecchio.copia().playlist().map { it.copy(copertina = null) }, nuovo.copia().playlist().map { it.copy(copertina = null) })
    }

    @Test fun unRipristinoNonRiuscitoNonLasciaImmagini() = runTest {
        riempiVecchio()
        immaginiSulVecchio()
        val testo = Copia.esporta(vecchio, "0.9.0", datiVecchio)
        val incoerente = testo.replace("\"chiaveBrano\":\"yt:id7\",", "\"chiaveBrano\":\"yt:inesistente\",")
        assertNotEquals(testo, incoerente)
        assertTrue(Copia.ripristina(nuovo, incoerente, datiNuovo) is EsitoRipristino.FileNonValido)
        assertEquals(emptyList<String>(), ImmaginiPlaylist.cartella(datiNuovo).list().orEmpty().toList())
    }

    @Test fun unIndirizzoFileSenzaImmagineNellaCopiaTornaAutomatico() = runTest {
        riempiVecchio()
        // Una copia ritoccata a mano: la playlist punta a un file del telefono vecchio, ma l'immagine non c'è.
        val testo = Copia.esporta(vecchio, "0.9.0", datiVecchio)
            .replace("\"idEsterno\":null,\"copertina\":null", "\"idEsterno\":null,\"copertina\":\"file:/etc/passwd\"")
        assertTrue(testo.contains("file:/etc/passwd"))
        assertTrue(Copia.ripristina(nuovo, testo, datiNuovo) is EsitoRipristino.Fatto)
        assertEquals(null, nuovo.copia().playlist().first().copertina)
    }

    @Test fun lImmagineCambiaETornaAutomaticaSenzaLasciareFile() = runTest {
        riempiVecchio()
        val libreria = Libreria(vecchio, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO), datiVecchio) { false }
        libreria.cambiaImmagine(1, jpegDiProva(3)).join()
        val prima = vecchio.playlist().copertina(1)
        libreria.cambiaImmagine(1, jpegDiProva(5)).join()
        val dopo = vecchio.playlist().copertina(1)
        assertNotEquals("un nome nuovo, così le schermate non mostrano quella vecchia", prima, dopo)
        assertEquals(listOf(ImmaginiPlaylist.file(dopo, datiVecchio)!!.name), ImmaginiPlaylist.cartella(datiVecchio).list()!!.toList())
        libreria.immagineAutomatica(1).join()
        assertEquals(null, vecchio.playlist().copertina(1))
        assertEquals(emptyList<String>(), ImmaginiPlaylist.cartella(datiVecchio).list()!!.toList())
        // Un indirizzo fuori dalla cartella delle immagini non si considera mai un file da leggere o cancellare.
        assertEquals(null, ImmaginiPlaylist.file("file:/etc/passwd", datiVecchio))
        assertEquals(null, ImmaginiPlaylist.file("https://x/y.jpg", datiVecchio))
    }
}
