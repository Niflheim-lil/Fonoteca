package it.fonoteca.ui

import androidx.compose.runtime.Composable

/**
 * Il gesto indietro della piattaforma: sul telefono il tasto e il gesto di Android, sul PC il tasto Esc. Va chiamato
 * sempre, mai dentro un if: vince l'ultimo registrato fra quelli attivi, come con il BackHandler di Android.
 * `attivo` non ha un predefinito, così chi lo spegne lo scrive (i pannelli del PC, dove Esc chiude prima i menu).
 */
@Composable
expect fun GestoIndietro(attivo: Boolean, alIndietro: () -> Unit)

/** Il gesto indietro sempre attivo. */
@Composable
fun GestoIndietro(alIndietro: () -> Unit) {
    GestoIndietro(true, alIndietro)
}
