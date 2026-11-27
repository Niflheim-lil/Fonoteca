package it.fonoteca.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

/** Sul telefono è il BackHandler di androidx.activity, lo stesso di prima del modulo comune. */
@Composable
actual fun GestoIndietro(attivo: Boolean, alIndietro: () -> Unit) {
    BackHandler(enabled = attivo, onBack = alIndietro)
}
