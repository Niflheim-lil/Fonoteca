package it.fonoteca.sorgenti

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

/** Collegamento a SoundCloud dal profilo pubblico (26/11), sulle risposte vere salvate del profilo "soundcloud". */
class ProfiloSoundCloudTest {
    private fun json(nome: String): JsonObject = Json.parseToJsonElement(javaClass.getResource("/soundcloud/$nome.json")!!.readText()).jsonObject

    @Test fun ilLinkDelProfiloDaQualunqueCosaSiScriva() {
        assertEquals("https://soundcloud.com/salmo", ProfiloSoundCloud.linkProfilo("Salmo"))
        assertEquals("https://soundcloud.com/salmo", ProfiloSoundCloud.linkProfilo("  @salmo "))
        assertEquals("https://soundcloud.com/salmo", ProfiloSoundCloud.linkProfilo("soundcloud.com/salmo"))
        assertEquals("https://soundcloud.com/salmo", ProfiloSoundCloud.linkProfilo("https://m.soundcloud.com/salmo/sets/flop?si=abc"))
        assertEquals("https://soundcloud.com/dj-noel", ProfiloSoundCloud.linkProfilo("https://soundcloud.com/dj-noel/amuri-meu"))
        assertEquals("https://on.soundcloud.com/AbC123", ProfiloSoundCloud.linkProfilo("https://on.soundcloud.com/AbC123"))
        assertNull(ProfiloSoundCloud.linkProfilo(""))
        assertNull(ProfiloSoundCloud.linkProfilo("https://www.youtube.com/watch?v=abc"))
        assertNull(ProfiloSoundCloud.linkProfilo("https://soundcloud.com/discover"))
        assertNull(ProfiloSoundCloud.linkProfilo("due parole"))
    }

    @Test fun profilo() {
        val p = ProfiloSoundCloud.leggiProfilo(json("resolve_utente"))!!
        assertEquals(193L, p.id); assertEquals("SoundCloud", p.nome); assertEquals("https://soundcloud.com/soundcloud", p.link)
        assertTrue(p.miPiace > 0); assertTrue(p.playlist > 0)
        assertTrue("avatar grande", p.avatar!!.contains("-t500x500."))
    }

    @Test fun miPiace() {
        val (brani, prossima) = ProfiloSoundCloud.leggiMiPiace(json("mi_piace"))
        assertEquals(5, brani.size)
        val b = brani.first()
        assertEquals(Fonte.SOUNDCLOUD, b.fonte)
        assertEquals("https://soundcloud.com/dukedumont/back-2-basics", b.id)   // si suona dal link, come nella ricerca
        assertEquals("Back 2 Basics (Feat. EV)", b.titolo)
        assertEquals(listOf("Duke Dumont"), b.artisti)
        assertEquals(216, b.durataSecondi)
        assertTrue(b.copertina!!.contains("-t500x500."))
        assertNotNull(prossima)
    }

    @Test fun playlistEBraniCompletiOSoloNumero() {
        val l = json("playlist")["collection"]!!.let { it as kotlinx.serialization.json.JsonArray }.map { it.jsonObject }
        val pl = ProfiloSoundCloud.leggiPlaylist(l.first())!!
        assertEquals("CREATOR RADIO", pl.titolo); assertEquals(23, pl.quanti); assertFalse(pl.album)
        // Compito 62: l'immagine della playlist è il suo artwork_url, nella misura grande.
        assertEquals("https://i1.sndcdn.com/artworks-199mTI1h8tVD6sBg-lgAX1w-t500x500.jpg", pl.copertina)
        // Nelle playlist SoundCloud manda completi solo i primi brani: gli altri hanno solo il numero e si chiedono a parte.
        val tracce = l.first()["tracks"]!!.let { it as kotlinx.serialization.json.JsonArray }.map { it.jsonObject }
        val completi = tracce.mapNotNull(ProfiloSoundCloud::leggiBrano)
        assertTrue(completi.isNotEmpty() && completi.size < tracce.size)
    }

    @Test fun clientIdVecchioToltoDallaPaginaDopo() {
        assertEquals("https://api-v2.soundcloud.com/users/1/track_likes?offset=5&limit=200",
            ProfiloSoundCloud.senzaClientId("https://api-v2.soundcloud.com/users/1/track_likes?client_id=VECCHIO&offset=5&limit=200"))
        assertEquals("https://api-v2.soundcloud.com/x?offset=5",
            ProfiloSoundCloud.senzaClientId("https://api-v2.soundcloud.com/x?offset=5&client_id=VECCHIO"))
        assertEquals("https://api-v2.soundcloud.com/x?offset=5", ProfiloSoundCloud.senzaClientId("https://api-v2.soundcloud.com/x?offset=5"))
    }

    @Test fun iCampiVuotiNonFermanoNiente() {
        val o = Json.parseToJsonElement("""{"collection":[{"track":null},{"kind":"like"},
            {"track":{"id":1,"title":"Solo","permalink_url":"https://soundcloud.com/a/solo","publisher_metadata":null,"user":null,"duration":1000,"artwork_url":null}},
            {"track":{"id":2,"title":null,"permalink_url":null}}],"next_href":null}""").jsonObject
        val (brani, prossima) = ProfiloSoundCloud.leggiMiPiace(o)
        assertEquals(listOf("Solo"), brani.map { it.titolo })
        assertNull(prossima)
        assertTrue(brani.single().artisti.isEmpty())
        assertNull(ProfiloSoundCloud.leggiPlaylist(Json.parseToJsonElement("""{"id":null,"title":"x"}""").jsonObject))
    }
}
