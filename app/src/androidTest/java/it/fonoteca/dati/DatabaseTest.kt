package it.fonoteca.dati

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private lateinit var db: FonotecaDb

    @Before fun apri() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, FonotecaDb::class.java).build()
    }
    @After fun chiudi() = db.close()

    private fun brano(n: Int) = BranoEntita(
        chiave = "yt:id$n", fonte = "YOUTUBE_MUSIC", idFonte = "id$n", titolo = "Brano $n", artisti = "Artista",
        artistaPrincipale = "Artista", album = "Album", albumId = null, anno = "2024", genere = null,
        durataSecondi = 200, copertina = null, loudnessDb = -12.0, aggiuntoIl = n.toLong(),
    )

    @Test fun numeriFntProgressiviSenzaBuchiNeDoppioni() = runTest {
        db.brani().salvaTutti((1..50).map(::brano))
        // Cinquanta archiviazioni contemporanee: ogni brano un numero diverso, da 1 a 50.
        val numeri = (1..50).map { n -> async { db.catalogo().archivia("yt:id$n", n.toLong()) } }.awaitAll()
        assertEquals((1..50).toList(), numeri.sorted())
    }

    @Test fun archiviareDueVolteDaLoStessoNumero() = runTest {
        db.brani().salvaTutti(listOf(brano(1), brano(2)))
        val primo = db.catalogo().archivia("yt:id1", 1)
        assertEquals(primo, db.catalogo().archivia("yt:id1", 2))
        assertEquals(primo + 1, db.catalogo().archivia("yt:id2", 3))
    }

    @Test fun unNumeroRimossoNonSiRiusa() = runTest {
        db.brani().salvaTutti((1..3).map(::brano))
        val a = db.catalogo().archivia("yt:id1", 1)
        db.catalogo().archivia("yt:id2", 2)
        db.catalogo().segnaRimosso(a, 5)
        assertEquals(1, db.catalogo().archiviati().first().size)
        assertEquals(3, db.catalogo().archivia("yt:id3", 6))
        // Riarchiviare il brano tolto gli ridà il suo numero di prima.
        assertEquals(a, db.catalogo().archivia("yt:id1", 7))
        assertEquals(3, db.catalogo().archiviati().first().size)
    }

    @Test fun playlistRiordinoEdEliminazione() = runTest {
        db.brani().salvaTutti((1..3).map(::brano))
        val id = db.playlist().crea(PlaylistEntita(nome = "Sera", origine = "fonoteca", creataIl = 0, modificataIl = 0))
        db.playlist().impostaBrani(id, listOf("yt:id1", "yt:id2", "yt:id3"), 1)
        db.playlist().impostaBrani(id, listOf("yt:id3", "yt:id1", "yt:id2"), 2)
        assertEquals(listOf("yt:id3", "yt:id1", "yt:id2"), db.playlist().voci(id).map { it.chiaveBrano })
        db.playlist().elimina(id)
        assertTrue(db.playlist().voci(id).isEmpty())
    }

    @Test fun codaSalvataERipresa() = runTest {
        db.brani().salvaTutti((1..3).map(::brano))
        db.coda().sostituisci(listOf("yt:id2", "yt:id3"))
        assertEquals(listOf("yt:id2", "yt:id3"), db.coda().voci().map { it.chiaveBrano })
        db.coda().sostituisci(emptyList())
        assertTrue(db.coda().voci().isEmpty())
    }
}
