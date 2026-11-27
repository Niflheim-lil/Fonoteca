package it.fonoteca.home

import android.content.Context
import androidx.work.*
import it.fonoteca.FonotecaApp
import java.util.concurrent.TimeUnit

/**
 * Ogni giorno (con la rete): aggiorna la Home; il lunedì rifà le raccolte della settimana (compito 30).
 * Resta nell'app con questo pacchetto e questo nome: WorkManager ritrova il lavoro 'home' già in coda per nome di classe.
 */
class LavoroHome(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        (applicationContext as FonotecaApp).home.aggiorna()
        return Result.success()
    }
    companion object {
        fun pianifica(ctx: Context) = WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "home", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LavoroHome>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }
}
