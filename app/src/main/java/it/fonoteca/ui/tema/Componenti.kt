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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Titolo di schermata nello stile del tema:
 * Cromo = lettere di cromo con un riflesso che scorre; Segnale = fosforo con alone e numero di pagina;
 * Frequenza = maiuscolo con riflesso olografico lento.
 */
@Composable
fun TitoloSchermata(testo: String, pagina: String? = null, corpo: TextUnit = 30.sp, modifier: Modifier = Modifier) {
    val tema = LocalTema.current
    val ridotte = LocalAnimazioniRidotte.current
    val riflesso by if (ridotte) androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0.3f) }
    else rememberInfiniteTransition(label = "riflesso").animateFloat(
        -0.6f, 1.6f, infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "x",
    )
    val parole = if (tema.caratteri.maiuscoloTitoli) testo.uppercase() else testo
    val base = tema.stileTitolo(corpo)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (tema.paginaTelevideo && pagina != null) {
            Text(
                pagina, style = tema.stileNumeri(16.sp, tema.colori.suChiaro),
                modifier = Modifier.background(tema.colori.accento).padding(horizontal = 6.dp, vertical = 1.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        when (tema.id) {
            IdTema.SEGNALE -> Text(parole, style = base.copy(shadow = Shadow(tema.colori.accento.copy(alpha = 0.75f), Offset.Zero, 14f)),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            else -> Text(
                parole, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = base.copy(brush = if (tema.id == IdTema.CROMO) METALLO_CROMO else METALLO_CHIARO),
                // Lama di luce: disegnata sopra le sole lettere (SrcAtop) in un livello separato.
                modifier = Modifier
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        val x = riflesso * size.width
                        drawRect(
                            Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = 0.85f), Color.Transparent),
                                start = Offset(x - size.height, 0f), end = Offset(x + size.height * 0.4f, size.height),
                            ),
                            blendMode = BlendMode.SrcAtop,
                        )
                    },
            )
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

/** Etichetta di sezione: "BRANI ........ P101" in Segnale, rombo e maiuscolo in Frequenza, semplice in Cromo. */
@Composable
fun IntestazioneSezione(testo: String, destra: String? = null, modifier: Modifier = Modifier) {
    val tema = LocalTema.current
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tema.id == IdTema.FREQUENZA) {
            Box(Modifier.size(6.dp).background(tema.colori.accento2, androidx.compose.foundation.shape.CutCornerShape(50)))
            Spacer(Modifier.width(8.dp))
        }
        val parola = if (tema.id == IdTema.CROMO) testo else testo.uppercase()
        Text(parola, style = if (tema.id == IdTema.CROMO) tema.stileTesto(17.sp, androidx.compose.ui.text.font.FontWeight.SemiBold)
            else tema.stileEtichetta(12.sp, tema.colori.testo))
        if (tema.id == IdTema.SEGNALE) {
            Text(" " + ".".repeat(60), style = tema.stileEtichetta(12.sp, tema.colori.bordo), maxLines = 1,
                overflow = TextOverflow.Clip, modifier = Modifier.weight(1f))
        } else Spacer(Modifier.weight(1f))
        destra?.let { Text(it, style = tema.stileEtichetta(11.sp, tema.colori.accento)) }
    }
}

/** Tasto icona con area di tocco di 48 dp. */
@Composable
fun TastoIcona(icona: ImageVector, descrizione: String, modifier: Modifier = Modifier, colore: Color? = null, dimensione: Dp = 22.dp, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Box(
        modifier.size(48.dp).clickable(role = Role.Button, onClickLabel = descrizione, onClick = alTocco),
        contentAlignment = Alignment.Center,
    ) { Icon(icona, descrizione, Modifier.size(dimensione), tint = colore ?: tema.colori.testo) }
}

/** Tasto play nel materiale del tema (rotondo in Cromo e Frequenza, blocco a gradini in Segnale). */
@Composable
fun TastoPlay(inRiproduzione: Boolean, dimensione: Dp, modifier: Modifier = Modifier, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val forma = tema.forme.play
    Box(
        modifier.size(dimensione).clip(forma)
            .background(if (tema.id == IdTema.SEGNALE) Brush.linearGradient(listOf(tema.colori.accento, tema.colori.accento)) else tema.pennelloMateriale())
            .border(if (tema.id == IdTema.CROMO) 2.dp else 0.dp, Brush.sweepGradient(tema.materiale), forma)
            .clickable(role = Role.Button, onClickLabel = if (inRiproduzione) "Pausa" else "Riproduci", onClick = alTocco),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (inRiproduzione) Icone.pausa else Icone.play, if (inRiproduzione) "Pausa" else "Riproduci",
            Modifier.size(dimensione * 0.38f), tint = tema.colori.suChiaro)
    }
}
