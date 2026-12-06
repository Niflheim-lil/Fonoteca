package it.fonoteca.importa

import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Priorita
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.spotify.Abbinatore
import it.fonoteca.sorgenti.spotify.AlbumSpotify
import it.fonoteca.sorgenti.spotify.BranoSpotify
import it.fonoteca.sorgenti.spotify.Embed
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

/** I brani e gli album di Spotify delle prove, gli stessi di ImportaSpotifyTest del telefono. */
fun spotifyDiProva(i: Int) = BranoSpotify("Brano di prova $i", listOf("Artista ${i % 37}"), "Disco ${i % 11}")
fun albumDiProva(k: Int) = AlbumSpotify("Album di prova $k", "Artista $k", "spotify:album:prova$k")

/** Il brano di YouTube Music (o di SoundCloud) che l'Abbinatore riconosce con certezza per [s]. */
fun trovatoPer(s: BranoSpotify, n: Int, fonte: Fonte = Fonte.YOUTUBE_MUSIC) = Brano(
    fonte, if (fonte == Fonte.SOUNDCLOUD) "https://soundcloud.com/prova/brano-$n" else "v$n", s.titolo, s.artisti, s.album, 200, null,
)

/**
 * Le ricerche finte delle prove: nessuna richiesta in rete. Ogni chiamata si annota con l'ora (virtuale) e la
 * precedenza che il vigile vedrebbe; [inCorso] e [massimoInsieme] contano le ricerche aperte nello stesso momento.
 */
class RicercheFinte(private val orologio: () -> Long) : RicercheImportazione {
    data class Chiamata(val sito: String, val testo: String, val ora: Long, val priorita: Priorita)

    var brani: suspend (String) -> List<Brano> = { emptyList() }
    var album: suspend (String) -> List<Album> = { emptyList() }
    var soundCloud: suspend (String) -> List<Brano> = { emptyList() }
    var link: (String, String) -> Embed.Contenuto = { _, _ -> error("Nessun link in questa prova") }

    val chiamate: MutableList<Chiamata> = Collections.synchronizedList(mutableListOf())
    private var inCorso = 0
    var massimoInsieme = 0
        private set

    fun di(sito: String) = chiamate.filter { it.sito == sito }

    private suspend fun <T> annota(sito: String, testo: String, risposta: suspend () -> T): T {
        chiamate += Chiamata(sito, testo, orologio(), Vigile.prioritaCorrente())
        synchronized(this) { inCorso++; massimoInsieme = maxOf(massimoInsieme, inCorso) }
        try {
            return risposta()
        } finally {
            synchronized(this) { inCorso-- }
        }
    }

    override suspend fun cercaBrani(testo: String) = annota("YouTube Music", testo) { brani(testo) }
    override suspend fun cercaAlbum(testo: String) = annota("Album", testo) { album(testo) }
    override suspend fun cercaSoundCloud(testo: String) = annota("SoundCloud", testo) { soundCloud(testo) }
    override suspend fun leggiLink(tipo: String, id: String) = annota("Spotify", "$tipo:$id") { link(tipo, id) }

    /** YouTube Music trova con certezza i brani di [trovati] (indice nella lista di Spotify) cercando "titolo artista". */
    fun ytmTrova(trovati: Map<Int, BranoSpotify>) {
        val perRicerca = trovati.entries.associate { (n, s) -> Abbinatore.ricerca(s) to trovatoPer(s, n) }
        brani = { listOfNotNull(perRicerca[it]) }
    }
}

/**
 * Uno zip "Dati dell'account" come quello di Spotify, scritto come in ImportaSpotifyTest del telefono: piaciuti e
 * album in YourLibrary.json, playlist in Playlist1.json, cronologia breve con l'ora di fine al minuto (UTC).
 */
fun zipDiProva(
    file: File, piaciuti: IntRange, playlist: Map<String, IntRange> = emptyMap(), album: IntRange = IntRange.EMPTY,
    ascolti: List<Pair<Int, Long>> = emptyList(),
): File {
    val formato = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val libreria = buildJsonObject {
        putJsonArray("tracks") {
            piaciuti.forEach { i -> val s = spotifyDiProva(i); addJsonObject { put("artist", s.artisti.first()); put("album", s.album); put("track", s.titolo); put("uri", "spotify:track:prova$i") } }
        }
        putJsonArray("albums") { album.forEach { k -> val a = albumDiProva(k); addJsonObject { put("artist", a.artista); put("album", a.titolo); put("uri", a.uri) } } }
    }
    val elenchi = buildJsonObject {
        putJsonArray("playlists") {
            playlist.forEach { (n, brani) ->
                addJsonObject {
                    put("name", n); put("lastModifiedDate", "2026-11-01")
                    putJsonArray("items") {
                        brani.forEach { i -> val s = spotifyDiProva(i); addJsonObject { putJsonObject("track") { put("trackName", s.titolo); put("artistName", s.artisti.first()); put("albumName", s.album); put("trackUri", "spotify:track:prova$i") } } }
                    }
                }
            }
        }
    }
    val cronologia = buildJsonArray {
        ascolti.forEach { (i, fine) -> val s = spotifyDiProva(i); addJsonObject { put("endTime", formato.format(Date(fine))); put("artistName", s.artisti.first()); put("trackName", s.titolo); put("msPlayed", 150_000) } }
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
