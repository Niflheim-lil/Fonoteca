package it.fonoteca.sorgenti

import kotlinx.serialization.json.*

/**
 * Lettura della ricerca SENZA filtri di YouTube Music e delle pagine di album e playlist.
 * Dalla ricerca mista arrivano: il risultato principale (scheda in cima), i suoi correlati, la correzione dei refusi
 * e una lista mista di brani, video, album, artisti e playlist.
 */
object RicercaMista {
    private fun testo(runs: JsonArray?): String = runs.orEmpty().joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }
    private fun runs(o: JsonObject?, vararg p: String): JsonArray? = o?.percorso(*p, "runs")?.jsonArray
    private fun idNav(o: JsonObject?): String? = o?.percorso("navigationEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content
    private fun videoNav(o: JsonObject?): String? = o?.percorso("navigationEndpoint", "watchEndpoint", "videoId")?.jsonPrimitive?.content

    private fun sezioni(r: JsonObject): JsonArray = r.percorso("contents", "tabbedSearchResultsRenderer", "tabs")?.jsonArray
        ?.firstOrNull()?.jsonObject?.percorso("tabRenderer", "content", "sectionListRenderer", "contents")?.jsonArray ?: JsonArray(emptyList())

    fun correzione(r: JsonObject): String? = sezioni(r).firstNotNullOfOrNull { s ->
        s.jsonObject.percorso("itemSectionRenderer", "contents")?.jsonArray?.firstNotNullOfOrNull {
            it.jsonObject["showingResultsForRenderer"]?.jsonObject?.let { c -> testo(runs(c, "correctedQuery")) }
        }
    }

    /** Il risultato principale (musicCardShelfRenderer) con i suoi correlati. */
    fun principale(r: JsonObject): Pair<Elemento?, List<Brano>> {
        val card = sezioni(r).firstNotNullOfOrNull { it.jsonObject["musicCardShelfRenderer"]?.jsonObject } ?: return null to emptyList()
        val runTitolo = runs(card, "title")?.firstOrNull()?.jsonObject
        val titolo = testo(runs(card, "title"))
        val sotto = runs(card, "subtitle").orEmpty().map { it.jsonObject }
        val pezzi = sotto.mapNotNull { it["text"]?.jsonPrimitive?.content }.filter { it.trim() != "•" }
        val tipo = pezzi.firstOrNull()
        val copertina = card.percorso("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")?.jsonArray
            ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content?.let(YouTubeMusic::copertinaGrande)
        val artisti = sotto.filter { idNav(it)?.startsWith("UC") == true }
        val id = idNav(runTitolo)
        val video = videoNav(runTitolo)
        val elemento: Elemento? = when {
            video != null -> Elemento.DiBrano(
                Brano(Fonte.YOUTUBE_MUSIC, video, titolo, artisti.mapNotNull { it["text"]?.jsonPrimitive?.content }.ifEmpty { listOfNotNull(pezzi.getOrNull(1)) },
                    album = null, durataSecondi = pezzi.lastOrNull()?.let(YouTubeMusic::durataInSecondi), copertina = copertina,
                    idArtisti = artisti.mapNotNull(::idNav)),
                video = tipo == "Video",
            )
            id == null -> null
            id.startsWith("MPREb") -> Elemento.DiAlbum(Album(id, titolo, artisti.firstOrNull()?.get("text")?.jsonPrimitive?.content,
                pezzi.lastOrNull()?.takeIf { it.matches(Regex("\\d{4}")) }, copertina, tipo, artisti.firstOrNull()?.let(::idNav)))
            id.startsWith("UC") && tipo != "Profilo" -> Elemento.DiArtista(Artista(id, titolo, copertina, pezzi.getOrNull(1)))
            id.startsWith("VL") || id.startsWith("PL") -> Elemento.DiPlaylist(PlaylistTrovata(id, titolo, pezzi.getOrNull(1), copertina, null))
            else -> null
        }
        val correlati = card["contents"]?.jsonArray.orEmpty().mapNotNull { c ->
            c.jsonObject["musicResponsiveListItemRenderer"]?.jsonObject?.let { voce(it) as? Elemento.DiBrano }?.brano
        }
        return elemento to correlati
    }

    /** Tutte le righe della ricerca mista, ciascuna come [Elemento] (profili, podcast ed episodi esclusi). */
    fun misti(r: JsonObject): List<Elemento> {
        val righe = mutableListOf<JsonObject>()
        sezioni(r).forEach { s ->
            val o = s.jsonObject
            o.percorso("itemSectionRenderer", "contents")?.jsonArray?.forEach { c -> c.jsonObject["musicResponsiveListItemRenderer"]?.jsonObject?.let(righe::add) }
            o.percorso("musicShelfRenderer", "contents")?.jsonArray?.forEach { c -> c.jsonObject["musicResponsiveListItemRenderer"]?.jsonObject?.let(righe::add) }
        }
        return righe.mapNotNull(::voce)
    }

    /** Una riga di elenco misto: il tipo è il primo pezzo della seconda colonna ("Brano", "Video", "Album"...). */
    fun voce(r: JsonObject): Elemento? {
        val col = r["flexColumns"]?.jsonArray.orEmpty().map { it.jsonObject.percorso("musicResponsiveListItemFlexColumnRenderer", "text", "runs")?.jsonArray }
        val dettagli = col.getOrNull(1).orEmpty().map { it.jsonObject }
        val tipo = dettagli.firstOrNull { idNav(it) == null && it["text"]?.jsonPrimitive?.content?.trim() != "•" }?.get("text")?.jsonPrimitive?.content
        val videoId = r.percorso("playlistItemData", "videoId")?.jsonPrimitive?.content
        if (videoId != null) {
            val b = YouTubeMusic.comeBrano(r) ?: return null
            // Nella ricerca mista il primo pezzo è il tipo, non l'artista: se l'artista non ha pagina lo si toglie.
            // Sotto la scheda di un artista le righe sono "Brano • 3:13": né il tipo né la durata sono l'artista.
            val pulito = if (b.idArtisti.isEmpty() && b.artisti.firstOrNull() == tipo) b.copy(artisti = dettagli.mapNotNull { it["text"]?.jsonPrimitive?.content }
                .filter { it.trim() != "•" && it != tipo && !it.trim().matches(Regex("\\d+:\\d{2}(:\\d{2})?")) }.take(1)) else b
            return Elemento.DiBrano(pulito, video = tipo == "Video")
        }
        val id = r.percorso("navigationEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content ?: return null
        return when {
            tipo in setOf("Profilo", "Podcast", "Episodio", "Puntata") -> null
            id.startsWith("MPREb") -> YouTubeMusic.comeAlbum(r)?.let(Elemento::DiAlbum)
            id.startsWith("UC") -> YouTubeMusic.comeArtista(r)?.let(Elemento::DiArtista)
            id.startsWith("VL") || id.startsWith("PL") -> YouTubeMusic.comePlaylist(r)?.let { p ->
                // Nella ricerca mista il primo pezzo è "Playlist": l'autore è il secondo.
                Elemento.DiPlaylist(p.copy(autore = dettagli.mapNotNull { it["text"]?.jsonPrimitive?.content }.filter { it.trim() != "•" }.getOrNull(1) ?: p.autore))
            }
            else -> null
        }
    }

    /**
     * I brani di una pagina album o playlist (browse). Negli album la colonna artista è spesso vuota:
     * si usa l'artista dell'album, passato da chi chiama.
     */
    fun braniPagina(r: JsonObject, artistaPredefinito: String? = null, album: Album? = null): List<Brano> {
        val righe = mutableListOf<JsonObject>()
        fun cerca(o: JsonElement) {
            when (o) {
                is JsonObject -> o["musicResponsiveListItemRenderer"]?.jsonObject?.let { righe += it } ?: o.values.forEach(::cerca)
                is JsonArray -> o.forEach(::cerca)
                else -> {}
            }
        }
        cerca(r.percorso("contents") ?: return emptyList())
        return righe.mapNotNull { riga ->
            val videoId = riga.percorso("playlistItemData", "videoId")?.jsonPrimitive?.content ?: return@mapNotNull null
            val col = riga["flexColumns"]?.jsonArray.orEmpty().map { it.jsonObject.percorso("musicResponsiveListItemFlexColumnRenderer", "text", "runs")?.jsonArray }
            val titolo = testo(col.getOrNull(0)).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val runArtisti = col.getOrNull(1).orEmpty().map { it.jsonObject }.filter { idNav(it)?.startsWith("UC") == true }
            val runAlbum = col.getOrNull(2).orEmpty().map { it.jsonObject }.firstOrNull { idNav(it)?.startsWith("MPREb") == true }
            val durata = riga["fixedColumns"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.percorso("musicResponsiveListItemFixedColumnRenderer", "text", "runs")?.jsonArray?.let(::testo)?.let(YouTubeMusic::durataInSecondi)
            val copertina = riga.percorso("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content?.let(YouTubeMusic::copertinaGrande) ?: album?.copertina
            Brano(
                Fonte.YOUTUBE_MUSIC, videoId, titolo,
                artisti = runArtisti.mapNotNull { it["text"]?.jsonPrimitive?.content }.ifEmpty { listOfNotNull(artistaPredefinito ?: album?.artista) },
                album = runAlbum?.get("text")?.jsonPrimitive?.content ?: album?.titolo, durataSecondi = durata, copertina = copertina,
                idArtisti = runArtisti.mapNotNull(::idNav).ifEmpty { listOfNotNull(album?.idArtista) },
                albumId = runAlbum?.let(::idNav) ?: album?.id,
            )
        }
    }
}
