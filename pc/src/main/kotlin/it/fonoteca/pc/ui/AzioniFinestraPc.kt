package it.fonoteca.pc.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import it.fonoteca.pc.AzioniFinestra
import it.fonoteca.pc.StatoFinestra
import it.fonoteca.ui.Scheda
import java.awt.Frame
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

/**
 * Le azioni del socket sulla finestra vera. Il socket gira su un altro thread, Compose e AWT vogliono il thread
 * dell'interfaccia: ogni azione passa da [suInterfaccia]. [stato] e [finestra] li assegna la Window appena esistono.
 */
class AzioniFinestraPc(private val guscio: StatoGuscioPc) : AzioniFinestra {
    var stato: WindowState? = null
    @Volatile var finestra: Frame? = null
    var uscitaRichiesta by mutableStateOf(false)
        private set

    override fun mostra() { suInterfaccia {
        stato?.isMinimized = false
        finestra?.let {
            it.extendedState = it.extendedState and Frame.ICONIFIED.inv()
            // Il processo principale non è in primo piano: Windows lascia solo lampeggiare la barra, salvo questo ripiego.
            if (!it.isAlwaysOnTop) { it.isAlwaysOnTop = true; it.isAlwaysOnTop = false }
            it.toFront()
            it.requestFocus()
        }
    } }

    override fun stato(): StatoFinestra = suInterfaccia {
        val misura = stato?.size
        val disposizione = guscio.disposizione
        StatoFinestra(
            larghezza = misura?.width?.value?.roundToInt() ?: 0,
            altezza = misura?.height?.value?.roundToInt() ?: 0,
            scheda = guscio.nav.scheda.name,
            pagine = guscio.nav.pila.map { it.toString() },
            layout = disposizione?.layout?.nome,
            pannello = disposizione?.let { guscio.pannello.visibile(it)?.chiave },
        )
    }

    override fun esci() { suInterfaccia { uscitaRichiesta = true } }

    override fun scegliScheda(scheda: Scheda) { suInterfaccia { guscio.scegliScheda(scheda) } }

    override fun misura(larghezza: Int, altezza: Int) { suInterfaccia {
        stato?.let {
            it.placement = WindowPlacement.Floating
            it.size = DpSize(larghezza.dp, altezza.dp)
        }
    } }

    private fun <T> suInterfaccia(azione: () -> T): T {
        if (SwingUtilities.isEventDispatchThread()) return azione()
        var risultato: Result<T>? = null
        SwingUtilities.invokeAndWait { risultato = runCatching(azione) }
        return risultato!!.getOrThrow()
    }
}
