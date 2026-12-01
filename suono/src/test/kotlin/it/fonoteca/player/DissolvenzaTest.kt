package it.fonoteca.player

import it.fonoteca.player.audio.Dissolvenza
import it.fonoteca.player.audio.EntrataDopoUnSalto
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

    @Test fun dopoUnPassaggioDaSoloEntraSempreDalSilenzio() {
        // Compito 60: al cambio la durata del brano nuovo può non essere ancora nota; l'entrata dura comunque quanto scelto.
        assertEquals(6000L, Dissolvenza.entrataAutomatica(6, 0))
        assertEquals(6000L, Dissolvenza.entrataAutomatica(6, 200_000))
        assertEquals(5000L, Dissolvenza.entrataAutomatica(10, 15_000))
        assertEquals(0f, Dissolvenza.entrata(0, Dissolvenza.entrataAutomatica(6, 0)), 0f)
        // "Senza pause": nessuna entrata, come prima.
        assertEquals(0L, Dissolvenza.entrataAutomatica(0, 0))
        assertEquals(0L, Dissolvenza.entrataAutomatica(0, 200_000))
    }

    @Test fun spostarsiNelBranoNonRiportaAlVolumePieno() {
        // Durante l'entrata (il brano riaperto da capo dopo un errore) l'entrata continua...
        assertEquals(6000L, Dissolvenza.entrataDopoSpostamento(120, 6000))
        assertTrue(Dissolvenza.entrata(120, Dissolvenza.entrataDopoSpostamento(120, 6000)) < 0.01f)
        // ...finita l'entrata, tornando all'inizio il volume resta pieno.
        assertEquals(0L, Dissolvenza.entrataDopoSpostamento(90_000, 6000))
        assertEquals(1f, Dissolvenza.entrata(0, Dissolvenza.entrataDopoSpostamento(90_000, 6000)), 0f)
    }

    @Test fun entrataDopoUnSaltoSuiCampioni() {
        val fs = 1000 // un fotogramma al millisecondo, due canali
        val e = EntrataDopoUnSalto(350).apply { configura(fs, 2) }
        val blocco = { FloatArray(200) { 1f } }
        // Non armata: il suono non si tocca (spostamenti nel brano, passaggi da soli).
        e.ripartiSeArmata()
        val intatto = blocco(); e.applica(intatto, intatto.size)
        assertTrue(intatto.all { it == 1f })
        // Armata e ripartita: parte dal silenzio, sale senza mai scendere né saltare, uguale sui due canali, anche a
        // cavallo fra un blocco e l'altro; dopo 350 ms il suono è pieno.
        e.arma(); e.ripartiSeArmata()
        val uscita = (0 until 4).flatMap { blocco().also { b -> e.applica(b, b.size) }.toList() }
        assertEquals(0f, uscita[0], 0f); assertEquals(0f, uscita[1], 0f)
        val sinistra = uscita.filterIndexed { i, _ -> i % 2 == 0 }
        assertEquals(sinistra, uscita.filterIndexed { i, _ -> i % 2 == 1 })
        sinistra.zipWithNext().forEach { (a, b) -> assertTrue("scende: $a → $b", b >= a - 1e-6f); assertTrue("salto: $a → $b", b - a < 0.05f) }
        assertEquals(Dissolvenza.entrata(175, 350), sinistra[175], 1e-3f)
        assertTrue(sinistra.drop(350).all { it == 1f })
        // Usata una volta, la ripartenza dopo non la rifà.
        e.ripartiSeArmata()
        val dopo = blocco(); e.applica(dopo, dopo.size)
        assertTrue(dopo.all { it == 1f })
    }

    @Test fun nellIncrocioIlVolumeInsiemeNonCalaMai() {
        // P4b: con uscita ed entrata in fila, a 6 s il volume restava sotto -30 dB per 4,5 s. Incrociati, la somma
        // delle potenze resta 1 (0 dB) dall'inizio alla fine, ogni 33 ms (un giro del servizio).
        val d = 6000L
        for (t in 0L..d step 33) {
            val esce = Dissolvenza.uscitaIncrociata(d - t, d)
            val entra = Dissolvenza.entrataIncrociata(t, d)
            assertEquals("a $t ms", 1f, esce * esce + entra * entra, 1e-4f)
            assertTrue("sotto -30 dB a $t ms", db(kotlin.math.sqrt(esce * esce + entra * entra)) > -30f)
        }
        // A metà tutti e due a -3 dB; agli estremi uno pieno e l'altro muto, esatti.
        assertEquals(-3f, db(Dissolvenza.uscitaIncrociata(3000, d)), 0.05f)
        assertEquals(-3f, db(Dissolvenza.entrataIncrociata(3000, d)), 0.05f)
        assertEquals(1f, Dissolvenza.uscitaIncrociata(d, d), 0f); assertEquals(0f, Dissolvenza.uscitaIncrociata(0, d), 0f)
        assertEquals(0f, Dissolvenza.entrataIncrociata(0, d), 0f); assertEquals(1f, Dissolvenza.entrataIncrociata(d, d), 0f)
        // Fuori dall'incrocio niente cambia; durata 0 = nessun incrocio.
        assertEquals(1f, Dissolvenza.uscitaIncrociata(60_000, d), 0f)
        assertEquals(1f, Dissolvenza.entrataIncrociata(60_000, d), 0f)
        assertEquals(1f, Dissolvenza.uscitaIncrociata(100, 0), 0f)
    }

    @Test fun lIncrocioScendeESaleSenzaSalti() {
        val d = 4000L
        var esce = 1f; var entra = 0f
        for (t in 33L..d step 33) {
            val u = Dissolvenza.uscitaIncrociata(d - t, d); val e = Dissolvenza.entrataIncrociata(t, d)
            assertTrue("chi esce risale a $t ms", u <= esce + 1e-6f)
            assertTrue("chi entra riscende a $t ms", e >= entra - 1e-6f)
            assertTrue("salto in uscita a $t ms", esce - u < 0.03f)
            assertTrue("salto in entrata a $t ms", e - entra < 0.03f)
            esce = u; entra = e
        }
    }

    @Test fun lIncrocioDuraQuantoSceltoMaiPiuDiUnTerzoDeiDueBrani() {
        assertEquals(6000L, Dissolvenza.durataIncrocio(6, 200_000, 180_000))
        assertEquals(6000L, Dissolvenza.durataIncrocio(6, 200_000, 0))         // durata del successivo ignota
        assertEquals(5000L, Dissolvenza.durataIncrocio(10, 15_000, 200_000))   // brano che finisce corto
        assertEquals(4000L, Dissolvenza.durataIncrocio(10, 200_000, 12_000))   // brano che entra corto
        assertEquals(0L, Dissolvenza.durataIncrocio(0, 200_000, 200_000))      // "Senza pause"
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
