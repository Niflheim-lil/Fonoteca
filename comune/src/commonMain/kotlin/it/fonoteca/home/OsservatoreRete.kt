package it.fonoteca.home

/**
 * Avvisa quando la rete torna, perché la Home rimasta senza rete si prepari da sola (oltre al tasto "Riprova").
 * [allaRiconnessione] può chiamare l'azione anche subito, se la rete c'è già, e da un thread qualunque; chiudendo
 * il valore restituito l'avviso smette.
 */
fun interface OsservatoreRete {
    fun allaRiconnessione(azione: () -> Unit): AutoCloseable
}
