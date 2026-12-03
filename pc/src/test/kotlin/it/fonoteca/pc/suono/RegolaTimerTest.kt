package it.fonoteca.pc.suono

import it.fonoteca.player.audio.Dissolvenza
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Il guadagno del timer di spegnimento (W7c, mappa lettore-pc 2.13), confrontato con il calcolo del telefono
 * (`fattoreTimer` e `volumeDissolvenza` di ServizioFonoteca): ultimi 10 s a minuti, ultimi 8 s "alla fine del brano".
 */
class RegolaTimerTest {
    /** Il calcolo del telefono, riscritto com'è per il confronto (senza la pausa, che fa il Motore). */
    private fun telefono(scadenzaMs: Long, aFineBrano: Boolean, adessoMs: Long, durataMs: Long, posizioneMs: Long): Float {
        var f = if (scadenzaMs <= 0) 1f else (scadenzaMs - adessoMs).let { r -> if (r < 10_000) Dissolvenza.uscita(r, 10_000) else 1f }
        if (aFineBrano && durataMs > 0) f = minOf(f, Dissolvenza.uscita(durataMs - posizioneMs, 8000))
        return f
    }

    @Test fun senzaTimerIlVolumeEPieno() {
        assertEquals(1f, RegolaTimer.fattore(0, false, 123_456, 200_000, 199_999), 0f)
        assertEquals(1f, RegolaTimer.fattore(0, false, 123_456, null, 0), 0f)
        assertFalse(RegolaTimer.scaduto(0, Long.MAX_VALUE))
    }

    @Test fun aMinutiSfumanoGliUltimiDieciSecondiComeSulTelefono() {
        val scadenza = 1_000_000L
        for (resta in listOf(60_000L, 10_001L, 10_000L, 9_999L, 9_000L, 6_000L, 3_000L, 500L, 1L)) {
            val adesso = scadenza - resta
            assertEquals("resta $resta ms", telefono(scadenza, false, adesso, 200_000, 50_000),
                RegolaTimer.fattore(scadenza, false, adesso, 200_000, 50_000), 0f)
            assertFalse(RegolaTimer.scaduto(scadenza, adesso))
        }
        assertEquals("fuori dagli ultimi 10 s pieno", 1f, RegolaTimer.minuti(scadenza, scadenza - 10_000), 0f)
        assertTrue("a metà sfumatura sotto -20 dB", RegolaTimer.minuti(scadenza, scadenza - 5_000) < 0.1f)
        // La curva scende sempre, fino a zero.
        val curva = (10_000 downTo 0 step 250).map { RegolaTimer.minuti(scadenza, scadenza - it) }
        curva.zipWithNext().forEach { (p, q) -> assertTrue("$curva", q <= p) }
    }

    @Test fun alloScadereZeroEPausa() {
        assertTrue(RegolaTimer.scaduto(1000, 1000))
        assertTrue(RegolaTimer.scaduto(1000, 5000))
        // Il telefono a questo punto mette in pausa e torna a 1: qui il volume resta a zero mentre la pausa si compie.
        assertEquals(0f, RegolaTimer.minuti(1000, 1000), 0f)
        assertEquals(0f, RegolaTimer.fattore(1000, false, 9000, 200_000, 0), 0f)
    }

    @Test fun allaFineDelBranoSfumanoGliUltimiOttoSecondiComeSulTelefono() {
        val durata = 180_000L
        for (pos in listOf(0L, 100_000L, 171_999L, 172_000L, 172_001L, 176_000L, 179_000L, 179_999L, 180_000L, 181_000L)) {
            assertEquals("a $pos ms", telefono(0, true, 0, durata, pos), RegolaTimer.fattore(0, true, 0, durata, pos), 0f)
        }
        assertEquals("fino a 8 s dalla fine pieno", 1f, RegolaTimer.fineBrano(true, durata, durata - 8_000), 0f)
        assertTrue(RegolaTimer.fineBrano(true, durata, durata - 4_000) < 0.1f)
        assertEquals("alla fine zero", 0f, RegolaTimer.fineBrano(true, durata, durata), 0f)
    }

    @Test fun allaFineDelBranoConLaDurataIgnotaNienteSfumatura() {
        assertEquals(1f, RegolaTimer.fineBrano(true, null, 1_000_000), 0f)
        assertEquals(1f, RegolaTimer.fineBrano(true, 0, 1_000_000), 0f)
        assertEquals("spento: niente", 1f, RegolaTimer.fineBrano(false, 10_000, 9_999), 0f)
    }
}
