package it.fonoteca.ui.schermate

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import it.fonoteca.ui.tema.LocalTema

/** Interruttore squadrato (niente pillole): binario rettangolare, cursore quadrato che scorre. */
@Composable
fun Interruttore(acceso: Boolean) {
    val tema = LocalTema.current
    val x by animateDpAsState(if (acceso) 22.dp else 2.dp, label = "cursore")
    Box(Modifier.size(width = 46.dp, height = 26.dp).clip(tema.forme.piccola)
        .background(if (acceso) tema.colori.accento.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f))
        .border(1.dp, if (acceso) tema.colori.accento else tema.colori.bordo, tema.forme.piccola)) {
        Box(Modifier.offset(x = x, y = 3.dp).size(20.dp).clip(tema.forme.piccola)
            .background(if (acceso) tema.colori.accento else tema.colori.testoTenue))
    }
}
