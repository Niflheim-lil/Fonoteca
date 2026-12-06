package it.fonoteca.pc

import it.fonoteca.Registro
import it.fonoteca.account.ArchivioSoundCloud
import it.fonoteca.account.ProfiloSoundCloudSalvato
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File

/**
 * Il profilo SoundCloud del PC in [file] (soundcloud.json nella cartella dei dati), con le chiavi delle
 * SharedPreferences "soundcloud" del telefono: nome, link, id, mi_piace e playlist. Ogni scrittura passa da un file
 * temporaneo e una rinomina, così un'interruzione lascia il file di prima; un file rotto vale come "non collegato".
 */
class ArchivioSoundCloudPc(private val file: File) : ArchivioSoundCloud {
    @Synchronized
    override fun leggi(): ProfiloSoundCloudSalvato {
        val o = valori()
        return ProfiloSoundCloudSalvato(o.testo("nome"), o.testo("link"), o.intero("mi_piace") ?: 0, o.intero("playlist") ?: 0)
    }

    @Synchronized
    override fun id(): Long = (valori()["id"] as? JsonPrimitive)?.longOrNull ?: 0L

    @Synchronized
    override fun salvaProfilo(nome: String, link: String, id: Long) =
        scrivi(valori() + mapOf("nome" to JsonPrimitive(nome), "link" to JsonPrimitive(link), "id" to JsonPrimitive(id)))

    @Synchronized
    override fun salvaConteggi(miPiace: Int, playlist: Int) =
        scrivi(valori() + mapOf("mi_piace" to JsonPrimitive(miPiace), "playlist" to JsonPrimitive(playlist)))

    @Synchronized
    override fun cancella() {
        if (file.exists() && !file.delete()) scrivi(emptyMap())
    }

    private fun valori(): Map<String, JsonElement> {
        if (!file.isFile) return emptyMap()
        return try { Json.parseToJsonElement(file.readText()).jsonObject }
        catch (e: Exception) {
            Registro.w("SoundCloud", "${file.name} non leggibile: si riparte senza profilo", e)
            emptyMap()
        }
    }

    private fun scrivi(valori: Map<String, JsonElement>) {
        file.parentFile?.mkdirs()
        scriviSicuro(file) { it.write(JsonObject(valori).toString().toByteArray(Charsets.UTF_8)) }
    }

    private fun Map<String, JsonElement>.testo(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun Map<String, JsonElement>.intero(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
}
