package it.fonoteca.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import it.fonoteca.ui.tema.IdTema

// Sul PC per ora la sola sfocatura di Compose: niente shader (Segnale usa le righe disegnate, come i telefoni prima di
// Android 13) e nessun sensore di inclinazione. Si rifinisce nella fase 2.

internal actual val sfocaturaDisponibile: Boolean = true

internal actual val shaderDisponibili: Boolean = false

internal actual fun creaShaderTema(id: IdTema): ShaderTema? = null

internal actual fun effettoContenuto(id: IdTema, p: Float, shader: ShaderTema?, w: Float, h: Float): RenderEffect? {
    if (id != IdTema.FREQUENZA && id != IdTema.AURORA) return null
    val forza = 1f - p
    // Come sul telefono: Frequenza si mette a fuoco da 26, Aurora esce da una nebbia più leggera.
    val raggio = (if (id == IdTema.AURORA) 14f else 26f) * forza * forza
    return if (raggio > 0.5f) BlurEffect(raggio, raggio, TileMode.Clamp) else null
}

/** Inclinazione ferma: il riflesso di Cromo resta al centro. */
@Composable
internal actual fun rememberInclinazione(): State<Offset> = remember { mutableStateOf(Offset.Zero) }
