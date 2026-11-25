package it.fonoteca.ui.tema

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import it.fonoteca.R

/** Caratteri incorporati (licenza OFL, vedi assets/licenze). Pesi fissi: funzionano da Android 8 in su. */
object Caratteri {
    val oxanium = FontFamily(
        Font(R.font.oxanium_500, FontWeight.Medium),
        Font(R.font.oxanium_700, FontWeight.Bold),
        Font(R.font.oxanium_800, FontWeight.ExtraBold),
    )
    val chakraPetch = FontFamily(
        Font(R.font.chakra_petch_400, FontWeight.Normal),
        Font(R.font.chakra_petch_500, FontWeight.Medium),
        Font(R.font.chakra_petch_600, FontWeight.SemiBold),
        Font(R.font.chakra_petch_700, FontWeight.Bold),
    )
    val silkscreen = FontFamily(Font(R.font.silkscreen_400, FontWeight.Normal))
    val vt323 = FontFamily(Font(R.font.vt323_400, FontWeight.Normal))
    val plexCondensed = FontFamily(
        Font(R.font.plex_condensed_400, FontWeight.Normal),
        Font(R.font.plex_condensed_500, FontWeight.Medium),
        Font(R.font.plex_condensed_600, FontWeight.SemiBold),
        Font(R.font.plex_condensed_700, FontWeight.Bold),
    )
    val archivo = FontFamily(
        Font(R.font.archivo_400, FontWeight.Normal),
        Font(R.font.archivo_500, FontWeight.Medium),
        Font(R.font.archivo_600, FontWeight.SemiBold),
        Font(R.font.archivo_700, FontWeight.Bold),
    )
    val jetbrainsMono = FontFamily(
        Font(R.font.jetbrains_mono_400, FontWeight.Normal),
        Font(R.font.jetbrains_mono_500, FontWeight.Medium),
        Font(R.font.jetbrains_mono_700, FontWeight.Bold),
    )
}
