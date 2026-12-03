package it.fonoteca.pc.lettore

import it.fonoteca.dati.Ascolto
import it.fonoteca.pc.suono.MotivoFermata
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Quello che il lettore del PC lascia fare ad altri: la scelta della radio salvata e la ricerca dei suoi brani (W7b,
 * [RadioPc]), la cronologia degli ascolti (W7a), l'avviso della fermata. Nelle prove un finto che annota. Le risposte possono arrivare
 * da qualunque thread: il lettore le riporta sul suo.
 */
interface GanciLettore {
    /** La scelta della radio salvata; senza salvataggio, quella di partenza. */
    val modoRadio: Flow<ModoRadio> get() = flowOf(ModoRadio.GENERE)

    fun salvaModoRadio(m: ModoRadio) {}

    /**
     * Una riga per la cronologia, già decisa dalle regole del telefono ([it.fonoteca.player.RegolaAscolto]), con il
     * [brano] ascoltato: come sul telefono va messo fra i brani conosciuti prima della riga (la cronologia lo vuole lì).
     */
    fun ascolto(a: Ascolto, brano: Brano) {}

    /**
     * La radio a fine coda: brani simili a [seme], nel modo [modo] appena scelto dal lettore (null: quello salvato,
     * perché il salvataggio può non essere ancora finito), che non siano già in [presenti]. [risposta] va chiamata una
     * volta, anche con una lista vuota (rete, YouTube, radio spenta).
     */
    fun radioAFineCoda(seme: Brano, presenti: List<Brano>, modo: ModoRadio?, risposta: (List<Brano>) -> Unit) {}

    /**
     * La radio rifatta nel modo [modo] dopo un cambio di linguetta nella Coda; [risposta] come sopra, salvo per una
     * ricerca superata da un cambio nuovo, che si può annullare senza risposta (il suo turno è già chiuso).
     */
    fun rifaiRadio(seme: Brano, presenti: List<Brano>, modo: ModoRadio, risposta: (List<Brano>) -> Unit) {}

    /**
     * Solo sul PC: il Motore si è fermato da solo (terzo brano rotto di fila, YouTube in pausa). Il telefono si ferma in
     * silenzio; la finestra lo dice con un avviso. Arriva sul thread del lettore.
     */
    fun fermata(motivo: MotivoFermata) {}
}
