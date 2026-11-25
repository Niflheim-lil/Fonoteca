package it.fonoteca.sorgenti

import org.junit.Assert.assertEquals
import org.junit.Test

class LrclibTest {
    @Test fun letturaLrc() {
        val r = Lrclib.leggiLrc("[ar:Salmo]\n[00:01.05] Ti giuro\n[00:03.34] Con la smania\n[01:02.5][02:10.00] Ritornello\n\n[00:00.00]")
        assertEquals(listOf(0L, 1050L, 3340L, 62500L, 130000L), r.map { it.inizioMs })
        assertEquals("Ti giuro", r[1].testo)
        assertEquals("Ritornello", r[3].testo); assertEquals("Ritornello", r[4].testo)
    }

    @Test fun rigaCorrente() {
        val r = Lrclib.leggiLrc("[00:01.00] a\n[00:05.00] b\n[00:09.00] c")
        assertEquals(-1, Lrclib.rigaCorrente(r, 500))
        assertEquals(0, Lrclib.rigaCorrente(r, 1000))
        assertEquals(1, Lrclib.rigaCorrente(r, 8999))
        assertEquals(2, Lrclib.rigaCorrente(r, 120_000))
    }
}
