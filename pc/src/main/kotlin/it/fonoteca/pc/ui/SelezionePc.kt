package it.fonoteca.pc.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.atomic.AtomicLong

/** Quello che sa fare una riga selezionata: suonare (Invio), aprire il suo menu (Maiusc+F10), spostarsi nella Coda (Alt+su/giù). */
class AzioniRiga(val suona: (() -> Unit)?, val menu: () -> Unit, val sposta: ((Int) -> Unit)?)

/**
 * La riga selezionata della finestra: una sola alla volta, quindi una sola per pagina (cambiando pagina o scheda il
 * guscio la toglie). Ogni riga ha un numero suo ([nuovaRiga], ricordato anche quando la lista la scorre via), e a ogni
 * composizione rinnova le sue azioni: Invio e Alt+su/giù usano sempre la lista e la posizione di adesso.
 */
@Stable
class SelezionePc {
    /** Il numero della riga selezionata, o null. */
    var riga by mutableStateOf<Long?>(null)
        private set

    private var azioni: AzioniRiga? = null

    fun seleziona(riga: Long, azioni: AzioniRiga) {
        this.riga = riga
        this.azioni = azioni
    }

    /** La riga [riga] ricomposta: se è la selezionata, da ora valgono le sue [azioni] nuove. */
    fun rinnova(riga: Long, azioni: AzioniRiga) {
        if (this.riga == riga) this.azioni = azioni
    }

    fun pulisci() {
        riga = null
        azioni = null
    }

    /** Invio: suona la riga selezionata. False se non c'è (il tasto resta a chi ha il fuoco). */
    fun suona(): Boolean = azioni?.suona?.let { it(); true } ?: false

    /** Maiusc+F10: il menu della riga selezionata. */
    fun menu(): Boolean = azioni?.menu?.let { it(); true } ?: false

    /** Alt+su/giù: sposta di [passo] la riga selezionata, se è una riga della Coda. */
    fun sposta(passo: Int): Boolean = azioni?.sposta?.let { it(passo); true } ?: false

    companion object {
        private val contatore = AtomicLong()

        /** Un numero nuovo per una riga. */
        fun nuovaRiga(): Long = contatore.incrementAndGet()
    }
}

/**
 * La pressione all'istante [ora] (ms) è il secondo clic di un doppio clic? Sì se arriva entro [attesaMs] dalla
 * pressione di prima ([prima], 0 se non ce n'è una) e il mouse si è mosso al massimo di [tolleranza] px ([distanza]).
 */
fun eDoppioClic(prima: Long, ora: Long, distanza: Float, attesaMs: Long, tolleranza: Float): Boolean =
    prima > 0 && ora - prima in 0..attesaMs && distanza <= tolleranza
