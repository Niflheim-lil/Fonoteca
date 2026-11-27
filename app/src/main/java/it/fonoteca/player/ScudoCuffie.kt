package it.fonoteca.player

import android.view.KeyEvent

/**
 * Cuffie che mandano "pausa" appena il brano parte (compito 58, 27/11/2026). Sul Redmi di Claudio le JBL Tune 530BT,
 * dopo che WhatsApp aveva preso l'audio per un video, rispondevano a ogni avvio con il comando AVRCP PAUSE entro
 * 50-100 ms: il brano si vedeva partire e si fermava subito, senza messaggi, per una decina di minuti.
 *
 * Regola: un tasto PAUSA che non viene da Brotify (cuffie, auto, altri telecomandi) e arriva entro [FINESTRA_MS]
 * dall'inizio della riproduzione si ignora. Una persona non preme pausa sulle cuffie un istante dopo aver fatto partire
 * il brano; la pausa dalla notifica, dal mini player e dal blocco schermo (che vengono da Brotify) vale sempre.
 * Solo il tasto PAUSA esplicito: PLAY_PAUSE e HEADSETHOOK restano a Media3, che li usa anche per il doppio tocco.
 */
object ScudoCuffie {
    const val FINESTRA_MS = 1500L

    /** [msDallAvvio] = millisecondi da quando il lettore ha iniziato a suonare (negativo o enorme = non sta partendo). */
    fun ignora(codiceTasto: Int, daBrotify: Boolean, msDallAvvio: Long): Boolean =
        codiceTasto == KeyEvent.KEYCODE_MEDIA_PAUSE && !daBrotify && msDallAvvio in 0 until FINESTRA_MS
}
