package it.fonoteca.ui.player

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * I testi salvati dalle versioni di prima si ritrovano: cartella `testi` nella cartella dei dati e file
 * <FONTE>_<hashCode dell'id>.lrc e .txt. I brani non hanno artisti, così un file non trovato non va mai in rete.
 */
class CacheTestiTest {
    @get:Rule val cartella = TemporaryFolder()

    private fun brano(fonte: Fonte, id: String) = Brano(fonte, id, "Brano Inventato", emptyList(), null, null, null)

    private fun salva(nome: String, testo: String) = File(cartella.root, "testi").apply { mkdirs() }.resolve(nome).writeText(testo)

    @Test fun leggeIlTestoSincronizzatoSalvato() = runTest {
        val b = brano(Fonte.YOUTUBE_MUSIC, "provaT01")
        salva("YOUTUBE_MUSIC_${"provaT01".hashCode()}.lrc", "[00:01.50] Prima riga\n[00:03.00] Seconda riga")
        salva("YOUTUBE_MUSIC_${"provaT01".hashCode()}.txt", "Prima riga\nSeconda riga")
        val t = requireNotNull(CacheTesti.testo(cartella.root, b))
        assertEquals(listOf(1500L, 3000L), t.righe.map { it.inizioMs })
        assertEquals(listOf("Prima riga", "Seconda riga"), t.righe.map { it.testo })
        assertEquals("Prima riga\nSeconda riga", t.semplice)
    }

    @Test fun leggeIlTestoSempliceSalvato() = runTest {
        val id = "https://soundcloud.com/prova/brano-inventato"
        salva("SOUNDCLOUD_${id.hashCode()}.txt", "Solo testo")
        val t = requireNotNull(CacheTesti.testo(cartella.root, brano(Fonte.SOUNDCLOUD, id)))
        assertEquals(emptyList<Any>(), t.righe)
        assertEquals("Solo testo", t.semplice)
    }
}
