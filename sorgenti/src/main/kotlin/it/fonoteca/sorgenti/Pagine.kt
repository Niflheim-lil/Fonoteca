package it.fonoteca.sorgenti

import kotlinx.serialization.json.*

data class PaginaArtista(
    val artista: Artista,
    val descrizione: String?,
    val braniTop: List<Brano>,
    val album: List<Album>,
    val singoli: List<Album>,
    val simili: List<Artista>,
    val playlist: List<PlaylistTrovata>,
    /** La lista di tutti i brani dell'artista ("Brani più ascoltati" → Mostra tutto, una playlist VL...), se c'è. */
    val idTuttiIBrani: String? = null,
)

data class PaginaAlbum(val album: Album, val brani: List<Brano>, val dettagli: String?)

/** Lettura delle pagine artista e album e della radio di un brano (InnerTube, compito 8). */
object Pagine {
    private fun testo(runs: JsonArray?): String = runs.orEmpty().joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
    private fun runs(o: JsonObject?, vararg p: String): JsonArray? = o?.percorso(*p, "runs")?.jsonArray
    private fun idNav(o: JsonObject?): String? = o?.percorso("navigationEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content
    private fun miniatura(o: JsonObject?): String? = o?.percorso("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")?.jsonArray
        ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content?.let(YouTubeMusic::copertinaGrande)

    fun artista(r: JsonObject, id: String): PaginaArtista {
        val h = r.percorso("header", "musicImmersiveHeaderRenderer")?.jsonObject ?: r.percorso("header", "musicVisualHeaderRenderer")?.jsonObject
        val nome = testo(runs(h, "title"))
        val copertina = h?.percorso("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")?.jsonArray
            ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content
        val artista = Artista(id, nome, copertina)
        val sezioni = r.percorso("contents", "singleColumnBrowseResultsRenderer", "tabs")?.jsonArray?.firstOrNull()?.jsonObject
            ?.percorso("tabRenderer", "content", "sectionListRenderer", "contents")?.jsonArray.orEmpty().map { it.jsonObject }
        var braniTop = emptyList<Brano>(); var tuttiIBrani: String? = null; val album = mutableListOf<Album>(); val singoli = mutableListOf<Album>()
        val simili = mutableListOf<Artista>(); val playlist = mutableListOf<PlaylistTrovata>()
        for (s in sezioni) {
            s["musicShelfRenderer"]?.jsonObject?.let { sh ->
                braniTop = sh["contents"]?.jsonArray.orEmpty().mapNotNull { c ->
                    c.jsonObject["musicResponsiveListItemRenderer"]?.jsonObject?.let(YouTubeMusic::comeBrano)
                }.map { b -> if (b.artisti.isEmpty() || b.artisti.first().any(Char::isDigit) && b.idArtisti.isEmpty()) b.copy(artisti = listOf(nome), idArtisti = listOf(id)) else b }
                tuttiIBrani = sh.percorso("bottomEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content
            }
            val car = s["musicCarouselShelfRenderer"]?.jsonObject ?: continue
            val titolo = testo(car.percorso("header", "musicCarouselShelfBasicHeaderRenderer", "title", "runs")?.jsonArray).lowercase()
            val voci = car["contents"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject["musicTwoRowItemRenderer"]?.jsonObject }
            for (v in voci) {
                val vid = idNav(v.percorso("title", "runs")?.jsonArray?.firstOrNull()?.jsonObject) ?: idNav(v) ?: continue
                val t = testo(runs(v, "title")); val sotto = testo(runs(v, "subtitle"))
                val cop = v.percorso("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails")?.jsonArray
                    ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content?.let(YouTubeMusic::copertinaGrande)
                when {
                    vid.startsWith("MPREb") -> {
                        val anno = Regex("\\d{4}").findAll(sotto).lastOrNull()?.value
                        val a = Album(vid, t, nome, anno, cop, if (titolo.startsWith("singol")) "Singolo" else "Album", id)
                        if (titolo.startsWith("singol")) singoli += a else album += a
                    }
                    vid.startsWith("UC") -> simili += Artista(vid, t, cop, sotto.takeIf { it.isNotBlank() })
                    vid.startsWith("VL") || vid.startsWith("PL") -> playlist += PlaylistTrovata(vid, t, sotto.takeIf { it.isNotBlank() }, cop, null)
                }
            }
        }
        val descrizione = sezioni.firstNotNullOfOrNull { it["musicDescriptionShelfRenderer"]?.jsonObject }?.let { testo(runs(it, "description")) }
            ?: testo(runs(h, "description")).takeIf { it.isNotBlank() }
        return PaginaArtista(artista, descrizione, braniTop, album, singoli, simili, playlist, tuttiIBrani)
    }

    fun album(r: JsonObject, id: String): PaginaAlbum {
        val h = r.percorso("contents", "twoColumnBrowseResultsRenderer", "tabs")?.jsonArray?.firstOrNull()?.jsonObject
            ?.percorso("tabRenderer", "content", "sectionListRenderer", "contents")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("musicResponsiveHeaderRenderer")?.jsonObject
        val strap = h?.percorso("straplineTextOne", "runs")?.jsonArray?.firstOrNull()?.jsonObject
        val sotto = testo(runs(h, "subtitle"))
        val album = Album(
            id = id, titolo = testo(runs(h, "title")), artista = testo(runs(h, "straplineTextOne")).ifBlank { null },
            anno = Regex("\\d{4}").find(sotto)?.value, copertina = miniatura(h), tipo = sotto.substringBefore(" •").ifBlank { null },
            idArtista = idNav(strap),
        )
        return PaginaAlbum(album, RicercaMista.braniPagina(r, album = album), testo(runs(h, "secondSubtitle")).ifBlank { null })
    }

    /** La radio di un brano: brani simili (endpoint "next", playlist RDAMVM...). Il primo è il brano stesso. */
    fun radio(r: JsonObject): List<Brano> {
        val voci = mutableListOf<JsonObject>()
        fun cerca(o: JsonElement) {
            when (o) {
                is JsonObject -> o["playlistPanelVideoRenderer"]?.jsonObject?.let { voci += it } ?: o.values.forEach(::cerca)
                is JsonArray -> o.forEach(::cerca)
                else -> {}
            }
        }
        cerca(r)
        return voci.mapNotNull { v ->
            val id = v["videoId"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val by = v.percorso("longBylineText", "runs")?.jsonArray.orEmpty().map { it.jsonObject }
            val artisti = by.filter { idNav(it)?.startsWith("UC") == true }
            val album = by.firstOrNull { idNav(it)?.startsWith("MPREb") == true }
            val cop = v.percorso("thumbnail", "thumbnails")?.jsonArray?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content
            Brano(
                Fonte.YOUTUBE_MUSIC, id, testo(runs(v, "title")),
                artisti.mapNotNull { it["text"]?.jsonPrimitive?.content }.ifEmpty { listOfNotNull(by.firstOrNull()?.get("text")?.jsonPrimitive?.content) },
                album?.get("text")?.jsonPrimitive?.content, testo(runs(v, "lengthText")).let(YouTubeMusic::durataInSecondi),
                cop?.let(YouTubeMusic::copertinaGrande), artisti.mapNotNull(::idNav), album?.let(::idNav),
            )
        }.distinctBy { it.id }
    }
}
