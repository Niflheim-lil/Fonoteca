package it.fonoteca

import org.junit.Assert.assertEquals
import org.junit.Test

/** "1 brano" e non "1 brani" (verifica della patch 0.9). */
class NumeriTest {
    @Test fun unoAlSingolareGliAltriAlPlurale() {
        assertEquals("1 brano", conNumero(1, "brano", "brani"))
        assertEquals("0 brani", conNumero(0, "brano", "brani"))
        assertEquals("35 brani scaricati", conNumero(35, "brano scaricato", "brani scaricati"))
    }
}
