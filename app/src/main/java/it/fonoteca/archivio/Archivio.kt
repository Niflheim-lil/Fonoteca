package it.fonoteca.archivio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.*
import it.fonoteca.FonotecaApp
import it.fonoteca.R
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Flussi
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

enum class StatoLavoro { IN_CORSO, IN_ATTESA, FERMO }

/**
 * La fonoteca vera (compito 11): ogni brano archiviato riceve subito il suo numero FNT e viene scaricato in
 * sottofondo nella memoria privata dell'app (decisione di Claudio: privati). Si ascolta anche senza rete.
 * Per ora si archiviano i brani di YouTube Music; SoundCloud solo se offre un file intero (non a segmenti).
 */
object Archivio {
    private const val LAVORO = "archivio"
    fun cartella(ctx: Context) = File(ctx.filesDir, "archivio").apply { mkdirs() }

    /** Numero FNT subito, download in coda. */
    fun archivia(ctx: Context, brani: List<Brano>) {
        val app = ctx.applicationContext as FonotecaApp
        app.ambito.launch(Dispatchers.IO) {
            app.db.brani().inserisciSeMancano(brani.distinctBy { it.chiave() }.map { it.entita() })
            app.db.catalogo().archiviaTutti(brani.map { it.chiave() }, System.currentTimeMillis())
            avviaLavoro(ctx)
        }
    }

    /** "Solo con il Wi-Fi" (Impostazioni → Scaricamenti): la tiene aggiornata FonotecaApp dalle preferenze. */
    @Volatile var soloWifi = false

    /**
     * Mette in coda il lavoro di scaricamento. Con [sostituisci] il lavoro già in coda (o in corso) si rifà da capo con
     * il vincolo di rete attuale: serve quando cambia "Solo con il Wi-Fi" e per "Riprova i mancanti" (subito, senza
     * aspettare la pausa tra un tentativo e l'altro). I file a metà si riprendono dall'inizio, il numero FNT resta.
     */
    fun avviaLavoro(ctx: Context, sostituisci: Boolean = false) {
        val rete = if (soloWifi) NetworkType.UNMETERED else NetworkType.CONNECTED
        val richiesta = OneTimeWorkRequestBuilder<LavoroArchivio>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(rete).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, java.time.Duration.ofSeconds(30))
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(LAVORO, if (sostituisci) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, richiesta)
    }

    /** Lo stato del lavoro di scaricamento: in corso, in attesa (della rete o del prossimo tentativo), fermo. */
    fun stato(ctx: Context): kotlinx.coroutines.flow.Flow<StatoLavoro> =
        WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow(LAVORO).map { l ->
            when {
                l.any { it.state == WorkInfo.State.RUNNING } -> StatoLavoro.IN_CORSO
                l.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED } -> StatoLavoro.IN_ATTESA
                else -> StatoLavoro.FERMO
            }
        }

    /** Toglie dall'archivio: cancella il file; il numero FNT resta riservato a quel brano (se lo si riarchivia torna lo stesso). */
    fun togli(ctx: Context, chiave: String) {
        val app = ctx.applicationContext as FonotecaApp
        app.ambito.launch(Dispatchers.IO) {
            val v = app.db.catalogo().voceDi(chiave) ?: return@launch
            v.file?.let { File(it).delete() }
            app.db.catalogo().segnaRimosso(v.fnt, System.currentTimeMillis())
        }
    }

    /** Il file locale di un brano archiviato, se c'è (lo usa il player per suonare senza rete). */
    suspend fun fileDi(ctx: Context, chiave: String): String? {
        val app = ctx.applicationContext as FonotecaApp
        return app.db.catalogo().voceDi(chiave)?.takeIf { it.rimossoIl == null }?.file?.takeIf { File(it).length() > 0 }
    }
}

class LavoroArchivio(ctx: Context, parametri: WorkerParameters) : CoroutineWorker(ctx, parametri) {
    private val app = ctx.applicationContext as FonotecaApp
    private val canale = "archivio"

    override suspend fun doWork(): Result = withContext(Dispatchers.IO + it.fonoteca.sorgenti.Vigile.sottofondo()) {
        Rete.inizializza()
        val daFare = app.db.catalogo().daScaricare()
        if (daFare.isEmpty()) return@withContext Result.success()
        val errori = java.util.concurrent.atomic.AtomicInteger(0)
        val fatti = java.util.concurrent.atomic.AtomicInteger(0)
        // Tre brani alla volta (26/11, richiesta di Claudio: un album intero insieme). Non di più: YouTube blocca chi
        // chiede troppo e troppo in fretta (lezione della notte del 26/11).
        val insieme = kotlinx.coroutines.sync.Semaphore(IN_PARALLELO)
        runCatching { setForeground(avviso(0, daFare.size, "")) }
        kotlinx.coroutines.coroutineScope {
            daFare.forEach { voce ->
                launch {
                    insieme.withPermit {
                        val brano = app.db.brani().trova(voce.chiaveBrano)
                        try {
                            scarica(voce.fnt, voce.chiaveBrano)
                        } catch (e: it.fonoteca.sorgenti.SorgenteException) {
                            // Brano che YouTube o SoundCloud non riconoscono (indirizzo non valido, rimosso): errore definitivo, niente nuovi tentativi.
                            if (e.definitivo) {
                                Log.w("Archivio", "FNT ${voce.fnt} non disponibile: ${e.cause?.message}")
                                app.db.catalogo().segnaRimosso(voce.fnt, System.currentTimeMillis())
                            } else { Log.w("Archivio", "FNT ${voce.fnt} non scaricato, riprovo più tardi", e); errori.incrementAndGet() }
                        } catch (e: NonArchiviabile) {
                            Log.w("Archivio", "FNT ${voce.fnt} non archiviabile: ${e.message}")
                            app.db.catalogo().segnaRimosso(voce.fnt, System.currentTimeMillis())
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w("Archivio", "FNT ${voce.fnt} non scaricato, riprovo più tardi", e)
                            errori.incrementAndGet()
                        }
                        runCatching { setForeground(avviso(fatti.incrementAndGet(), daFare.size, brano?.titolo ?: "")) }
                    }
                }
            }
        }
        if (errori.get() > 0) Result.retry() else Result.success()
    }

    companion object { const val IN_PARALLELO = 3 }

    private class NonArchiviabile(m: String) : Exception(m)

    private suspend fun scarica(fnt: Int, chiave: String) {
        val id = chiave.substringAfter(':')
        val flusso = when {
            chiave.startsWith("yt:") -> Flussi.youtube(id)
            else -> Flussi.soundcloud(id).also { if (!it.progressivo) throw NonArchiviabile("SoundCloud a segmenti") }
        }
        val estensione = when { flusso.formato.contains("opus", true) || flusso.formato.contains("webm", true) -> "webm"
            flusso.formato.contains("mp3", true) -> "mp3"; else -> "m4a" }
        val finale = File(Archivio.cartella(applicationContext), "%05d.%s".format(fnt, estensione))
        val temp = File(finale.path + ".parziale")
        // A blocchi da 2 MB: YouTube rallenta chi chiede tutto il file in una volta.
        temp.outputStream().use { out ->
            var da = 0L
            val blocco = 2L * 1024 * 1024
            while (true) {
                val req = Request.Builder().url(flusso.url).header("Range", "bytes=$da-${da + blocco - 1}")
                    .header("User-Agent", Rete.USER_AGENT_BROWSER).build()
                val letti = Rete.client.newCall(req).execute().use { r ->
                    if (r.code !in listOf(200, 206)) throw IOException("HTTP ${r.code}")
                    val dati = r.body.bytes(); out.write(dati)
                    if (r.code == 200) -1 else dati.size
                }
                if (letti < blocco) break
                da += letti
            }
        }
        if (temp.length() < 10_000) { temp.delete(); throw IOException("File troppo piccolo") }
        temp.renameTo(finale)
        app.db.catalogo().registraFile(fnt, finale.path, finale.length(), estensione)
        flusso.loudnessDb?.let { app.db.brani().impostaLoudness(chiave, it) }
        Log.i("Archivio", "FNT $fnt archiviato: ${finale.length() / 1024} KB")
    }

    private fun avviso(n: Int, totale: Int, titolo: String): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(canale, "Archivio", NotificationManager.IMPORTANCE_LOW))
        val notifica = NotificationCompat.Builder(applicationContext, canale)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle("Archivio $n di $totale")
            .setContentText(titolo)
            .setProgress(totale, n - 1, false)
            .setOngoing(true).setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(4242, notifica, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(4242, notifica)
    }
}
