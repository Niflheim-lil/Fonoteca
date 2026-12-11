package it.fonoteca.pc.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** I colori della barra del titolo di Windows: il COLORREF (0x00BBGGRR) e il fondo scurito come il margine delle isole. */
class BarraTitoloPcTest {
    @Test fun ilColorrefHaIlBluInAlto() {
        assertEquals(0x00332211, BarraTitoloWindows.colorref(Color(0xFF112233)))
        assertEquals(0x00FFFFFF, BarraTitoloWindows.colorref(Color.White))
    }

    @Test fun ilFondoSiScuriscePocoENonETrasparente() {
        val c = coloreBarraTitolo(Color(0x80646464))
        assertEquals(1f, c.alpha)
        // Compose mescola nello spazio Oklab: più scuro del fondo, ma non nero.
        assertTrue("più scuro: ${c.red}", c.red < 100f / 255f && c.red > 0.1f)
        assertEquals(c.red, c.green, 0.01f)
    }
}
