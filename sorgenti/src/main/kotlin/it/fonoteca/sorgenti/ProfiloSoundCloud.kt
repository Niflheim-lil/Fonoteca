package it.fonoteca.sorgenti

import kotlinx.serialization.json.*
import okhttp3.Request

/** Un profilo pubblico di SoundCloud. */
data class ProfiloSc(val id: Long, val nome: String, val link: String, val avatar: String?, val miPiace: Int, val playlist: Int)

/** Una playlist (o un album) di un profilo SoundCloud. */
data class PlaylistSc(val id: Long, val titolo: String, val copertina: String?, val quanti: Int, val link: String, val album: Boolean)

/**
 * Collegamento a SoundCloud (richiesta di Claudio del 26/11: "fai sì che funzioni e che non si blocchi come fa il
 * collegamento con YouTube"). Niente accesso con password dentro l'app: basta il nome o il link del profilo, e si
 * leggono i "Mi piace" e le playlist pubbliche dall'API di SoundCloud (la stessa che usa il sito), con il client_id
 * pubblico che NewPipe ricava dal sito. Non c'è una pagina di accesso che possa fermarsi; il limite è che i "Mi piace"
 * nascosti e le playlist private non si vedono.
 */
object ProfiloSoundCloud {
    private const val API = "https://api-v2.soundcloud.com"

    /**
     * Il link del profilo da quello che si scrive: "nome", "@nome", "soundcloud.com/nome", un link a un brano o a una
     * playlist del profilo. null se non si riconosce. I link corti (on.soundcloud.com) passano così come sono:
     * li risolve SoundCloud.
     */
    fun linkProfilo(testo: String): String? {
        val t = testo.trim().removePrefix("@").trim()
        if (t.isEmpty()) return null
        if (Regex("^[A-Za-z0-9_-]{2,}$").matches(t)) return "https://soundcloud.com/${t.lowercase()}"
        val u = runCatching { java.net.URI(if (t.startsWith("http")) t else "https://$t") }.getOrNull() ?: return null
        val host = u.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
        if (host == "on.soundcloud.com") return "https://on.soundcloud.com${u.path}"
        if (host != "soundcloud.com") return null
        val nome = u.path.orEmpty().trim('/').substringBefore('/').takeIf { it.isNotBlank() } ?: return null
        if (nome in setOf("discover", "search", "you", "stream", "upload", "pages", "terms-of-use")) return null
        return "https://soundcloud.com/${nome.lowercase()}"
    }

    // ---------------------------------------------------------------- Rete

    internal fun clientId(): String {
        Rete.inizializza()
        return try { org.schabi.newpipe.extractor.services.soundcloud.SoundcloudParsingHelper.clientId() }
        catch (e: Exception) { throw SorgenteException("SoundCloud non risponde", e) }
    }

    internal fun get(url: String): JsonElement {
        val conId = url + (if ('?' in url) "&" else "?") + "client_id=" + clientId()
        Rete.client.newCall(Request.Builder().url(conId).header("User-Agent", Rete.USER_AGENT_BROWSER).build()).execute().use { r ->
            if (r.code == 404) throw SorgenteException("Profilo non trovato su SoundCloud", definitivo = true)
            if (!r.isSuccessful) throw SorgenteException("SoundCloud ha risposto ${r.code}")
            return Json.parseToJsonElement(r.body.string())
        }
    }

    /** Il profilo da nome o link. Se si incolla il link di un brano o di una playlist, vale il suo autore. */
    fun profilo(testo: String): ProfiloSc {
        val link = linkProfilo(testo) ?: throw SorgenteException("Scrivi il nome del profilo o incolla il suo link", definitivo = true)
        val o = get("$API/resolve?url=" + java.net.URLEncoder.encode(link, "UTF-8")).jsonObject
        val utente = if (o.str("kind") == "user") o else o.obj("user") ?: throw SorgenteException("Non è un profilo di SoundCloud", definitivo = true)
        return leggiProfilo(utente) ?: throw SorgenteException("Profilo non leggibile")
    }

    /** I brani con "Mi piace" (dal più recente), fino a [massimo]. */
    fun miPiace(id: Long, massimo: Int = 1000): List<Brano> {
        val brani = mutableListOf<Brano>()
        var url: String? = "$API/users/$id/track_likes?limit=200&linked_partitioning=1"
        while (url != null && brani.size < massimo) {
            val (pagina, prossima) = leggiMiPiace(get(url).jsonObject)
            brani += pagina
            url = prossima?.let(::senzaClientId)
        }
        return brani.distinctBy { it.id }.take(massimo)
    }

    /** Le playlist e gli album del profilo. */
    fun playlist(id: Long): List<PlaylistSc> {
        val tutte = mutableListOf<PlaylistSc>()
        var url: String? = "$API/users/$id/playlists?limit=50&linked_partitioning=1"
        while (url != null && tutte.size < 200) {
            val o = get(url).jsonObject
            tutte += o.arr("collection").mapNotNull { (it as? JsonObject)?.let(::leggiPlaylist) }
            url = o.str("next_href")?.let(::senzaClientId)
        }
        return tutte.distinctBy { it.id }
    }

    /** I brani di una playlist, nel suo ordine (SoundCloud ne manda completi solo i primi: gli altri si chiedono a gruppi di 50). */
    fun braniPlaylist(id: Long): List<Brano> {
        val tracce = (get("$API/playlists/$id") as? JsonObject)?.arr("tracks").orEmpty().mapNotNull { it as? JsonObject }
        val complete = tracce.mapNotNull { t -> t.long("id")?.let { it to leggiBrano(t) } }.toMap().toMutableMap()
        val mancanti = tracce.mapNotNull { it.long("id") }.filter { complete[it] == null }
        mancanti.chunked(50).forEach { gruppo ->
            (get("$API/tracks?ids=" + gruppo.joinToString(",")) as? JsonArray).orEmpty().forEach { t ->
                val o = t as? JsonObject ?: return@forEach
                o.long("id")?.let { complete[it] = leggiBrano(o) }
            }
        }
        return tracce.mapNotNull { it.long("id") }.mapNotNull { complete[it] }
    }

    // ---------------------------------------------------------------- Lettura delle risposte (provata sulle risposte vere)

    fun leggiProfilo(o: JsonObject): ProfiloSc? {
        val id = o.long("id") ?: return null
        return ProfiloSc(id, o.str("username") ?: return null, o.str("permalink_url") ?: return null, o.str("avatar_url")?.let(::grande),
            o.int("likes_count") ?: 0, o.int("playlist_count") ?: 0)
    }

    /** Una pagina di "Mi piace": i brani e l'indirizzo della pagina dopo. */
    fun leggiMiPiace(o: JsonObject): Pair<List<Brano>, String?> =
        o.arr("collection").mapNotNull { (it as? JsonObject)?.obj("track")?.let { t -> runCatching { leggiBrano(t) }.getOrNull() } } to o.str("next_href")

    fun leggiPlaylist(o: JsonObject): PlaylistSc? {
        val id = o.long("id") ?: return null
        val copertina = o.str("artwork_url") ?: (o.arr("tracks").firstOrNull() as? JsonObject)?.str("artwork_url")
        return PlaylistSc(id, o.str("title") ?: return null, copertina?.let(::grande), o.int("track_count") ?: 0,
            o.str("permalink_url") ?: "", (o["is_album"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    /** Un brano completo (ha titolo e link); le voci ridotte delle playlist danno null. */
    fun leggiBrano(o: JsonObject): Brano? {
        val titolo = o.str("title") ?: return null
        val link = o.str("permalink_url") ?: return null
        val utente = o.obj("user")
        val artista = o.obj("publisher_metadata")?.str("artist")?.takeIf { it.isNotBlank() } ?: utente?.str("username")
        return Brano(
            Fonte.SOUNDCLOUD, link, titolo, listOfNotNull(artista), null,
            o.long("duration")?.let { (it / 1000).toInt() }?.takeIf { it > 0 },
            (o.str("artwork_url") ?: utente?.str("avatar_url"))?.let(::grande),
        )
    }

    /** Gli indirizzi "pagina dopo" possono contenere un client_id vecchio: si toglie, lo rimette [get]. */
    fun senzaClientId(url: String) = url.replace(Regex("([?&])client_id=[^&]*&?"), "$1").trimEnd('&', '?')

    /** Le immagini di SoundCloud arrivano a 100 px ("-large"): si chiedono a 500. */
    fun grande(url: String) = url.replace("-large.", "-t500x500.")

    // Letture tolleranti: SoundCloud manda spesso null (brano tolto, artista mancante): un campo vuoto non deve
    // fermare l'importazione di tutti gli altri (bug visto il 26/11 sul profilo "soundcloud").
    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty()
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
}
