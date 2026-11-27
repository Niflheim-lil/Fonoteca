package it.fonoteca.ui.tema

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * La radice dei temi, la stessa per telefono e PC. Finché il motore non ha letto le impostazioni salvate mostra solo
 * il fondo scuro: così all'avvio non si vede per un attimo il tema sbagliato. Poi fornisce il tema scelto, le
 * animazioni ridotte (dalla scelta dell'utente o dal sistema) e il livello della musica che muove gli sfondi.
 */
@Composable
fun RadiceTema(temi: MotoreTemi, animazioniDiSistemaSpente: Boolean, livello: () -> Float, contenuto: @Composable () -> Unit) {
    val pronto by temi.pronto.collectAsStateWithLifecycle()
    val idTema by temi.tema.collectAsStateWithLifecycle()
    val impostazioni by temi.impostazioni.collectAsStateWithLifecycle()

    if (!pronto) {
        Box(Modifier.fillMaxSize().background(Color(0xFF08071A)))
        return
    }
    CompositionLocalProvider(
        LocalTema provides Temi.di(idTema),
        LocalAnimazioniRidotte provides (impostazioni.riduciAnimazioni || animazioniDiSistemaSpente),
        LocalLivelloAudio provides livello,
        content = contenuto,
    )
}
