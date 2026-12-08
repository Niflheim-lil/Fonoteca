package it.fonoteca.allineamento

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.fonoteca.FonotecaApp
import java.util.concurrent.TimeUnit

/**
 * Il lavoro periodico "allineamento" (piano 3.4, domanda 4): ogni 15-30 minuti, solo su una rete non a consumo (il
 * Wi-Fi di casa), il telefono si fa trovare per al massimo un minuto e chiude dopo il primo giro con il PC. È un lavoro
 * normale, senza notifica e senza servizio in primo piano. Esiste solo se c'è un PC abbinato. Con l'hotspot acceso e i
 * dati a consumo il vincolo non vale: lì l'allineamento arriva quando Brotify è aperto o suona.
 * Resta in questo pacchetto con questo nome: WorkManager ritrova il lavoro in coda per nome di classe.
 */
class LavoroAllineamento(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        (applicationContext as FonotecaApp).allineamento.lavora()
        return Result.success()
    }

    companion object {
        private const val NOME = "allineamento"

        /** Ogni 30 minuti, in un momento qualunque degli ultimi 15: fra un giro e l'altro da 15 a 30 minuti circa. */
        fun pianifica(ctx: Context) = WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            NOME, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LavoroAllineamento>(30, TimeUnit.MINUTES, 15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()).build(),
        )

        fun togli(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork(NOME)
    }
}
