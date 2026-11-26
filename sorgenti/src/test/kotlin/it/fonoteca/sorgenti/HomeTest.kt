package it.fonoteca.sorgenti

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

/** Home e Novità di YouTube Music sulle risposte vere salvate il 26/11/2026 (compiti 28-29). */
class HomeTest {
    private fun json(nome: String) = Json.parseToJsonElement(javaClass.getResource("/ricerca/$nome.json")!!.readText()).jsonObject

    @Test fun homeYtm() {
        val h = HomeYtm.home(json("browse_home"))
        assertTrue(h.size >= 3)
        assertTrue(h.any { it.brani.size >= 5 })
        assertTrue(h.any { it.album.isNotEmpty() })
        assertTrue(h.all { it.titolo.isNotBlank() })
    }

    @Test fun novita() {
        val n = HomeYtm.novita(json("browse_novita"))
        assertTrue(n.size > 100)
        assertTrue(n.all { it.id.startsWith("MPREb") && it.titolo.isNotBlank() })
        assertTrue(n.count { !it.artista.isNullOrBlank() } > n.size * 0.9)
        assertTrue(n.any { it.tipo == "Singolo" } && n.any { it.tipo == "Album" })
    }

    @Test fun braniSerializzabili() {
        val b = Brano(Fonte.YOUTUBE_MUSIC, "x", "Città", listOf("Mina"), "A", 200, null, listOf("UC1"), "MPREb_1")
        assertEquals(b, Json.decodeFromString<Brano>(Json.encodeToString(b)))
    }
}
