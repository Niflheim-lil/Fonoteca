package it.fonoteca.pc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.window.WindowState
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent

/**
 * true quando nessuno vede la finestra: ridotta a icona ([WindowState.isMinimized], che Compose tiene allineato a
 * Windows) o nascosta (dalla W11, chiusa nell'area di notifica). Allora sfondi e animazioni si fermano, come con
 * "Riduci animazioni", e il PC non disegna in sottofondo. Resta l'aggiornamento della posizione del brano (circa 4 disegni al secondo
 * della barra del lettore) quando suona la musica. Il telefono non ne sa niente: è il PC che lo passa alla radice
 * dei temi.
 */
@Composable
fun finestraFerma(stato: WindowState, finestra: Window): Boolean {
    // La finestra di Brotify parte visibile; da lì in poi la seguono gli eventi di AWT.
    var visibile by remember(finestra) { mutableStateOf(true) }
    DisposableEffect(finestra) {
        val ascolta = object : ComponentAdapter() {
            override fun componentShown(e: ComponentEvent?) { visibile = true }
            override fun componentHidden(e: ComponentEvent?) { visibile = false }
        }
        finestra.addComponentListener(ascolta)
        onDispose { finestra.removeComponentListener(ascolta) }
    }
    return stato.isMinimized || !visibile
}

/**
 * I fotogrammi disegnati dalla finestra, per provare che ridotta a icona non ne disegna (STATO, nelle cartelle di
 * prova). Si conta sulla radice del contenuto, che la finestra ridisegna a ogni fotogramma. Solo dal thread
 * dell'interfaccia.
 */
class ContatoreFotogrammi {
    var disegnati = 0L
        private set

    val modificatore: Modifier = Modifier.drawWithContent { disegnati++; drawContent() }
}
