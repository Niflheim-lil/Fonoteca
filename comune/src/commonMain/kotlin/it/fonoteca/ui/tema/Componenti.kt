package it.fonoteca.ui.tema

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.ui.manoDelPc

/**
 * Titolo di schermata (piano estetico del 26/11): 28 sp, grafia normale (maiuscolo solo in Segnale, televideo), nel
 * carattere del tema. Cromo e Frequenza con il metallo fermo nelle lettere: il riflesso animato distraeva.
 */
@Composable
fun TitoloSchermata(testo: String, pagina: String? = null, corpo: TextUnit = 28.sp, modifier: Modifier = Modifier) {
    val tema = LocalTema.current
    val parole = if (tema.caratteri.maiuscoloTitoli) testo.uppercase() else testo
    val base = tema.stileTitolo(corpo)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (tema.paginaTelevideo && pagina != null) {
            Text(
                pagina, style = tema.stileNumeri(16.sp, tema.colori.suChiaro),
                modifier = Modifier.clip(tema.forme.piccola).background(tema.colori.accento).padding(horizontal = 6.dp, vertical = 1.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        when (tema.id) {
            IdTema.SEGNALE -> Text(parole, style = base.copy(shadow = Shadow(tema.colori.accento.copy(alpha = 0.6f), Offset.Zero, 10f)),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            else -> Text(parole, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = base.copy(brush = when (tema.id) { IdTema.CROMO -> METALLO_CROMO; IdTema.AURORA -> LUCE_AURORA; else -> METALLO_CHIARO }))
        }
    }
}

/** Cromo vero: bande chiare e scure come un metallo lucido (dall'alto in basso delle lettere). */
val METALLO_CROMO: Brush = Brush.verticalGradient(
    0f to Color(0xFFFFFFFF), 0.32f to Color(0xFFE4E6F2), 0.47f to Color(0xFFA5A1C2), 0.5f to Color(0xFF4C4768),
    0.56f to Color(0xFFD9D4F2), 0.8f to Color(0xFFF7F5FF), 1f to Color(0xFFBDB8DA),
)

/** Cromo più chiaro e freddo per Frequenza. */
val METALLO_CHIARO: Brush = Brush.verticalGradient(
    0f to Color(0xFFFFFFFF), 0.34f to Color(0xFFE4E2F5), 0.5f to Color(0xFFB9B4E0), 0.64f to Color(0xFFF6F3FF), 1f to Color(0xFFD5CEF5),
)

/** Aurora: lettere di ghiaccio, bianche in alto e appena verdi in basso, come la neve sotto l'aurora. */
val LUCE_AURORA: Brush = Brush.verticalGradient(
    0f to Color(0xFFFFFFFF), 0.55f to Color(0xFFEAF8F4), 1f to Color(0xFFB9F3DA),
)

/** Pannello del tema: fondo, bordo e forma (smussi per Cromo e Frequenza, spigoli vivi per Segnale). */
@Composable
fun Pannello(modifier: Modifier = Modifier, contenuto: @Composable BoxScope.() -> Unit) {
    val tema = LocalTema.current
    Box(
        modifier
            .clip(tema.forme.pannello)
            .background(tema.colori.pannello.copy(alpha = 0.82f))
            .border(1.dp, tema.colori.bordo, tema.forme.pannello),
        content = contenuto,
    )
}

/**
 * Titolo di sezione, uguale in tutta l'app (prima c'erano tre stili diversi): 19 sp nel carattere dei titoli, con un
 * sottotitolo facoltativo, un numero tenue a destra ([destra]) o un'azione ([azione]). 24 dp sopra, 8 sotto.
 */
@Composable
fun IntestazioneSezione(testo: String, destra: String? = null, modifier: Modifier = Modifier, sotto: String? = null,
                        azione: (@Composable () -> Unit)? = null) {
    val tema = LocalTema.current
    Row(modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (tema.id == IdTema.SEGNALE) testo.uppercase() else testo,
                style = tema.stileTitolo(19.sp).copy(fontWeight = if (tema.id == IdTema.SEGNALE) FontWeight.Normal else FontWeight.SemiBold),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            sotto?.let { Text(it, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        destra?.let { Text(it, style = tema.stileNumeri(13.sp), modifier = Modifier.padding(start = 8.dp)) }
        azione?.invoke()
    }
}

/**
 * Pulsante (piano estetico del 26/11): pieno nel colore d'accento per l'azione principale ([primario]), tonale per
 * le altre. 36 dp visibili dentro 48 dp toccabili, angoli da 10 dp.
 */
@Composable
fun Pulsante(testo: String, modifier: Modifier = Modifier, primario: Boolean = false, icona: ImageVector? = null, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val forma = tema.forme.tasto
    Box(modifier.heightIn(min = 48.dp).padding(end = 8.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.height(36.dp).clip(forma)
                .background(if (primario) tema.colori.accento else tema.colori.pannello.copy(alpha = 0.92f))
                .border(1.dp, if (primario) Color.Transparent else tema.colori.bordo, forma)
                .clickable(role = Role.Button, onClickLabel = testo, onClick = alTocco).manoDelPc()
                .padding(start = if (icona != null) 12.dp else 14.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icona?.let {
                Icon(it, null, Modifier.size(16.dp), tint = if (primario) tema.colori.suChiaro else tema.colori.testo)
                Spacer(Modifier.width(6.dp))
            }
            Text(testo, style = tema.stileTesto(13.sp, FontWeight.SemiBold, if (primario) tema.colori.suChiaro else tema.colori.testo), maxLines = 1)
        }
    }
}

/** Tasto icona con area di tocco di 48 dp. */
@Composable
fun TastoIcona(icona: ImageVector, descrizione: String, modifier: Modifier = Modifier, colore: Color? = null, dimensione: Dp = 22.dp, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Box(
        modifier.size(48.dp).clickable(role = Role.Button, onClickLabel = descrizione, onClick = alTocco).manoDelPc(),
        contentAlignment = Alignment.Center,
    ) { Icon(icona, descrizione, Modifier.size(dimensione), tint = colore ?: tema.colori.testo) }
}

/**
 * Tasto play nel materiale del tema (rotondo in Cromo, Frequenza e Aurora, blocco a gradini in Segnale). Il bordo solo
 * in Cromo: un border(0.dp) di Compose disegna comunque una riga di un pixel, e in Aurora e Frequenza faceva un anello
 * sfasato di un altro colore sul bordo del cerchio (11/12). In Aurora un alone di luce morbido attorno, come il bagliore
 * dell'aurora sulla neve.
 */
@Composable
fun TastoPlay(inRiproduzione: Boolean, dimensione: Dp, modifier: Modifier = Modifier, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val forma = tema.forme.play
    val alone = if (tema.id == IdTema.AURORA) tema.colori.accento else null
    Box(
        modifier.size(dimensione)
            .then(if (alone != null) Modifier.drawBehind {
                drawCircle(Brush.radialGradient(listOf(alone.copy(alpha = 0.30f), alone.copy(alpha = 0.10f), Color.Transparent),
                    center = center, radius = size.minDimension * 0.82f), radius = size.minDimension * 0.82f)
            } else Modifier)
            .clip(forma)
            .background(if (tema.id == IdTema.SEGNALE) Brush.linearGradient(listOf(tema.colori.accento, tema.colori.accento)) else tema.pennelloMateriale())
            .then(if (tema.id == IdTema.CROMO) Modifier.border(2.dp, Brush.sweepGradient(tema.materiale), forma) else Modifier)
            .clickable(role = Role.Button, onClickLabel = if (inRiproduzione) "Pausa" else "Riproduci", onClick = alTocco).manoDelPc(),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (inRiproduzione) Icone.pausa else Icone.play, if (inRiproduzione) "Pausa" else "Riproduci",
            Modifier.size(dimensione * 0.38f), tint = tema.colori.suChiaro)
    }
}
