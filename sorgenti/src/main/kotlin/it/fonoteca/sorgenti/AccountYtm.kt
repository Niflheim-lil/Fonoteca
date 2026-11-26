package it.fonoteca.sorgenti

import kotlinx.serialization.json.*
import java.security.MessageDigest

/**
 * Account di YouTube Music (compito 18), lato rete. L'app fornisce i cookie (salvati cifrati sul telefono) con
 * [cookie]; qui si costruiscono le intestazioni che YouTube Music si aspetta da un browser collegato:
 * Cookie e Authorization "SAPISIDHASH <ora>_<sha1(ora SAPISID origine)>" (lo stesso schema di ytmusicapi).
 * I cookie non vanno mai nei log.
 */
object AccountYtm {
    const val ORIGINE = "https://music.youtube.com"

    /** Chi fornisce i cookie dell'account collegato (null = nessun account). Impostato dall'app all'avvio. */
    @Volatile var cookie: (() -> String?)? = null

    /** Chiamato quando YouTube rifiuta i cookie (scaduti o revocati): l'app propone di ricollegare l'account. */
    @Volatile var alRifiuto: (() -> Unit)? = null

    /** Il valore di un cookie dalla riga "a=1; b=2". */
    fun valore(cookie: String, nome: String): String? = cookie.split(';')
        .map { it.trim() }.firstOrNull { it.startsWith("$nome=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() }

    /** Basta SAPISID (o la sua copia __Secure-3PAPISID) per firmare le richieste. */
    fun valido(cookie: String?): Boolean = cookie != null && (valore(cookie, "SAPISID") ?: valore(cookie, "__Secure-3PAPISID")) != null

    fun sapisidHash(sapisid: String, ora: Long, origine: String = ORIGINE): String {
        val impronta = MessageDigest.getInstance("SHA-1").digest("$ora $sapisid $origine".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "SAPISIDHASH ${ora}_$impronta"
    }

    fun intestazioni(cookie: String, ora: Long): Map<String, String> {
        val sapisid = valore(cookie, "SAPISID") ?: valore(cookie, "__Secure-3PAPISID") ?: return emptyMap()
        return mapOf(
            "Cookie" to cookie,
            "Authorization" to sapisidHash(sapisid, ora),
            "X-Goog-AuthUser" to "0",
            "X-Origin" to ORIGINE,
        )
    }

    // ---------------------------------------------------------------- Lettura delle risposte

    /** Nome dell'account da "account/account_menu" (activeAccountHeaderRenderer.accountName). */
    fun nome(r: JsonObject): String? {
        fun cerca(e: JsonElement): String? = when (e) {
            is JsonObject -> e["activeAccountHeaderRenderer"]?.jsonObject?.get("accountName")?.jsonObject?.get("runs")?.jsonArray
                ?.joinToString("") { it.jsonObject["text"]?.jsonPrimitive?.content.orEmpty() }?.takeIf { it.isNotBlank() }
                ?: e.values.firstNotNullOfOrNull(::cerca)
            is JsonArray -> e.firstNotNullOfOrNull(::cerca)
            else -> null
        }
        return cerca(r)
    }

    /** Tutti gli elementi a due righe di una pagina (griglia della libreria): playlist, album, artisti. */
    fun griglia(r: JsonObject): List<Any> {
        val voci = mutableListOf<JsonObject>()
        fun cerca(e: JsonElement) {
            when (e) {
                is JsonObject -> e["musicTwoRowItemRenderer"]?.jsonObject?.let { voci += it } ?: e.values.forEach(::cerca)
                is JsonArray -> e.forEach(::cerca)
                else -> {}
            }
        }
        cerca(r["contents"] ?: return emptyList())
        return voci.mapNotNull(HomeYtm::dueRighe)
    }
}
