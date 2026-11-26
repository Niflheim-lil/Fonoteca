package it.fonoteca.pc.suono

import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AnelloPcmTest {
    @Test fun girandoAttornoNonPerdeNulla() {
        val a = AnelloPcm(10)
        val letti = mutableListOf<Float>()
        val buf = FloatArray(4)
        var prossimo = 0f
        repeat(50) {
            a.scrivi(FloatArray(3) { prossimo++ }, 3)
            val n = a.leggi(buf, 0, 4); repeat(n) { letti += buf[it] }
        }
        while (true) { val n = a.leggi(buf, 0, 4); if (n == 0) break; repeat(n) { letti += buf[it] } }
        assertArrayEquals(FloatArray(150) { it.toFloat() }, letti.toFloatArray(), 0f)
    }

    @Test fun chiScriveAspettaPostoEChiudendoSiSblocca() {
        val a = AnelloPcm(4)
        a.scrivi(FloatArray(4), 4)
        var esito = true
        val t = thread { esito = a.scrivi(FloatArray(2), 2) } // pieno: aspetta
        Thread.sleep(100)
        assertEquals(4, a.disponibili)
        a.chiudi(); t.join(1000)
        assertFalse("chiuso: la scrittura rinuncia", esito)
    }
}
