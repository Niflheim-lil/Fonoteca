package it.fonoteca.pc.ui

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.ui.pagine.Destinazione
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Titolo e artisti della barra del lettore collegati alle pagine di album e artisti, solo con gli id noti. */
class CollegamentiBranoPcTest {
    private fun brano(artisti: List<String>, idArtisti: List<String> = emptyList(), albumId: String? = null) =
        Brano(Fonte.YOUTUBE_MUSIC, id = "v1", titolo = "Onde corte", artisti = artisti, album = "Onde corte", durataSecondi = 200, copertina = null,
            idArtisti = idArtisti, albumId = albumId)

    @Test fun ilTitoloPortaAllAlbum() {
        assertEquals(PezzoCollegato("Onde corte", Destinazione.DiAlbum("MPRE1")), collegamentoTitolo(brano(listOf("A"), albumId = "MPRE1")))
    }

    @Test fun senzaAlbumIlTitoloResta() {
        assertNull(collegamentoTitolo(brano(listOf("A"))).destinazione)
    }

    @Test fun piuArtistiOgnunoConLaSuaPagina() {
        val pezzi = collegamentiArtisti(brano(listOf("Uno", "Due"), listOf("UC1", "UC2")))
        assertEquals(listOf(PezzoCollegato("Uno", Destinazione.DiArtista("UC1", "Uno")), PezzoCollegato("Due", Destinazione.DiArtista("UC2", "Due"))), pezzi)
    }

    @Test fun idCheNonCorrispondonoCollegaSoloIlPrimoComeIlMenu() {
        val pezzi = collegamentiArtisti(brano(listOf("Uno", "Due"), listOf("UC1")))
        assertEquals(Destinazione.DiArtista("UC1", "Uno"), pezzi[0].destinazione)
        assertNull(pezzi[1].destinazione)
    }

    @Test fun senzaIdNessunCollegamento() {
        assertEquals(listOf(PezzoCollegato("Uno", null)), collegamentiArtisti(brano(listOf("Uno"))))
    }
}
