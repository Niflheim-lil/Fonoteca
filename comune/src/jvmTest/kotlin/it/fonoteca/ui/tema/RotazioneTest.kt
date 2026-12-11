package it.fonoteca.ui.tema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.random.Random

class RotazioneTest {
    private val lunedi = LocalDateTime.of(2026, 11, 23, 10, 0)
    private val rotazione = ImpostazioniAspetto(modo = ModoAspetto.ROTAZIONE)

    @Test fun temaFissoVinceSempre() {
        val imp = ImpostazioniAspetto(modo = ModoAspetto.FISSO, temaFisso = IdTema.SEGNALE)
        TipoRotazione.entries.forEach { tipo ->
            assertEquals(IdTema.SEGNALE, Rotazione.allApertura(imp.copy(tipo = tipo), lunedi, 5, IdTema.CROMO, Random(1)))
        }
    }

    @Test fun unTemaEsclusoNonEsceMai() {
        val imp = rotazione.copy(inRotazione = setOf(IdTema.CROMO, IdTema.FREQUENZA))
        val caso = Random(42)
        for (tipo in TipoRotazione.entries) {
            val i = imp.copy(tipo = tipo)
            var ultimo: IdTema? = null
            for (n in 0L until 200L) {
                val t = Rotazione.allApertura(i, lunedi.plusHours(n * 5), n, ultimo, caso)
                assertNotEquals("tipo $tipo", IdTema.SEGNALE, t)
                assertNotEquals("tipo $tipo", IdTema.SEGNALE, Rotazione.nelTempo(i, lunedi.plusHours(n * 5), t))
                assertNotEquals("tipo $tipo", IdTema.SEGNALE, Rotazione.alCambioBrano(i, t))
                ultimo = t
            }
        }
    }

    @Test fun casualeNonRipeteIlTemaAppenaUsato() {
        val imp = rotazione.copy(tipo = TipoRotazione.CASUALE)
        val caso = Random(7)
        var ultimo: IdTema? = null
        val visti = mutableSetOf<IdTema>()
        repeat(300) {
            val t = Rotazione.allApertura(imp, lunedi, it.toLong(), ultimo, caso)
            assertNotEquals(ultimo, t)
            visti += t; ultimo = t
        }
        assertEquals("prima o poi escono tutti", IdTema.entries.toSet(), visti)
    }

    @Test fun secondoLOraRispettaLeFasce() {
        val imp = rotazione.copy(tipo = TipoRotazione.ORARIA)
        assertEquals(IdTema.FREQUENZA, Rotazione.allApertura(imp, lunedi.withHour(6), 0, null, Random(0)))
        assertEquals(IdTema.FREQUENZA, Rotazione.allApertura(imp, lunedi.withHour(17).withMinute(59), 0, null, Random(0)))
        assertEquals(IdTema.CROMO, Rotazione.allApertura(imp, lunedi.withHour(18), 0, null, Random(0)))
        assertEquals(IdTema.SEGNALE, Rotazione.allApertura(imp, lunedi.withHour(22), 0, null, Random(0)))
        assertEquals(IdTema.SEGNALE, Rotazione.allApertura(imp, lunedi.withHour(3), 0, null, Random(0)))
        // Il tema della notte viene tolto: si usa il primo attivo, non quello escluso.
        val senzaSegnale = imp.copy(inRotazione = setOf(IdTema.CROMO, IdTema.FREQUENZA))
        assertEquals(IdTema.CROMO, Rotazione.allApertura(senzaSegnale, lunedi.withHour(23), 0, null, Random(0)))
    }

    @Test fun ogniGiornoCambiaAMezzanotteEResta() {
        val imp = rotazione.copy(tipo = TipoRotazione.GIORNALIERA)
        val mattina = Rotazione.allApertura(imp, lunedi.withHour(0).withMinute(1), 0, null, Random(0))
        val sera = Rotazione.allApertura(imp, lunedi.withHour(23).withMinute(59), 9, null, Random(0))
        val domani = Rotazione.allApertura(imp, lunedi.plusDays(1).withHour(0).withMinute(1), 0, null, Random(0))
        assertEquals(mattina, sera)
        assertNotEquals(mattina, domani)
    }

    @Test fun aOgniAperturaGiraInOrdine() {
        val imp = rotazione.copy(tipo = TipoRotazione.APERTURA)
        val sequenza = (0L until 6L).map { Rotazione.allApertura(imp, lunedi, it, null, Random(0)) }
        assertEquals(listOf(IdTema.CROMO, IdTema.SEGNALE, IdTema.FREQUENZA, IdTema.AURORA, IdTema.CROMO, IdTema.SEGNALE), sequenza)
    }

    @Test fun aOgniBranoPassaAlSuccessivo() {
        val imp = rotazione.copy(tipo = TipoRotazione.BRANO)
        assertEquals(IdTema.SEGNALE, Rotazione.alCambioBrano(imp, IdTema.CROMO))
        assertEquals(IdTema.AURORA, Rotazione.alCambioBrano(imp, IdTema.FREQUENZA))
        // Aurora, l'ultimo, ricomincia dal primo.
        assertEquals(IdTema.CROMO, Rotazione.alCambioBrano(imp, IdTema.AURORA))
        // Con un'altra rotazione il cambio di brano non tocca il tema.
        assertEquals(IdTema.CROMO, Rotazione.alCambioBrano(imp.copy(tipo = TipoRotazione.GIORNALIERA), IdTema.CROMO))
    }

    @Test fun unSoloTemaAttivoEquivaleAlFisso() {
        val imp = rotazione.copy(inRotazione = setOf(IdTema.SEGNALE))
        assertFalse(imp.rotazioneEffettiva)
        TipoRotazione.entries.forEach { assertEquals(IdTema.SEGNALE, Rotazione.allApertura(imp.copy(tipo = it), lunedi, 3, IdTema.CROMO, Random(0))) }
        assertTrue(rotazione.rotazioneEffettiva)
    }
}
