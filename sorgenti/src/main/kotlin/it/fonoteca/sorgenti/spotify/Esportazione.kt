package it.fonoteca.sorgenti.spotify

import it.fonoteca.sorgenti.Rilevanza
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.InputStream
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

/** Un brano come lo descrive Spotify (nell'esportazione o in un link). */
@Serializable
data class BranoSpotify(
    val titolo: String,
    val artisti: List<String>,
    val album: String? = null,
    val durataMs: Long? = null,
    /** "spotify:track:..." quando c'è. */
    val uri: String? = null,
) {
    /**
     * Chiave per non abbinare due volte lo stesso brano: titolo e artista normalizzati (non l'uri, che manca nella
     * cronologia breve e cambia tra edizioni dello stesso brano).
     */
    val chiave: String get() = "${Rilevanza.normalizza(titolo)}|${Rilevanza.normalizza(artisti.firstOrNull().orEmpty())}"
}

data class PlaylistSpotify(val nome: String, val brani: List<BranoSpotify>, val uri: String? = null, val copertina: String? = null, val autore: String? = null)
data class AlbumSpotify(val titolo: String, val artista: String, val uri: String? = null)

/** Un brano della cronologia: quante volte è stato sentito davvero (almeno 30 s) e quando. */
data class AscoltatoSpotify(val brano: BranoSpotify, val ascolti: List<Pair<Long, Long>>) {
    val volte get() = ascolti.size
}

data class EsportazioneSpotify(
    val piaciuti: List<BranoSpotify>,
    val playlist: List<PlaylistSpotify>,
    val album: List<AlbumSpotify>,
    /** I più ascoltati della cronologia, dal più sentito (solo i primi [Esportazione.MASSIMO_ASCOLTATI]). */
    val piuAscoltati: List<AscoltatoSpotify>,
) {
    /** Tutti i brani da abbinare, una volta sola ciascuno. */
    fun braniUnici(): List<BranoSpotify> = (piaciuti + playlist.flatMap { it.brani } + piuAscoltati.map { it.brano }).distinctBy { it.chiave }
}

/**
 * Lettura dello zip "Dati dell'account" che Spotify manda per email (compito 20): YourLibrary.json (piaciuti e album),
 * Playlist1.json... (playlist), StreamingHistory_music_0.json... o Streaming_History_Audio_*.json (cronologia estesa).
 * La cronologia può pesare decine di MB: si legge a flusso, un ascolto alla volta.
 */
object Esportazione {
    const val MASSIMO_ASCOLTATI = 300
    private const val MINIMO_MS = 30_000L
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val formatoBreve = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun leggi(zip: InputStream): EsportazioneSpotify {
        val piaciuti = mutableListOf<BranoSpotify>()
        val playlist = mutableListOf<PlaylistSpotify>()
        val album = mutableListOf<AlbumSpotify>()
        val cronologia = HashMap<String, Pair<BranoSpotify, MutableList<Pair<Long, Long>>>>()

        ZipInputStream(zip).use { z ->
            while (true) {
                val voce = z.nextEntry ?: break
                val nome = voce.name.substringAfterLast('/')
                if (voce.isDirectory || !nome.endsWith(".json")) continue
                when {
                    nome == "YourLibrary.json" -> libreria(z.readBytes().decodeToString(), piaciuti, album)
                    nome.startsWith("Playlist") -> playlist += leggiPlaylist(z.readBytes().decodeToString())
                    nome.startsWith("StreamingHistory") && !nome.contains("podcast", true) && !nome.contains("video", true) ->
                        cronologiaBreve(z, cronologia)
                    nome.startsWith("Streaming_History_Audio") -> cronologiaEstesa(z, cronologia)
                }
            }
        }
        val piu = cronologia.values.filter { it.second.isNotEmpty() }
            .sortedByDescending { it.second.size }
            .take(MASSIMO_ASCOLTATI)
            .map { (b, l) -> AscoltatoSpotify(b, l.sortedBy { it.first }) }
        return EsportazioneSpotify(piaciuti.distinctBy { it.chiave }, playlist, album.distinctBy { it.titolo + "|" + it.artista }, piu)
    }

    // ------------------------------------------------------------ YourLibrary.json

    internal fun libreria(testo: String, piaciuti: MutableList<BranoSpotify>, album: MutableList<AlbumSpotify>) {
        val d = json.parseToJsonElement(testo).jsonObject
        d["tracks"]?.jsonArray?.forEach { t ->
            val o = t.jsonObject
            val titolo = o.stringa("track") ?: return@forEach
            piaciuti += BranoSpotify(titolo, artisti(o.stringa("artist")), o.stringa("album"), null, o.stringa("uri"))
        }
        d["albums"]?.jsonArray?.forEach { a ->
            val o = a.jsonObject
            album += AlbumSpotify(o.stringa("album") ?: return@forEach, o.stringa("artist").orEmpty(), o.stringa("uri"))
        }
    }

    // ------------------------------------------------------------ Playlist1.json, Playlist2.json...

    internal fun leggiPlaylist(testo: String): List<PlaylistSpotify> {
        val d = json.parseToJsonElement(testo).jsonObject
        return d["playlists"]?.jsonArray.orEmpty().mapNotNull { p ->
            val o = p.jsonObject
            val nome = o.stringa("name") ?: return@mapNotNull null
            val brani = o["items"]?.jsonArray.orEmpty().mapNotNull { i ->
                val voce = i.jsonObject
                val t = voce["track"] as? JsonObject
                when {
                    t != null -> BranoSpotify(
                        t.stringa("trackName") ?: return@mapNotNull null, artisti(t.stringa("artistName")),
                        t.stringa("albumName"), null, t.stringa("trackUri"),
                    )
                    voce["localTrack"] is JsonObject -> locale((voce["localTrack"] as JsonObject).stringa("uri"))
                    else -> null // episodi di podcast e audiolibri: non sono musica
                }
            }
            PlaylistSpotify(nome, brani)
        }
    }

    /** "spotify:local:Artista:Album:Titolo:durata" (file caricati a mano su Spotify). */
    internal fun locale(uri: String?): BranoSpotify? {
        val p = uri?.removePrefix("spotify:local:")?.split(':') ?: return null
        if (p.size < 3) return null
        fun d(s: String) = URLDecoder.decode(s, "UTF-8").trim()
        val titolo = d(p[2]).ifBlank { return null }
        return BranoSpotify(titolo, artisti(d(p[0])), d(p[1]).ifBlank { null }, p.getOrNull(3)?.toLongOrNull()?.times(1000))
    }

    // ------------------------------------------------------------ Cronologia

    /** StreamingHistory_music_0.json: [{"endTime":"2024-01-31 20:15","artistName":...,"trackName":...,"msPlayed":...}] */
    @OptIn(ExperimentalSerializationApi::class)
    private fun cronologiaBreve(z: InputStream, c: HashMap<String, Pair<BranoSpotify, MutableList<Pair<Long, Long>>>>) {
        json.decodeToSequence(NonChiudere(z), JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED).forEach { e ->
            val o = e as? JsonObject ?: return@forEach
            val titolo = o.stringa("trackName") ?: return@forEach
            val ms = o["msPlayed"]?.jsonPrimitive?.longOrNull ?: return@forEach
            val fine = runCatching { LocalDateTime.parse(o.stringa("endTime"), formatoBreve).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull() ?: return@forEach
            aggiungi(c, BranoSpotify(titolo, artisti(o.stringa("artistName"))), fine, ms)
        }
    }

    /** Streaming_History_Audio_2023.json: [{"ts":"2023-05-01T10:00:00Z","ms_played":...,"master_metadata_track_name":...}] */
    @OptIn(ExperimentalSerializationApi::class)
    private fun cronologiaEstesa(z: InputStream, c: HashMap<String, Pair<BranoSpotify, MutableList<Pair<Long, Long>>>>) {
        json.decodeToSequence(NonChiudere(z), JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED).forEach { e ->
            val o = e as? JsonObject ?: return@forEach
            val titolo = o.stringa("master_metadata_track_name") ?: return@forEach // null = podcast
            val ms = o["ms_played"]?.jsonPrimitive?.longOrNull ?: return@forEach
            val fine = runCatching { Instant.parse(o.stringa("ts")).toEpochMilli() }.getOrNull() ?: return@forEach
            aggiungi(c, BranoSpotify(titolo, artisti(o.stringa("master_metadata_album_artist_name")),
                o.stringa("master_metadata_album_album_name"), null, o.stringa("spotify_track_uri")), fine, ms)
        }
    }

    private fun aggiungi(c: HashMap<String, Pair<BranoSpotify, MutableList<Pair<Long, Long>>>>, b: BranoSpotify, fine: Long, ms: Long) {
        // La chiave è titolo + artista: la cronologia breve non ha l'uri, quella estesa sì; così si sommano.
        val k = "${Rilevanza.normalizza(b.titolo)}|${Rilevanza.normalizza(b.artisti.firstOrNull().orEmpty())}"
        val voce = c.getOrPut(k) { b to mutableListOf() }
        if (b.uri != null && voce.first.uri == null) c[k] = b to voce.second
        if (ms >= MINIMO_MS) voce.second += fine to ms
    }

    /** Il nome dell'artista come lo scrive Spotify nell'esportazione è uno solo (il principale). */
    private fun artisti(s: String?): List<String> = listOfNotNull(s?.trim()?.takeIf { it.isNotEmpty() })

    private fun JsonObject.stringa(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    /** Il lettore JSON chiude il flusso alla fine: qui non deve, perché lo zip continua con il file successivo. */
    private class NonChiudere(private val dentro: InputStream) : java.io.FilterInputStream(dentro) { override fun close() {} }
}
