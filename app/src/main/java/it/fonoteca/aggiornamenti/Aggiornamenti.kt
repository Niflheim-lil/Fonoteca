package it.fonoteca.aggiornamenti

import it.fonoteca.Marchio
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

    /**
     * Confronto di versioni "0.1.10" > "0.1.9". A numeri uguali la versione senza suffisso è più nuova di quella con
     * il suffisso (-anteprima1, -prova): chi ha provato un'anteprima riceve l'avviso quando esce la versione vera.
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

    /** Lettura della risposta di GitHub ("releases/latest"): tag, testo delle novità, primo allegato .apk. */
    fun leggi(json: String): Rilascio? {
        val o = Json.parseToJsonElement(json).jsonObject
        val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
        val apk = o["assets"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true } ?: return null
        return Rilascio(tag.removePrefix("v"), o["body"]?.jsonPrimitive?.contentOrNull.orEmpty().trim(),
            apk["browser_download_url"]?.jsonPrimitive?.content ?: return null, apk["size"]?.jsonPrimitive?.longOrNull ?: 0)
    }

    /** L'aggiornamento trovato, da mostrare nell'avviso (all'apertura o con "Controlla adesso" nelle Impostazioni). */
    val trovato = kotlinx.coroutines.flow.MutableStateFlow<Rilascio?>(null)

    /** Il rilascio più nuovo di quello installato, oppure null. [forza] ignora l'intervallo di 6 ore. */
    suspend fun controlla(ctx: Context, forza: Boolean = false): Rilascio? {
        if (BuildConfig.AGGIORNAMENTI_URL.isBlank()) return null
        val pref = ctx.getSharedPreferences("aggiornamenti", Context.MODE_PRIVATE)
        if (!forza && System.currentTimeMillis() - pref.getLong("ultimo", 0) < OGNI_MS) return null
        return cercaAdesso(ctx).getOrNull()
    }

    /** Chiede subito a GitHub: successo con null = è già l'ultima versione; fallimento = rete o GitHub non rispondono. */
    suspend fun cercaAdesso(ctx: Context): kotlin.Result<Rilascio?> = withContext(Dispatchers.IO) {
        val url = BuildConfig.AGGIORNAMENTI_URL.ifBlank { return@withContext kotlin.Result.success(null) }
        runCatching {
            Rete.client.newCall(Request.Builder().url(url).header("Accept", "application/vnd.github+json").build()).execute().use {
                if (!it.isSuccessful) error("GitHub ha risposto ${it.code}")
                leggi(it.body.string())
            }
        }.also { if (it.isSuccess) ctx.getSharedPreferences("aggiornamenti", Context.MODE_PRIVATE).edit().putLong("ultimo", System.currentTimeMillis()).apply() }
            .map { r -> r?.takeIf { piuNuova(it.versione, BuildConfig.VERSION_NAME) } }
    }

    /** Scarica l'APK con l'avanzamento (0..1). */
    suspend fun scarica(ctx: Context, r: Rilascio, avanzamento: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "aggiornamenti").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "brotify-${r.versione}.apk")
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

    // ------------------------------------------------------------ Controllo prima dell'installazione (piano 26/11, punto 3)

    /** Quello che conta di un APK (o dell'app installata): nome del pacchetto, versione, impronte SHA-256 delle firme. */
    data class Identita(val pacchetto: String, val versione: Long, val firme: Set<String>)

    /**
     * Il controllo vero e proprio, senza Android (si prova con i test): null se l'APK si può installare sopra l'app,
     * altrimenti il motivo in italiano. [scaricati] sono i byte arrivati, [attesi] quelli dichiarati da GitHub.
     */
    fun problema(attesi: Long, scaricati: Long, apk: Identita?, installata: Identita): String? = when {
        attesi > 0 && scaricati != attesi ->
            "Lo scaricamento si è interrotto (%.1f MB su %.1f): riprova.".format(java.util.Locale.ITALIAN, scaricati / 1e6, attesi / 1e6)
        apk == null -> "Il file scaricato non è un'app valida: riprova più tardi."
        apk.pacchetto != installata.pacchetto -> "Il file scaricato non è un aggiornamento di ${Marchio.NOME} (è «${apk.pacchetto}»): non lo installo."
        apk.versione <= installata.versione -> "Il file scaricato non è più nuovo della versione installata: non serve installarlo."
        apk.firme.isEmpty() || installata.firme.isEmpty() -> null   // Android non ha dato le firme: decide l'installatore
        apk.firme.intersect(installata.firme).isEmpty() ->
            "Il file scaricato è firmato con una chiave diversa: Android non lo installerebbe sopra l'app che hai, che resta com'è."
        else -> null
    }

    /** Legge pacchetto, versione e firme dell'APK [f] (null se il file non è un APK leggibile, ad esempio troncato). */
    fun identitaApk(ctx: Context, f: File): Identita? = runCatching {
        val pm = ctx.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(f.path, android.content.pm.PackageManager.PackageInfoFlags.of(flagFirme().toLong()))
            else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(f.path, flagFirme())
        info?.let(::identita)
    }.getOrNull()

    /** La stessa cosa per l'app installata. */
    fun identitaInstallata(ctx: Context): Identita {
        val pm = ctx.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(flagFirme().toLong()))
            else @Suppress("DEPRECATION") pm.getPackageInfo(ctx.packageName, flagFirme())
        return identita(info)
    }

    @Suppress("DEPRECATION")
    private fun flagFirme() = if (Build.VERSION.SDK_INT >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES else android.content.pm.PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun identita(info: android.content.pm.PackageInfo): Identita {
        val firme = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.let { s ->
            (if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory).orEmpty().toList()
        }.orEmpty() else info.signatures.orEmpty().toList()
        val sha = java.security.MessageDigest.getInstance("SHA-256")
        return Identita(info.packageName, androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info),
            firme.map { sha.digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }.toSet())
    }

    /** Controlla l'APK scaricato contro l'app installata: null se va bene, altrimenti il motivo. */
    fun verifica(ctx: Context, r: Rilascio, apk: File): String? =
        problema(r.byte, apk.length(), identitaApk(ctx, apk), identitaInstallata(ctx)).also { motivo ->
            if (motivo != null) { android.util.Log.w("Aggiornamenti", "APK ${r.versione} scartato: $motivo"); apk.delete() }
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
