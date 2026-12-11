package it.fonoteca.ui.tema

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Le forme di un tema. Regola comune: niente pillole né spigoli vivi; unico tondo pieno il play di Cromo e Frequenza. */
data class FormeTema(
    /** Pannelli: campo di ricerca, scheda artista, mini player, gruppi. */
    val pannello: Shape,
    /** Elementi piccoli: chip, targhette, copertine nelle liste. */
    val piccola: Shape,
    /** Il tasto play (grande, mini player, artista). */
    val play: Shape,
    /** La scheda attiva della barra in basso. */
    val schedaAttiva: Shape,
    /** Pulsanti e linguette. */
    val tasto: Shape = RoundedCornerShape(10.dp),
)

/** Angoli smussati a 45° solo in alto a sinistra e in basso a destra, come una lamiera fresata. */
fun smussoDiagonale(taglio: Dp): Shape =
    CutCornerShape(topStart = taglio, topEnd = 0.dp, bottomEnd = taglio, bottomStart = 0.dp)

/** Rettangolo con angoli a gradino di pixel (televideo): ogni angolo perde un quadretto di lato [passo]. */
class FormaAGradini(private val passo: Dp, private val gradini: Int = 2) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = with(density) { passo.toPx() }
        val w = size.width; val h = size.height
        val n = gradini
        val path = Path().apply {
            // In senso orario. Ogni angolo è una scala di n gradini di lato p.
            moveTo(0f, n * p)
            for (i in 1..n) { lineTo(i * p, (n - i + 1) * p); lineTo(i * p, (n - i) * p) }          // alto sinistra
            lineTo(w - n * p, 0f)
            for (i in 1..n) { lineTo(w - (n - i + 1) * p, i * p); lineTo(w - (n - i) * p, i * p) }  // alto destra
            lineTo(w, h - n * p)
            for (i in 1..n) { lineTo(w - i * p, h - (n - i + 1) * p); lineTo(w - i * p, h - (n - i) * p) } // basso destra
            lineTo(n * p, h)
            for (i in 1..n) { lineTo((n - i + 1) * p, h - i * p); lineTo((n - i) * p, h - i * p) }  // basso sinistra
            close()
        }
        return Outline.Generic(path)
    }
}

/** Placca esagonale (scheda attiva di Cromo): rettangolo con le due estremità a punta. */
class PlaccaEsagonale(private val punta: Dp = 10.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val p = with(density) { punta.toPx() }.coerceAtMost(size.height / 2)
        val path = Path().apply {
            moveTo(p, 0f); lineTo(size.width - p, 0f); lineTo(size.width, size.height / 2)
            lineTo(size.width - p, size.height); lineTo(p, size.height); lineTo(0f, size.height / 2); close()
        }
        return Outline.Generic(path)
    }
}

/**
 * Angoli "via di mezzo" (richiesta di Claudio del 26/11: "non troppo tondeggianti ma neanche così spigolosi"; valori
 * concordati con ChatGPT): copertine ed elementi piccoli 8 dp, pulsanti e linguette 10 dp, pannelli e mini player
 * 12 dp, play tondo (in Segnale un tasto quadrato arrotondato, da telecomando). Uguali nei tre temi, che restano diversi
 * per colori, caratteri ed effetti.
 */
object Forme {
    val PANNELLO = RoundedCornerShape(12.dp)
    val PICCOLA = RoundedCornerShape(8.dp)
    val TASTO = RoundedCornerShape(10.dp)

    val cromo = FormeTema(pannello = PANNELLO, piccola = PICCOLA, play = androidx.compose.foundation.shape.CircleShape, schedaAttiva = TASTO, tasto = TASTO)
    val segnale = FormeTema(pannello = PANNELLO, piccola = PICCOLA, play = RoundedCornerShape(14.dp), schedaAttiva = TASTO, tasto = TASTO)
    val frequenza = FormeTema(pannello = PANNELLO, piccola = PICCOLA, play = androidx.compose.foundation.shape.CircleShape, schedaAttiva = TASTO, tasto = TASTO)
    /** Aurora: un po' più morbida degli altri (la luce non ha spigoli), sempre senza pillole. */
    val aurora = FormeTema(pannello = RoundedCornerShape(16.dp), piccola = RoundedCornerShape(10.dp),
        play = androidx.compose.foundation.shape.CircleShape, schedaAttiva = RoundedCornerShape(12.dp), tasto = RoundedCornerShape(12.dp))
}
