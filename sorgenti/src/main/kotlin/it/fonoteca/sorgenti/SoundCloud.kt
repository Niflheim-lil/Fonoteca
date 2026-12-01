package it.fonoteca.sorgenti

import it.fonoteca.sorgenti.RilevanzaSoundCloud.Candidato
import it.fonoteca.sorgenti.RilevanzaSoundCloud.Utente
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder

/**
 * Ricerca dei brani su SoundCloud (patch 0.9, P1). Prima si prendeva la prima pagina di NewPipe (10 brani) così
 * com'era, e per "salmo" uscivano solo salmi e remix. Ora, con l'API che usa il sito (la stessa del collegamento al
 * profilo), al massimo tre richieste: in parallelo 40 brani e i profili con quel nome; poi, se la ricerca è il nome di
 * un artista (o comincia con quello), i suoi brani più ascoltati. Tutto si riordina con [RilevanzaSoundCloud].
 * Una sola richiesta per 40 brani invece delle quattro pagine da 10 di NewPipe.
 */
class SoundCloud {
    fun cercaBrani(testo: String, quanti: Int = 10): List<Brano> = runBlocking(Dispatchers.IO) {
        val q = URLEncoder.encode(testo, "UTF-8")
        ProfiloSoundCloud.clientId()   // una volta sola prima delle richieste in parallelo
        val brani = async { runCatching { candidati(ProfiloSoundCloud.get("$API/search/tracks?q=$q&limit=$CANDIDATI")) } }
        val utenti = async { runCatching { utenti(ProfiloSoundCloud.get("$API/search/users?q=$q&limit=5")) } }
        val trovati = brani.await()
        val profili = utenti.await().getOrDefault(emptyList())
        // L'artista può venire dai profili o dagli autori dei brani trovati ("lazza cenere": il profilo non esce).
        val artista = RilevanzaSoundCloud.artistaCercato(profili + trovati.getOrDefault(emptyList()).mapNotNull { it.profilo }, testo)
        val suoi = artista?.let { a -> runCatching { candidati(ProfiloSoundCloud.get("$API/users/${a.id}/toptracks?limit=$DELL_ARTISTA")) }.getOrNull() }
        if (trovati.isFailure && suoi.isNullOrEmpty())
            throw SorgenteException("Ricerca su SoundCloud non riuscita", trovati.exceptionOrNull())
        RilevanzaSoundCloud.senzaDoppioni(RilevanzaSoundCloud.ordina(trovati.getOrDefault(emptyList()) + suoi.orEmpty(), testo)).take(quanti)
    }

    /**
     * Ricerca leggera per abbinare i brani di Spotify (patch 0.9, P2): una sola richiesta, senza profili né brani
     * dell'artista, perché con qualche centinaio di brani da ricontrollare ogni richiesta in più pesa. Sceglie poi
     * l'Abbinatore con il suo punteggio.
     */
    fun cercaPerAbbinare(testo: String): List<Brano> {
        val q = URLEncoder.encode(testo, "UTF-8")
        val risposta = try { ProfiloSoundCloud.get("$API/search/tracks?q=$q&limit=$PER_ABBINARE") }
            catch (e: SorgenteException) { throw e } catch (e: Exception) { throw SorgenteException("Ricerca su SoundCloud non riuscita", e) }
        return RilevanzaSoundCloud.ordina(candidati(risposta), testo)
    }

    companion object {
        private const val API = "https://api-v2.soundcloud.com"
        private const val CANDIDATI = 40
        private const val DELL_ARTISTA = 20
        private const val PER_ABBINARE = 20

        /** I brani di una risposta dell'API (ricerca o brani più ascoltati di un profilo). */
        fun candidati(risposta: JsonElement): List<Candidato> =
            ((risposta as? JsonObject)?.get("collection") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::candidato) }

        /** Un brano: l'artista mostrato è il profilo che l'ha caricato, come nella ricerca di NewPipe usata prima. */
        fun candidato(o: JsonObject): Candidato? {
            val titolo = o.str("title") ?: return null
            val link = o.str("permalink_url") ?: return null
            val utente = o["user"] as? JsonObject
            val autore = utente?.str("username").orEmpty()
            val brano = Brano(
                Fonte.SOUNDCLOUD, link, titolo, listOfNotNull(autore.ifBlank { null }), null,
                o.long("duration")?.let { (it / 1000).toInt() }?.takeIf { it > 0 },
                (o.str("artwork_url") ?: utente?.str("avatar_url"))?.let(ProfiloSoundCloud::grande),
            )
            // "SNIP": dei brani a pagamento SoundCloud fa sentire solo 30 secondi.
            return Candidato(brano, autore, utente?.let(::utente), anteprima = o.str("policy") == "SNIP", bloccato = bloccato(o))
        }

        /**
         * Un brano che non si ascolta con NewPipe. Il 01/12 "GIORNO DA CANI" e gli altri brani ufficiali di Lazza davano
         * "Could not get any stream": hanno solo flussi cifrati ("cbc-encrypted-hls", "ctr-encrypted-hls"), che si
         * aprono solo con il lettore di SoundCloud. Così anche i brani vietati nel paese ("BLOCK"), quelli che l'API
         * dice non riproducibili e quelli senza flussi. Se l'API non manda i campi, il brano vale.
         */
        private fun bloccato(o: JsonObject): Boolean {
            val flussi = ((o["media"] as? JsonObject)?.get("transcodings") as? JsonArray)
                ?.map { ((it as? JsonObject)?.get("format") as? JsonObject)?.str("protocol") }
            return o.str("policy") == "BLOCK" || (o["streamable"] as? JsonPrimitive)?.booleanOrNull == false ||
                (flussi != null && flussi.none { it == null || "encrypted" !in it })
        }

        fun utenti(risposta: JsonElement): List<Utente> =
            ((risposta as? JsonObject)?.get("collection") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::utente) }

        /** Nei brani il profilo dell'autore non dice quanti brani ha: almeno quello. */
        fun utente(o: JsonObject): Utente? = Utente(
            o.long("id") ?: return null, o.str("username") ?: return null, o.int("followers_count") ?: 0,
            o.int("track_count") ?: 1, (o["verified"] as? JsonPrimitive)?.booleanOrNull == true,
        )

        private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
        private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    }
}
