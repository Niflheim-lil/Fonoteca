package it.fonoteca.pc.aggiornamenti

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.Locale

/**
 * Un rilascio pubblicato su GitHub, visto dal PC: versione, novità in italiano, l'installatore per Windows con la sua
 * dimensione e l'impronta SHA-256 in esadecimale minuscolo (null se GitHub non l'ha data: allora non si installa).
 */
data class RilascioPc(val versione: String, val note: String, val urlInstallatore: String, val byte: Long, val sha256: String?)

/**
 * Le regole degli aggiornamenti del PC, senza rete né disco (si provano da sole): le stesse del telefono
 * (Aggiornamenti.kt dell'app) per il confronto delle versioni e la lettura di "releases/latest", con l'installatore
 * Brotify-Setup-*.exe al posto dell'APK e i controlli del file prima di lanciarlo. Unificarle con quelle del telefono
 * è un lavoro per dopo, che tocca il telefono.
 */
object RegoleAggiornamenti {
    /** All'apertura si chiede a GitHub al massimo ogni 6 ore, come sul telefono. */
    const val OGNI_MS = 6 * 60 * 60 * 1000L

    /** L'inizio del nome dell'installatore fra gli allegati del rilascio (l'APK del telefono sta accanto). */
    const val PREFISSO_INSTALLATORE = "Brotify-Setup-"

    /**
     * Confronto di versioni "0.1.10" > "0.1.9", identico a Aggiornamenti.piuNuova del telefono. A numeri uguali la
     * versione senza suffisso è più nuova di quella con il suffisso (-anteprima1, -prova): chi ha provato
     * un'anteprima riceve l'avviso quando esce la versione vera.
     */
    fun piuNuova(a: String, b: String): Boolean {
        fun numeri(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val x = numeri(a); val y = numeri(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }) - (y.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return '-' !in a && '-' in b
    }

    /**
     * Lettura della risposta di GitHub ("releases/latest"): tag, novità, primo allegato Brotify-Setup-*.exe con
     * dimensione e impronta (campo digest, "sha256:<esadecimale>"). null se manca l'installatore, o se il rilascio è
     * una bozza o un'anteprima (releases/latest non le dà mai; la cartella di prova potrebbe).
     */
    fun leggi(json: String): RilascioPc? {
        val o = Json.parseToJsonElement(json).jsonObject
        if (o["draft"]?.jsonPrimitive?.booleanOrNull == true || o["prerelease"]?.jsonPrimitive?.booleanOrNull == true) return null
        val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
        val exe = o["assets"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { a ->
            val nome = a["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            nome.startsWith(PREFISSO_INSTALLATORE) && nome.endsWith(".exe", ignoreCase = true)
        } ?: return null
        return RilascioPc(
            tag.removePrefix("v"),
            o["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
            exe["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null,
            exe["size"]?.jsonPrimitive?.longOrNull ?: 0,
            impronta(exe["digest"]?.jsonPrimitive?.contentOrNull),
        )
    }

    /** "sha256:ABC..." diventa "abc..."; qualunque altra cosa (altro algoritmo, lunghezza sbagliata) null. */
    private fun impronta(digest: String?): String? {
        val hex = digest?.takeIf { it.startsWith("sha256:", ignoreCase = true) }?.substringAfter(':')?.lowercase() ?: return null
        return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /**
     * Il controllo del file arrivato, prima di lanciarlo: null se si può installare, altrimenti il motivo in italiano.
     * [arrivati] sono i byte ricevuti, [sha256] la loro impronta, [inizio] i primi byte (un programma per Windows
     * comincia con "MZ"), [installata] la versione di questo Brotify.
     */
    fun problema(r: RilascioPc, arrivati: Long, sha256: String, inizio: ByteArray, installata: String): String? = when {
        r.byte > 0 && arrivati != r.byte ->
            TestiAggiornamentiPc.INTERROTTO.format(Locale.ITALIAN, arrivati / 1e6, r.byte / 1e6)
        r.sha256 == null -> TestiAggiornamentiPc.SENZA_IMPRONTA
        !r.sha256.equals(sha256, ignoreCase = true) -> TestiAggiornamentiPc.IMPRONTA_DIVERSA
        inizio.size < 2 || inizio[0] != 'M'.code.toByte() || inizio[1] != 'Z'.code.toByte() -> TestiAggiornamentiPc.NON_PROGRAMMA
        !piuNuova(r.versione, installata) -> TestiAggiornamentiPc.NON_PIU_NUOVO
        else -> null
    }

    /**
     * Il comando dell'installatore di Inno Setup per un aggiornamento: solo la finestra con la barra di avanzamento,
     * nessuna domanda, nessun riavvio del PC, Brotify chiuso se è ancora aperto; alla fine Inno Setup lo riapre solo perché c'è /RIAPRI=1
     * (lo script dell'installatore, nelle installazioni silenziose, altrimenti non avvia nulla).
     */
    fun comando(installatore: File): List<String> =
        listOf(installatore.absolutePath, "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS", "/RIAPRI=1")
}
