package it.fonoteca.ui.player

import it.fonoteca.Marchio
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.LocalAnimazioniRidotte
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.Tema
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Effetti dei temi sulla copertina del player (compito 4c), al cambio di brano:
 * - Cromo: lampo a stella e riflesso che attraversa il metallo; il riflesso segue l'inclinazione del telefono;
 * - Segnale: disturbo RGB a righe (shader AGSL da Android 13, righe disegnate sui telefoni più vecchi) e "CERCO BTY";
 * - Frequenza: la copertina "si sintonizza", da sfocata e ondulata a nitida, con le righe del segnale.
 * Con "Riduci animazioni" niente effetti (resta solo la dissolvenza della copertina).
 */
@Composable
fun CopertinaConEffetti(chiave: String?, pronta: Boolean, modifier: Modifier = Modifier, contenuto: @Composable BoxScope.() -> Unit) {
    val tema = LocalTema.current
    val ridotte = LocalAnimazioniRidotte.current
    val avanzamento = remember { Animatable(1f) }
    var mostrata by remember { mutableStateOf<String?>(null) }
    val prontaOra by rememberUpdatedState(pronta)
    LaunchedEffect(chiave) {
        if (chiave == null || chiave == mostrata) return@LaunchedEffect
        // All'apertura del player niente effetto: solo quando il brano cambia mentre lo si guarda.
        if (mostrata == null || ridotte) { mostrata = chiave; return@LaunchedEffect }
        // Mentre la copertina nuova arriva il tema "cerca" (disturbo, CERCO BTY, sintonia); poi si rivela.
        avanzamento.snapTo(0f)
        withTimeoutOrNull(3000) { snapshotFlow { prontaOra }.first { it } }
        mostrata = chiave
        avanzamento.animateTo(1f, tween(durata(tema.id), easing = LinearEasing))
    }
    val inclinazione = if (tema.id == IdTema.CROMO && !ridotte) rememberInclinazione() else null
    // Il controllo della versione va FUORI da remember (compito 57). Qui il valore ricordato è uno ShaderTema, che
    // esiste su ogni telefono: le classi di Android 13 (RuntimeShader) stanno solo dentro le parti Android.
    val shader = if (shaderDisponibili) remember(tema.id) { creaShaderTema(tema.id) } else null
    val testo = rememberTextMeasurer()

    Box(modifier) {
        Box(Modifier.matchParentSize().graphicsLayer {
            val p = avanzamento.value
            renderEffect = if (p >= 1f || !sfocaturaDisponibile) null else effettoContenuto(tema.id, p, shader, size.width, size.height)
        }) { contenuto() }
        Canvas(Modifier.matchParentSize()) {
            val p = avanzamento.value
            inclinazione?.let { riflesso(it.value) }
            if (p < 1f) when (tema.id) {
                IdTema.CROMO -> lampoStella(tema, p)
                IdTema.SEGNALE -> {
                    if (!shaderDisponibili) righeDisturbo(tema, p)
                    if (p < 0.55f) {
                        val scritta = testo.measure("CERCO ${Marchio.SIGLA}…", tema.stileNumeri(15.sp, tema.colori.accento))
                        val y = size.height * 0.5f - scritta.size.height / 2f
                        drawRect(Color.Black.copy(alpha = 0.75f), Offset(0f, y - 8f), Size(size.width, scritta.size.height + 16f))
                        drawText(scritta, topLeft = Offset((size.width - scritta.size.width) / 2f, y))
                    }
                }
                IdTema.FREQUENZA -> sintonia(tema, p, !sfocaturaDisponibile)
                IdTema.AURORA -> veloDAurora(tema, p, !sfocaturaDisponibile)
            }
        }
    }
}

private fun durata(id: IdTema) = when (id) { IdTema.CROMO -> 750; IdTema.SEGNALE -> 600; IdTema.FREQUENZA -> 950; IdTema.AURORA -> 1100 }

// ---------------------------------------------------------------- Parti della piattaforma

/** Sfocatura del contenuto disponibile (sul telefono da Android 12): senza, Frequenza vela la copertina. */
internal expect val sfocaturaDisponibile: Boolean

/** Shader AGSL disponibili (sul telefono da Android 13): senza, Segnale disegna le righe del disturbo. */
internal expect val shaderDisponibili: Boolean

/** Lo shader di un tema, creato dalla piattaforma: il codice comune lo tiene e lo ripassa, senza vederne il tipo. */
internal interface ShaderTema

/** Lo shader del tema (disturbo per Segnale, onda per Frequenza), o null dove non serve o non c'è. */
internal expect fun creaShaderTema(id: IdTema): ShaderTema?

/** L'effetto sul contenuto della copertina al punto `p` dell'animazione (sfocatura e shader), o null. */
internal expect fun effettoContenuto(id: IdTema, p: Float, shader: ShaderTema?, w: Float, h: Float): RenderEffect?

/** Inclinazione del dispositivo da -1 a 1 sui due assi, addolcita, per il riflesso di Cromo. */
@Composable
internal expect fun rememberInclinazione(): State<Offset>

/** Segnale: righe spostate con i canali rosso e blu separati (AGSL). */
internal const val DISTURBO = """
        uniform shader contenuto;
        uniform float forza;
        uniform float seme;
        half4 main(float2 p) {
            float riga = floor(p.y / 14.0);
            float caso = fract(sin(riga * 12.9898 + seme * 78.233) * 43758.5453);
            float salto = caso > 0.72 ? (caso - 0.72) * 150.0 * forza : 0.0;
            float sep = 9.0 * forza;
            half4 c = contenuto.eval(float2(p.x + salto, p.y));
            half r = contenuto.eval(float2(p.x + salto + sep, p.y)).r;
            half b = contenuto.eval(float2(p.x + salto - sep, p.y)).b;
            return half4(r, c.g, b, c.a);
        }
    """

/** Frequenza: la copertina ondeggia in orizzontale mentre si sintonizza (AGSL). */
internal const val ONDA = """
        uniform shader contenuto;
        uniform float forza;
        uniform float tempo;
        half4 main(float2 p) {
            float dx = sin(p.y * 0.045 + tempo * 6.0) * 18.0 * forza;
            return contenuto.eval(float2(p.x + dx, p.y));
        }
    """

// ---------------------------------------------------------------- Disegni sopra la copertina

/** Cromo: stella a quattro punte che si accende in alto a destra e riflesso che attraversa il metallo. */
private fun DrawScope.lampoStella(tema: Tema, p: Float) {
    val campana = sin(p * PI).toFloat()
    val centro = Offset(size.width * 0.82f, size.height * 0.18f)
    val r = size.minDimension * 0.16f * (0.4f + 0.6f * campana)
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f * campana), Color.Transparent), centro, r * 1.4f), r * 1.4f, centro)
    val stella = Path().apply {
        moveTo(centro.x, centro.y - r); lineTo(centro.x + r * 0.12f, centro.y - r * 0.12f)
        lineTo(centro.x + r, centro.y); lineTo(centro.x + r * 0.12f, centro.y + r * 0.12f)
        lineTo(centro.x, centro.y + r); lineTo(centro.x - r * 0.12f, centro.y + r * 0.12f)
        lineTo(centro.x - r, centro.y); lineTo(centro.x - r * 0.12f, centro.y - r * 0.12f); close()
    }
    drawPath(stella, Color.White.copy(alpha = 0.9f * campana))
    // Riflesso diagonale che passa da sinistra in alto a destra in basso.
    val x = -size.width * 0.6f + p * size.width * 2.2f
    drawRect(
        Brush.linearGradient(
            listOf(Color.Transparent, tema.materiale.first().copy(alpha = 0.0f), Color.White.copy(alpha = 0.32f * campana), Color.Transparent),
            start = Offset(x, 0f), end = Offset(x + size.width * 0.5f, size.height * 0.5f),
        ),
    )
}

/** Cromo: riflesso morbido che segue l'inclinazione del telefono (giroscopio), sempre acceso nel player. */
private fun DrawScope.riflesso(incl: Offset) {
    val cx = size.width * (0.5f + 0.45f * incl.x)
    val cy = size.height * (0.35f + 0.35f * incl.y)
    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), Offset(cx, cy), size.minDimension * 0.55f))
}

/** Segnale sui telefoni senza AGSL: strisce spostate e colorate. */
private fun DrawScope.righeDisturbo(tema: Tema, p: Float) {
    val forza = 1f - p
    val caso = Random((p * 14).toInt())
    repeat(9) {
        val y = caso.nextFloat() * size.height
        val h = 6f + caso.nextFloat() * 22f
        val dx = (caso.nextFloat() - 0.5f) * 60f * forza
        val colore = if (caso.nextBoolean()) tema.colori.accento else tema.colori.accento2
        drawRect(colore.copy(alpha = 0.35f * forza), Offset(dx, y), Size(size.width, h))
    }
}

/** Frequenza: righe del segnale e una linea di scansione che scende mentre la copertina si mette a fuoco. */
private fun DrawScope.sintonia(tema: Tema, p: Float, senzaSfocatura: Boolean) {
    val forza = 1f - p
    if (senzaSfocatura) drawRect(tema.colori.fondo.copy(alpha = 0.55f * forza))
    val caso = Random(7)
    var y = 0f
    while (y < size.height) {
        drawRect(tema.colori.accento.copy(alpha = 0.10f * forza * caso.nextFloat()), Offset(0f, y), Size(size.width, 2f))
        y += 6f
    }
    val scansione = p * size.height
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, tema.colori.accento.copy(alpha = 0.45f * forza), Color.Transparent),
        startY = scansione - 40f, endY = scansione + 40f), Offset(0f, scansione - 40f), Size(size.width, 80f))
}

/**
 * Aurora: un velo di luce (i colori del tema) attraversa la copertina da sinistra a destra e la scopre; il bordo che
 * avanza è la parte più luminosa, come il bordo basso dell'aurora. Senza sfocatura la parte ancora coperta è più scura.
 */
private fun DrawScope.veloDAurora(tema: Tema, p: Float, senzaSfocatura: Boolean) {
    val forza = 1f - p
    val bordo = -size.width * 0.3f + p * size.width * 1.6f
    // Quello che il velo non ha ancora scoperto: notte velata.
    if (bordo < size.width) drawRect(tema.colori.fondo.copy(alpha = (if (senzaSfocatura) 0.75f else 0.45f) * forza.coerceAtLeast(0.4f)),
        topLeft = Offset(bordo.coerceAtLeast(0f), 0f), size = Size(size.width - bordo.coerceAtLeast(0f), size.height))
    // Il velo: una fascia dei colori dell'aurora, più luminosa sul bordo che avanza.
    val largo = size.width * 0.35f
    drawRect(
        Brush.horizontalGradient(
            listOf(Color.Transparent) + tema.materiale.map { it.copy(alpha = 0.42f * forza) } + listOf(Color.White.copy(alpha = 0.55f * forza), Color.Transparent),
            startX = bordo - largo, endX = bordo + size.width * 0.04f,
        ),
        topLeft = Offset(bordo - largo, 0f), size = Size(largo + size.width * 0.04f, size.height),
        blendMode = androidx.compose.ui.graphics.BlendMode.Plus,
    )
}
