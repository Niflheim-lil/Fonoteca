package it.fonoteca.sorgenti

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Test senza rete sulle risposte vere di YouTube Music (scaricate con scripts/scarica_esempi_ricerca.py il 25/11/2026).
 * La batteria segue le richieste di Claudio: la Generale deve capire cosa si cerca.
 */
class RicercaTest {
    private fun json(nome: String): JsonObject = Json.parseToJsonElement(javaClass.getResource("/ricerca/$nome.json")!!.readText()).jsonObject

    private fun risultati(ricerca: String): RisultatiRicerca {
        val f = ricerca.replace(' ', '_')
        return YouTubeMusic.componi(
            mista = json("${f}__misto"),
            brani = YouTubeMusic.righe(json("${f}__brani")).mapNotNull(YouTubeMusic::comeBrano),
            album = YouTubeMusic.righe(json("${f}__album")).mapNotNull(YouTubeMusic::comeAlbum),
            artisti = YouTubeMusic.righe(json("${f}__artisti")).mapNotNull(YouTubeMusic::comeArtista),
            playlist = YouTubeMusic.righe(json("${f}__playlist")).mapNotNull(YouTubeMusic::comePlaylist),
        )
    }

    /**
     * Come fa l'app dalla 0.6.2 (piano del 26/11, punto 2): la sola ricerca mista e, solo se in cima c'è un brano senza
     * album, anche la sezione Brani. La batteria qui sotto passa da qui: deve dare gli stessi risultati principali.
     */
    private var richieste = 0
    private fun comeLApp(ricerca: String): RisultatiRicerca {
        val f = ricerca.replace(' ', '_')
        var r = YouTubeMusic.componi(json("${f}__misto"), emptyList(), emptyList(), emptyList(), emptyList()); richieste = 1
        if (Rilevanza.serveSezioneBrani(Rilevanza.generale(r, ricerca))) {
            r = r.copy(brani = YouTubeMusic.righe(json("${f}__brani")).mapNotNull(YouTubeMusic::comeBrano)); richieste++
        }
        return r
    }
    private fun generale(ricerca: String) = Rilevanza.generale(comeLApp(ricerca), ricerca)

    @Test fun laRicercaFaUnaODueRichieste() {
        for (q in listOf("salmo", "flop", "midnite", "lucio dalla", "salmmo")) { comeLApp(q); assertEquals(q, 1, richieste) }
        for (q in listOf("ho paura di uscire", "90min", "ho paura di uscire salmo")) { comeLApp(q); assertEquals(q, 2, richieste) }
    }

    private fun descrivi(e: Elemento?) = when (e) {
        is Elemento.DiArtista -> "artista ${e.artista.nome}"
        is Elemento.DiAlbum -> "album ${e.album.titolo} di ${e.album.artista}"
        is Elemento.DiBrano -> (if (e.video) "video " else "brano ") + "${e.brano.titolo} di ${e.brano.artisti.joinToString()}"
        is Elemento.DiPlaylist -> "playlist ${e.playlist.titolo}"
        null -> "niente"
    }

    // ------------------------------------------------------------------ Batteria: il risultato principale atteso

    @Test fun salmoPortaAllArtista() {
        val g = generale("salmo")
        assertEquals("artista Salmo", descrivi(g.principale))
        val legami = g.collegati.map { it.legame }
        assertTrue(legami.contains(Rilevanza.Legame.ALBUM_ARTISTA))
        assertTrue(legami.contains(Rilevanza.Legame.BRANI_ARTISTA))
        assertTrue(g.collegati.first { it.legame == Rilevanza.Legame.ALBUM_ARTISTA }.elementi.all { (it as Elemento.DiAlbum).album.artista == "Salmo" })
        // Nei brani più ascoltati l'artista è Salmo, mai una durata.
        val brani = g.collegati.first { it.legame == Rilevanza.Legame.BRANI_ARTISTA }.elementi.map { (it as Elemento.DiBrano).brano }
        assertTrue(brani.all { it.artisti == listOf("Salmo") || "Salmo" in it.artisti })
    }

    @Test fun hoPauraDiUscirePortaAlBranoPoiAlbumEArtista() {
        val g = generale("ho paura di uscire")
        assertEquals("brano HO PAURA DI USCIRE di Salmo", descrivi(g.principale))
        assertEquals(Rilevanza.Legame.ALBUM_DEL_BRANO, g.collegati[0].legame)
        assertEquals("album Playlist di Salmo", descrivi(g.collegati[0].elementi.single()))
        assertEquals(Rilevanza.Legame.ARTISTA, g.collegati[1].legame)
        assertEquals("artista Salmo", descrivi(g.collegati[1].elementi.single()))
        val versioni = g.collegati.firstOrNull { it.legame == Rilevanza.Legame.ALTRE_VERSIONI }?.elementi.orEmpty()
        assertTrue("attese altre versioni (remix, parte 2)", versioni.isNotEmpty())
    }

    @Test fun flopPortaAllAlbumDiSalmo() {
        val g = generale("flop")
        assertEquals("album FLOP di Salmo", descrivi(g.principale))
        assertEquals("artista Salmo", descrivi(g.collegati.first { it.legame == Rilevanza.Legame.ARTISTA }.elementi.single()))
        assertEquals(g.principale, g.daCaricare)   // i brani dell'album si caricano a parte
    }

    @Test fun midnitePortaAllAlbum() {
        val g = generale("midnite")
        assertTrue(descrivi(g.principale), g.principale is Elemento.DiAlbum)
        assertTrue(descrivi(g.principale), (g.principale as Elemento.DiAlbum).album.titolo.startsWith("Midnite", ignoreCase = true))
    }

    @Test fun novantaMinPortaAlBranoNonAlVideo() {
        val g = generale("90min")
        assertEquals("brano 90MIN di Salmo", descrivi(g.principale))
        val versioni = g.collegati.firstOrNull { it.legame == Rilevanza.Legame.ALTRE_VERSIONI }?.elementi.orEmpty()
        assertTrue(versioni.isNotEmpty())
        assertTrue("una canzone diversa di un altro artista non è una versione", versioni.none { "SCHIAFFI" in it.nome })
    }

    @Test fun refusoSalmmoCorrettoInSalmo() {
        val r = comeLApp("salmmo")
        assertEquals("salmo", r.correzione)
        assertEquals("artista Salmo", descrivi(Rilevanza.generale(r, "salmmo").principale))
    }

    @Test fun titoloPiuArtista() {
        val g = generale("ho paura di uscire salmo")
        assertEquals("brano HO PAURA DI USCIRE di Salmo", descrivi(g.principale))
        assertEquals(3, Rilevanza.titoloEArtista("HO PAURA DI USCIRE", listOf("Salmo"), "ho paura di uscire salmo"))
    }

    @Test fun lucioDallaPortaAllArtista() = assertEquals("artista Lucio Dalla", descrivi(generale("lucio dalla").principale))

    @Test fun ilRestoPrimaChiContieneTuttaLaRicerca() {
        val g = generale("ho paura di uscire")
        val gradi = g.resto.map { Rilevanza.gradoElemento(it, g.ricercaUsata) }
        assertEquals(gradi.sortedDescending(), gradi)
        assertTrue(g.resto.none { it.chiave == g.principale?.chiave })
    }

    // ------------------------------------------------------------------ Lettura delle risposte

    @Test fun letturaRispostePerTipo() {
        val r = risultati("salmo")
        assertEquals(20, r.brani.size); assertEquals(20, r.album.size); assertEquals(20, r.playlist.size)
        val album = r.album.first { it.titolo == "Playlist" }
        assertEquals("Album", album.tipo); assertEquals("Salmo", album.artista); assertEquals("2018", album.anno)
        assertTrue(r.album.any { it.tipo == "Singolo" })
        assertEquals("Salmo", r.artisti.first().nome)
        assertTrue(r.playlist.first().id.startsWith("VL"))
        val brano = r.brani.first { it.titolo == "HO PAURA DI USCIRE" }
        assertEquals("Playlist", brano.album)   // è davvero l'album "Playlist" di Salmo (2018)
        assertTrue(r.misti.none { it is Elemento.DiArtista && it.artista.ascoltatori?.startsWith("@") == true })
    }

    @Test fun pagineAlbumEPlaylist() {
        val flop = Album("MPREb_qc08RGace8x", "FLOP", "Salmo", "2021", null, "Album", "UCeUme4ODz03aMX72dZWXsFw")
        val brani = RicercaMista.braniPagina(json("browse_album_flop"), album = flop)
        assertEquals(17, brani.size)
        assertTrue(brani.all { it.artisti == listOf("Salmo") && it.album == "FLOP" && it.durataSecondi != null })
        val pl = RicercaMista.braniPagina(json("browse_playlist"))
        assertEquals(100, pl.size)
        assertTrue(pl.first().artisti.isNotEmpty())
    }

    @Test fun gradiDiCorrispondenza() {
        assertEquals(3, Rilevanza.grado("Salmo", "salmo"))
        assertEquals(3, Rilevanza.grado("Città", "citta"))
        assertEquals(2, Rilevanza.grado("Salmo 91", "salmo"))
        assertEquals(1, Rilevanza.grado("Salmodia", "salmo"))
        assertEquals(0, Rilevanza.grado("Noyz Narcos", "salmo"))
        assertEquals("ho paura di uscire", Rilevanza.titoloBase("HO PAURA DI USCIRE (Remastered 2020) [Live]"))
        assertEquals("cabriolet", Rilevanza.titoloBase("CABRIOLET (con Sfera Ebbasta)"))
        assertEquals("cielo", Rilevanza.titoloBase("Cielo feat. Mina"))
    }

    @Test fun ordinamentiDelleSezioni() {
        val r = risultati("salmo")
        val titoli = Rilevanza.ordinaBrani(r.brani, Rilevanza.Ordine.TITOLO).map { Rilevanza.normalizza(it.titolo) }
        assertEquals(titoli.sorted(), titoli)
        val anni = Rilevanza.ordinaAlbum(r.album, Rilevanza.Ordine.RECENTI).mapNotNull { it.anno?.toInt() }
        assertEquals(anni.sortedDescending(), anni)
    }

    @Test fun linkIncollati() {
        assertEquals(Collegamento.BranoYouTube("VtoGYfAefr8"), Link.riconosci("https://music.youtube.com/watch?v=VtoGYfAefr8&si=abc"))
        assertEquals(Collegamento.BranoYouTube("VtoGYfAefr8"), Link.riconosci("Ascolta questo! https://youtu.be/VtoGYfAefr8?si=x"))
        assertEquals(Collegamento.PlaylistYouTube("PLGvmpu5QP"), Link.riconosci("https://music.youtube.com/playlist?list=PLGvmpu5QP"))
        assertEquals(Collegamento.AlbumYouTube("MPREb_u57Wvu"), Link.riconosci("https://music.youtube.com/browse/MPREb_u57Wvu"))
        assertEquals(Collegamento.ArtistaYouTube("UCeUme4ODz03"), Link.riconosci("https://music.youtube.com/channel/UCeUme4ODz03"))
        assertEquals(Collegamento.SoundCloud("https://soundcloud.com/lucio-dalla/caruso", false), Link.riconosci("https://soundcloud.com/lucio-dalla/caruso?utm_source=x"))
        assertEquals(Collegamento.SoundCloud("https://soundcloud.com/utente/sets/notte", true), Link.riconosci("https://soundcloud.com/utente/sets/notte"))
        assertEquals(Collegamento.Spotify("track", "4uLU6hMCjMI75M1A2tKUQC"), Link.riconosci("https://open.spotify.com/intl-it/track/4uLU6hMCjMI75M1A2tKUQC?si=1"))
        assertNull(Link.riconosci("salmo"))
        assertNull(Link.riconosci("https://www.google.com/search?q=salmo"))
    }
}
