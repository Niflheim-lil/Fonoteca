package it.fonoteca.sorgenti

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Client minimo per l'API interna di YouTube Music (InnerTube, client WEB_REMIX). Senza account funziona tutto;
 * con l'account collegato (compito 18) le richieste portano i cookie e la firma SAPISIDHASH, e si aprono libreria,
 * piaciuti, cronologia e il "mi piace". [conAccount] = false per i lavori in blocco (importazione): mai migliaia di
 * richieste a nome dell'account.
 */
class YouTubeMusic(private val lingua: String = "it", private val paese: String = "IT", private val conAccount: Boolean = true) {

    private val versioneClient =
        "1." + LocalDate.now().minusDays(1).format(DateTimeFormatter.BASIC_ISO_DATE) + ".01.00"

    /** Filtri della ricerca (parametri "params" come in ytmusicapi). Niente profili utente: scelta di Claudio. */
    enum class Filtro(val params: String) {
        BRANI("EgWKAQIIAWoMEA4QChADEAQQCRAF"),
        ALBUM("EgWKAQIYAWoMEA4QChADEAQQCRAF"),
        ARTISTI("EgWKAQIgAWoMEA4QChADEAQQCRAF"),
        PLAYLIST("EgWKAQIoAWoMEA4QChADEAQQCRAF"),
    }

    /** Le quattro ricerche partono insieme: il tempo totale è quello della più lenta. Un tipo che fallisce resta vuoto. */
    suspend fun cercaTutto(testo: String): RisultatiRicerca = coroutineScope {
        val mista = async(Dispatchers.IO) { runCatching { cerca(testo, null) } }
        val b = async(Dispatchers.IO) { runCatching { cercaBrani(testo) } }
        val al = async(Dispatchers.IO) { runCatching { cercaAlbum(testo) } }
        val ar = async(Dispatchers.IO) { runCatching { cercaArtisti(testo) } }
        val pl = async(Dispatchers.IO) { runCatching { cercaPlaylist(testo) } }
        val tutti = listOf(mista.await(), b.await(), al.await(), ar.await(), pl.await())
        // Se falliscono tutte è un problema di rete: lo si dice. Se ne fallisce una sola, si mostra il resto.
        if (tutti.all { it.isFailure }) throw SorgenteException("Ricerca non riuscita", tutti.first().exceptionOrNull())
        componi(mista.await().getOrNull(), b.await().getOrDefault(emptyList()), al.await().getOrDefault(emptyList()),
            ar.await().getOrDefault(emptyList()), pl.await().getOrDefault(emptyList()))
    }

    /** I brani di un album (browseId MPREb...). */
    fun braniAlbum(album: Album): List<Brano> =
        RicercaMista.braniPagina(chiama("browse", buildJsonObject { put("browseId", album.id) }), album = album)

    fun home(): List<Scaffale> = HomeYtm.home(chiama("browse", buildJsonObject { put("browseId", "FEmusic_home") }))
    fun novita(): List<Album> = HomeYtm.novita(chiama("browse", buildJsonObject { put("browseId", "FEmusic_new_releases_albums") }))

    fun paginaArtista(id: String): PaginaArtista = Pagine.artista(chiama("browse", buildJsonObject { put("browseId", id) }), id)
    fun paginaAlbum(id: String): PaginaAlbum = Pagine.album(chiama("browse", buildJsonObject { put("browseId", id) }), id)

    /** Brani simili a [videoId], per continuare quando la coda finisce. */
    fun radio(videoId: String): List<Brano> = Pagine.radio(chiama("next", buildJsonObject {
        put("videoId", videoId); put("playlistId", "RDAMVM$videoId"); put("isAudioOnly", true)
    }))

    /** I brani di una playlist (browseId VL...). */
    fun braniPlaylist(id: String): List<Brano> =
        RicercaMista.braniPagina(chiama("browse", buildJsonObject { put("browseId", if (id.startsWith("VL")) id else "VL$id") }))

    fun cerca(testo: String): RisultatiRicerca = RisultatiRicerca(
        brani = cercaBrani(testo), album = cercaAlbum(testo), artisti = cercaArtisti(testo), playlist = cercaPlaylist(testo),
    )

    fun cercaBrani(testo: String): List<Brano> = righe(cerca(testo, Filtro.BRANI)).mapNotNull(::comeBrano)
    fun cercaAlbum(testo: String): List<Album> = righe(cerca(testo, Filtro.ALBUM)).mapNotNull(::comeAlbum)
    fun cercaArtisti(testo: String): List<Artista> = righe(cerca(testo, Filtro.ARTISTI)).mapNotNull(::comeArtista)
    fun cercaPlaylist(testo: String): List<PlaylistTrovata> = righe(cerca(testo, Filtro.PLAYLIST)).mapNotNull(::comePlaylist)

    private fun cerca(testo: String, filtro: Filtro?): JsonObject =
        chiama("search", buildJsonObject { put("query", testo); filtro?.let { put("params", it.params) } })

    // ---------------------------------------------------------------- Account (compiti 18-19)

    /** Nome dell'account collegato, o null se i cookie non valgono. */
    fun nomeAccount(): String? = AccountYtm.nome(chiama("account/account_menu", buildJsonObject { }, obbligoAccount = true))

    /** Le playlist della libreria dell'account (comprese "Brani che ti piacciono" e quelle salvate). */
    fun playlistAccount(): List<PlaylistTrovata> =
        AccountYtm.griglia(chiama("browse", buildJsonObject { put("browseId", "FEmusic_liked_playlists") }, obbligoAccount = true))
            .filterIsInstance<PlaylistTrovata>()

    /** I brani con il "mi piace" su YouTube Music. */
    fun piaciutiAccount(): List<Brano> =
        RicercaMista.braniPagina(chiama("browse", buildJsonObject { put("browseId", "VLLM") }, obbligoAccount = true))

    /** La cronologia di YouTube Music (anche quella ascoltata da altri dispositivi). */
    fun cronologiaAccount(): List<Brano> =
        RicercaMista.braniPagina(chiama("browse", buildJsonObject { put("browseId", "FEmusic_history") }, obbligoAccount = true))

    /** Il cuore di Fonoteca si riflette su music.youtube.com. */
    fun mettiMiPiace(videoId: String, piace: Boolean) {
        chiama(if (piace) "like/like" else "like/removelike", buildJsonObject { putJsonObject("target") { put("videoId", videoId) } }, obbligoAccount = true)
    }

    private fun chiama(endpoint: String, extra: JsonObject, obbligoAccount: Boolean = false): JsonObject {
        val cookie = if (conAccount) AccountYtm.cookie?.invoke() else null
        if (obbligoAccount && cookie == null) throw SorgenteException("Account di YouTube Music non collegato")
        try {
            return chiamaVera(endpoint, extra, cookie)
        } catch (e: SorgenteException) {
            // Cookie scaduti o revocati: si avvisa (l'app propone di ricollegare) e si riprova senza account.
            if (cookie != null && e.message?.contains("risposto 401") == true) {
                AccountYtm.alRifiuto?.invoke()
                if (!obbligoAccount) return chiamaVera(endpoint, extra, null)
            }
            throw e
        }
    }

    private fun chiamaVera(endpoint: String, extra: JsonObject, cookie: String?): JsonObject {
        val corpo = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX"); put("clientVersion", versioneClient)
                    put("hl", lingua); put("gl", paese)
                }
            }
            extra.forEach { (k, v) -> put(k, v) }
        }
        val richiesta = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .post(corpo.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", Rete.USER_AGENT_BROWSER)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .apply { if (cookie != null) AccountYtm.intestazioni(cookie, System.currentTimeMillis() / 1000).forEach { (k, v) -> header(k, v) } }
            .build()
        Rete.client.newCall(richiesta).execute().use { r ->
            if (!r.isSuccessful) throw SorgenteException("YouTube Music ha risposto ${r.code}")
            return Json.parseToJsonElement(r.body.string()).jsonObject
        }
    }

    companion object {
        /** Mette insieme le cinque risposte (la mista può mancare). Usata anche dai test sulle risposte salvate. */
        fun componi(mista: JsonObject?, brani: List<Brano>, album: List<Album>, artisti: List<Artista>, playlist: List<PlaylistTrovata>): RisultatiRicerca {
            val (principale, correlati) = mista?.let(RicercaMista::principale) ?: (null to emptyList())
            return RisultatiRicerca(
                brani = brani, album = album, artisti = artisti, playlist = playlist,
                principaleYtm = principale, correlatiPrincipale = correlati,
                misti = mista?.let(RicercaMista::misti).orEmpty(), correzione = mista?.let(RicercaMista::correzione),
            )
        }

        /** Tutte le righe musicResponsiveListItemRenderer di una risposta di ricerca. */
        fun righe(risposta: JsonObject): List<JsonObject> {
            val sezioni = risposta.percorso("contents", "tabbedSearchResultsRenderer", "tabs")?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.percorso("tabRenderer", "content", "sectionListRenderer", "contents")
                ?.jsonArray ?: return emptyList()
            return sezioni.flatMap { sez ->
                sez.jsonObject["musicShelfRenderer"]?.jsonObject?.get("contents")?.jsonArray.orEmpty()
                    .mapNotNull { it.jsonObject["musicResponsiveListItemRenderer"]?.jsonObject }
            }
        }

        private fun colonne(r: JsonObject): List<JsonArray> = r["flexColumns"]?.jsonArray.orEmpty().map {
            it.jsonObject.percorso("musicResponsiveListItemFlexColumnRenderer", "text", "runs")?.jsonArray
                ?: JsonArray(emptyList())
        }

        private fun testo(runs: JsonArray): String =
            runs.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }

        private fun copertina(r: JsonObject): String? =
            r.percorso("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")?.jsonArray
                ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.content?.let(::copertinaGrande)

        /** Le miniature di YouTube Music accettano dimensioni a scelta: chiediamo 544 px. */
        fun copertinaGrande(url: String): String =
            url.replace(Regex("=w\\d+-h\\d+.*$"), "=w544-h544-l90-rj")

        private fun idNavigazione(run: JsonObject): String? =
            run.percorso("navigationEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content

        private fun testoRun(run: JsonObject): String? = run["text"]?.jsonPrimitive?.content

        /** I pezzi di testo "utili" della seconda colonna, senza i separatori " • ". */
        private fun pezzi(dettagli: List<JsonObject>) = dettagli.filter { testoRun(it)?.trim() !in setOf("•", "") }

        fun durataInSecondi(s: String): Int? {
            val parti = s.trim().split(":").map { it.toIntOrNull() ?: return null }
            if (parti.size !in 2..3) return null
            return parti.fold(0) { acc, n -> acc * 60 + n }
        }

        fun comeBrano(r: JsonObject): Brano? {
            val videoId = r.percorso("playlistItemData", "videoId")?.jsonPrimitive?.content ?: return null
            val col = colonne(r)
            val titolo = col.getOrNull(0)?.let(::testo)?.takeIf { it.isNotBlank() } ?: return null
            val dettagli = col.getOrNull(1)?.map { it.jsonObject }.orEmpty()
            val runArtisti = dettagli.filter { idNavigazione(it)?.startsWith("UC") == true }
            val runAlbum = dettagli.firstOrNull { idNavigazione(it)?.startsWith("MPREb") == true }
            val durata = dettagli.lastOrNull()?.let(::testoRun)?.let(::durataInSecondi)
            // Artisti senza pagina propria: il primo pezzo di testo prima del separatore.
            val artisti = runArtisti.mapNotNull(::testoRun).ifEmpty { listOfNotNull(pezzi(dettagli).firstOrNull()?.let(::testoRun)) }
            return Brano(
                Fonte.YOUTUBE_MUSIC, videoId, titolo, artisti, runAlbum?.let(::testoRun), durata, copertina(r),
                idArtisti = runArtisti.mapNotNull(::idNavigazione), albumId = runAlbum?.let(::idNavigazione),
            )
        }

        fun comeAlbum(r: JsonObject): Album? {
            val id = r.percorso("navigationEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content ?: return null
            val col = colonne(r)
            val titolo = col.getOrNull(0)?.let(::testo)?.takeIf { it.isNotBlank() } ?: return null
            val dettagli = col.getOrNull(1)?.map { it.jsonObject }.orEmpty()
            val runArtista = dettagli.firstOrNull { idNavigazione(it)?.startsWith("UC") == true }
            val anno = dettagli.lastOrNull()?.let(::testoRun)?.takeIf { it.matches(Regex("\\d{4}")) }
            // Il primo pezzo senza collegamento è il tipo (Album, Singolo, EP), se non è l'anno.
            val tipo = pezzi(dettagli).firstOrNull()?.takeIf { idNavigazione(it) == null }?.let(::testoRun)?.takeIf { it != anno }
            return Album(id, titolo, runArtista?.let(::testoRun), anno, copertina(r), tipo, runArtista?.let(::idNavigazione))
        }

        fun comeArtista(r: JsonObject): Artista? {
            val id = r.percorso("navigationEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content ?: return null
            val col = colonne(r)
            val nome = col.getOrNull(0)?.let(::testo)?.takeIf { it.isNotBlank() } ?: return null
            val ascoltatori = pezzi(col.getOrNull(1)?.map { it.jsonObject }.orEmpty()).lastOrNull()?.let(::testoRun)
                ?.takeIf { it.any(Char::isDigit) }
            return Artista(id, nome, copertina(r), ascoltatori)
        }

        fun comePlaylist(r: JsonObject): PlaylistTrovata? {
            val id = r.percorso("navigationEndpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.content ?: return null
            val col = colonne(r)
            val titolo = col.getOrNull(0)?.let(::testo)?.takeIf { it.isNotBlank() } ?: return null
            val p = pezzi(col.getOrNull(1)?.map { it.jsonObject }.orEmpty())
            return PlaylistTrovata(id, titolo, p.firstOrNull()?.let(::testoRun), copertina(r),
                p.lastOrNull()?.let(::testoRun)?.takeIf { p.size > 1 })
        }
    }
}

internal fun JsonObject.percorso(vararg chiavi: String): JsonElement? {
    var nodo: JsonElement = this
    for (k in chiavi) nodo = (nodo as? JsonObject)?.get(k) ?: return null
    return nodo
}
