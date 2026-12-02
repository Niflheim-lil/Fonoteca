package it.fonoteca.dati

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * La copia di sicurezza (piano del 26/11, punto 8): su un'installazione nuova tornano preferiti, playlist nel loro
 * ordine, numeri FNT (anche quelli riservati ai brani tolti) e cronologia; un file rovinato non tocca niente; su una
 * libreria non vuota il ripristino si rifiuta.
 */
@RunWith(AndroidJUnit4::class)
class CopiaTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    /** Le immagini delle playlist delle prove: fuori dai dati veri dell'app, nella cache. */
    private val cartella = java.io.File(ctx.cacheDir, "prova-copia").apply { deleteRecursively(); mkdirs() }
    private lateinit var vecchio: FonotecaDb
    private lateinit var nuovo: FonotecaDb

    @Before fun apri() {
        vecchio = Room.inMemoryDatabaseBuilder(ctx, FonotecaDb::class.java).build()
        nuovo = Room.inMemoryDatabaseBuilder(ctx, FonotecaDb::class.java).build()
    }
    @After fun chiudi() { vecchio.close(); nuovo.close() }

    private fun brano(n: Int) = BranoEntita(
        chiave = "yt:id$n", fonte = "YOUTUBE_MUSIC", idFonte = "id$n", titolo = "Brano $n", artisti = "Artista${BranoEntita.SEPARATORE_ARTISTI}Ospite",
        artistaPrincipale = "Artista", album = "Album", albumId = "MPREb_$n", anno = "2024", genere = null,
        durataSecondi = 200, copertina = "https://x/$n.jpg", loudnessDb = -12.0, aggiuntoIl = n.toLong(),
    )

    /** Il telefono vecchio: 30 brani, 10 scaricati (uno tolto: il suo FNT resta riservato), 2 playlist, preferiti, ascolti. */
    private suspend fun riempiVecchio() {
        vecchio.brani().salvaTutti((1..30).map(::brano))
        val fnt = vecchio.catalogo().archiviaTutti((1..10).map { "yt:id$it" }, 1000)
        fnt.forEachIndexed { i, n -> vecchio.catalogo().registraFile(n, "/data/archivio/%05d.m4a".format(n), 4_000_000L + i, "m4a") }
        vecchio.catalogo().segnaRimosso(fnt[4], 2000)
        val p1 = vecchio.playlist().crea(PlaylistEntita(nome = "Palestra", origine = "fonoteca", creataIl = 1, modificataIl = 1))
        val p2 = vecchio.playlist().crea(PlaylistEntita(nome = "Da Spotify", origine = "spotify", creataIl = 2, modificataIl = 2, seguita = true, autore = "Claudio"))
        vecchio.playlist().impostaBrani(p1, listOf("yt:id7", "yt:id3", "yt:id12", "yt:id3"), 3)
        vecchio.playlist().impostaBrani(p2, (20..30).map { "yt:id$it" }.reversed(), 4)
        vecchio.copia().mettiPreferitiBrani(listOf(PreferitoBrano("yt:id1", 5), PreferitoBrano("yt:id15", 6)))
        vecchio.copia().mettiAlbum(listOf(AlbumEntita("MPREb_x", "FLOP", "Salmo", "UC1", "2021", "Album", null)))
        vecchio.copia().mettiPreferitiAlbum(listOf(PreferitoAlbum("MPREb_x", 7)))
        vecchio.ascolti().registraTutti((1..40).map { Ascolto(chiaveBrano = "yt:id${it % 30 + 1}", inizio = it * 1000L, secondi = 180, saltato = it % 7 == 0) })
        vecchio.copia().mettiAbbinamenti(listOf(AbbinamentoSpotify("sp:abc", "Brano 1", "Artista", "yt:id1", "CERTO", 0.97, 8)))
    }

    @Test fun suUnTelefonoNuovoTornaTutto() = runTest {
        riempiVecchio()
        val file = Copia.esporta(vecchio, "0.7.0", cartella)
        val esito = Copia.ripristina(nuovo, file, cartella)
        assertTrue("$esito", esito is EsitoRipristino.Fatto)
        esito as EsitoRipristino.Fatto
        assertEquals(30, esito.brani); assertEquals(2, esito.playlist); assertEquals(2, esito.preferiti)
        assertEquals("tolto uno dei 10", 9, esito.daRiscaricare)

        val a = vecchio.copia(); val b = nuovo.copia()
        assertEquals(a.brani().sortedBy { it.chiave }, b.brani().sortedBy { it.chiave })
        // Stessi numeri FNT per gli stessi brani, compreso quello tolto (riservato); i file si riscaricano.
        assertEquals(a.catalogo().map { Triple(it.fnt, it.chiaveBrano, it.rimossoIl) }, b.catalogo().map { Triple(it.fnt, it.chiaveBrano, it.rimossoIl) })
        assertTrue(b.catalogo().all { it.file == null && it.byte == 0L })
        assertEquals(9, nuovo.catalogo().daScaricare().size)
        // Un nuovo brano scaricato prende il numero dopo l'ultimo della copia, non uno già usato.
        nuovo.brani().salva(brano(31))
        assertEquals(a.catalogo().maxOf { it.fnt } + 1, nuovo.catalogo().archivia("yt:id31", 9))
        // Playlist con lo stesso ordine (doppioni compresi).
        assertEquals(a.playlist(), b.playlist())
        assertEquals(a.vociPlaylist(), b.vociPlaylist())
        assertEquals(a.preferitiBrani().toSet(), b.preferitiBrani().toSet())
        assertEquals(a.preferitiAlbum(), b.preferitiAlbum())
        assertEquals(a.abbinamenti(), b.abbinamenti())
        assertEquals(a.ascolti().map { Triple(it.chiaveBrano, it.inizio, it.saltato) }, b.ascolti().map { Triple(it.chiaveBrano, it.inizio, it.saltato) })
    }

    @Test fun ascoltiFattiPrimaDelRipristinoNonLoImpediscono() = runTest {
        riempiVecchio()
        val file = Copia.esporta(vecchio, "0.7.0", cartella)
        // Sul telefono nuovo si è già sentito un brano (anche uno che c'è nella copia): il ripristino si fa lo stesso.
        nuovo.brani().salva(brano(3))
        nuovo.ascolti().registra(Ascolto(chiaveBrano = "yt:id3", inizio = 99, secondi = 30, saltato = false))
        assertTrue(Copia.ripristina(nuovo, file, cartella) is EsitoRipristino.Fatto)
        assertEquals(41, nuovo.copia().ascolti().size)
    }

    @Test fun suUnaLibreriaNonVuotaSiRifiuta() = runTest {
        riempiVecchio()
        val file = Copia.esporta(vecchio, "0.7.0", cartella)
        nuovo.brani().salva(brano(1))
        nuovo.copia().mettiPreferitiBrani(listOf(PreferitoBrano("yt:id1", 1)))
        assertEquals(EsitoRipristino.LibreriaNonVuota, Copia.ripristina(nuovo, file, cartella))
        assertEquals(1, nuovo.copia().brani().size)
    }

    @Test fun unFileRovinatoNonToccaNiente() = runTest {
        riempiVecchio()
        val file = Copia.esporta(vecchio, "0.7.0", cartella)
        for (rovinato in listOf(file.take(file.length / 2), "ciao", """{"formato":"altro","versione":1}""", file.replace("\"versione\":1", "\"versione\":99"))) {
            assertTrue(Copia.ripristina(nuovo, rovinato, cartella) is EsitoRipristino.FileNonValido)
        }
        // Dati incoerenti (una playlist che punta a un brano che non c'è): la transazione si annulla tutta.
        val incoerente = file.replace("\"chiaveBrano\":\"yt:id7\",", "\"chiaveBrano\":\"yt:inesistente\",")
        assertNotEquals(file, incoerente)
        assertTrue(Copia.ripristina(nuovo, incoerente, cartella) is EsitoRipristino.FileNonValido)
        val b = nuovo.copia()
        assertEquals(0, b.brani().size + b.catalogo().size + b.playlist().size + b.preferitiBrani().size + b.ascolti().size)
    }
}
