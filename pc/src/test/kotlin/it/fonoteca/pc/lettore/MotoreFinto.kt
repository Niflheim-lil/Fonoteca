package it.fonoteca.pc.lettore

import it.fonoteca.dati.Ascolto
import it.fonoteca.pc.suono.AscoltatoreMotore
import it.fonoteca.pc.suono.MotivoCambio
import it.fonoteca.pc.suono.MotivoFermata
import it.fonoteca.pc.suono.MotoreAudio
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio

/**
 * Il Motore finto delle prove del LettorePc: annota i comandi come righe di testo e lascia alla prova generare gli
 * eventi, come li manderebbe il Motore vero (che a ogni apertura svuota il posto del successivo). Niente suono, niente
 * rete: un "apri" che suona è l'unico comando che sul PC chiede un indirizzo.
 */
class MotoreFinto : MotoreAudio {
    override var ascoltatore: AscoltatoreMotore? = null
    val comandi = mutableListOf<String>()
    private var ultimoAperto: Brano? = null
    var successivo: Brano? = null; private set

    override fun apri(brano: Brano, daMs: Long, suona: Boolean, entrataLunga: Boolean) {
        comandi += "apri ${brano.id} da $daMs" + (if (suona) "" else " fermo") + (if (entrataLunga) " lunga" else "")
        ultimoAperto = brano; successivo = null
    }
    override fun impostaSuccessivo(brano: Brano?) { comandi += "successivo ${brano?.id ?: "nessuno"}"; successivo = brano }
    override fun pausa() { comandi += "pausa" }
    override fun riprendi() { comandi += "riprendi" }
    override fun salta(ms: Long) { comandi += "salta $ms" }
    /** Come il Motore vero: si passa al successivo impostato (confermaApertura manda il suo cambio), se c'è. */
    override fun prossimo() {
        comandi += "prossimo"
        successivo?.let { ultimoAperto = it; successivo = null }
    }
    override fun ferma() { comandi += "ferma" }
    /** Le code nuove annunciate (non finiscono fra i comandi: non chiedono niente e non muovono niente). */
    var codeNuove = 0; private set
    override fun codaNuova() { codeNuove++ }

    private val a get() = ascoltatore!!

    /** Il Motore ha eseguito l'ultima apertura. */
    fun confermaApertura() = a.alCambio(ultimoAperto!!, MotivoCambio.COMANDO)

    /** Il brano finisce: si passa al successivo impostato o, senza, la coda finisce. */
    fun finisceDaSolo() {
        val s = successivo
        if (s == null) a.allaFine() else { ultimoAperto = s; successivo = null; a.alCambio(s, MotivoCambio.AUTO) }
    }

    /** Un passaggio da solo a [b], qualunque cosa dica il posto del successivo (eventi arrivati in ritardo). */
    fun passa(b: Brano) = a.alCambio(b, MotivoCambio.AUTO)
    fun errore(rifiuto: Boolean = false) = a.alErrore(ultimoAperto!!, rifiuto)
    fun fermata(motivo: MotivoFermata) = a.allaFermata(ultimoAperto!!, motivo)
    fun pausaDelTimer() = a.allaPausaDelTimer()
    fun posizione(ms: Long, durataMs: Long? = null) = a.allaPosizione(ms, durataMs)
}

/** I ganci finti: annotano cronologia, modi salvati e richieste della radio, a cui la prova risponde a mano. */
class GanciFinti : GanciLettore {
    class Richiesta(val seme: Brano, val presenti: List<Brano>, val modo: ModoRadio?, val risposta: (List<Brano>) -> Unit)

    val ascolti = mutableListOf<Ascolto>()
    /** Il brano di ogni riga di [ascolti]. */
    val braniAscoltati = mutableListOf<Brano>()
    val modi = mutableListOf<ModoRadio>()
    val radio = mutableListOf<Richiesta>()
    val rifatte = mutableListOf<Richiesta>()
    val fermate = mutableListOf<MotivoFermata>()

    override fun fermata(motivo: MotivoFermata) { fermate += motivo }
    override fun salvaModoRadio(m: ModoRadio) { modi += m }
    override fun ascolto(a: Ascolto, brano: Brano) { ascolti += a; braniAscoltati += brano }
    override fun radioAFineCoda(seme: Brano, presenti: List<Brano>, modo: ModoRadio?, risposta: (List<Brano>) -> Unit) { radio += Richiesta(seme, presenti, modo, risposta) }
    override fun rifaiRadio(seme: Brano, presenti: List<Brano>, modo: ModoRadio, risposta: (List<Brano>) -> Unit) { rifatte += Richiesta(seme, presenti, modo, risposta) }
}
