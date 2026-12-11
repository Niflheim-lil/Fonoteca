package it.fonoteca.pc.ui

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** L'immagine di una playlist sul PC: quadrata, centrata, al massimo 600 pixel, in JPEG. */
class ImmagineQuadrataPcTest {
    @get:Rule val cartella = TemporaryFolder()

    @Test fun unaFotoLargaDiventaQuadrataERidottaAlCentro() {
        // 1600 x 900: a sinistra e a destra fasce rosse da togliere, al centro verde.
        val foto = BufferedImage(1600, 900, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 1600) for (y in 0 until 900) foto.setRGB(x, y, if (x < 350 || x >= 1250) 0xFF0000 else 0x00FF00)
        val jpeg = ImmagineQuadrataPc.quadrata(foto)!!
        val letta = ImageIO.read(ByteArrayInputStream(jpeg))
        assertEquals(600, letta.width); assertEquals(600, letta.height)
        val bordo = letta.getRGB(5, 300) and 0xFFFFFF
        assertTrue("il bordo resta verde: %06x".format(bordo), (bordo shr 8 and 0xFF) > 200 && (bordo shr 16 and 0xFF) < 60)
    }

    @Test fun unaPiccolaNonSiIngrandisce() {
        val png = File(cartella.root, "piccola.png")
        ImageIO.write(BufferedImage(200, 300, BufferedImage.TYPE_INT_ARGB), "png", png)
        val letta = ImageIO.read(ByteArrayInputStream(ImmagineQuadrataPc.da(png)!!))
        assertEquals(200, letta.width); assertEquals(200, letta.height)
    }

    @Test fun unFileCheNonEUnImmagineDaNull() {
        val f = File(cartella.root, "finta.jpg").apply { writeText("non sono una foto") }
        assertNull(ImmagineQuadrataPc.da(f))
    }
}
