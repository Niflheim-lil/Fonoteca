package it.fonoteca.sorgenti

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * La ricerca dalle parole dei testi (11/12, richiesta di Claudio): l'API ufficiale di Genius, con la chiave che la build
 * mette in [ChiaveGenius] (mai nel codice, che è pubblico). Una richiesta sola e solo quando la ricerca di YouTube Music
 * è dubbia ([Rilevanza.ricercaDubbia]): Genius non è YouTube, quindi niente rischio di blocchi per la rete di casa.
 * Provata l'11/12: "tu parli di me ma guardati te" dà per primo "Ne è valsa la pena" di Capo Plaza.
 */
object Genius {
    private const val UA = "Brotify (app musicale personale)"

    /** Un brano che Genius ha trovato dal testo: titolo, artista principale e la copertina piccola. */
    data class BranoDalTesto(val titolo: String, val artista: String, val copertina: String?)

    /** C'è una chiave: senza, la ricerca nei testi non c'è e non si chiede niente. */
    val disponibile: Boolean get() = ChiaveGenius.VALORE.isNotEmpty()

    /** I primi [quanti] brani il cui testo (o titolo) contiene [frase]; vuoto senza chiave o se Genius non risponde. */
    fun cerca(frase: String, quanti: Int = 3): List<BranoDalTesto> {
        if (!disponibile || frase.isBlank()) return emptyList()
        val url = "https://api.genius.com/search".toHttpUrl().newBuilder().addQueryParameter("q", frase.trim()).build()
        val richiesta = Request.Builder().url(url).header("Authorization", "Bearer ${ChiaveGenius.VALORE}").header("User-Agent", UA).build()
        return Rete.client.newCall(richiesta).execute().use { r -> if (!r.isSuccessful) emptyList() else leggi(r.body.string(), quanti) }
    }

    /** I brani della risposta di /search (solo i risultati di tipo "song"), senza doppioni. */
    fun leggi(json: String, quanti: Int): List<BranoDalTesto> {
        val hits = runCatching { Json.parseToJsonElement(json).jsonObject["response"]?.jsonObject?.get("hits")?.jsonArray }.getOrNull() ?: return emptyList()
        return hits.mapNotNull { h ->
            val o = h.jsonObject
            if (o["type"]?.jsonPrimitive?.contentOrNull != "song") return@mapNotNull null
            val r = o["result"]?.jsonObject ?: return@mapNotNull null
            val titolo = r["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val artista = r["primary_artist"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (titolo.isEmpty() || artista.isEmpty()) null
            else BranoDalTesto(titolo, artista, r["song_art_image_thumbnail_url"]?.jsonPrimitive?.contentOrNull)
        }.distinctBy { Rilevanza.normalizza(it.titolo + " " + it.artista) }.take(quanti)
    }
}
