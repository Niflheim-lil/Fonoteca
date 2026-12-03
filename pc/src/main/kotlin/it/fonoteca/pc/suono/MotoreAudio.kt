package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Brano

/**
 * Quello che il lettore del PC (LettorePc) chiede al suono: il [Motore] vero, nelle prove uno finto che registra i
 * comandi. Due posti, il brano in ascolto e il successivo: la coda la conosce solo chi comanda. I comandi si danno da
 * qualunque thread e si eseguono in ordine; gli eventi arrivano all'[ascoltatore], in ordine.
 */
interface MotoreAudio {
    var ascoltatore: AscoltatoreMotore?

    /**
     * Mette [brano] in ascolto da [daMs] (evento `alCambio` con [MotivoCambio.COMANDO]); con [suona] falso resta fermo
     * lì senza chiedere niente alla rete. Il posto del successivo si svuota. Con [entrataLunga] il brano entra come
     * dopo un passaggio da solo (lunga quanto la dissolvenza) invece dell'attimo contro lo scatto: la musica che riparte
     * con la radio a coda finita (entrataLungaAlProssimo del telefono).
     */
    fun apri(brano: Brano, daMs: Long = 0, suona: Boolean = true, entrataLunga: Boolean = false)

    /** Il brano che verrà dopo quello in ascolto (null: nessuno, la coda finisce lì). */
    fun impostaSuccessivo(brano: Brano?)
    fun pausa()

    /** Riprende; fermo (fine coda, errori, brano aperto senza suonare) apre il brano adesso, a fine coda da capo. */
    fun riprendi()
    fun salta(ms: Long)

    /** Passa subito al successivo impostato, se c'è. */
    fun prossimo()

    /** Ferma tutto e dimentica i due posti. */
    fun ferma()

    /**
     * Comincia una coda nuova: i brani già riprovati una volta dopo un errore tornano a valere un altro tentativo
     * (come `riprovati` del telefono, svuotato a ogni coda nuova). Non chiede niente alla rete.
     */
    fun codaNuova() {}
}
