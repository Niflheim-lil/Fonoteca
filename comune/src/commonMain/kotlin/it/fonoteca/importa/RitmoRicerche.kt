package it.fonoteca.importa

import it.fonoteca.sorgenti.Vigile
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Ritmo delle ricerche dell'importazione: al massimo una ogni [intervalloMs]; dopo un rifiuto di YouTube tutti
 * aspettano [pausaMs]. È il Ritmo del telefono (ImportaSpotify.kt) con gli stessi numeri; il nome è diverso perché
 * una classe it.fonoteca.importa.Ritmo nel comune farebbe fallire l'APK con una classe doppia. L'[orologio] si passa
 * da fuori solo perché le prove lo leggano dal tempo virtuale delle coroutine.
 */
class RitmoRicerche(
    private val intervalloMs: Long = 800,
    private val pausaMs: Long = 60_000,
    private val orologio: () -> Long = System::currentTimeMillis,
) {
    private val blocco = Mutex()
    private var prossimo = 0L
    @Volatile var rifiutiDiFila = 0
        private set

    suspend fun attendi() {
        val attesa = blocco.withLock {
            val adesso = orologio()
            val quando = maxOf(adesso, prossimo)
            prossimo = quando + intervalloMs
            quando - adesso
        }
        if (attesa > 0) delay(attesa)
    }

    suspend fun rifiutato() = blocco.withLock {
        prossimo = maxOf(prossimo, orologio() + pausaMs)
        rifiutiDiFila++
    }

    fun riuscito() { rifiutiDiFila = 0 }

    companion object {
        fun eRifiuto(e: Throwable) = Vigile.eRifiuto(e) || e.message?.let { "risposto 403" in it || "risposto 429" in it } == true
    }
}
