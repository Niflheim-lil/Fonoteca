package it.fonoteca.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import it.fonoteca.ui.tema.LocalTema

/** Finestra degli avvisi nello stile del tema: pannello del tema dentro un Dialog, che scorre se il testo è lungo. */
@Composable
fun Finestra(chiudi: () -> Unit, contenuto: @Composable ColumnScope.() -> Unit) {
    val tema = LocalTema.current
    Dialog(onDismissRequest = chiudi) {
        Column(Modifier.clip(tema.forme.pannello).background(tema.colori.fondo2).border(1.dp, tema.colori.bordo, tema.forme.pannello)
            .padding(18.dp).verticalScroll(rememberScrollState()), content = contenuto)
    }
}

/** Tasto di testo delle finestre: nel colore d'accento per la scelta principale, tenue per le altre. */
@Composable
fun Bottone(testo: String, principale: Boolean = false, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Text(testo, style = tema.stileTesto(15.sp, FontWeight.SemiBold, if (principale) tema.colori.accento else tema.colori.testoTenue),
        modifier = Modifier.clickable(onClick = alTocco).padding(12.dp))
}
