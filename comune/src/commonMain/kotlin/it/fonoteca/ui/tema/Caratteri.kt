package it.fonoteca.ui.tema

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

/**
 * I 22 file dei caratteri incorporati, in comune/src/androidMain/res/font: il nome del file è `name.lowercase()`.
 * Una voce per file, così l'actual di Android li elenca tutti (il `when` esaustivo segnala quello che manca).
 */
internal enum class FileCarattere {
    OXANIUM_500, OXANIUM_700, OXANIUM_800,
    CHAKRA_PETCH_400, CHAKRA_PETCH_500, CHAKRA_PETCH_600, CHAKRA_PETCH_700,
    SILKSCREEN_400,
    VT323_400,
    PLEX_CONDENSED_400, PLEX_CONDENSED_500, PLEX_CONDENSED_600, PLEX_CONDENSED_700,
    ARCHIVO_400, ARCHIVO_500, ARCHIVO_600, ARCHIVO_700,
    JETBRAINS_MONO_400, JETBRAINS_MONO_500, JETBRAINS_MONO_700,
    FRAUNCES_600, FRAUNCES_700,
}

/** Il carattere di un file con il suo peso: su Android dalle risorse (R.font), sul PC dal classpath. */
internal expect fun carattere(file: FileCarattere, peso: FontWeight): Font

/**
 * Caratteri incorporati, con licenza OFL. I testi delle licenze stanno in app/src/main/assets/licenze e viaggiano solo
 * nell'APK: il pacchetto per Windows deve includerli (piano della fase 1, cosa resta per la fase 2).
 * Pesi fissi: funzionano da Android 8 in su.
 */
object Caratteri {
    val oxanium = FontFamily(
        carattere(FileCarattere.OXANIUM_500, FontWeight.Medium),
        carattere(FileCarattere.OXANIUM_700, FontWeight.Bold),
        carattere(FileCarattere.OXANIUM_800, FontWeight.ExtraBold),
    )
    val chakraPetch = FontFamily(
        carattere(FileCarattere.CHAKRA_PETCH_400, FontWeight.Normal),
        carattere(FileCarattere.CHAKRA_PETCH_500, FontWeight.Medium),
        carattere(FileCarattere.CHAKRA_PETCH_600, FontWeight.SemiBold),
        carattere(FileCarattere.CHAKRA_PETCH_700, FontWeight.Bold),
    )
    val silkscreen = FontFamily(carattere(FileCarattere.SILKSCREEN_400, FontWeight.Normal))
    val vt323 = FontFamily(carattere(FileCarattere.VT323_400, FontWeight.Normal))
    val plexCondensed = FontFamily(
        carattere(FileCarattere.PLEX_CONDENSED_400, FontWeight.Normal),
        carattere(FileCarattere.PLEX_CONDENSED_500, FontWeight.Medium),
        carattere(FileCarattere.PLEX_CONDENSED_600, FontWeight.SemiBold),
        carattere(FileCarattere.PLEX_CONDENSED_700, FontWeight.Bold),
    )
    val archivo = FontFamily(
        carattere(FileCarattere.ARCHIVO_400, FontWeight.Normal),
        carattere(FileCarattere.ARCHIVO_500, FontWeight.Medium),
        carattere(FileCarattere.ARCHIVO_600, FontWeight.SemiBold),
        carattere(FileCarattere.ARCHIVO_700, FontWeight.Bold),
    )
    val jetbrainsMono = FontFamily(
        carattere(FileCarattere.JETBRAINS_MONO_400, FontWeight.Normal),
        carattere(FileCarattere.JETBRAINS_MONO_500, FontWeight.Medium),
        carattere(FileCarattere.JETBRAINS_MONO_700, FontWeight.Bold),
    )
    /**
     * Fraunces (Aurora, 11/12/2026): un carattere con le grazie morbide, per i titoli. I due pesi sono ricavati con
     * fontTools dalla versione variabile di google/fonts: wght 600 e 700, opsz 48, SOFT 100 (grazie arrotondate), WONK 0.
     */
    val fraunces = FontFamily(
        carattere(FileCarattere.FRAUNCES_600, FontWeight.SemiBold),
        carattere(FileCarattere.FRAUNCES_700, FontWeight.Bold),
    )
}
