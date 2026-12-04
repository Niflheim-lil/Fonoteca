package it.fonoteca.ui.tema

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** La scala degli sfondi: il predefinito è il telefono, identico a qualunque misura; su misura segue la finestra. */
class ScalaSfondiTest {
    @Test fun ilTelefonoDisegnaComePrima() {
        val s = ScalaSfondi()
        for (v in listOf(1.3f, 2.5f, 6f, 120f, 150f, 300f, 14f + 6 * 5f + 26f * 0.7f)) assertEquals(v, s.px(v))
        // Anche girato o in una carta piccola (le anteprime dei temi): 70 puntini, righe ogni 4 pixel, 48 passi.
        for (area in listOf(Size(1080f, 2460f), Size(2460f, 1080f), Size(300f, 120f))) {
            assertEquals(70, s.puntini(area))
            assertEquals(48, s.passiOnda(area.width))
            assertEquals(1f, s.formaOnda(area))
        }
        assertEquals(4, s.periodoRighe())
    }

    @Test fun suMisuraSegueDensitaEFinestra() {
        // Windows al 100 %: un pixel del PC vale 2,75 pixel del telefono.
        val pc = ScalaSfondi(pixel = 1f / 2.75f, suMisura = true)
        assertEquals("i tratti non spariscono sotto il pixel", 1f, pc.px(1.3f))
        assertEquals(120f / 2.75f, pc.px(120f), 0.001f)
        assertEquals(2, pc.periodoRighe())
        // Sul telefono intero (393 x 895 dp) gli stessi 70 puntini; su 1920 x 1080 sei volte tanti, con un tetto.
        assertEquals(70, pc.puntini(Size(1080f / 2.75f, 2460f / 2.75f)))
        val grande = pc.puntini(Size(1920f, 1080f))
        assertTrue("$grande", grande in 400..450)
        assertEquals(600, pc.puntini(Size(7680f, 4320f)))
        assertEquals(1, pc.puntini(Size(10f, 10f)))
        assertEquals(96, pc.passiOnda(1920f))
        assertEquals(48, pc.passiOnda(400f))
        // L'onda in proporzione al lato corto, come sul telefono in verticale (largo 1080 pixel).
        assertEquals(1f, pc.formaOnda(Size(1920f, 1080f)))
        assertEquals(0.5f, pc.formaOnda(Size(1280f, 540f)))
        // Al 150 % le righe restano una sì e una no; al 300 % come sul telefono.
        assertEquals(2, ScalaSfondi(1.5f / 2.75f, true).periodoRighe())
        assertEquals(4, ScalaSfondi(3f / 2.75f, true).periodoRighe())
    }
}
