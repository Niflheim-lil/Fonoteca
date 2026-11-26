package it.fonoteca.sorgenti

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** Una fila della home di YouTube Music: brani, album, playlist o artisti con un titolo. */
@Serializable
data class Scaffale(
    val titolo: String,
    val brani: List<Brano> = emptyList(),
    val album: List<Album> = emptyList(),
    val playlist: List<PlaylistTrovata> = emptyList(),
    val artisti: List<Artista> = emptyList(),
)

/** Home e Novità di YouTube Music (compiti 28-29), senza account. */
object HomeYtm {
    private fun testo(runs: JsonArray?): String = runs.orEmpty().joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
    private fun idNav(o: JsonObject?): String? = o?.percorso("navigationEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content

    /** Un elemento a due righe (copertina, titolo, sottotitolo) → album, playlist o artista. */
    fun dueRighe(v: JsonObject): Any? {
        val runTitolo = v.percorso("title", "runs")?.jsonArray?.firstOrNull()?.jsonObject
        val id = idNav(runTitolo) ?: idNav(v) ?: return null
        val titolo = testo(v.percorso("title", "runs")?.jsonArray)
        val sotto = v.percorso("subtitle", "runs")?.jsonArray.orEmpty().map { it.jsonObject }
        val pezzi = sotto.mapNotNull { it["text"]?.jsonPrimitive?.content }.filter { it.trim() != "•" }
        val artista = sotto.firstOrNull { idNav(it)?.startsWith("UC") == true }
        val cop = v.percorso("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails")?.jsonArray
            ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content?.let(YouTubeMusic::copertinaGrande)
        return when {
            id.startsWith("MPREb") -> Album(id, titolo, artista?.get("text")?.jsonPrimitive?.content ?: pezzi.getOrNull(1),
                pezzi.lastOrNull()?.takeIf { it.matches(Regex("\\d{4}")) }, cop, pezzi.firstOrNull(), artista?.let(::idNav))
            id.startsWith("VL") || id.startsWith("PL") || id.startsWith("RD") -> PlaylistTrovata(id, titolo, pezzi.drop(1).firstOrNull(), cop, null)
            id.startsWith("UC") -> Artista(id, titolo, cop, pezzi.firstOrNull())
            else -> null
        }
    }

    private fun scaffale(titolo: String, voci: List<JsonObject>): Scaffale {
        val brani = mutableListOf<Brano>(); val album = mutableListOf<Album>(); val pl = mutableListOf<PlaylistTrovata>(); val ar = mutableListOf<Artista>()
        for (v in voci) {
            v["musicResponsiveListItemRenderer"]?.jsonObject?.let(YouTubeMusic::comeBrano)?.let(brani::add)
            v["musicTwoRowItemRenderer"]?.jsonObject?.let(::dueRighe)?.let { when (it) { is Album -> album += it; is PlaylistTrovata -> pl += it; is Artista -> ar += it } }
        }
        return Scaffale(titolo, brani, album, pl, ar)
    }

    fun home(r: JsonObject): List<Scaffale> {
        val sezioni = r.percorso("contents", "singleColumnBrowseResultsRenderer", "tabs")?.jsonArray?.firstOrNull()?.jsonObject
            ?.percorso("tabRenderer", "content", "sectionListRenderer", "contents")?.jsonArray.orEmpty().map { it.jsonObject }
        return sezioni.mapNotNull { s ->
            val c = s["musicCarouselShelfRenderer"]?.jsonObject ?: return@mapNotNull null
            val titolo = testo(c.percorso("header", "musicCarouselShelfBasicHeaderRenderer", "title", "runs")?.jsonArray)
            scaffale(titolo, c["contents"]?.jsonArray.orEmpty().map { it.jsonObject })
        }.filter { it.brani.isNotEmpty() || it.album.isNotEmpty() || it.playlist.isNotEmpty() }
    }

    /** Nuove uscite: album e singoli (FEmusic_new_releases_albums). */
    fun novita(r: JsonObject): List<Album> {
        val griglia = r.percorso("contents", "singleColumnBrowseResultsRenderer", "tabs")?.jsonArray?.firstOrNull()?.jsonObject
            ?.percorso("tabRenderer", "content", "sectionListRenderer", "contents")?.jsonArray?.firstOrNull()?.jsonObject
            ?.percorso("gridRenderer", "items")?.jsonArray.orEmpty()
        return griglia.mapNotNull { it.jsonObject["musicTwoRowItemRenderer"]?.jsonObject?.let(::dueRighe) as? Album }
    }
}
