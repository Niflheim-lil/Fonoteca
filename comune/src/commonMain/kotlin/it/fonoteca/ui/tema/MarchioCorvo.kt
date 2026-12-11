package it.fonoteca.ui.tema

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Il marchio di Brotify (dicembre 2026): il corvo ad ali spiegate con l'aureola di spine e l'ornamento, dal disegno a
 * pennello di Claudio ricalcato in vettoriale ([TracciatiCorvo]). Due varianti: la grande, fedele al disegno, e la
 * piccola per i quadrati sotto [SOGLIA_PICCOLA] pixel (16-32 px: barra di Windows, notifiche), con le sole masse delle
 * ali e l'anello pieno, perché a quella misura spine sottili e ornamento diventerebbero rumore. Lo usano [MarchioCorvo]
 * dentro l'app, nel materiale del tema, e l'icona del programma del PC, nei suoi colori fissi.
 */
object Corvo {
    /** Sotto questo lato in pixel si disegna la variante piccola: 32 px la prende ancora, 40 px già la grande. */
    const val SOGLIA_PICCOLA = 36f

    private val corpoGrande by lazy { tracciato(TracciatiCorvo.CORPO) }
    private val aureolaGrande by lazy { tracciato(TracciatiCorvo.AUREOLA) }
    private val corpoPiccolo by lazy { tracciato(TracciatiCorvo.CORPO_PICCOLO) }
    private val aureolaPiccola by lazy { tracciato(TracciatiCorvo.AUREOLA_PICCOLA) }

    private fun tracciato(d: String) = PathParser().parsePathString(d).toPath().apply { fillType = PathFillType.EvenOdd }

    /**
     * I due pezzi del marchio in un quadrato di [lato] pixel con l'angolo in alto a sinistra in [inizio]: il corpo
     * (corvo e ornamento, un colore) e l'aureola, con il suo centro e il raggio fino alla punta delle spine (per i
     * gradienti che girano attorno a lei). Riempimento pari-dispari: i buchi fra le piume restano buchi.
     */
    class Pezzi(val corpo: Path, val aureola: Path, val centroAureola: Offset, val raggioAureola: Float, val piccolo: Boolean)

    fun pezzi(lato: Float, inizio: Offset = Offset.Zero, piccolo: Boolean = lato < SOGLIA_PICCOLA): Pezzi {
        val s = lato / 100f
        val m = Matrix().apply { translate(inizio.x, inizio.y); scale(s, s) }
        fun copia(p: Path) = Path().apply { addPath(p); transform(m); fillType = PathFillType.EvenOdd }
        return if (piccolo) Pezzi(copia(corpoPiccolo), copia(aureolaPiccola),
            inizio + Offset(TracciatiCorvo.AUREOLA_PICCOLA_X, TracciatiCorvo.AUREOLA_PICCOLA_Y) * s, TracciatiCorvo.AUREOLA_PICCOLA_RAGGIO * s, true)
        else Pezzi(copia(corpoGrande), copia(aureolaGrande),
            inizio + Offset(TracciatiCorvo.AUREOLA_X, TracciatiCorvo.AUREOLA_Y) * s, TracciatiCorvo.AUREOLA_RAGGIO * s, false)
    }
}

/** Il corvo con i suoi due pennelli; [alone] (facoltativo) è un chiarore morbido dietro l'aureola. */
fun DrawScope.disegnaCorvo(p: Corvo.Pezzi, corpo: Brush, aureola: Brush, alone: Color? = null) {
    if (alone != null) {
        val r = p.raggioAureola * 2.2f
        drawCircle(Brush.radialGradient(listOf(alone.copy(alpha = alone.alpha * 0.30f), alone.copy(alpha = alone.alpha * 0.10f), Color.Transparent),
            center = p.centroAureola, radius = r), radius = r, center = p.centroAureola)
    }
    drawPath(p.aureola, aureola)
    drawPath(p.corpo, corpo)
}

/**
 * Il marchio dentro l'app, nel materiale del tema attivo (come il tasto play e i titoli):
 * - Cromo: corvo in metallo lucido ([METALLO_CROMO]) e aureola iridescente che gira attorno alla testa;
 * - Frequenza: tutto nel materiale olografico, in diagonale;
 * - Aurora: tutto nel velo dell'aurora, con il chiarore verde dietro l'aureola che ha anche il tasto play;
 * - Segnale, il tema a colori pieni: l'accento ciano con un bagliore di fosforo attorno ai bordi.
 * Sotto [Corvo.SOGLIA_PICCOLA] pixel la variante piccola. Decorativo: niente descrizione per chi legge lo schermo.
 */
@Composable
fun MarchioCorvo(modifier: Modifier = Modifier, dimensione: Dp = 28.dp) {
    val tema = LocalTema.current
    Spacer(modifier.size(dimensione).drawWithCache {
        val lato = size.minDimension
        val p = Corvo.pezzi(lato, Offset((size.width - lato) / 2f, (size.height - lato) / 2f))
        val materiale = tema.pennelloMateriale()
        val (corpo, aureola) = when (tema.id) {
            IdTema.CROMO -> METALLO_CROMO to Brush.sweepGradient(tema.materiale, p.centroAureola)
            IdTema.SEGNALE -> SolidColor(tema.colori.accento) to SolidColor(tema.colori.accento)
            IdTema.FREQUENZA, IdTema.AURORA -> materiale to materiale
        }
        val fosforo = if (tema.id == IdTema.SEGNALE) Stroke(width = lato * 0.03f, join = StrokeJoin.Round) else null
        val bagliore = tema.colori.accento.copy(alpha = 0.28f)
        onDrawBehind {
            if (fosforo != null) {
                drawPath(p.aureola, bagliore, style = fosforo)
                drawPath(p.corpo, bagliore, style = fosforo)
            }
            disegnaCorvo(p, corpo, aureola, alone = if (tema.id == IdTema.AURORA) tema.colori.accento else null)
        }
    })
}
