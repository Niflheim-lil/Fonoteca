package it.fonoteca.ui.libreria

import androidx.compose.runtime.staticCompositionLocalOf
import it.fonoteca.sorgenti.Brano

/** Azioni su un brano disponibili ovunque: il menu ⋯ e la scelta della playlist. */
class AzioniBrano(val apriMenu: (Brano) -> Unit, val aggiungiAPlaylist: (List<Brano>) -> Unit)

/** Le fornisce chi ospita il menu ⋯ intorno a tutte le schermate: se manca, ci si ferma subito invece di tacere. */
val LocalAzioniBrano = staticCompositionLocalOf<AzioniBrano> { error("LocalAzioniBrano non fornito") }
