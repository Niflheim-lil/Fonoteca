package it.fonoteca.pc.allineamento

import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.apriDatabasePc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

/**
 * Le modifiche del PC (Z8): una modifica fatta sul PC sveglia i collegamenti subito, al massimo una volta ogni pausa;
 * quello che scrive un giro del motore non sveglia nessuno (niente eco).
 */
class ModificheDelPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun chiudi() = ambito.cancel()

    private val segni = AtomicLong(0)
    private val ascolti = AtomicLong(0)
    private val cambi = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    private val sveglie: MutableList<Long> = Collections.synchronizedList(ArrayList())

    private fun segui(pausaMs: Long): ModificheDelPc {
        val m = ModificheDelPc({ segni.get() to ascolti.get() }, cambi, pausaMs)
        ambito.launch { m.segui { sveglie += System.currentTimeMillis() } }
        Thread.sleep(200)
        return m
    }

    @Test fun unaModificaDelPcSvegliaSubito() {
        segui(pausaMs = 2_000)
        segni.incrementAndGet()
        val inizio = System.currentTimeMillis()
        cambi.tryEmit(Unit)
        assertTrue(aspetta(1_000) { sveglie.size == 1 })
        assertTrue(sveglie.single() - inizio < 1_000)
        // Una scrittura senza niente di nuovo (un segno ricevuto) non sveglia.
        cambi.tryEmit(Unit)
        Thread.sleep(300)
        assertEquals(1, sveglie.size)
    }

    @Test fun quelloCheScriveIlGiroNonFaEco() = runBlocking {
        val m = segui(pausaMs = 200)
        m.mentreApplica {
            ascolti.incrementAndGet()
            segni.incrementAndGet()
            cambi.tryEmit(Unit)
            delay(300)
        }
        delay(600)
        assertEquals(emptyList<Long>(), sveglie.toList())
    }

    @Test fun alMassimoUnaSvegliaOgniPausa() {
        segui(pausaMs = 1_000)
        repeat(5) {
            segni.incrementAndGet()
            cambi.tryEmit(Unit)
            Thread.sleep(50)
        }
        assertTrue(aspetta(3_000) { sveglie.size == 2 })
        Thread.sleep(500)
        assertEquals(2, sveglie.size)
        val (prima, seconda) = sveglie.toList()
        assertTrue("${seconda - prima} ms", seconda - prima >= 950)
    }

    @Test fun sulDatabaseVeroCuoriEAscoltiDelPc() = runBlocking {
        val db = apriDatabasePc(File(cartelle.root, "fonoteca.db"))
        try {
            val m = ModificheDelPc.di(db)
            ambito.launch { m.segui { sveglie += System.currentTimeMillis() } }
            delay(300)
            db.brani().salvaTutti(listOf(BranoEntita(
                chiave = "yt:id1", fonte = "YOUTUBE_MUSIC", idFonte = "id1", titolo = "Brano 1", artisti = "Artista",
                artistaPrincipale = "Artista", album = "Album", albumId = null, anno = null, genere = null, durataSecondi = 200,
                copertina = null, loudnessDb = null, aggiuntoIl = 1,
            )))
            db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1))
            assertTrue(aspetta(3_000) { sveglie.size == 1 })
            // Il giro del motore che scrive (qui un cuore tolto dentro mentreApplica): niente sveglia.
            m.mentreApplica { db.preferiti().togliBrano("yt:id1") }
            delay(2_500)
            assertEquals(1, sveglie.size)
        } finally {
            ambito.cancel()
            db.close()
        }
    }
}
