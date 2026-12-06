package it.fonoteca.pc.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import it.fonoteca.pc.FinestraSalvata
import it.fonoteca.pc.MotoreGrafico
import it.fonoteca.pc.Riquadro
import it.fonoteca.ui.Scheda
import kotlin.math.roundToInt

/**
 * Quello che il guscio e i tasti comandano della finestra di Windows: la puntina "sempre in primo piano" e lo schermo
 * intero. Nelle foto e nelle prove senza finestra manca (null), e i loro tasti non compaiono.
 */
interface ComandiFinestra {
    val sempreInPrimoPiano: Boolean
    fun cambiaSempreInPrimoPiano()
    val schermoIntero: Boolean
    fun impostaSchermoIntero(attivo: Boolean)

    /**
     * La larghezza esterna della finestra (dp, bordi compresi), da cui si decidono il pannello accanto e la tabella dei
     * brani; null se non è nota.
     */
    val larghezzaFinestra: Float? get() = null
}

/**
 * La finestra di Windows oltre il guscio: visibile o nascosta nell'area di notifica, puntina, schermo intero, le
 * scelte delle Impostazioni del PC e la misura libera da ricordare. Nasce con quello che si era salvato ([salvata]);
 * [alCambioScelta] scrive le scelte appena cambiano (dal thread dell'interfaccia). [stato] lo assegna la Window.
 */
@Stable
class FinestraPc(salvata: FinestraSalvata = FinestraSalvata(), private val alCambioScelta: () -> Unit = {}) : ComandiFinestra {
    var stato by mutableStateOf<WindowState?>(null)

    /** false quando la X (con "Chiudi nell'area di notifica") o NASCONDI l'hanno nascosta: la musica continua. */
    var visibile by mutableStateOf(true)
        private set

    override var sempreInPrimoPiano by mutableStateOf(salvata.sempreInPrimoPiano)
        private set
    var chiudiNelVassoio by mutableStateOf(salvata.chiudiNelVassoio)
        private set
    var motoreGrafico by mutableStateOf(salvata.motoreGrafico)
        private set
    /** "Prendi i tasti multimediali anche se un'altra app li usa": Main la segue e prende o lascia i tasti. */
    var prendiTasti by mutableStateOf(salvata.prendiTasti)
        private set

    /** L'ultima misura e posizione della finestra libera (né ingrandita, né a schermo intero, né ridotta a icona). */
    var riquadroLibero: Riquadro? = salvata.riquadro

    /** Com'era la finestra prima dello schermo intero: si torna lì (e si ricorda quello, non lo schermo intero). */
    private var primaDelloSchermoIntero = WindowPlacement.Floating

    override val schermoIntero: Boolean get() = stato?.placement == WindowPlacement.Fullscreen

    /** Dallo stato della finestra, che Compose aggiorna a ogni cambio di misura (anche ingrandita e a schermo intero). */
    override val larghezzaFinestra: Float? get() = stato?.size?.width?.takeIf { it.isSpecified }?.value

    override fun impostaSchermoIntero(attivo: Boolean) {
        val s = stato ?: return
        if (attivo == schermoIntero) return
        if (attivo) {
            primaDelloSchermoIntero = s.placement
            s.placement = WindowPlacement.Fullscreen
        } else s.placement = primaDelloSchermoIntero
    }

    /** Ingrandita, anche se ora è a schermo intero partendo da ingrandita. */
    val massimizzata: Boolean get() = when (stato?.placement) {
        WindowPlacement.Maximized -> true
        WindowPlacement.Fullscreen -> primaDelloSchermoIntero == WindowPlacement.Maximized
        else -> false
    }

    override fun cambiaSempreInPrimoPiano() { sempreInPrimoPiano = !sempreInPrimoPiano; alCambioScelta() }

    fun cambiaChiudiNelVassoio(acceso: Boolean) { chiudiNelVassoio = acceso; alCambioScelta() }

    fun cambiaMotoreGrafico(m: MotoreGrafico) { motoreGrafico = m; alCambioScelta() }

    fun cambiaPrendiTasti(acceso: Boolean) { prendiTasti = acceso; alCambioScelta() }

    fun nascondi() { visibile = false }

    fun mostra() { visibile = true }

    /** Annota la misura libera della finestra, se ora lo è (la chiama Main a ogni cambio di misura, posizione e stato). */
    fun segui(s: WindowState) { riquadroDaStato(s)?.let { riquadroLibero = it } }

    /** Tutto quello da ricordare, con scheda, pannello e Testo staccato del [guscio]. */
    fun salvata(guscio: StatoGuscioPc) = FinestraSalvata(
        riquadro = riquadroLibero,
        massimizzata = massimizzata,
        scheda = guscio.nav.scheda.name,
        pannelloAperto = guscio.pannello.sceltaFatta,
        linguetta = guscio.pannello.linguetta.name,
        testoStaccato = guscio.pannello.testoStaccato,
        sempreInPrimoPiano = sempreInPrimoPiano,
        chiudiNelVassoio = chiudiNelVassoio,
        motoreGrafico = motoreGrafico,
        prendiTasti = prendiTasti,
    )
}

/** Misura e posizione di [s] se la finestra è libera e la posizione è nota; null se ingrandita, a schermo intero o ridotta. */
fun riquadroDaStato(s: WindowState): Riquadro? {
    if (s.placement != WindowPlacement.Floating || s.isMinimized || !s.position.isSpecified || !s.size.isSpecified) return null
    return Riquadro(s.position.x.value.roundToInt(), s.position.y.value.roundToInt(), s.size.width.value.roundToInt(), s.size.height.value.roundToInt())
}

/** Il guscio come all'uscita di prima: la scheda e il pannello (linguetta, aperto o chiuso a mano, Testo staccato). */
fun StatoGuscioPc.ripristina(f: FinestraSalvata) {
    Scheda.entries.firstOrNull { it.name == f.scheda }?.let { nav.scegliScheda(it) }
    val linguetta = Linguetta.entries.firstOrNull { it.name == f.linguetta } ?: Linguetta.CODA
    pannello.ripristina(linguetta, f.pannelloAperto, f.testoStaccato)
}
