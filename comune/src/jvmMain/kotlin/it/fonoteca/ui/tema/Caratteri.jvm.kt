package it.fonoteca.ui.tema

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/** Sul PC gli stessi file del telefono, letti dal jar: src/androidMain/res entra nelle risorse del bersaglio jvm. */
internal actual fun carattere(file: FileCarattere, peso: FontWeight): Font =
    Font(resource = "font/" + file.name.lowercase() + ".ttf", weight = peso)
