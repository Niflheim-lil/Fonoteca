package it.fonoteca.ui.tema

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Sul PC i caratteri si leggono dal classpath: ogni voce di FileCarattere deve trovare il suo file, intero. */
class CaratteriPcTest {

    @Test
    fun `le voci sono i 20 file incorporati`() {
        assertEquals(20, FileCarattere.entries.size)
    }

    @Test
    fun `ogni carattere sta nel classpath con la dimensione del file originale`() {
        val cartella = File("src/androidMain/res/font")
        for (file in FileCarattere.entries) {
            val nome = file.name.lowercase() + ".ttf"
            val risorsa = javaClass.classLoader.getResourceAsStream("font/$nome")
            assertNotNull("font/$nome manca nel classpath", risorsa)
            val letti = risorsa!!.use { it.readBytes().size.toLong() }
            assertEquals("dimensione di $nome", File(cartella, nome).length(), letti)
        }
    }

    @Test
    fun `nella cartella dei caratteri ci sono solo i file delle voci`() {
        val nomi = File("src/androidMain/res/font").list()!!.sorted()
        assertEquals(FileCarattere.entries.map { it.name.lowercase() + ".ttf" }.sorted(), nomi)
    }
}
