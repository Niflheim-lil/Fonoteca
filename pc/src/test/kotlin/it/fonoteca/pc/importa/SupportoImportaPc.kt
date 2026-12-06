package it.fonoteca.pc.importa

import it.fonoteca.importa.RicercheImportazione
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.spotify.Abbinatore
import it.fonoteca.sorgenti.spotify.AlbumSpotify
import it.fonoteca.sorgenti.spotify.BranoSpotify
import it.fonoteca.sorgenti.spotify.Embed
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** I brani di Spotify delle prove del PC: titoli e artisti diversi, come quelli delle prove del comune. */
fun branoSpotify(i: Int) = BranoSpotify("Brano di prova $i", listOf("Artista ${i % 7}"), "Disco ${i % 3}")

/** Il brano di YouTube Music che l'Abbinatore riconosce con certezza per [s]. */
fun trovatoPer(s: BranoSpotify, n: Int) = Brano(Fonte.YOUTUBE_MUSIC, "v$n", s.titolo, s.artisti, s.album, 200, null)

/**
 * Le ricerche finte: nessuna richiesta in rete. YouTube Music trova con certezza ogni brano di [brani] cercando
 * "titolo artista", e gli album di [album]; [ferma] dice quale ricerca (contando da 1) non risponde più, come una
 * rete che si blocca a metà. [link] è la pagina di un link di Spotify.
 */
class RicercheProva(
    brani: List<BranoSpotify> = emptyList(),
    private val album: List<Album> = emptyList(),
    private val ferma: (Int) -> Boolean = { false },
    var link: Embed.Contenuto? = null,
) : RicercheImportazione {
    private val perRicerca = brani.withIndex().associate { (n, s) -> Abbinatore.ricerca(s) to trovatoPer(s, n) }
    val cercati: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override suspend fun cercaBrani(testo: String): List<Brano> {
        val n = synchronized(cercati) { cercati += testo; cercati.size }
        if (ferma(n)) awaitCancellation()
        return listOfNotNull(perRicerca[testo])
    }

    override suspend fun cercaAlbum(testo: String): List<Album> {
        cercati += testo
        return album.filter { testo.startsWith(it.titolo) }
    }

    override suspend fun cercaSoundCloud(testo: String): List<Brano> = emptyList()

    override suspend fun leggiLink(tipo: String, id: String) = requireNotNull(link) { "Nessun link in questa prova" }
}

/**
 * Uno zip "Dati dell'account" piccolo come quello di Spotify: piaciuti e album in YourLibrary.json, playlist in
 * Playlist1.json, cronologia breve con l'ora di fine al minuto (UTC) e 150 s ascoltati.
 */
fun zipSpotify(
    file: File, piaciuti: List<BranoSpotify>, playlist: Map<String, List<BranoSpotify>> = emptyMap(),
    album: List<AlbumSpotify> = emptyList(), ascolti: List<Pair<BranoSpotify, Long>> = emptyList(),
): File {
    val formato = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val libreria = buildJsonObject {
        putJsonArray("tracks") {
            piaciuti.forEach { s -> addJsonObject { put("artist", s.artisti.first()); put("album", s.album); put("track", s.titolo); put("uri", "spotify:track:${s.titolo.hashCode()}") } }
        }
        putJsonArray("albums") { album.forEach { a -> addJsonObject { put("artist", a.artista); put("album", a.titolo); put("uri", a.uri) } } }
    }
    val elenchi = buildJsonObject {
        putJsonArray("playlists") {
            playlist.forEach { (nome, brani) ->
                addJsonObject {
                    put("name", nome); put("lastModifiedDate", "2026-11-01")
                    putJsonArray("items") {
                        brani.forEach { s -> addJsonObject { putJsonObject("track") { put("trackName", s.titolo); put("artistName", s.artisti.first()); put("albumName", s.album); put("trackUri", "spotify:track:${s.titolo.hashCode()}") } } }
                    }
                }
            }
        }
    }
    val cronologia = buildJsonArray {
        ascolti.forEach { (s, fine) -> addJsonObject { put("endTime", formato.format(Date(fine))); put("artistName", s.artisti.first()); put("trackName", s.titolo); put("msPlayed", 150_000) } }
    }
    file.parentFile?.mkdirs()
    ZipOutputStream(file.outputStream()).use { z ->
        fun voce(n: String, t: String) { z.putNextEntry(ZipEntry("Spotify Account Data/$n")); z.write(t.toByteArray()); z.closeEntry() }
        voce("YourLibrary.json", libreria.toString())
        voce("Playlist1.json", elenchi.toString())
        voce("StreamingHistory_music_0.json", cronologia.toString())
    }
    return file
}
