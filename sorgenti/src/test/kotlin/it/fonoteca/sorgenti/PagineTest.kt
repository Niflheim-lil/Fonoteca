package it.fonoteca.sorgenti

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

/** Pagine artista e album e radio, sulle risposte vere salvate il 26/11/2026 (compito 8). */
class PagineTest {
    private fun json(nome: String) = Json.parseToJsonElement(javaClass.getResource("/ricerca/$nome.json")!!.readText()).jsonObject

    @Test fun paginaArtistaSalmo() {
        val p = Pagine.artista(json("browse_artista_salmo"), "UCeUme4ODz03aMX72dZWXsFw")
        assertEquals("Salmo", p.artista.nome)
        assertNotNull(p.artista.copertina)
        assertEquals(5, p.braniTop.size)
        assertEquals("VLOLAK5uy_m2UE-TkIsTAzgFRL0HRV6eBv6LPkU6Rdo", p.idTuttiIBrani)
        assertTrue(p.braniTop.all { it.titolo.isNotBlank() && it.artisti.isNotEmpty() })
        assertTrue(p.album.size >= 5); assertTrue(p.singoli.isNotEmpty())
        assertTrue(p.album.all { it.id.startsWith("MPREb") && it.artista == "Salmo" })
        assertTrue(p.simili.isNotEmpty() && p.simili.none { it.nome == "Salmo" })
        assertTrue(p.descrizione.orEmpty().contains("Pisciottu"))
    }

    @Test fun paginaAlbumFlop() {
        val p = Pagine.album(json("browse_album_flop"), "MPREb_qc08RGace8x")
        assertEquals("FLOP", p.album.titolo); assertEquals("Salmo", p.album.artista); assertEquals("2021", p.album.anno)
        assertEquals("Album", p.album.tipo); assertEquals("UCeUme4ODz03aMX72dZWXsFw", p.album.idArtista)
        assertEquals(17, p.brani.size)
        assertEquals("17 brani • 46 minuti", p.dettagli)
    }

    @Test fun radioHoPauraDiUscire() {
        val r = Pagine.radio(json("next_radio_ho_paura"))
        assertTrue(r.size >= 40)
        assertEquals("WxcxfDTETfs", r.first().id)
        assertEquals(r.size, r.map { it.id }.toSet().size)
        assertTrue(r.drop(1).any { "Salmo" !in it.artisti })   // ci sono anche altri artisti
        assertTrue(r.all { it.durataSecondi != null })
    }
}
