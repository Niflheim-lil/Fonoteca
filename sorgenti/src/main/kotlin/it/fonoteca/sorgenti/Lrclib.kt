package it.fonoteca.sorgenti

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** Una riga di testo sincronizzato: da [inizioMs] in poi si canta [testo]. */
data class RigaTesto(val inizioMs: Long, val testo: String)

data class Testo(val righe: List<RigaTesto>, val semplice: String?) {
    val sincronizzato get() = righe.isNotEmpty()
}

/** Testi da lrclib.net (archivio libero, compito 14): prima la ricerca esatta, poi quella libera. */
object Lrclib {
    private const val UA = "Fonoteca/0.2 (app musicale personale per Android)"

    fun cerca(titolo: String, artista: String, album: String?, durataSecondi: Int?): Testo? {
        val esatta = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", titolo).addQueryParameter("artist_name", artista)
            .apply { album?.let { addQueryParameter("album_name", it) }; durataSecondi?.let { addQueryParameter("duration", it.toString()) } }
            .build()
        chiedi(esatta.toString())?.let { o -> testoDa(o)?.let { return it } }
        // Ricerca libera: si sceglie il risultato con la durata più vicina.
        val libera = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", Rilevanza.titoloBase(titolo)).addQueryParameter("artist_name", artista).build()
        val elenco = Rete.client.newCall(Request.Builder().url(libera).header("User-Agent", UA).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            Json.parseToJsonElement(r.body.string()).jsonArray.map { it.jsonObject }
        }
        return elenco.sortedBy { o -> durataSecondi?.let { d -> kotlin.math.abs((o["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0) - d) } ?: 0.0 }
            .firstNotNullOfOrNull(::testoDa)
    }

    private fun chiedi(url: String): JsonObject? =
        Rete.client.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
            if (r.code == 404 || !r.isSuccessful) null else Json.parseToJsonElement(r.body.string()).jsonObject
        }

    fun testoDa(o: JsonObject): Testo? {
        val sinc = o["syncedLyrics"]?.jsonPrimitive?.contentOrNull
        val semplice = o["plainLyrics"]?.jsonPrimitive?.contentOrNull
        if (sinc.isNullOrBlank() && semplice.isNullOrBlank()) return null
        return Testo(sinc?.let(::leggiLrc).orEmpty(), semplice)
    }

    /** Formato LRC: "[mm:ss.cc] testo"; una riga può avere più tempi. Le righe senza tempo si ignorano. */
    fun leggiLrc(lrc: String): List<RigaTesto> {
        val tempo = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        return lrc.lines().flatMap { riga ->
            val tempi = tempo.findAll(riga).toList()
            val testo = riga.replace(tempo, "").trim()
            tempi.map { m ->
                val (mm, ss, fr) = m.destructured
                val ms = fr.takeIf { it.isNotEmpty() }?.padEnd(3, '0')?.take(3)?.toLong() ?: 0
                RigaTesto(mm.toLong() * 60_000 + ss.toLong() * 1000 + ms, testo)
            }
        }.sortedBy { it.inizioMs }
    }

    /** L'indice della riga da evidenziare alla posizione [ms] (-1 prima dell'inizio). */
    fun rigaCorrente(righe: List<RigaTesto>, ms: Long): Int = righe.indexOfLast { it.inizioMs <= ms }
}
