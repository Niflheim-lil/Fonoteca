package it.fonoteca.pc.importa

import it.fonoteca.Registro
import it.fonoteca.importa.LavoroSpotify
import it.fonoteca.pc.scriviSicuro
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File

/** La fila dell'importazione com'era alla chiusura: i lavori (il primo è quello in corso), il tentativo e la pausa. */
data class LavoroSalvato(val lavori: List<LavoroSpotify>, val tentativo: Int = 0, val riprendiDopo: Long = 0, val pausaPer: String? = null)

/**
 * lavoro.json, la memoria del lavoro unico dell'importazione fra un avvio e l'altro (sul telefono la tiene
 * WorkManager): {"lavori":[{"tipo":"zip","file":...},{"tipo":"link","spotify":"playlist","id":...},
 * {"tipo":"ricontrollo","dal":...}],"tentativo":n,"riprendiDopo":ms,"pausaPer":sito}. Scritto con file nuovo e
 * rinomina; un file rotto si scarta (il lavoro non riprende, le ricerche salvate restano nel database).
 */
class FileLavoro(private val file: File) {
    fun leggi(): LavoroSalvato? {
        if (!file.isFile) return null
        return try {
            val o = Json.parseToJsonElement(file.readText()).jsonObject
            val lavori = o["lavori"]?.jsonArray.orEmpty().mapNotNull { lavoro(it.jsonObject) }
            LavoroSalvato(lavori, o.intero("tentativo") ?: 0, o.lungo("riprendiDopo") ?: 0, o.testo("pausaPer")).takeIf { lavori.isNotEmpty() }
        } catch (e: Exception) {
            Registro.w("Importa", "${file.name} non leggibile: il lavoro di prima non riprende", e)
            null
        }
    }

    fun scrivi(s: LavoroSalvato) {
        file.parentFile?.mkdirs()
        val valori = buildMap<String, JsonElement> {
            put("lavori", JsonArray(s.lavori.map(::json)))
            put("tentativo", JsonPrimitive(s.tentativo))
            put("riprendiDopo", JsonPrimitive(s.riprendiDopo))
            s.pausaPer?.let { put("pausaPer", JsonPrimitive(it)) }
        }
        scriviSicuro(file) { it.write(JsonObject(valori).toString().toByteArray(Charsets.UTF_8)) }
    }

    fun cancella() {
        if (file.exists() && !file.delete()) error("${file.name} non cancellato")
    }

    private fun json(l: LavoroSpotify): JsonObject = JsonObject(when (l) {
        is LavoroSpotify.Zip -> mapOf("tipo" to JsonPrimitive("zip"), "file" to JsonPrimitive(l.file.path))
        is LavoroSpotify.Link -> mapOf("tipo" to JsonPrimitive("link"), "spotify" to JsonPrimitive(l.tipo), "id" to JsonPrimitive(l.id))
        is LavoroSpotify.Ricontrollo -> mapOf("tipo" to JsonPrimitive("ricontrollo"), "dal" to JsonPrimitive(l.dal))
    })

    private fun lavoro(o: JsonObject): LavoroSpotify? = when (o.testo("tipo")) {
        "zip" -> o.testo("file")?.let { LavoroSpotify.Zip(File(it)) }
        "link" -> {
            val tipo = o.testo("spotify")
            val id = o.testo("id")
            if (tipo != null && id != null) LavoroSpotify.Link(tipo, id) else null
        }
        "ricontrollo" -> o.lungo("dal")?.let { LavoroSpotify.Ricontrollo(it) }
        else -> null
    }

    private fun JsonObject.testo(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.intero(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.lungo(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
}
