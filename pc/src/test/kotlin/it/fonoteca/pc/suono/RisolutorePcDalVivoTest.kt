package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Rete
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Solo con -Pdalvivo: una risoluzione vera di YouTube (6-7 richieste) e la seconda dalla cache (nessuna in più). */
class RisolutorePcDalVivoTest {
    @Test fun youtubeVeroPoiCache() {
        Rete.inizializza()
        val b = Brano(Fonte.YOUTUBE_MUSIC, "dQw4w9WgXcQ", "Prova", listOf("Prova"), null, 213, null)
        val r = RisolutorePc()
        val prima = Rete.vigile.passate
        val a = r.risolvi(b)
        assertTrue(a.url.startsWith("http"))
        val dopo = Rete.vigile.passate
        assertEquals(a, r.risolvi(b))
        assertEquals(dopo, Rete.vigile.passate)
        println("Richieste del Vigile per la prova dal vivo: ${dopo - prima}")
    }
}
