package it.fonoteca.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.player.Ripeti
import it.fonoteca.player.StatoPlayer
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.GestoIndietro
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Copertina in alta risoluzione: YouTube Music accetta dimensioni a scelta nell'indirizzo. */
fun copertinaAlta(url: String?): String? = url?.replace(Regex("=w\\d+-h\\d+"), "=w1080-h1080")
    ?.replace("/hqdefault.jpg", "/maxresdefault.jpg")

fun tempo(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

/**
 * Il player a schermo intero (compito 7). Struttura comune ai tre temi; cambiano cornice della copertina,
 * cursore dell'avanzamento e tasto play. Gli effetti più ricchi (glitch, lampo, sintonia) arrivano con il compito 4c.
 * `indietroAttivo` false lascia il gesto indietro a chi sta sopra (sul PC Esc chiude prima menu e viste sovrapposte).
 * `copertinaMassima` limita il lato della copertina, centrata (sul PC dipende dall'altezza della finestra; 0 = senza
 * copertina); il predefinito la lascia larga quanto il player, come sul telefono.
 * `titoli` disegna titolo e riga sotto del brano al posto dei testi semplici (il PC: collegati ad album e artisti), con
 * gli stili delle due righe; il telefono non lo passa.
 */
@Composable
fun SchermataPlayer(chiudi: () -> Unit, apriCoda: () -> Unit, apriTesto: () -> Unit, apriAudio: () -> Unit, apriTimer: () -> Unit,
                    indietroAttivo: Boolean = true, copertinaMassima: Dp = Dp.Unspecified,
                    cuore: @Composable () -> Unit = {}, azioniExtra: @Composable RowScope.() -> Unit = {},
                    titoli: (@Composable (Brano, TextStyle, TextStyle) -> Unit)? = null) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val s by (r?.stato ?: remember { MutableStateFlow(StatoPlayer()) }).collectAsState()
    GestoIndietro(indietroAttivo, chiudi)

    // Velo in basso: titolo, tempi e comandi restano leggibili sopra le onde (piene nel resto del player).
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxWidth().fillMaxHeight(0.55f).align(Alignment.BottomCenter)
        .background(Brush.verticalGradient(listOf(Color.Transparent, tema.colori.fondo.copy(alpha = 0.82f), tema.colori.fondo.copy(alpha = 0.9f)))))
    // Il PC passa sempre il lato della copertina e resta in colonna; il telefono in orizzontale passa a due colonne.
    if (copertinaMassima.isSpecified) PlayerInColonna(s, copertinaMassima, chiudi, apriCoda, apriTesto, apriAudio, apriTimer, cuore, azioniExtra, titoli)
    else BoxWithConstraints(Modifier.fillMaxSize()) {
        if (orizzontaleBasso(maxWidth, maxHeight)) PlayerAffiancato(s, chiudi, apriCoda, apriTesto, apriAudio, apriTimer, cuore, azioniExtra, titoli)
        else PlayerInColonna(s, copertinaMassima, chiudi, apriCoda, apriTesto, apriAudio, apriTimer, cuore, azioniExtra, titoli)
    }
    }
}

/** Sotto questa altezza, con lo spazio più largo che alto, la copertina in colonna e le schede in basso non ci stanno più. */
val ALTEZZA_ORIZZONTALE_BASSO = 560.dp

/**
 * Vero per il telefono in orizzontale (S4), cioè uno spazio più largo che alto e basso: il player va a due colonne
 * (copertina a sinistra, titolo e comandi a destra) e il guscio del telefono mette le schede in una colonna a sinistra.
 * Il telefono in verticale, il tablet in orizzontale e il PC restano come sono.
 */
fun orizzontaleBasso(larghezza: Dp, altezza: Dp): Boolean = larghezza > altezza && altezza < ALTEZZA_ORIZZONTALE_BASSO

/** Il player di sempre: intestazione, copertina, titolo, avanzamento, comandi e, in fondo, Testo, Audio, Coda, Timer. */
@Composable
private fun PlayerInColonna(s: StatoPlayer, copertinaMassima: Dp, chiudi: () -> Unit, apriCoda: () -> Unit, apriTesto: () -> Unit,
                            apriAudio: () -> Unit, apriTimer: () -> Unit, cuore: @Composable () -> Unit, azioniExtra: @Composable RowScope.() -> Unit, titoli: (@Composable (Brano, TextStyle, TextStyle) -> Unit)?) {
    val b = s.brano
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
        IntestazionePlayer(chiudi, azioniExtra)
        Spacer(Modifier.weight(0.4f))
        if (!copertinaMassima.isSpecified) CopertinaPlayer(copertinaAlta(b?.copertina), Modifier.fillMaxWidth().aspectRatio(1f), chiave = b?.id)
        else if (copertinaMassima > 0.dp) CopertinaPlayer(copertinaAlta(b?.copertina),
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = copertinaMassima).fillMaxWidth().aspectRatio(1f), chiave = b?.id)
        Spacer(Modifier.weight(0.5f))
        TitoloPlayer(s, cuore, titoli)
        Spacer(Modifier.height(18.dp))
        AvanzamentoPlayer(s)
        Spacer(Modifier.height(12.dp))
        ComandiPlayer(s, 76.dp)
        Spacer(Modifier.weight(0.5f))
        ComandiBassi(apriTesto, apriAudio, apriCoda, apriTimer)
    }
}

/**
 * Il telefono in orizzontale (S4): la copertina alta quanto lo schermo a sinistra, a destra il resto del player con il
 * titolo su tutta la larghezza che avanza. Se lo spazio non basta (caratteri grandi) la colonna di destra scorre.
 */
@Composable
private fun PlayerAffiancato(s: StatoPlayer, chiudi: () -> Unit, apriCoda: () -> Unit, apriTesto: () -> Unit,
                             apriAudio: () -> Unit, apriTimer: () -> Unit, cuore: @Composable () -> Unit, azioniExtra: @Composable RowScope.() -> Unit, titoli: (@Composable (Brano, TextStyle, TextStyle) -> Unit)?) {
    val b = s.brano
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
        val lato = minOf(maxHeight - 24.dp, maxWidth * 0.45f).coerceAtLeast(0.dp)
        val alto = maxHeight
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            CopertinaPlayer(copertinaAlta(b?.copertina), Modifier.size(lato), chiave = b?.id)
            Spacer(Modifier.width(28.dp))
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).heightIn(min = alto),
                verticalArrangement = Arrangement.SpaceBetween) {
                IntestazionePlayer(chiudi, azioniExtra)
                Column {
                    TitoloPlayer(s, cuore, titoli)
                    Spacer(Modifier.height(10.dp))
                    AvanzamentoPlayer(s)
                    Spacer(Modifier.height(6.dp))
                    ComandiPlayer(s, 64.dp)
                }
                ComandiBassi(apriTesto, apriAudio, apriCoda, apriTimer)
            }
        }
    }
}

@Composable
private fun IntestazionePlayer(chiudi: () -> Unit, azioniExtra: @Composable RowScope.() -> Unit) {
    val tema = LocalTema.current
    // La scritta al centro della colonna, qualunque cosa ci sia ai lati (rifinitura dell'11/12: con la sola freccia a
    // sinistra stava spostata a destra).
    Box(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Box(Modifier.align(Alignment.CenterStart)) { TastoIcona(Icone.giu, "Chiudi il player", alTocco = chiudi) }
        Text("IN RIPRODUZIONE", style = tema.stileEtichetta(11.sp), textAlign = TextAlign.Center, maxLines = 1,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 56.dp))
        Row(Modifier.align(Alignment.CenterEnd)) { azioniExtra() }
    }
}

@Composable
private fun TitoloPlayer(s: StatoPlayer, cuore: @Composable () -> Unit, titoli: (@Composable (Brano, TextStyle, TextStyle) -> Unit)?) {
    val tema = LocalTema.current
    val b = s.brano
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (titoli != null && b != null) titoli(b, tema.stileTitolo(24.sp), tema.stileTesto(15.sp, FontWeight.Normal, tema.colori.testoTenue))
            else {
                Text(b?.titolo ?: "Niente in ascolto", style = tema.stileTitolo(24.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(b?.artisti?.joinToString(", ")?.ifEmpty { null }, b?.album).joinToString(" · "),
                    style = tema.stileTesto(15.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        cuore()
    }
}

@Composable
private fun AvanzamentoPlayer(s: StatoPlayer) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    BarraAvanzamento(s.posizioneMs, s.durataMs) { r?.vaiA(it) }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(tempo(s.posizioneMs), style = tema.stileNumeri(12.sp))
        Spacer(Modifier.weight(1f))
        Text(tempo(s.durataMs), style = tema.stileNumeri(12.sp))
    }
}

/** Casuale, precedente, play, successivo, ripeti; [play] è il lato del tasto play. */
@Composable
private fun ComandiPlayer(s: StatoPlayer, play: Dp) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TastoIcona(Icone.casuale, if (s.casuale) "Casuale attivo" else "Casuale", colore = if (s.casuale) tema.colori.accento else tema.colori.testoTenue) { r?.casuale() }
        TastoIcona(Icone.indietroBrano, "Brano precedente", dimensione = 28.dp) { r?.precedente() }
        TastoPlay(s.inRiproduzione, play) { r?.playPausa() }
        TastoIcona(Icone.avanti, "Brano successivo", dimensione = 28.dp) { r?.successivo() }
        TastoIcona(if (s.ripeti == Ripeti.UNO) Icone.ripetiUno else Icone.ripeti,
            when (s.ripeti) { Ripeti.NO -> "Ripeti"; Ripeti.TUTTO -> "Ripeti tutto attivo"; Ripeti.UNO -> "Ripeti il brano attivo" },
            colore = if (s.ripeti != Ripeti.NO) tema.colori.accento else tema.colori.testoTenue) { r?.cambiaRipeti() }
    }
}

/** La riga in fondo al player, sotto un filo: Testo, Audio, Coda, Timer. */
@Composable
private fun ComandiBassi(apriTesto: () -> Unit, apriAudio: () -> Unit, apriCoda: () -> Unit, apriTimer: () -> Unit) {
    val tema = LocalTema.current
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(tema.colori.bordo))
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            ComandoBasso(Icone.testo, "Testo", apriTesto)
            ComandoBasso(Icone.audio, "Audio", apriAudio)
            ComandoBasso(Icone.coda, "Coda", apriCoda)
            ComandoBasso(Icone.timer, "Timer", apriTimer)
        }
    }
}

@Composable
private fun ComandoBasso(icona: androidx.compose.ui.graphics.vector.ImageVector, nome: String, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TastoIcona(icona, nome, colore = tema.colori.testo, dimensione = 20.dp, alTocco = alTocco)
        Text(if (tema.id == IdTema.CROMO) nome else nome.uppercase(), style = tema.stileEtichetta(10.sp))
    }
}

/** La copertina nella cornice del tema: smussata con filo iridescente (Cromo), bordo di fosforo (Segnale), mirino (Frequenza). */
@Composable
fun CopertinaPlayer(url: String?, modifier: Modifier = Modifier, chiave: String? = url) {
    val tema = LocalTema.current
    val forma = tema.forme.pannello
    Box(modifier) {
        Box(Modifier.matchParentSize().clip(forma).background(Brush.linearGradient(tema.materiale.map { it.copy(alpha = 0.3f) }))
            .border(1.dp, if (tema.id == IdTema.SEGNALE) Brush.linearGradient(listOf(tema.colori.accento.copy(alpha = 0.6f), tema.colori.accento.copy(alpha = 0.6f)))
                else Brush.sweepGradient(tema.materiale.map { it.copy(alpha = 0.5f) }), forma)) {
            // Effetti del tema al cambio di brano (compito 4c).
            var caricata by remember(url) { mutableStateOf(url == null) }
            CopertinaConEffetti(chiave, caricata, Modifier.matchParentSize()) {
                if (url != null) AsyncImage(url, contentDescription = "Copertina", contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
                    onSuccess = { caricata = true }, onError = { caricata = true })
            }
            if (tema.id == IdTema.SEGNALE) {
                val scala = LocalScalaSfondi.current
                Canvas(Modifier.matchParentSize()) {
                    // Righe del monitor sopra la copertina: sul telefono 1,5 px ogni 5. Su un altro schermo alla sua
                    // scala (mai più sottili di un pixel), con lo stesso scuro medio.
                    val spessore = scala.px(1.5f)
                    val passo = maxOf(scala.px(5f), spessore + 1f)
                    val alfa = if (scala.pixel == 1f) 0.18f else 0.18f * (1.5f / 5f) * passo / spessore
                    var y = 0f; while (y < size.height) { drawRect(Color.Black.copy(alpha = alfa), Offset(0f, y), Size(size.width, spessore)); y += passo }
                }
            }
        }
    }
}

/** Avanzamento trascinabile: estremità dritte, cursore a rombo (Frequenza, Cromo) o quadrato (Segnale). */
@Composable
fun BarraAvanzamento(posMs: Long, durMs: Long, vai: (Long) -> Unit) {
    val tema = LocalTema.current
    var trascinando by remember { mutableStateOf<Float?>(null) }
    val frazioneVera = if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
    val frazione = trascinando ?: frazioneVera
    val anim by animateFloatAsState(frazione, label = "avanzamento")
    Canvas(
        Modifier.fillMaxWidth().height(28.dp)
            .semantics { contentDescription = "Avanzamento ${tempo(posMs)} di ${tempo(durMs)}" }
            .pointerInput(durMs) { detectTapGestures { o -> if (durMs > 0) vai((o.x / size.width * durMs).toLong()) } }
            .pointerInput(durMs) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> trascinando = (o.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = { trascinando?.let { if (durMs > 0) vai((it * durMs).toLong()) }; trascinando = null },
                    onDragCancel = { trascinando = null },
                ) { change, _ -> trascinando = (change.position.x / size.width).coerceIn(0f, 1f) }
            },
    ) {
        val y = size.height / 2; val h = 3.dp.toPx()
        val x = size.width * (if (trascinando != null) frazione else anim)
        drawRect(tema.colori.bordo.copy(alpha = 0.6f), Offset(0f, y - h / 2), Size(size.width, h))
        drawRect(if (tema.id == IdTema.SEGNALE) Brush.linearGradient(listOf(tema.colori.accento, tema.colori.accento))
            else Brush.linearGradient(tema.materiale), Offset(0f, y - h / 2), Size(x, h))
        val r = 7.dp.toPx()
        if (tema.id == IdTema.SEGNALE) drawRect(tema.colori.accento2, Offset(x - r * 0.6f, y - r), Size(r * 1.2f, r * 2))
        else drawPath(Path().apply { moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close() }, tema.colori.testo)
    }
}
