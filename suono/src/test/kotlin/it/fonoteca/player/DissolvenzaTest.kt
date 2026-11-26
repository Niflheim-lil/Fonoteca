package it.fonoteca.player

import it.fonoteca.player.audio.Dissolvenza
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10

/**
 * Dissolvenza rifatta il 26/11 (riscontro di Claudio: "si incrociano, audio sporco, si abbassa tutto insieme, risale
 * a caso"): il brano che finisce si abbassa piano fino al silenzio, il successivo parte dal silenzio e si alza piano.
 */
class DissolvenzaTest {
    private fun db(a: Float) = 20 * log10(a.coerceAtLeast(1e-6f))

    @Test fun ilBranoCheFinisceScendePianoFinoAlSilenzio() {
        val uscita = 4000L
        // Prima dell'uscita: volume pieno.
        assertEquals(1f, Dissolvenza.uscita(10_000, uscita), 0f)
        assertEquals(1f, Dissolvenza.uscita(uscita, uscita), 0f)
        // Durante: sempre in discesa, mai un salto più grande di 1,5 dB in 33 ms (un passo del servizio).
        var prima = 1f
        var resta = uscita
        while (resta > 0) {
            resta -= 33
            val v = Dissolvenza.uscita(resta, uscita)
            assertTrue("sale a $resta ms", v <= prima + 1e-6f)
            if (v > 0.006f) assertTrue("salto di ${db(prima) - db(v)} dB a $resta ms", db(prima) - db(v) <= 1.5f)
            prima = v
        }
        // Alla fine: silenzio esatto.
        assertEquals(0f, Dissolvenza.uscita(0, uscita), 0f)
    }

    @Test fun iniziaMorbidaNonCrollaAllaFine() {
        val u = 4000L
        // A un quarto dell'uscita il volume è ancora alto; a metà si sente chiaramente più basso; in fondo è quasi muto.
        assertTrue(db(Dissolvenza.uscita(3000, u)) > -8f)
        assertTrue(db(Dissolvenza.uscita(2000, u)) in -30f..-15f)
        assertTrue(db(Dissolvenza.uscita(400, u)) < -38f)
    }

    @Test fun ilBranoCheEntraSaleAlloStessoModo() {
        val e = 4000L
        assertEquals(0f, Dissolvenza.entrata(0, e), 0f)
        var prima = 0f
        for (pos in 33L..4000L step 33) {
            val v = Dissolvenza.entrata(pos, e)
            assertTrue("scende a $pos ms", v >= prima - 1e-6f)
            prima = v
        }
        assertEquals(1f, Dissolvenza.entrata(4000, e), 0f)
        // Simmetria: entrata e uscita sono la stessa curva rovesciata.
        for (t in listOf(500L, 1500L, 2500L, 3500L)) assertEquals(Dissolvenza.uscita(t, e), Dissolvenza.entrata(t, e), 1e-6f)
    }

    @Test fun senzaPauseNessunaDissolvenza() {
        assertEquals(0L, Dissolvenza.durata(0, 200_000))
        assertEquals(1f, Dissolvenza.uscita(100, 0), 0f)
        assertEquals(1f, Dissolvenza.entrata(0, 0), 0f)
    }

    @Test fun duraQuantoSceltoMaiPiuDiUnTerzoDelBrano() {
        assertEquals(6000L, Dissolvenza.durata(6, 200_000))
        assertEquals(10_000L, Dissolvenza.durata(10, 30_000))
        assertEquals(5_000L, Dissolvenza.durata(10, 15_000))
    }

    @Test fun laCurvaNonHaSalti() {
        var prima = Dissolvenza.curva(0f)
        var p = 0f
        while (p < 1f) {
            p += 0.001f
            val v = Dissolvenza.curva(p)
            assertTrue("salto a p=$p: $prima → $v", abs(v - prima) < 0.01f)
            prima = v
        }
    }
}
