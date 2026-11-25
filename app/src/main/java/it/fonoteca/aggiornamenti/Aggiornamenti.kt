package it.fonoteca.aggiornamenti

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import it.fonoteca.BuildConfig
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.Request
import java.io.File

/** Un rilascio pubblicato (GitHub Releases): versione, novità in italiano, indirizzo dell'APK. */
data class Rilascio(val versione: String, val note: String, val urlApk: String, val byte: Long)

/**
 * Aggiornamenti che arrivano da soli (compiti 9 e 26): all'apertura, al massimo ogni 6 ore, si legge l'ultimo
 * rilascio; se è più nuovo compare l'avviso. Indirizzo in BuildConfig.AGGIORNAMENTI_URL (vuoto = controllo spento,
 * finché il repository GitHub non c'è: compito 24).
 */
object Aggiornamenti {
    private const val OGNI_MS = 6 * 60 * 60 * 1000L

    /** Confronto di versioni "0.1.10" > "0.1.9"; i suffissi (-prova) si ignorano. */
    fun piuNuova(a: String, b: String): Boolean {
        fun numeri(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val x = numeri(a); val y = numeri(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }) - (y.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    /** Lettura della risposta di GitHub ("releases/latest"): tag, testo delle novità, primo allegato .apk. */
    fun leggi(json: String): Rilascio? {
        val o = Json.parseToJsonElement(json).jsonObject
        val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
        val apk = o["assets"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true } ?: return null
        return Rilascio(tag.removePrefix("v"), o["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
            apk["browser_download_url"]?.jsonPrimitive?.content ?: return null, apk["size"]?.jsonPrimitive?.longOrNull ?: 0)
    }

    /** Il rilascio più nuovo di quello installato, oppure null. [forza] ignora l'intervallo di 6 ore. */
    suspend fun controlla(ctx: Context, forza: Boolean = false): Rilascio? = withContext(Dispatchers.IO) {
        val url = BuildConfig.AGGIORNAMENTI_URL.ifBlank { return@withContext null }
        val pref = ctx.getSharedPreferences("aggiornamenti", Context.MODE_PRIVATE)
        if (!forza && System.currentTimeMillis() - pref.getLong("ultimo", 0) < OGNI_MS) return@withContext null
        val r = runCatching {
            Rete.client.newCall(Request.Builder().url(url).header("Accept", "application/vnd.github+json").build()).execute().use {
                if (it.isSuccessful) leggi(it.body.string()) else null
            }
        }.getOrNull()
        pref.edit().putLong("ultimo", System.currentTimeMillis()).apply()
        r?.takeIf { piuNuova(it.versione, BuildConfig.VERSION_NAME) }
    }

    /** Scarica l'APK con l'avanzamento (0..1). */
    suspend fun scarica(ctx: Context, r: Rilascio, avanzamento: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "aggiornamenti").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "fonoteca-${r.versione}.apk")
        Rete.client.newCall(Request.Builder().url(r.urlApk).build()).execute().use { risposta ->
            if (!risposta.isSuccessful) error("HTTP ${risposta.code}")
            val totale = risposta.body.contentLength().takeIf { it > 0 } ?: r.byte
            risposta.body.byteStream().use { input -> f.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var letti = 0L
                while (true) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n); letti += n; if (totale > 0) avanzamento(letti.toFloat() / totale) }
            } }
        }
        f
    }

    /** Android chiede una volta di consentire a Fonoteca di installare app: se manca, si apre quella pagina. */
    fun puoInstallare(ctx: Context) = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()
    fun apriPermessoInstallazione(ctx: Context) = ctx.startActivity(
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Apre l'installazione di Android: l'aggiornamento va sopra la versione attuale, i dati restano. */
    fun installa(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.file", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Errori di rete ripetuti (ricerca, riproduzione): se c'è un aggiornamento, l'avviso dice che probabilmente risolve (compito 26). */
object Diagnostica {
    @Volatile var erroriRecenti = 0
    fun errore() { erroriRecenti++ }
    fun tuttoBene() { erroriRecenti = 0 }
}
