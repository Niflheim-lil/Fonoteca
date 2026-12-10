package it.fonoteca.ui.player

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** La scelta della disposizione del telefono in orizzontale (S4): player a due colonne e schede a sinistra. */
class OrizzontaleBassoTest {
    @Test fun ilTelefonoInOrizzontaleSiAffianca() {
        assertTrue(orizzontaleBasso(850.dp, 392.dp))
        assertTrue(orizzontaleBasso(732.dp, 360.dp))
        // Un telefono grande, o la finestra divisa in due, restano sotto la soglia.
        assertTrue(orizzontaleBasso(915.dp, 480.dp))
    }

    @Test fun ilTelefonoInVerticaleResta() {
        assertFalse(orizzontaleBasso(392.dp, 850.dp))
        assertFalse(orizzontaleBasso(360.dp, 360.dp))
    }

    @Test fun tabletEFinestreAlteRestanoInColonna() {
        assertFalse(orizzontaleBasso(1280.dp, 800.dp))
        assertFalse(orizzontaleBasso(1024.dp, ALTEZZA_ORIZZONTALE_BASSO))
    }
}
