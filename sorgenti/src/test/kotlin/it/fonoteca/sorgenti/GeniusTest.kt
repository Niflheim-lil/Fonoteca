package it.fonoteca.sorgenti

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** La ricerca dalle parole dei testi: la lettura della risposta di Genius e quando la ricerca è dubbia. */
class GeniusTest {
    private val risposta = """
        {"meta":{"status":200},"response":{"hits":[
          {"type":"song","result":{"title":"Ne è valsa la pena","primary_artist":{"name":"Capo Plaza"},"song_art_image_thumbnail_url":"https://images.genius.com/a.jpg"}},
          {"type":"song","result":{"title":"Ne è valsa la pena","primary_artist":{"name":"Capo Plaza"}}},
          {"type":"artist","result":{"name":"Qualcuno"}},
          {"type":"song","result":{"title":"24/7","primary_artist":{"name":"ANIS (ITA)"}}},
          {"type":"song","result":{"title":"","primary_artist":{"name":"Senza titolo"}}},
          {"type":"song","result":{"title":"Altro","primary_artist":{"name":"Altri"}}}
        ]}}
    """.trimIndent()

    @Test fun leggeSoloIBraniSenzaDoppioni() {
        val l = Genius.leggi(risposta, 3)
        assertEquals(listOf("Ne è valsa la pena", "24/7", "Altro"), l.map { it.titolo })
        assertEquals("Capo Plaza", l[0].artista)
        assertEquals("https://images.genius.com/a.jpg", l[0].copertina)
        assertEquals(1, Genius.leggi(risposta, 1).size)
    }

    @Test fun unaRispostaRovinataNonFaDanni() {
        assertTrue(Genius.leggi("non è json", 3).isEmpty())
        assertTrue(Genius.leggi("{\"response\":{}}", 3).isEmpty())
    }

    private fun brano(titolo: String, artista: String) =
        Elemento.DiBrano(Brano(Fonte.YOUTUBE_MUSIC, id = titolo, titolo = titolo, artisti = listOf(artista), album = null, durataSecondi = 200, copertina = null))

    private fun generale(vararg e: Elemento) = Rilevanza.Generale(e.firstOrNull(), emptyList(), null, e.drop(1), emptyList(), "")

    @Test fun dubbiaSoloUnaFraseCheNessunRisultatoContiene() {
        val g = generale(brano("Ne è valsa la pena", "Capo Plaza"), brano("Tu", "Altri"))
        assertFalse("il titolo c'è", Rilevanza.ricercaDubbia(g, "ne è valsa la pena"))
        assertFalse("titolo e artista", Rilevanza.ricercaDubbia(g, "ne e valsa la pena capo plaza"))
        assertTrue("una frase del testo", Rilevanza.ricercaDubbia(g, "tu parli di me ma guardati te"))
        assertFalse("due parole non sono una frase", Rilevanza.ricercaDubbia(generale(), "capo plaza"))
        assertTrue("nessun risultato", Rilevanza.ricercaDubbia(generale(), "parole che non trovi"))
    }
}
