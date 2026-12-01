package it.fonoteca.sorgenti

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prova di fattibilità contro YouTube Music e SoundCloud veri. Lanciare con: gradlew :sorgenti:test -Pdalvivo */
class SorgentiDalVivoTest {

    private fun scaricaInizio(url: String, byte: Int): Pair<Int, Int> {
        val r = Request.Builder().url(url).header("Range", "bytes=0-${byte - 1}")
            .header("User-Agent", Rete.USER_AGENT_BROWSER).build()
        Rete.client.newCall(r).execute().use { return it.code to it.body.bytes().size }
    }

    @Test fun ricercaYouTubeMusic() {
        val t0 = System.currentTimeMillis()
        val ris = YouTubeMusic().cerca("lucio dalla")
        println("Ricerca YTM in ${System.currentTimeMillis() - t0} ms: ${ris.brani.size} brani, ${ris.album.size} album, ${ris.artisti.size} artisti")
        ris.brani.take(5).forEach { println("  BRANO   $it") }
        ris.album.take(3).forEach { println("  ALBUM   $it") }
        ris.artisti.take(3).forEach { println("  ARTISTA $it") }
        assertTrue(ris.brani.size >= 5)
        val b = ris.brani.first()
        assertTrue(b.titolo.isNotBlank())
        assertTrue(b.artisti.isNotEmpty())
        assertNotNull(b.durataSecondi)
        assertNotNull(b.copertina)
        assertTrue(ris.album.isNotEmpty())
        assertTrue(ris.artisti.isNotEmpty())
    }

    @Test fun flussoYouTube() {
        val id = YouTubeMusic().cercaBrani("la sera dei miracoli lucio dalla").first().id
        val t0 = System.currentTimeMillis()
        val f = Flussi.youtube(id)
        println("Flusso YouTube $id in ${System.currentTimeMillis() - t0} ms: ${f.formato} ${f.bitrateKbps} kbps, loudness ${f.loudnessDb}, progressivo ${f.progressivo}")
        val (codice, letti) = scaricaInizio(f.url, 256 * 1024)
        println("  Range: HTTP $codice, $letti byte")
        assertTrue(codice == 206 || codice == 200)
        assertEquals(256 * 1024, letti)
    }

    /** Patch 0.9, P1: i primi 10 per le ricerche di Claudio, con il tempo (al massimo 3 richieste ciascuna). */
    @Test fun ricercaSoundCloudRiordinata() {
        val sc = SoundCloud()
        for (q in listOf("salmo", "lazza cenere", "anna desire", "kid yugi", "geolier")) {
            val t0 = System.currentTimeMillis()
            val brani = sc.cercaBrani(q, 30)
            println("SC \"$q\" in ${System.currentTimeMillis() - t0} ms: ${brani.size} brani")
            brani.take(10).forEachIndexed { i, b -> println("  ${i + 1}. ${b.artisti.firstOrNull()} | ${b.titolo} | ${b.durataSecondi}s") }
            assertTrue(brani.isNotEmpty())
        }
    }

    /**
     * Ritocchi della verifica (01/12): "GIORNO DA CANI" di Lazza usciva fra i risultati ma non si ascoltava ("Could not
     * get any stream"): i brani ufficiali hanno solo flussi cifrati. Al massimo quattordici richieste: la ricerca e il
     * flusso dei primi dieci, che devono partire tutti.
     */
    @Test fun braniSoundCloudSiAscoltano() {
        val brani = SoundCloud().cercaBrani("lazza cenere", 10)
        assertTrue(brani.isNotEmpty())
        brani.forEach { b -> println("  ${b.artisti.firstOrNull()} | ${b.titolo}: ${Flussi.soundcloud(b.id).formato}") }
    }

    @Test fun soundcloud() {
        val brani = SoundCloud().cercaBrani("lucio dalla")
        brani.take(3).forEach { println("  SC $it") }
        assertTrue(brani.isNotEmpty())
        val f = Flussi.soundcloud(brani.first().id)
        println("Flusso SoundCloud: ${f.formato} ${f.bitrateKbps} kbps, progressivo ${f.progressivo}")
        val (codice, letti) = scaricaInizio(f.url, 64 * 1024)
        println("  Range: HTTP $codice, $letti byte")
        assertTrue(codice == 206 || codice == 200)
        assertTrue(letti > 0)
    }
}
