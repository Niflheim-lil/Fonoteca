package it.fonoteca.pc.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.Temi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/** Il colore d'ambiente delle pagine dalla copertina, su immagini finte. */
class ColoreCopertinaPcTest {
    /** Un'immagine finta di [n] punti: [colore] per la quota [quota] dei punti, il resto [fondo]. */
    private fun immagine(colore: Long, fondo: Long = 0xFF000000, quota: Double = 1.0, n: Int = 48 * 48) =
        IntArray(n) { if (it < n * quota) colore.toInt() else fondo.toInt() }

    private fun tinta(c: Color): Float {
        val alto = max(c.red, max(c.green, c.blue)); val basso = min(c.red, min(c.green, c.blue)); val d = alto - basso
        return when {
            d == 0f -> 0f
            alto == c.red -> 60 * (((c.green - c.blue) / d).mod(6f))
            alto == c.green -> 60 * ((c.blue - c.red) / d + 2)
            else -> 60 * ((c.red - c.green) / d + 4)
        }
    }

    private fun luce(c: Color) = (max(c.red, max(c.green, c.blue)) + min(c.red, min(c.green, c.blue))) / 2

    private fun contrasto(a: Color, b: Color): Double {
        val la = a.luminance() + 0.05; val lb = b.luminance() + 0.05
        return max(la, lb).toDouble() / min(la, lb)
    }

    @Test fun ilSoggettoVivoVinceSulFondoNero() {
        // Un quarto di rosso su tre quarti di nero: il colore resta rosso, non un grigio spento.
        val c = ColoreCopertina.daPixel(immagine(0xFFE02020, quota = 0.25))!!
        val t = tinta(c)
        assertTrue("tinta $t", t < 10f || t > 350f)
        assertTrue(c.red > c.green * 2 && c.red > c.blue * 2)
    }

    @Test fun laTintaDellaCopertinaResta() {
        val blu = ColoreCopertina.daPixel(immagine(0xFF3050E0))!!
        assertEquals(229f, tinta(blu), 3f)
        val verde = ColoreCopertina.daPixel(immagine(0xFF5FD3B5, fondo = 0xFF0F4C5C, quota = 0.4))!!
        assertTrue("tinta ${tinta(verde)}", tinta(verde) in 150f..200f)
    }

    @Test fun luceSempreFraMinimaEMassima() {
        for (px in listOf(0xFFFFFFFF, 0xFFFFFF00, 0xFF00FFFF, 0xFF101010, 0xFF000000, 0xFFFF00FF)) {
            val c = ColoreCopertina.daPixel(immagine(px))!!
            // I canali del colore hanno 8 bit: mezzo passo di tolleranza.
            assertTrue("${px.toString(16)}: luce ${luce(c)}", luce(c) in 0.195f..0.405f)
            assertTrue("${px.toString(16)}: luminanza ${c.luminance()}", c.luminance() <= 0.205f)
        }
    }

    @Test fun unaCopertinaGrigiaRestaGrigia() {
        val c = ColoreCopertina.daPixel(immagine(0xFFFFFFFF))!!
        assertEquals(c.red, c.green, 0.01f)
        assertEquals(c.green, c.blue, 0.01f)
    }

    @Test fun tuttaTrasparenteNessunColore() {
        assertNull(ColoreCopertina.daPixel(IntArray(100) { 0x00FF0000 }))
    }

    @Test fun iTestiTenuiRestanoLeggibiliInTuttiETreITemi() {
        // Le copertine più chiare e accese, con l'opacità della luce, sul fondo di ogni tema: contrasto WCAG AA (4,5).
        for (id in IdTema.entries) {
            val colori = Temi.di(id).colori
            for (px in listOf(0xFFFFFFFF, 0xFFFFFF00, 0xFF00FFFF, 0xFF00FF00, 0xFFFF8000, 0xFFFF00FF)) {
                val luce = ColoreCopertina.daPixel(immagine(px))!!.copy(alpha = ColoreCopertina.OPACITA_LUCE).compositeOver(colori.fondo)
                val c = contrasto(colori.testoTenue, luce)
                assertTrue("$id ${px.toString(16)}: contrasto $c", c >= 4.5)
            }
        }
    }

    @Test fun ilColoreSiCalcolaUnaVoltaSolaESoloQuandoLaCopertinaCe() = runBlocking {
        var letture = 0
        // Copertina non ancora arrivata: nessun colore e niente ricordato.
        assertNull(ColoreCopertina.colore("prova://non-ancora") { letture++; null })
        assertNull(ColoreCopertina.calcolato("prova://non-ancora"))
        val primo = ColoreCopertina.colore("prova://rossa") { letture++; immagine(0xFFE02020) }
        val secondo = ColoreCopertina.colore("prova://rossa") { letture++; immagine(0xFF2020E0) }
        assertEquals(primo, secondo)
        assertEquals(2, letture)
        assertEquals(primo, ColoreCopertina.calcolato("prova://rossa"))
    }
}
