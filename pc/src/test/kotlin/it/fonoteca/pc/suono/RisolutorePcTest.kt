package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.FlussoAudio
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.SorgenteException
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.YouTubeInPausa
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** RisolutorePc (W5a): cache, lucchetto, dimentica, Vigile in pausa e chiavi; sorgente finta, orologio finto, niente rete. */
class RisolutorePcTest {
    private class Finta(val ritardoMs: Long = 0) : SorgenteFlussi {
        val richieste = AtomicInteger()
        val chiamate = java.util.Collections.synchronizedList(mutableListOf<String>())
        override fun youtube(videoId: String): FlussoAudio {
            chiamate += "yt:$videoId"
            if (ritardoMs > 0) Thread.sleep(ritardoMs)
            return FlussoAudio("https://audio/yt/$videoId/${richieste.incrementAndGet()}", "M4A", 128, -7.5, true)
        }
        override fun soundcloud(urlBrano: String): FlussoAudio {
            chiamate += "sc:$urlBrano"
            return FlussoAudio("https://audio/sc/${richieste.incrementAndGet()}", "HLS", 128, null, false)
        }
    }

    private var ora = 1_000_000L
    private var pausa: YouTubeInPausa? = null
    private fun risolutore(f: SorgenteFlussi) = RisolutorePc(f, { ora }, { pausa })
    private fun yt(id: String = "abc") = Brano(Fonte.YOUTUBE_MUSIC, id, "T", listOf("A"), null, 200, null)
    private fun sc(url: String = "https://soundcloud.com/a/b") = Brano(Fonte.SOUNDCLOUD, url, "T", listOf("A"), null, null, null)

    @Test fun cacheEntroLe4Ore() {
        val f = Finta(); val r = risolutore(f)
        val a = r.risolvi(yt())
        ora += RisolutorePc.DURATA_MS - 1
        assertEquals(a, r.risolvi(yt()))
        assertEquals(1, f.richieste.get())
        assertEquals(200_000L, a.durataMs)
        assertEquals(-7.5, a.loudnessDb!!, 0.0)
        assertEquals(-7.5, r.loudness(yt())!!, 0.0)
    }

    @Test fun oltreLe4OreSiChiedeDiNuovo() {
        val f = Finta(); val r = risolutore(f)
        val a = r.risolvi(yt())
        ora += RisolutorePc.DURATA_MS
        val b = r.risolvi(yt())
        assertNotEquals(a.url, b.url)
        assertEquals(2, f.richieste.get())
    }

    @Test fun dimenticaFaChiedereUnIndirizzoNuovo() {
        val f = Finta(); val r = risolutore(f)
        val a = r.risolvi(yt())
        r.dimentica(yt())
        assertNotEquals(a.url, r.risolvi(yt()).url)
        // dimenticare un altro brano non tocca questo
        r.dimentica(yt("altro"))
        r.risolvi(yt())
        assertEquals(2, f.richieste.get())
    }

    @Test fun dueChiamateInsiemeDelloStessoBranoFannoUnaRisoluzione() {
        val f = Finta(ritardoMs = 300); val r = risolutore(f)
        val via = CyclicBarrier(2); val fine = CountDownLatch(2)
        val urls = java.util.Collections.synchronizedList(mutableListOf<String>())
        repeat(2) { thread { via.await(); urls += r.risolvi(yt()).url; fine.countDown() } }
        assertTrue(fine.await(10, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(1, f.richieste.get())
        assertEquals(1, urls.toSet().size)
    }

    @Test fun braniDiversiNonSiBloccanoTraLoro() {
        val f = Finta(ritardoMs = 500); val r = risolutore(f)
        val via = CyclicBarrier(2); val fine = CountDownLatch(2)
        val inizio = System.nanoTime()
        listOf("a", "b").forEach { id -> thread { via.await(); r.risolvi(yt(id)); fine.countDown() } }
        assertTrue(fine.await(10, java.util.concurrent.TimeUnit.SECONDS))
        val ms = (System.nanoTime() - inizio) / 1_000_000
        assertEquals(2, f.richieste.get())
        assertTrue("in serie: $ms ms", ms < 900)
    }

    @Test fun durataZeroVieneScartata() {
        val r = risolutore(Finta())
        assertEquals(null, r.risolvi(Brano(Fonte.YOUTUBE_MUSIC, "z", "T", listOf("A"), null, 0, null)).durataMs)
    }

    @Test fun lapausaArrivataDuranteLaRisoluzioneEsceComeYouTubeInPausa() {
        val inPausa = YouTubeInPausa(ora + 60_000)
        val f = object : SorgenteFlussi {
            override fun youtube(videoId: String): FlussoAudio = throw SorgenteException("Non riesco ad aprire il brano", SorgenteException("annidata", inPausa))
            override fun soundcloud(urlBrano: String) = throw IOException("giù")
        }
        try { risolutore(f).risolvi(yt()); fail() } catch (e: YouTubeInPausa) { assertEquals(inPausa, e) }
    }

    @Test fun unRifiutoSenzaPausaResta429ReconoscibileDalVigile() {
        val f = object : SorgenteFlussi {
            override fun youtube(videoId: String): FlussoAudio = throw SorgenteException("YouTube ha risposto 429")
            override fun soundcloud(urlBrano: String) = throw IOException("giù")
        }
        try { risolutore(f).risolvi(yt()); fail() } catch (e: IOException) { assertTrue(Vigile.eRifiuto(e)) }
    }

    @Test fun vigileInPausaDaErroreSenzaRichieste() {
        val f = Finta(); val r = risolutore(f)
        pausa = YouTubeInPausa(ora + 60_000)
        try { r.risolvi(yt()); fail("doveva fallire") } catch (e: YouTubeInPausa) { /* atteso */ }
        assertEquals(0, f.chiamate.size)
        // un indirizzo già in cache suona lo stesso (nessuna richiesta da fare)
        pausa = null
        val a = r.risolvi(yt())
        pausa = YouTubeInPausa(ora + 60_000)
        assertEquals(a, r.risolvi(yt()))
        assertEquals(1, f.chiamate.size)
    }

    @Test fun unaSorgenteCheFalliscePortaAErroreNonCachato() {
        var rotta = true
        val f = object : SorgenteFlussi {
            var n = 0
            override fun youtube(videoId: String): FlussoAudio { n++; if (rotta) throw IOException("giù"); return FlussoAudio("u$n", "M4A", null, null, true) }
            override fun soundcloud(urlBrano: String) = throw IOException("giù")
        }
        val r = risolutore(f)
        try { r.risolvi(yt()); fail() } catch (e: IOException) { assertEquals("Brano non disponibile", e.message) }
        rotta = false
        assertEquals("u2", r.risolvi(yt()).url)
    }

    @Test fun chiaviYtEScNelFormatoDelTelefono() {
        val f = Finta(); val r = risolutore(f)
        assertEquals("yt:abc", RisolutorePc.chiave(yt()))
        assertEquals("sc:https://soundcloud.com/a/b", RisolutorePc.chiave(sc()))
        r.risolvi(yt()); r.risolvi(sc())
        assertEquals(listOf("yt:abc", "sc:https://soundcloud.com/a/b"), f.chiamate)
        // il Vigile non c'entra con SoundCloud
        pausa = YouTubeInPausa(ora + 1000)
        r.dimentica(sc())
        assertTrue(r.risolvi(sc()).url.startsWith("https://audio/sc/"))
        assertEquals(null, r.risolvi(sc()).loudnessDb)
    }
}
