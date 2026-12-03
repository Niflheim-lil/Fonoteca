package it.fonoteca.pc.suono

import it.fonoteca.player.audio.Dissolvenza

/**
 * Il timer di spegnimento del telefono (mappa lettore-pc 2.13: `fattoreTimer` e `volumeDissolvenza` di
 * ServizioFonoteca), la parte che si calcola: quanto vale il volume in un dato momento. Lo stato è
 * [it.fonoteca.player.audio.TimerSpegnimento] del modulo suono, lo stesso che imposta la pagina Timer del comune; il
 * Motore lo applica come guadagno in più e allo scadere mette in pausa.
 */
object RegolaTimer {
    /** A minuti sfumano gli ultimi 10 s. */
    const val SFUMATURA_MINUTI_MS = 10_000L
    /** "Alla fine del brano" sfumano gli ultimi 8 s del brano. */
    const val SFUMATURA_FINE_BRANO_MS = 8_000L

    /** Il timer a minuti ([scadenzaMs], 0 se spento) è scaduto in [adessoMs]: si mette in pausa e si annulla. */
    fun scaduto(scadenzaMs: Long, adessoMs: Long): Boolean = scadenzaMs > 0 && adessoMs >= scadenzaMs

    /**
     * Il volume del timer a minuti: pieno fino agli ultimi 10 s, poi la curva d'uscita della dissolvenza. A timer
     * scaduto zero, non pieno come il telefono (che mette in pausa nello stesso giro): sul PC la pausa passa da una rampa
     * e nel frattempo il volume non deve tornare su.
     */
    fun minuti(scadenzaMs: Long, adessoMs: Long): Float {
        if (scadenzaMs <= 0) return 1f
        val resta = scadenzaMs - adessoMs
        return if (resta <= 0) 0f else Dissolvenza.uscita(resta, SFUMATURA_MINUTI_MS)
    }

    /**
     * Il volume del timer "alla fine del brano" a [posizioneMs] di un brano lungo [durataMs]: con la durata che non si
     * sa (null o 0) niente sfumatura, come il telefono.
     */
    fun fineBrano(aFineBrano: Boolean, durataMs: Long?, posizioneMs: Long): Float =
        if (!aFineBrano || durataMs == null || durataMs <= 0) 1f
        else Dissolvenza.uscita(durataMs - posizioneMs, SFUMATURA_FINE_BRANO_MS)

    /** Il guadagno del timer: dei due vale il più basso, come `minOf` del telefono. */
    fun fattore(scadenzaMs: Long, aFineBrano: Boolean, adessoMs: Long, durataMs: Long?, posizioneMs: Long): Float =
        minOf(minuti(scadenzaMs, adessoMs), fineBrano(aFineBrano, durataMs, posizioneMs))
}
