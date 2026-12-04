package it.fonoteca.ui.tema

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Canvas as TelaBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Come gli sfondi, disegnati in pixel e tarati sul telefono di Claudio (Redmi, densità circa 2,75, in verticale), si
 * adattano a un altro schermo. Il predefinito è il telefono: tutto come sempre, al pixel. Il PC dà la sua dalla radice
 * della finestra (densità da 1 a 1,5, finestre larghe), così puntini, fascia di luce, righe del monitor, onde e luci
 * hanno sul PC la stessa resa che sul telefono.
 */
@Immutable
data class ScalaSfondi(
    /**
     * I pixel di questo schermo per ogni pixel del telefono (sul PC la sua densità divisa per quella del telefono):
     * puntini, fascia di luce, righe del monitor e tratto delle onde.
     */
    val pixel: Float = 1f,
    /**
     * false (il telefono): numero dei puntini, luci di Frequenza, vignetta di Segnale, forma e passi delle onde come
     * sempre. true: misurati sulla finestra, così una finestra grande ha i puntini fitti come il telefono, luci e onde
     * si misurano sul lato corto e la vignetta sulla diagonale: su 16:9 non dipendono solo dalla larghezza.
     */
    val suMisura: Boolean = false,
) {
    /** [v] pixel del telefono in pixel di questo schermo; mai sotto un pixel, che si sfumerebbe fino a sparire. */
    fun px(v: Float): Float = if (pixel == 1f) v else maxOf(1f, v * pixel)

    /** I puntini di statico di Segnale: 70 sul telefono; su misura quanti ne starebbero sul telefono nella stessa area. */
    fun puntini(area: Size): Int = if (!suMisura) PUNTINI_TELEFONO
        else (PUNTINI_TELEFONO * (area.width / pixel) * (area.height / pixel) / AREA_TELEFONO).roundToInt().coerceIn(1, PUNTINI_MASSIMI)

    /** Ogni quanti pixel una riga scura del monitor: 4 sul telefono, almeno 2 (una riga sì e una no). */
    fun periodoRighe(): Int = if (pixel == 1f) 4 else maxOf(2, (4f * pixel).roundToInt())

    /** I passi di un'onda di Frequenza: 48 sul telefono; su misura uno ogni 20 pixel, perché non si veda spigolosa. */
    fun passiOnda(larghezza: Float): Int = if (!suMisura) 48 else maxOf(48, (larghezza / 20f).roundToInt())

    /**
     * Quanto si allargano ampiezza e distanza fra le linee delle onde di Frequenza: 1 sul telefono; su misura il lato
     * corto della finestra rispetto alla larghezza del telefono, così l'onda ha la stessa forma che sul telefono in
     * verticale (con i soli dp, su una finestra larga sarebbe una riga piatta).
     */
    fun formaOnda(area: Size): Float = if (!suMisura) 1f else area.minDimension / LARGHEZZA_TELEFONO

    private companion object {
        const val PUNTINI_TELEFONO = 70
        const val PUNTINI_MASSIMI = 600
        /** Lo schermo del telefono di Claudio, in pixel: 1080 x 2460. */
        const val LARGHEZZA_TELEFONO = 1080f
        const val AREA_TELEFONO = LARGHEZZA_TELEFONO * 2460f
    }
}

val LocalScalaSfondi = staticCompositionLocalOf { ScalaSfondi() }

/**
 * Lo sfondo vivo del tema. Il tempo è letto solo dentro il disegno: lo sfondo si ridisegna a ogni fotogramma
 * senza ricomporre l'interfaccia. Con animazioni ridotte resta fermo.
 */
@Composable
fun SfondoTema(tema: Tema, modifier: Modifier = Modifier) {
    val ridotte = LocalAnimazioniRidotte.current
    val livello = LocalLivelloAudio.current
    val scala = LocalScalaSfondi.current
    val tempo: State<Float> = if (ridotte) remember { FERMO } else {
        rememberInfiniteTransition(label = "sfondo").animateFloat(
            initialValue = 0f, targetValue = 600f,
            animationSpec = infiniteRepeatable(tween(600_000, easing = LinearEasing), RepeatMode.Restart),
            label = "tempo",
        )
    }
    Canvas(modifier) {
        val t = tempo.value
        when (tema.id) {
            IdTema.CROMO -> sfondoCromo(tema, t, livello())
            IdTema.SEGNALE -> sfondoSegnale(tema, t, livello(), ridotte, scala)
            IdTema.FREQUENZA -> sfondoFrequenza(tema, t, livello(), scala)
        }
    }
}

private val FERMO = object : State<Float> { override val value = 12f }

// ---------------------------------------------------------------- Cromo: gocce di metallo ai margini

private fun DrawScope.sfondoCromo(tema: Tema, t: Float, livello: Float) {
    val c = tema.colori
    drawRect(Brush.verticalGradient(listOf(c.fondo2, c.fondo, c.fondo)))
    // Gocce: posizioni lente sui bordi, raggio che respira con la musica.
    // Gocce piccole, metà fuori dal bordo, scure: materia sullo sfondo, non decorazione in primo piano.
    val gocce = listOf(
        Triple(-0.01f, 0.20f, 0.085f), Triple(1.01f, 0.34f, 0.07f), Triple(0.99f, 0.74f, 0.10f),
        Triple(0.01f, 0.62f, 0.06f), Triple(0.62f, 1.0f, 0.075f),
    )
    gocce.forEachIndexed { i, (x0, y0, r0) ->
        val fase = t * (0.07f + i * 0.013f) + i * 1.7f
        val centro = Offset(
            size.width * (x0 + 0.02f * sin(fase)),
            size.height * (y0 + 0.02f * cos(fase * 1.3f)),
        )
        val raggio = size.minDimension * r0 * (1f + 0.06f * sin(fase * 2.1f) + 0.15f * livello)
        gocciaMetallica(centro, raggio, tema.materiale, fase)
    }
}

/** Sfera di metallo lucido: riflesso chiaro in alto, bordo iridescente, fondo scuro. */
private fun DrawScope.gocciaMetallica(centro: Offset, raggio: Float, iride: List<Color>, fase: Float) {
    drawCircle(
        Brush.radialGradient(
            0f to Color(0xFFDAD8EA).copy(alpha = 0.32f), 0.45f to Color(0xFF8F8AAE).copy(alpha = 0.18f),
            0.8f to Color(0xFF2A2550).copy(alpha = 0.35f), 1f to Color.Transparent,
            center = centro + Offset(-raggio * 0.25f, -raggio * 0.3f), radius = raggio * 1.2f,
        ),
        radius = raggio, center = centro,
    )
    // Filo iridescente sul bordo, che ruota piano.
    drawCircle(
        Brush.sweepGradient(iride.map { it.copy(alpha = 0.28f) }, center = centro),
        radius = raggio * 0.97f, center = centro, style = Stroke(width = raggio * 0.05f),
    )
    drawCircle(Color.White.copy(alpha = 0.35f), radius = raggio * 0.1f,
        center = centro + Offset(-raggio * 0.38f + raggio * 0.04f * sin(fase), -raggio * 0.42f))
}

// ---------------------------------------------------------------- Segnale: tubo catodico

private fun DrawScope.sfondoSegnale(tema: Tema, t: Float, livello: Float, ridotte: Boolean, scala: ScalaSfondi) {
    val c = tema.colori
    drawRect(Brush.verticalGradient(listOf(c.fondo2.copy(alpha = 0.9f), c.fondo, c.fondo)))
    // Puntini di statico che cambiano a ogni decimo di secondo.
    if (!ridotte) {
        val seme = Random((t * 10).toInt())
        val lato = scala.px(2.5f)
        repeat(scala.puntini(size)) {
            drawRect(c.accento.copy(alpha = 0.05f + seme.nextFloat() * 0.12f),
                topLeft = Offset(seme.nextFloat() * size.width, seme.nextFloat() * size.height), size = Size(lato, lato))
        }
    }
    // Fascia di luce che scende in 7 secondi.
    val y = ((t % 7f) / 7f) * (size.height + scala.px(300f)) - scala.px(150f)
    val meta = scala.px(120f)
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, c.accento.copy(alpha = 0.06f + 0.05f * livello), Color.Transparent), startY = y - meta, endY = y + meta),
        topLeft = Offset(0f, y - meta), size = Size(size.width, meta * 2f),
    )
    // Righe del monitor: una trama ripetuta, un solo disegno per tutto lo schermo.
    drawRect(righeMonitor(scala.periodoRighe()))
    // Sfarfallio leggero.
    if (!ridotte) drawRect(Color.Black.copy(alpha = 0.03f + 0.03f * abs(sin(t * 37f))))
    // Vignetta del vetro curvo: sul telefono misurata sul lato lungo, su misura sulla diagonale (angoli scuri uguali).
    val raggio = if (scala.suMisura) hypot(size.width / 2f, size.height / 2f) * VIGNETTA_SULLA_DIAGONALE else size.maxDimension * 0.75f
    drawRect(Brush.radialGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.65f),
        center = center, radius = raggio))
}

/** Il raggio della vignetta sul telefono (0,75 del lato lungo) diviso per la sua mezza diagonale, 1845 / 1343. */
private const val VIGNETTA_SULLA_DIAGONALE = 1.37f

/** Le tessere delle righe del monitor, una per periodo, fatte al primo disegno. */
private val tessereRighe = HashMap<Int, ShaderBrush>()

/**
 * Tessera 1 x [periodo] pixel (una riga scura, le altre trasparenti) ripetuta su tutto lo schermo; sul telefono 1 x 4.
 * Più fitta, la riga scura è più chiara: il fondo si scurisce in media quanto sul telefono.
 */
private fun righeMonitor(periodo: Int): ShaderBrush = tessereRighe.getOrPut(periodo) {
    val tessera = ImageBitmap(1, periodo)
    TelaBitmap(tessera).drawRect(0f, 0f, 1f, 1f, Paint().apply { color = Color.Black.copy(alpha = 0.32f * periodo / 4f) })
    ShaderBrush(ImageShader(tessera, TileMode.Repeated, TileMode.Repeated))
}

// ---------------------------------------------------------------- Frequenza: onda e luci

private fun DrawScope.sfondoFrequenza(tema: Tema, t: Float, livello: Float, scala: ScalaSfondi) {
    val c = tema.colori
    drawRect(Brush.verticalGradient(listOf(c.fondo2, c.fondo, Color(0xFF0E0A2A))))
    // Luci lente (magenta, viola, ciano): sul telefono misurate sulla larghezza, su misura sul lato corto.
    val raggio = (if (scala.suMisura) size.minDimension else size.width) * 0.75f
    val luci = listOf(c.accento2 to 0.0f, Color(0xFF46229A) to 2.1f, c.accento to 4.2f)
    luci.forEachIndexed { i, (colore, sfasa) ->
        val f = t * 0.05f + sfasa
        val centro = Offset(size.width * (0.5f + 0.42f * sin(f + i)), size.height * (0.25f + 0.55f * ((sin(f * 0.7f) + 1f) / 2f)))
        drawCircle(Brush.radialGradient(listOf(colore.copy(alpha = 0.22f), Color.Transparent), center = centro, radius = raggio),
            radius = raggio, center = centro)
    }
    // Due fasci d'onda.
    fascioOnda(size.height * 0.22f, t, livello, c.accento, 7, scala)
    fascioOnda(size.height * 0.86f, t * 0.8f + 3f, livello, c.accento2, 5, scala)
}

private fun DrawScope.fascioOnda(asse: Float, t: Float, livello: Float, colore: Color, linee: Int, scala: ScalaSfondi) {
    val passi = scala.passiOnda(size.width)
    val forma = scala.formaOnda(size)
    val distanza = 6f * forma
    val tratto = scala.px(1.3f)
    for (l in 0 until linee) {
        val path = Path()
        val ampiezza = (14f + l * 5f + 26f * livello) * forma
        val sfasa = l * 0.35f
        for (s in 0..passi) {
            val x = size.width * s / passi
            val y = asse + ampiezza * sin((s.toFloat() / passi) * 2f * PI.toFloat() * 1.3f + t * 0.9f + sfasa) +
                (l - linee / 2) * distanza
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, colore.copy(alpha = 0.10f + 0.03f * (linee - l)), style = Stroke(width = tratto))
    }
}
