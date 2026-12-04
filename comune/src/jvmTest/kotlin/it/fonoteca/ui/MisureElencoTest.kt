package it.fonoteca.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le scelte pure delle misure: tabella o righe, quante colonne; e i predefiniti, che sono le misure del telefono di oggi. */
class MisureElencoTest {
    @Test fun ilTelefonoNonPassaNienteESiTrovaLeMisureDiOggi() {
        val m = MisureElenco()
        assertEquals(64.dp, m.altezzaRiga)
        assertEquals(48.dp, m.copertinaRiga)
        assertEquals(44.dp, m.copertinaCoda)
        assertFalse(m.tabella)
        assertEquals(1, m.colonne)
        assertEquals(128.dp, m.cartaBrano)
        assertEquals(132.dp, m.cartaAlbum)
        assertEquals(164.dp, m.cartaRaccolta)
        assertEquals(82.dp, m.cartaRaccolta / 2)
    }

    @Test fun tabellaDagliOttocentottanta() {
        assertFalse(inTabella(879.dp))
        assertTrue(inTabella(880.dp))
        assertTrue(inTabella(1400.dp))
        assertFalse(inTabella(0.dp))
        assertTrue(inTabella(500.dp, soglia = 400.dp))
    }

    @Test fun colonneSecondoLaLarghezza() {
        // Colonne da almeno 440 dp con 24 dp fra l'una e l'altra: due da 904 dp, tre da 1368 dp.
        val casi = listOf(0f to 1, 360f to 1, 440f to 1, 903f to 1, 904f to 2, 1000f to 2, 1367f to 2, 1368f to 3, 1400f to 3, 3000f to 3)
        for ((l, atteso) in casi) assertEquals("$l", atteso, numeroColonne(l.dp, 440.dp))
    }

    @Test fun ilMassimoDelleColonneSiRispetta() {
        assertEquals(2, numeroColonne(3000.dp, 440.dp, massimo = 2))
        assertEquals(1, numeroColonne(3000.dp, 440.dp, massimo = 1))
        assertEquals(1, numeroColonne(3000.dp, 440.dp, massimo = 0))
    }

    @Test fun misureStrane() {
        assertEquals(1, numeroColonne(1000.dp, 0.dp))
        assertEquals(1, numeroColonne((-5).dp, 440.dp))
    }
}
