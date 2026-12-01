package it.fonoteca.sorgenti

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

    /**
     * Ricerca leggera (piano del 26/11, punto 2): una sola richiesta, la ricerca mista, che basta per il risultato
     * principale e per la Generale. Le sezioni Artisti, Album, Brani e Playlist si caricano con [sezione] quando
     * servono. Si annulla davvero se si scrive altro.
     */
    suspend fun cercaMista(testo: String): RisultatiRicerca =
        componi(cercaS(testo, null), emptyList(), emptyList(), emptyList(), emptyList())

    /** Aggiunge a [r] la sezione [filtro] (una richiesta). */
    suspend fun sezione(testo: String, filtro: Filtro, r: RisultatiRicerca): RisultatiRicerca {
        val righe = righe(cercaS(testo, filtro))
        return when (filtro) {
            Filtro.BRANI -> r.copy(brani = righe.mapNotNull(::comeBrano))
            Filtro.ALBUM -> r.copy(album = righe.mapNotNull(::comeAlbum))
            Filtro.ARTISTI -> r.copy(artisti = righe.mapNotNull(::comeArtista))
            Filtro.PLAYLIST -> r.copy(playlist = righe.mapNotNull(::comePlaylist))
        }
    }

    /** I brani di un album (browseId MPREb...). */
    fun braniAlbum(album: Album): List<Brano> =
        RicercaMista.braniPagina(chiama("browse", buildJsonObject { put("browseId", album.id) }), album = album)

    fun home(): List<Scaffale> = HomeYtm.home(chiama("browse", buildJsonObject { put("browseId", "FEmusic_home") }))
    fun novita(): List<Album> = HomeYtm.novita(chiama("browse", buildJsonObject { put("browseId", "FEmusic_new_releases_albums") }))

    fun paginaArtista(id: String): PaginaArtista = Pagine.artista(chiama("browse", buildJsonObject { put("browseId", id) }), id)
    /** Tutti i brani dell'artista [id] (la lista intera dei suoi brani, due richieste); i più ascoltati se la lista non c'è. */
    fun braniArtista(id: String): List<Brano> = paginaArtista(id).let { p -> p.idTuttiIBrani?.let(::braniPlaylist) ?: p.braniTop }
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

    private fun cerca(testo: String, filtro: Filtro?): JsonObject = chiama("search", corpoRicerca(testo, filtro))
    private suspend fun cercaS(testo: String, filtro: Filtro?): JsonObject = conCookie(false) { c -> leggi(Rete.client.newCall(richiesta("search", corpoRicerca(testo, filtro), c)).attendi()) }
    private fun corpoRicerca(testo: String, filtro: Filtro?) = buildJsonObject { put("query", testo); filtro?.let { put("params", it.params) } }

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

    private fun chiama(endpoint: String, extra: JsonObject, obbligoAccount: Boolean = false): JsonObject =
        conCookie(obbligoAccount) { c -> leggi(Rete.client.newCall(richiesta(endpoint, extra, c)).execute()) }

    /** Con l'account se c'è; cookie scaduti o revocati: si avvisa (l'app propone di ricollegare) e si riprova senza. */
    private inline fun conCookie(obbligoAccount: Boolean, esegui: (String?) -> JsonObject): JsonObject {
        val cookie = if (conAccount) AccountYtm.cookie?.invoke() else null
        if (obbligoAccount && cookie == null) throw SorgenteException("Account di YouTube Music non collegato")
        try {
            return esegui(cookie)
        } catch (e: SorgenteException) {
            if (cookie != null && e.message?.contains("risposto 401") == true) {
                AccountYtm.alRifiuto?.invoke()
                if (!obbligoAccount) return esegui(null)
            }
            throw e
        }
    }

    private fun richiesta(endpoint: String, extra: JsonObject, cookie: String?): Request {
        val corpo = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX"); put("clientVersion", versioneClient)
                    put("hl", lingua); put("gl", paese)
                }
            }
            extra.forEach { (k, v) -> put(k, v) }
        }
        return Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false")
            .post(corpo.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", Rete.USER_AGENT_BROWSER)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .tag(Priorita::class.java, Vigile.prioritaCorrente())
            .apply { if (cookie != null) AccountYtm.intestazioni(cookie, System.currentTimeMillis() / 1000).forEach { (k, v) -> header(k, v) } }
            .build()
    }

    /** Se YouTube ha appena chiesto una pausa (pagina "Sorry"), l'errore lo dice: chi lo riceve non insiste. */
    private fun leggi(risposta: okhttp3.Response): JsonObject = risposta.use { r ->
        if (!r.isSuccessful) throw SorgenteException("YouTube Music ha risposto ${r.code}",
            if (Rete.vigile.inPausa) YouTubeInPausa(Rete.vigile.pausaFinoA) else null)
        Json.parseToJsonElement(r.body.string()).jsonObject
    }

    companion object {
        /** Mette insieme la mista e le sezioni (la mista può mancare). Usata anche dai test sulle risposte salvate. */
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
