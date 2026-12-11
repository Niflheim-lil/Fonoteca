package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Brano
import kotlin.math.log10
import kotlin.math.pow

/** Perché è cambiato il brano in ascolto: da solo (fine del precedente, o precedente rotto) o per un comando. */
enum class MotivoCambio { AUTO, COMANDO }

/** Perché il Motore si è fermato da solo in pausa, senza scorrere la coda. */
enum class MotivoFermata {
    /** Il terzo brano di fila che non si apre: con 2000 preferiti rotti sarebbero migliaia di richieste a YouTube. */
    TRE_BRANI_ROTTI,
    /** YouTube ha chiesto una pausa (Vigile): ogni nuova richiesta fallirebbe subito. */
    YOUTUBE_IN_PAUSA,
    /** L'uscita audio non si apre o si è persa (cuffie staccate, dispositivo cambiato): il play riprova ad aprirla. */
    USCITA_AUDIO,
}

/**
 * Chi comanda il Motore (sul PC il LettorePc della W6) ascolta qui. Gli eventi arrivano in ordine, uno per volta, sul
 * dispatcher passato al Motore (sul PC il thread di Swing).
 *
 * A ogni [alCambio] il posto del successivo si svuota: chi comanda risponde con [Motore.impostaSuccessivo], anche
 * null. Se un brano finisce o non si apre prima della risposta, il Motore la aspetta per un paio di secondi.
 */
interface AscoltatoreMotore {
    fun alCambio(brano: Brano, motivo: MotivoCambio) {}
    /** La coda è finita: il brano resta quello di prima, fermo alla fine (play lo fa ripartire da capo). */
    fun allaFine() {}
    /** [brano] non si apre; [rifiuto] se è YouTube che rifiuta (pausa del Vigile, 429). */
    fun alErrore(brano: Brano, rifiuto: Boolean) {}
    /** Il Motore si è fermato da solo in pausa su [brano] (play lo riprova). */
    fun allaFermata(brano: Brano, motivo: MotivoFermata) {}
    /**
     * Il timer di spegnimento ha messo in pausa (scaduto, o "alla fine del brano" dopo il cambio al brano dopo, che resta
     * fermo); il timer è già annullato. Play riprende come dopo una pausa qualunque.
     */
    fun allaPausaDelTimer() {}
    /** Posizione di quello che si sente, al più quattro volte al secondo. */
    fun allaPosizione(posizioneMs: Long, durataMs: Long?) {}
    /** Il brano si sta aprendo, riaprendo o aspetta la rete. */
    fun alCaricamento(inCaricamento: Boolean) {}
}

/**
 * Chi trova gli indirizzi dei brani: sul PC il RisolutorePc della W5a (cache di 4 ore), nelle prove uno finto. Il
 * Motore chiede un indirizzo solo per il brano da suonare e per il successivo scelto da chi comanda.
 */
interface RisolutoreAudio {
    fun risolvi(brano: Brano): Sorgente
    /** L'indirizzo di [brano] non vale più (scaduto, 403): il prossimo [risolvi] ne chiede uno nuovo. */
    fun dimentica(brano: Brano)
}

/**
 * Il volume dell'app sul PC, da 0 a 100 %, in decibel: curva a potenza 2,5 come i lettori comuni (75 % = -6 dB,
 * 50 % = -15 dB, 25 % = -30 dB, 10 % = -50 dB, 5 % = -65 dB), 0 % muto. Fino alla 0.11 era lineare (5 % = -26 dB):
 * col PC di casa anche al minimo suonava forte (11/12, Claudio). Ora la parte bassa della barra è davvero piano.
 */
object VolumeApp {
    /** L'esponente della curva: l'ampiezza è (percento / 100) elevato a questo. */
    const val ESPONENTE = 2.5f

    fun db(percento: Int): Float = if (percento <= 0) Float.NEGATIVE_INFINITY else ESPONENTE * 20f * log10(percento.coerceAtMost(100) / 100f)

    fun ampiezza(percento: Int): Float = if (percento <= 0) 0f else 10f.pow(db(percento) / 20f)
}
