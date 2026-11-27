package it.fonoteca.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import it.fonoteca.ui.tema.Pulsante

/** Azione secondaria: dal 26/11 un pulsante tonale (prima un link azzurro, che con tanti link faceva "mappazzone"). */
@Composable
fun AzioneTesto(testo: String, primaria: Boolean = false, icona: ImageVector? = null, alTocco: () -> Unit) =
    Pulsante(testo, primario = primaria, icona = icona, alTocco = alTocco)
