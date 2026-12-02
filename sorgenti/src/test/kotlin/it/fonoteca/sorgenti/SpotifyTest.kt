package it.fonoteca.sorgenti

import it.fonoteca.sorgenti.spotify.Abbinatore
import it.fonoteca.sorgenti.spotify.Abbinatore.Esito
import it.fonoteca.sorgenti.spotify.BranoSpotify
import it.fonoteca.sorgenti.spotify.Embed
import it.fonoteca.sorgenti.spotify.Esportazione
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Compiti 20-21: zip di Spotify, pagine embed salvate, abbinamento a YouTube Music. */
class SpotifyTest {
    private fun risorsa(p: String) = javaClass.getResource(p)!!.readText()

    // ------------------------------------------------------------ Link (pagine embed vere salvate il 26/11)

    @Test fun embedBrano() {
        val c = Embed.leggiPagina(risorsa("/spotify/embed_brano.html"))!!
        assertEquals("track", c.tipo)
        val b = c.brani.single()
        assertEquals("Never Gonna Give You Up", b.titolo)
        assertEquals(listOf("Rick Astley"), b.artisti)
        assertEquals(213573L, b.durataMs)
        assertEquals("spotify:track:4cOdK2wGLETKBW3PvgPWqT", b.uri)
    }

    @Test fun embedAlbum() {
        val c = Embed.leggiPagina(risorsa("/spotify/embed_album.html"))!!
        assertEquals("album", c.tipo)
        assertEquals("The Dark Side of the Moon", c.nome)
        assertEquals(10, c.brani.size)
        assertEquals("Speak to Me", c.brani.first().titolo)
        assertTrue(c.brani.all { it.album == "The Dark Side of the Moon" && it.artisti == listOf("Pink Floyd") })
    }

    @Test fun embedPlaylistConPiuArtisti() {
        val c = Embed.leggiPagina(risorsa("/spotify/embed_playlist.html"))!!
        assertEquals("playlist", c.tipo)
        assertEquals(50, c.brani.size)
        val primo = c.brani.first()
        assertEquals(listOf("Justice", "Tame Impala", "SZA", "Grand Theft Auto VI", "King Gizzard & The Lizard Wizard"), primo.artisti)
        assertNotNull(c.copertina)
        assertTrue(c.brani.all { it.uri!!.startsWith("spotify:track:") && (it.durataMs ?: 0) > 0 })
    }

    /** Compito 62: l'immagine originale più grande (640) da visualIdentity, che hanno playlist, album e brani. */
    @Test fun embedImmagineOriginaleLaPiuGrande() {
        assertEquals("https://image-cdn-fa.spotifycdn.com/image/ab67706f00000003ffe80c69d2e795ea01e63447",
            Embed.leggiPagina(risorsa("/spotify/embed_playlist.html"))!!.copertina)
        assertEquals("https://image-cdn-fa.spotifycdn.com/image/ab67616d0000b273db216ca805faf5fe35df4ee6",
            Embed.leggiPagina(risorsa("/spotify/embed_album.html"))!!.copertina)
        assertEquals("https://image-cdn-fa.spotifycdn.com/image/ab67616d0000b273baf89eb11ec7c657805d2da0",
            Embed.leggiPagina(risorsa("/spotify/embed_brano.html"))!!.copertina)
    }

    /** Pagina inventata senza visualIdentity: resta coverArt (senza misure, la prima); senza nessuna delle due, null. */
    @Test fun embedImmagineDiRiservaONessuna() {
        fun pagina(entita: String) = """<html><script id="__NEXT_DATA__" type="application/json">""" +
            """{"props":{"pageProps":{"state":{"data":{"entity":$entita}}}}}</script></html>"""
        val conCoverArt = pagina("""{"type":"playlist","name":"Prova","trackList":[],"coverArt":{"sources":[""" +
            """{"height":null,"width":null,"url":"https://esempio.invalid/a.jpg"},{"height":null,"width":null,"url":"https://esempio.invalid/b.jpg"}]}}""")
        assertEquals("https://esempio.invalid/a.jpg", Embed.leggiPagina(conCoverArt)!!.copertina)
        assertNull(Embed.leggiPagina(pagina("""{"type":"playlist","name":"Prova","trackList":[]}"""))!!.copertina)
    }

    // ------------------------------------------------------------ Zip "Dati dell'account"

    private fun zip(vararg file: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> file.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
        return out.toByteArray()
    }

    @Test fun zipCompleto() {
        val libreria = """{"tracks":[{"artist":"Salmo","album":"Playlist","track":"90MIN","uri":"spotify:track:aaa"},
            {"artist":"Lucio Dalla","album":"Dalla","track":"Futura","uri":"spotify:track:bbb"}],
            "albums":[{"artist":"Salmo","album":"FLOP","uri":"spotify:album:ccc"}],"shows":[],"episodes":[],"bannedTracks":[],"artists":[]}"""
        val playlist = """{"playlists":[{"name":"Viaggio","lastModifiedDate":"2025-06-01","items":[
            {"track":{"trackName":"Futura","artistName":"Lucio Dalla","albumName":"Dalla","trackUri":"spotify:track:bbb"},"episode":null,"localTrack":null,"addedDate":"2025-01-01"},
            {"track":null,"episode":{"episodeName":"Un podcast"},"localTrack":null},
            {"track":null,"episode":null,"localTrack":{"uri":"spotify:local:Pino+Daniele:Nero+a+met%C3%A0:Quanno+chiove:240"}}],
            "description":null,"numberOfFollowers":0}]}"""
        val breve = """[{"endTime":"2025-11-01 20:15","artistName":"Salmo","trackName":"90MIN","msPlayed":180000},
            {"endTime":"2025-11-02 20:15","artistName":"Salmo","trackName":"90MIN","msPlayed":10000},
            {"endTime":"2025-11-03 20:15","artistName":"Marracash","trackName":"BODY PARTS","msPlayed":200000}]"""
        val estesa = """[{"ts":"2025-10-01T10:00:00Z","ms_played":170000,"master_metadata_track_name":"90MIN",
            "master_metadata_album_artist_name":"Salmo","master_metadata_album_album_name":"Playlist","spotify_track_uri":"spotify:track:aaa"},
            {"ts":"2025-10-02T10:00:00Z","ms_played":900000,"master_metadata_track_name":null,"episode_name":"Podcast"}]"""
        val e = Esportazione.leggi(ByteArrayInputStream(zip(
            "Spotify Account Data/YourLibrary.json" to libreria,
            "Spotify Account Data/Playlist1.json" to playlist,
            "Spotify Account Data/StreamingHistory_music_0.json" to breve,
            "Spotify Account Data/StreamingHistory_podcast_0.json" to "[]",
            "Spotify Extended Streaming History/Streaming_History_Audio_2025.json" to estesa,
            "Spotify Account Data/ReadMeFirst.pdf" to "x",
        )))
        assertEquals(listOf("90MIN", "Futura"), e.piaciuti.map { it.titolo })
        assertEquals("FLOP", e.album.single().titolo)
        val viaggio = e.playlist.single()
        assertEquals("Viaggio", viaggio.nome)
        assertEquals(listOf("Futura", "Quanno chiove"), viaggio.brani.map { it.titolo }) // il podcast no, il file locale sì
        assertEquals(listOf("Pino Daniele"), viaggio.brani[1].artisti)
        assertEquals("Nero a metà", viaggio.brani[1].album)
        // Cronologia: 90MIN sentito 2 volte (breve + estesa, sotto i 30 s non conta), poi BODY PARTS; il podcast no.
        assertEquals(listOf("90MIN" to 2, "BODY PARTS" to 1), e.piuAscoltati.map { it.brano.titolo to it.volte })
        assertEquals("spotify:track:aaa", e.piuAscoltati.first().brano.uri)
        // Brani da abbinare: una volta sola ciascuno.
        assertEquals(4, e.braniUnici().size)
    }

    // ------------------------------------------------------------ Abbinamento

    private fun yt(titolo: String, vararg artisti: String, durata: Int? = null, album: String? = null) =
        Brano(Fonte.YOUTUBE_MUSIC, titolo.hashCode().toString(), titolo, artisti.toList(), album, durata, null)

    @Test fun abbinamentoEsatto() {
        val a = Abbinatore.scegli(BranoSpotify("Futura", listOf("Lucio Dalla")), listOf(yt("Futura", "Lucio Dalla")))
        assertEquals(Esito.CERTO, a.esito)
    }

    @Test fun aggiunteDiSpotifyIgnorate() {
        val s = BranoSpotify("Comfortably Numb - Remastered 2011", listOf("Pink Floyd"), durataMs = 382_000)
        assertEquals("Comfortably Numb", Abbinatore.pulisci(s.titolo))
        val a = Abbinatore.scegli(s, listOf(yt("Comfortably Numb (2011 Remastered Version)", "Pink Floyd", durata = 383)))
        assertEquals(Esito.CERTO, a.esito)
    }

    @Test fun versioneDalVivoScartata() {
        val s = BranoSpotify("Il mio canto libero", listOf("Lucio Battisti"))
        val a = Abbinatore.scegli(s, listOf(yt("Il mio canto libero (Live)", "Lucio Battisti"), yt("Il mio canto libero", "Lucio Battisti")))
        assertEquals("Il mio canto libero", a.brano!!.titolo)
        assertEquals(Esito.CERTO, a.esito)
    }

    @Test fun durataMoltoDiversa() {
        val s = BranoSpotify("Futura", listOf("Lucio Dalla"), durataMs = 300_000)
        val a = Abbinatore.scegli(s, listOf(yt("Futura", "Lucio Dalla", durata = 120)))
        assertEquals(Esito.INCERTO, a.esito)
    }

    @Test fun artistaSbagliato() {
        val a = Abbinatore.scegli(BranoSpotify("Salmo 91", listOf("Pino Colizzi")), listOf(yt("90MIN", "Salmo")))
        assertEquals(Esito.NESSUNO, a.esito)
        assertNull(a.brano)
        assertEquals(Esito.NESSUNO, Abbinatore.scegli(BranoSpotify("x", listOf("y")), emptyList()).esito)
    }

    @Test fun artistaNelTitoloDelVideo() {
        val a = Abbinatore.scegli(BranoSpotify("BODY PARTS", listOf("Marracash")), listOf(yt("Marracash - BODY PARTS", "Marracash Official")))
        assertTrue(a.esito != Esito.NESSUNO)
    }

    @Test fun abbinamentoSuRisposteVere() {
        // Ricerca "ho paura di uscire salmo" salvata: il brano di Salmo deve essere scelto con certezza.
        val r = Json.parseToJsonElement(risorsa("/ricerca/ho_paura_di_uscire_salmo__brani.json")).jsonObject
        val brani = YouTubeMusic.righe(r).mapNotNull(YouTubeMusic::comeBrano)
        val a = Abbinatore.scegli(BranoSpotify("Ho paura di uscire", listOf("Salmo")), brani)
        assertEquals(Esito.CERTO, a.esito)
        assertTrue(a.brano!!.artisti.contains("Salmo"))
        // "90MIN" di Salmo dalla ricerca "90min".
        val r2 = Json.parseToJsonElement(risorsa("/ricerca/90min__brani.json")).jsonObject
        val b2 = Abbinatore.scegli(BranoSpotify("90MIN", listOf("Salmo")), YouTubeMusic.righe(r2).mapNotNull(YouTubeMusic::comeBrano))
        assertEquals(Esito.CERTO, b2.esito)
    }
}
