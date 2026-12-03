package it.fonoteca.pc.lettore

import it.fonoteca.pc.suono.RisolutoreFinto
import it.fonoteca.pc.suono.Sorgente
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** I brani del comando SUONA (solo cartelle di prova): chiavi dal database o nude, file del PC aperti dal disco. */
class BraniDiProvaTest {
    @get:Rule val cartella = TemporaryFolder()
    private val salvato = Brano(Fonte.YOUTUBE_MUSIC, "abc", "Dal database", listOf("Qualcuno"), null, 200, null)

    private fun brano(cosa: String) = runBlocking { BraniDiProva.brano(cosa) { k -> salvato.takeIf { k == "yt:abc" } } }

    @Test fun chiaviEFile() {
        assertSame("la chiave nel database dà il brano salvato", salvato, brano("yt:abc"))
        assertEquals(Brano(Fonte.YOUTUBE_MUSIC, "xyz", "xyz", emptyList(), null, null, null), brano("yt:xyz"))
        assertEquals(Fonte.SOUNDCLOUD, brano("sc:https://soundcloud.com/a/b")?.fonte)
        val wav = cartella.newFile("la 440.wav")
        val f = brano(wav.path)!!
        assertEquals("file:" + wav.absolutePath, f.id)
        assertEquals("la 440", f.titolo)
        assertNull("un file che non c'è non è un brano", brano(cartella.root.resolve("manca.wav").path))
        assertNull(brano("qualcosa"))
    }

    @Test fun iFileSiApronoDalDiscoGliAltriDalRisolutore() {
        val altro = RisolutoreFinto().apply { sorgenti["abc"] = { Sorgente("https://esempio/abc", 1000L, null) } }
        val r = BraniDiProva.conFileLocali(altro)
        val wav = cartella.newFile("tono.wav")
        val f = brano(wav.path)!!
        assertEquals(wav.absolutePath, r.risolvi(f).url)
        r.dimentica(f)
        assertEquals("https://esempio/abc", r.risolvi(salvato).url)
        r.dimentica(salvato)
        assertEquals("il file non passa dal risolutore vero", listOf("abc"), altro.chiesti.toList())
        assertEquals(listOf("abc"), altro.dimenticati.toList())
        assertTrue("un file non è un brano della libreria", BraniDiProva.daFile(f))
        assertFalse(BraniDiProva.daFile(salvato))
    }

    @Test fun unBranoDellaLibreriaServitoDaUnFileNonChiedeNiente() {
        val altro = RisolutoreFinto().apply { sorgenti["xyz"] = { Sorgente("https://esempio/xyz", 1000L, null) } }
        val r = BraniDiProva.conFileLocali(altro)
        val wav = cartella.newFile("tono.wav")
        r.serviDaFile("yt:abc", wav)
        assertEquals(wav.absolutePath, r.risolvi(salvato).url)
        r.dimentica(salvato)
        val altroBrano = Brano(Fonte.YOUTUBE_MUSIC, "xyz", "xyz", emptyList(), null, null, null)
        assertEquals("gli altri brani passano dal risolutore", "https://esempio/xyz", r.risolvi(altroBrano).url)
        assertEquals(listOf("xyz"), altro.chiesti.toList())
        assertTrue("il brano servito non si dimentica nel risolutore vero", altro.dimenticati.isEmpty())
        assertFalse("resta un brano della libreria", BraniDiProva.daFile(salvato))
    }
}
