package it.fonoteca.ui.tema

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import it.fonoteca.comune.R

/**
 * Font(R.font.x, peso) come prima dello spostamento nel comune: stesso caricamento e stessa scelta del peso.
 * Le costanti R.font sono scritte una per una: R8 con shrinkResources toglierebbe i file cercati per nome.
 */
internal actual fun carattere(file: FileCarattere, peso: FontWeight): Font = Font(
    when (file) {
        FileCarattere.OXANIUM_500 -> R.font.oxanium_500
        FileCarattere.OXANIUM_700 -> R.font.oxanium_700
        FileCarattere.OXANIUM_800 -> R.font.oxanium_800
        FileCarattere.CHAKRA_PETCH_400 -> R.font.chakra_petch_400
        FileCarattere.CHAKRA_PETCH_500 -> R.font.chakra_petch_500
        FileCarattere.CHAKRA_PETCH_600 -> R.font.chakra_petch_600
        FileCarattere.CHAKRA_PETCH_700 -> R.font.chakra_petch_700
        FileCarattere.SILKSCREEN_400 -> R.font.silkscreen_400
        FileCarattere.VT323_400 -> R.font.vt323_400
        FileCarattere.PLEX_CONDENSED_400 -> R.font.plex_condensed_400
        FileCarattere.PLEX_CONDENSED_500 -> R.font.plex_condensed_500
        FileCarattere.PLEX_CONDENSED_600 -> R.font.plex_condensed_600
        FileCarattere.PLEX_CONDENSED_700 -> R.font.plex_condensed_700
        FileCarattere.ARCHIVO_400 -> R.font.archivo_400
        FileCarattere.ARCHIVO_500 -> R.font.archivo_500
        FileCarattere.ARCHIVO_600 -> R.font.archivo_600
        FileCarattere.ARCHIVO_700 -> R.font.archivo_700
        FileCarattere.JETBRAINS_MONO_400 -> R.font.jetbrains_mono_400
        FileCarattere.JETBRAINS_MONO_500 -> R.font.jetbrains_mono_500
        FileCarattere.JETBRAINS_MONO_700 -> R.font.jetbrains_mono_700
        FileCarattere.FRAUNCES_600 -> R.font.fraunces_600
        FileCarattere.FRAUNCES_700 -> R.font.fraunces_700
    },
    peso,
)
