package it.fonoteca.ui.tema

import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.platform.ResourceFont
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Sul PC i caratteri si leggono dal classpath: ogni voce di FileCarattere deve trovare il suo file, intero. */
class CaratteriPcTest {

    /**
     * I caratteri delle 7 famiglie, come li costruisce davvero l'actual del PC: ResourceFont apre il file solo al primo
     * testo disegnato, quindi un percorso sbagliato in Caratteri.jvm.kt si vede qui e non in esecuzione.
     */
    private val voci = with(Caratteri) { listOf(oxanium, chakraPetch, silkscreen, vt323, plexCondensed, archivo, jetbrainsMono, fraunces) }
        .flatMap { famiglia -> (famiglia as FontListFontFamily).fonts.map { it as ResourceFont } }

    private val cartellaRes = File("src/androidMain/res")

    @Test
    fun `le voci sono i 22 file incorporati`() {
        assertEquals(22, FileCarattere.entries.size)
    }

    @Test
    fun `ogni carattere di Caratteri sta nel classpath con la dimensione del file originale`() {
        assertEquals(22, voci.size)
        for (font in voci) {
            val risorsa = javaClass.classLoader.getResourceAsStream(font.name)
            assertNotNull("${font.name} manca nel classpath", risorsa)
            val letti = risorsa!!.use { it.readBytes().size.toLong() }
            assertEquals("dimensione di ${font.name}", File(cartellaRes, font.name).length(), letti)
        }
    }

    @Test
    fun `ogni file della cartella e' usato una volta sola, con il peso del suo nome`() {
        val nomi = File(cartellaRes, "font").list()!!.map { "font/$it" }.sorted()
        assertEquals(nomi, voci.map { it.name }.sorted())
        for (font in voci) {
            val peso = font.name.removeSuffix(".ttf").substringAfterLast('_').toInt()
            assertEquals("peso di ${font.name}", peso, font.weight.weight)
        }
    }

    @Test
    fun `nella cartella dei caratteri ci sono solo i file delle voci`() {
        val nomi = File(cartellaRes, "font").list()!!.sorted()
        assertEquals(FileCarattere.entries.map { it.name.lowercase() + ".ttf" }.sorted(), nomi)
    }
}
