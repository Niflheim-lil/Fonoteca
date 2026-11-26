package it.fonoteca.sorgenti

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Il vigile delle richieste a YouTube (piano del 26/11, punto 1), senza rete: risposte simulate. */
class VigileTest {
    private var adesso = 1_000_000L
    private fun vigile(capienza: Int = 10, intervallo: Long = 500) =
        Vigile(capienza = capienza, intervalloMs = intervallo, riservaAlta = 4, orologio = { adesso }, dormi = { adesso += it })

    /** Un client con il vigile e, al posto della rete, [risposta] (codice, tipo, corpo). */
    private fun client(v: Vigile, contate: AtomicInteger = AtomicInteger(), risposta: (Request) -> Triple<Int, String, String> = { Triple(200, "application/json", "{}") }) =
        OkHttpClient.Builder().addInterceptor(v).addInterceptor(Interceptor { chain ->
            contate.incrementAndGet()
            val (codice, tipo, corpo) = risposta(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(codice).message("simulata")
                .header("Content-Type", tipo).body(corpo.toResponseBody(tipo.toMediaType())).build()
        }).build()

    private fun OkHttpClient.chiedi(url: String = "https://music.youtube.com/youtubei/v1/search") =
        newCall(Request.Builder().url(url).build()).execute().use { it.code }

    @Test fun ritmoComune() {
        val v = vigile()
        repeat(10) { v.attendiTurno(Priorita.ALTA) }
        val prima = adesso
        v.attendiTurno(Priorita.ALTA)          // secchio vuoto: si aspetta un gettone
        assertEquals(500L, adesso - prima)
        // In un minuto, a secchio vuoto, passano al massimo 120 richieste (una ogni mezzo secondo).
        val inizio = adesso
        var n = 0
        while (adesso - inizio < 60_000) { v.attendiTurno(Priorita.ALTA); n++ }
        assertTrue("passate $n in un minuto", n in 119..121)
    }

    @Test fun ilSottofondoLasciaLaRiservaAQuelloCheChiediTu() {
        val v = vigile()
        repeat(6) { v.attendiTurno(Priorita.BASSA) }   // 10 → 4 gettoni: il sottofondo si ferma qui
        val prima = adesso
        repeat(4) { v.attendiTurno(Priorita.ALTA) }    // la riserva è tua: nessuna attesa
        assertEquals(prima, adesso)
        v.attendiTurno(Priorita.BASSA)                 // il sottofondo aspetta che si rifaccia la riserva (5 gettoni)
        assertEquals(2500L, adesso - prima)
    }

    @Test fun tuttiInsiemeRestanoNelLimite() {
        // Ricerca, Home, radio, importazione e scaricamenti insieme, a tempo vero (intervallo di 10 ms).
        val v = Vigile(capienza = 5, intervalloMs = 10, riservaAlta = 2)
        val c = client(v)
        val tempi = Collections.synchronizedList(mutableListOf<Long>())
        val fili = listOf(Priorita.ALTA, Priorita.BASSA, Priorita.BASSA, Priorita.BASSA, Priorita.BASSA).map { p ->
            thread {
                repeat(15) {
                    c.newCall(Request.Builder().url("https://music.youtube.com/youtubei/v1/next").tag(Priorita::class.java, p).build()).execute().close()
                    tempi += System.nanoTime()
                }
            }
        }
        fili.forEach { it.join() }
        assertEquals(75, tempi.size)
        val inizio = tempi.min(); val durataMs = (tempi.max() - inizio) / 1_000_000
        // 75 richieste con 5 di scorta e una ogni 10 ms: almeno 0,7 s.
        assertTrue("durata $durataMs ms", durataMs >= 650)
        assertEquals(75, v.passate)
    }

    @Test fun pausaComuneSu429() {
        val v = vigile()
        var codice = 429
        val c = client(v) { Triple(codice, "application/json", "{}") }
        assertEquals(429, c.chiedi())
        assertTrue(v.inPausa)
        // Durante la pausa nessuna nuova richiesta parte: si fallisce subito, anche per la riproduzione.
        val contate = AtomicInteger()
        val c2 = client(v, contate)
        assertThrows(YouTubeInPausa::class.java) { c2.chiedi("https://www.youtube.com/youtubei/v1/player") }
        assertEquals(0, contate.get())
        adesso += 2 * 60_000L + 1
        codice = 200
        assertEquals(200, c.chiedi())
        assertFalse(v.inPausa)
    }

    @Test fun laPaginaSorryFermaTutto() {
        val v = vigile()
        val c = client(v) { Triple(403, "text/html; charset=utf-8", "<html><head><title>Sorry...</title></head><body>Google</body></html>") }
        assertEquals(403, c.chiedi())
        assertTrue(v.inPausa)
        assertTrue(Vigile.eRifiuto(SorgenteException("Ricerca non riuscita", YouTubeInPausa(adesso + 1000))))
    }

    @Test fun un403IsolatoNonFermaGliAltri() {
        val v = vigile()
        val c = client(v) { Triple(403, "application/json", """{"error":{"code":403,"status":"PERMISSION_DENIED"}}""") }
        assertEquals(403, c.chiedi("https://www.youtube.com/youtubei/v1/player"))
        assertFalse(v.inPausa)
        assertFalse(Vigile.eRifiuto(SorgenteException("YouTube Music ha risposto 403")))
    }

    @Test fun laPausaRaddoppiaSeYouTubeInsisteESiAzzera() {
        val v = vigile()
        val c = client(v) { Triple(429, "application/json", "{}") }
        c.chiedi()
        assertEquals(2 * 60_000L, v.pausaFinoA - adesso)
        adesso = v.pausaFinoA
        c.chiedi()
        assertEquals(4 * 60_000L, v.pausaFinoA - adesso)
        repeat(10) { adesso = v.pausaFinoA; c.chiedi() }
        assertEquals("mai più di 30 minuti", 30 * 60_000L, v.pausaFinoA - adesso)
        adesso = v.pausaFinoA
        client(v).chiedi()                         // una risposta buona azzera
        client(v) { Triple(429, "application/json", "{}") }.chiedi()
        assertEquals(2 * 60_000L, v.pausaFinoA - adesso)
    }

    @Test fun flussiAudioECopertineNonPassanoDalVigile() {
        assertTrue(Vigile.controllata("https://music.youtube.com/youtubei/v1/search".toHttpUrl()))
        assertTrue(Vigile.controllata("https://www.youtube.com/watch?v=abc".toHttpUrl()))
        assertTrue(Vigile.controllata("https://youtubei.googleapis.com/youtubei/v1/player".toHttpUrl()))
        assertTrue(Vigile.controllata("https://www.google.com/sorry/index?continue=x".toHttpUrl()))
        assertFalse(Vigile.controllata("https://rr3---sn-hpa7zn7s.googlevideo.com/videoplayback?id=1".toHttpUrl()))
        assertFalse(Vigile.controllata("https://lh3.googleusercontent.com/abc=w544-h544".toHttpUrl()))
        assertFalse(Vigile.controllata("https://i.ytimg.com/vi/abc/hqdefault.jpg".toHttpUrl()))
        assertFalse(Vigile.controllata("https://api-v2.soundcloud.com/search".toHttpUrl()))
        // A pausa in corso i flussi audio già aperti continuano.
        val v = vigile(); v.mettiInPausa()
        assertEquals(200, client(v).chiedi("https://rr3---sn-hpa7zn7s.googlevideo.com/videoplayback?id=1"))
    }

    @Test fun laPrecedenzaArrivaDalLavoroInSottofondo() = runBlocking {
        assertEquals(Priorita.ALTA, Vigile.prioritaCorrente())
        withContext(Vigile.sottofondo()) { assertEquals(Priorita.BASSA, Vigile.prioritaCorrente()) }
        withContext(Vigile.sottofondo() + kotlinx.coroutines.Dispatchers.IO) { assertEquals(Priorita.BASSA, Vigile.prioritaCorrente()) }
        assertEquals(Priorita.ALTA, Vigile.prioritaCorrente())
    }

    @Test fun unaRicercaAnnullataNonParte() {
        val v = vigile(capienza = 1)
        v.attendiTurno(Priorita.ALTA)                   // secchio vuoto
        assertThrows(java.io.IOException::class.java) { v.attendiTurno(Priorita.ALTA) { true } }
        assertEquals(1, v.passate)
    }
}
