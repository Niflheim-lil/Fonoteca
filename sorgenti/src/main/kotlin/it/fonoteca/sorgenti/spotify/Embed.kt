package it.fonoteca.sorgenti.spotify

import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.SorgenteException
import kotlinx.serialization.json.*
import okhttp3.Request

/**
 * Link di Spotify incollati (compito 21): brano, album o playlist pubblica letti dalla pagina "embed" di Spotify,
 * che non chiede account né chiavi. Dentro c'è un JSON (__NEXT_DATA__) con titolo, artisti, durata e brani.
 * Limite di Spotify: la pagina embed di una playlist elenca al massimo 100 brani (per le playlist intere si usa lo zip).
 */
object Embed {
    data class Contenuto(val tipo: String, val nome: String, val autore: String?, val copertina: String?, val brani: List<BranoSpotify>)

    fun leggi(tipo: String, id: String): Contenuto {
        require(tipo in setOf("track", "album", "playlist")) { "Tipo di link Spotify non gestito: $tipo" }
        require(Regex("[A-Za-z0-9]{10,40}").matches(id)) { "Codice Spotify non valido" }
        val richiesta = Request.Builder().url("https://open.spotify.com/embed/$tipo/$id")
            .header("User-Agent", Rete.USER_AGENT_BROWSER).header("Accept-Language", "it-IT,it;q=0.9").build()
        val html = Rete.client.newCall(richiesta).execute().use { r ->
            if (!r.isSuccessful) throw SorgenteException("Spotify non risponde (HTTP ${r.code})", definitivo = r.code == 404)
            r.body.string()
        }
        return leggiPagina(html) ?: throw SorgenteException("Non riesco a leggere il link di Spotify")
    }

    fun leggiPagina(html: String): Contenuto? {
        val dati = Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1) ?: return null
        val e = runCatching {
            Json.parseToJsonElement(dati).jsonObject["props"]?.jsonObject?.get("pageProps")?.jsonObject?.get("state")
                ?.jsonObject?.get("data")?.jsonObject?.get("entity")?.jsonObject
        }.getOrNull() ?: return null
        val tipo = e.s("type") ?: return null
        val nome = e.s("name") ?: e.s("title") ?: return null
        // L'immagine originale (compito 62): visualIdentity ha tutte le misure (fino a 640), coverArt solo quella
        // da 300 e solo nelle playlist; gli album e i brani hanno solo visualIdentity.
        val copertina = piuGrande(e["visualIdentity"]?.jsonObject?.get("image") as? JsonArray, "maxWidth")
            ?: piuGrande(e["coverArt"]?.jsonObject?.get("sources") as? JsonArray, "width")
        return when (tipo) {
            "track" -> Contenuto(tipo, nome, null, copertina, listOf(
                BranoSpotify(nome, e["artists"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.s("name") }, null,
                    e["duration"]?.jsonPrimitive?.longOrNull, e.s("uri")),
            ))
            else -> {
                val album = if (tipo == "album") nome else null
                val brani = e["trackList"]?.jsonArray.orEmpty().mapNotNull { t ->
                    val o = t.jsonObject
                    BranoSpotify(o.s("title") ?: return@mapNotNull null, separaArtisti(o.s("subtitle")), album,
                        o["duration"]?.jsonPrimitive?.longOrNull, o.s("uri"))
                }
                Contenuto(tipo, nome, e.s("subtitle"), copertina, brani)
            }
        }
    }

    /** Nella lista dei brani gli artisti sono una riga sola: "Justice, Tame Impala, SZA" (con spazi non separabili). */
    internal fun separaArtisti(s: String?): List<String> =
        s.orEmpty().replace(' ', ' ').split(", ").map { it.trim() }.filter { it.isNotEmpty() }

    /** L'indirizzo dell'immagine più larga di un elenco (senza misure, la prima). */
    private fun piuGrande(immagini: JsonArray?, larghezza: String): String? =
        immagini.orEmpty().mapNotNull { it as? JsonObject }.filter { it.s("url") != null }
            .maxByOrNull { (it[larghezza] as? JsonPrimitive)?.intOrNull ?: 0 }?.s("url")

    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
}
