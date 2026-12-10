package it.fonoteca.pc.ui

import it.fonoteca.dati.PlaylistRiassunto
import it.fonoteca.home.ContenutoHome
import it.fonoteca.home.Raccolta
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Scaffale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le proposte della Coda vuota (R2): da quello che il programma ha già, nell'ordine scritto, al massimo sei. */
class CodaVuotaPcTest {
    private fun brano(n: Int) = Brano(Fonte.YOUTUBE_MUSIC, "b$n", "Brano $n", listOf("Artista"), null, 200, "finto://$n")
    private fun playlist(id: Long, brani: Int) = PlaylistRiassunto(id, "Playlist $id", "MIA", false, null, 0, brani, "finto://p$id")

    @Test fun senzaNienteNessunaProposta() {
        assertTrue(proposteCoda(null, emptyList(), emptyList()).isEmpty())
        assertTrue(proposteCoda(ContenutoHome(), emptyList(), listOf(playlist(1, 0))).isEmpty())
    }

    @Test fun conLaLibreriaVuotaGliScaffaliDiBraniDiYouTubeMusic() {
        val home = ContenutoHome(scaffali = listOf(Scaffale("Solo album"), Scaffale("Scelte rapide", brani = listOf(brano(1), brano(2)))))
        val p = proposteCoda(home, emptyList(), emptyList())
        assertEquals(listOf("Scelte rapide"), p.map { it.titolo })
        assertEquals("Da YouTube Music", p.single().sotto)
        assertEquals(listOf(brano(1), brano(2)), p.single().brani)
    }

    @Test fun ordineEMassimoSei() {
        val home = ContenutoHome(
            consigliati = listOf(brano(1)),
            raccolte = listOf(Raccolta("r", "In ripetizione", "", listOf(brano(2))), Raccolta("v", "Vuota", "", emptyList())),
            scaffali = listOf(Scaffale("Scelte rapide", brani = listOf(brano(3)))),
        )
        val p = proposteCoda(home, listOf(brano(4), brano(5)), listOf(playlist(7, 3), playlist(8, 0), playlist(9, 1), playlist(10, 2), playlist(11, 4)))
        assertEquals(listOf("Consigliati per te", "Ascoltati di recente", "In ripetizione", "Playlist 7", "Playlist 9", "Playlist 10"), p.map { it.titolo })
        assertEquals("2 brani", p[1].sotto)
        assertEquals(7L, p[3].playlist)
        assertTrue(p[3].brani.isEmpty())
        assertEquals("Playlist · 1 brano", p[4].sotto)
    }
}
