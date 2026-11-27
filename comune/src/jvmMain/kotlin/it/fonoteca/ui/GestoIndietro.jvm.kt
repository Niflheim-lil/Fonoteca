package it.fonoteca.ui

import androidx.compose.runtime.Composable
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

/** Sul PC il gesto indietro di navigationevent, a cui la finestra di Compose passa il tasto Esc. */
@Composable
actual fun GestoIndietro(attivo: Boolean, alIndietro: () -> Unit) {
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = attivo, onBackCompleted = alIndietro)
}
