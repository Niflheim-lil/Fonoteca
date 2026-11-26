package it.fonoteca.pc.suono

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Serbatoio circolare di campioni float fra chi decodifica (scrive, e aspetta se è pieno: FFmpeg rallenta da solo)
 * e il thread dell'audio (legge senza aspettare mai: se non c'è niente lo sa subito).
 */
class AnelloPcm(capacita: Int) {
    private val dati = FloatArray(capacita)
    private var testa = 0
    private var quanti = 0
    private var chiuso = false
    private val lucchetto = ReentrantLock()
    private val spazio = lucchetto.newCondition()

    /** Scrive tutti gli [n] campioni di [src], aspettando posto. false se il serbatoio è stato chiuso. */
    fun scrivi(src: FloatArray, n: Int): Boolean = lucchetto.withLock {
        var fatti = 0
        while (fatti < n) {
            while (quanti == dati.size && !chiuso) spazio.await()
            if (chiuso) return false
            val coda = (testa + quanti) % dati.size
            val k = minOf(n - fatti, dati.size - quanti, dati.size - coda)
            System.arraycopy(src, fatti, dati, coda, k)
            quanti += k; fatti += k
        }
        true
    }

    /** Legge fino a [n] campioni in [dst] da [da], senza aspettare. Restituisce quanti ne ha letti. */
    fun leggi(dst: FloatArray, da: Int, n: Int): Int = lucchetto.withLock {
        val totale = minOf(n, quanti)
        var letti = 0
        while (letti < totale) {
            val k = minOf(totale - letti, dati.size - testa)
            System.arraycopy(dati, testa, dst, da + letti, k)
            testa = (testa + k) % dati.size; quanti -= k; letti += k
        }
        if (letti > 0) spazio.signalAll()
        letti
    }

    val disponibili: Int get() = lucchetto.withLock { quanti }

    fun chiudi() = lucchetto.withLock { chiuso = true; spazio.signalAll() }
}
