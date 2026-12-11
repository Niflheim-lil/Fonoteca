package it.fonoteca.pc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.Image
import it.fonoteca.ui.pagine.Destinazione
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.dati.chiave
import it.fonoteca.player.Lettore
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.player.Ripeti
import it.fonoteca.player.StatoPlayer
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Lrclib
import it.fonoteca.sorgenti.Testo
import it.fonoteca.ui.CuorePlayer
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.player.BarraAvanzamento
import it.fonoteca.ui.player.CacheTesti
import it.fonoteca.ui.player.tempo
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.TastoPlay
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow

/** Lo stato del lettore per le barre: quello vuoto senza lettore (le barre mostrano la riga sobria). */
@Composable
private fun statoLettore(r: Lettore?): StatoPlayer {
    val s by (r?.stato ?: remember { MutableStateFlow(StatoPlayer()) }).collectAsState()
    return s
}

/**
 * La barra del lettore in basso, componente del PC (layout del 26/11): occupa sempre la sua altezza (80 dp con le
 * icone, 88 da 1160, 64 nella colonna), così l'arrivo del primo brano non sposta il contenuto. Senza brano una riga
 * sobria. Con un brano: copertina (apre In ascolto), titolo e artista, il + ([TastoSalvaBrano]); casuale, precedente, play, successivo e
 * ripeti con l'avanzamento trascinabile e i tempi; Coda e Testo (aprono o chiudono la loro linguetta, accesi quando sono
 * in vista) e il volume dell'app. Nella colonna, stretta, la versione corta del mini player del telefono: copertina,
 * titoli, precedente, play, successivo e l'avanzamento sul bordo alto.
 */
@Composable
fun BarraLettore(d: Disposizione, inVista: Set<Linguetta>, apri: (Linguetta) -> Unit, apriInAscolto: () -> Unit, apriPagina: (Destinazione) -> Unit = {}) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val s = statoLettore(r)
    val b = s.brano
    Column(Modifier.fillMaxWidth().height(d.altezzaBarraLettore)) {
        // Con le isole la barra sta già staccata dal contenuto: la linea serve solo alla colonna.
        if (!d.layout.conIsole) Box(Modifier.fillMaxWidth().height(1.dp).background(tema.colori.bordo.copy(alpha = tema.colori.bordo.alpha * 0.6f)))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                b == null -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (d.layout.conIsole) {
                            Image(IconaBrotify, null, Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                        }
                        Text("Scegli qualcosa da ascoltare", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
                    }
                    // Coda e Testo ci sono anche senza brano (11/12): tolti dalla barra laterale, sono l'unico ingresso al
                    // pannello con le proposte della Coda vuota. Nella colonna stanno già nelle schede in alto.
                    if (d.fascia != LayoutFinestra.COLONNA) Row(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        TastoBarra(Icone.coda, Linguetta.CODA.nome, acceso = Linguetta.CODA in inVista, modifier = Modifier.bersaglioCoda()) { apri(Linguetta.CODA) }
                        TastoBarra(Icone.testo, Linguetta.TESTO.nome, acceso = Linguetta.TESTO in inVista) { apri(Linguetta.TESTO) }
                    }
                }
                d.fascia == LayoutFinestra.COLONNA -> BarraCorta(r, s, b, apriInAscolto)
                else -> BarraLarga(r, s, b, d, inVista, apri, apriInAscolto, apriPagina)
            }
        }
    }
}

@Composable
private fun BarraLarga(r: Lettore?, s: StatoPlayer, b: Brano, d: Disposizione, inVista: Set<Linguetta>, apri: (Linguetta) -> Unit, apriInAscolto: () -> Unit,
                       apriPagina: (Destinazione) -> Unit) {
    val copertina = if (d.altezzaBarraLettore >= 88.dp) 56.dp else 48.dp
    Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(0.3f), verticalAlignment = Alignment.CenterVertically) {
            CopertinaETitoli(b, copertina, b.artisti.joinToString(", "), apriInAscolto, Modifier.weight(1f), apriPagina = apriPagina)
            // Il + al posto del cuore (11/12): Preferiti al primo clic, poi il menu "Salva in".
            TastoSalvaBrano(b)
        }
        Column(Modifier.weight(0.4f).widthIn(max = 640.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Comandi(r, s, play = 40.dp)
            Avanzamento(r, s)
        }
        Row(Modifier.weight(0.3f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TastoBarra(Icone.coda, Linguetta.CODA.nome, acceso = Linguetta.CODA in inVista, modifier = Modifier.bersaglioCoda()) { apri(Linguetta.CODA) }
            TastoBarra(Icone.testo, Linguetta.TESTO.nome, acceso = Linguetta.TESTO in inVista) { apri(Linguetta.TESTO) }
            Spacer(Modifier.width(4.dp))
            CursoreVolume(Modifier.widthIn(max = 150.dp).weight(1f, fill = false))
        }
    }
}

@Composable
private fun BarraCorta(r: Lettore?, s: StatoPlayer, b: Brano, apriInAscolto: () -> Unit) {
    val tema = LocalTema.current
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CopertinaETitoli(b, 44.dp, b.artisti.joinToString(", "), apriInAscolto, Modifier.weight(1f))
            TastoBarra(Icone.indietroBrano, "Brano precedente", attivo = s.haPrecedente) { r?.precedente() }
            TastoPlay(s.inRiproduzione, 40.dp) { r?.playPausa() }
            TastoBarra(Icone.avanti, "Brano successivo", attivo = s.haSuccessivo) { r?.successivo() }
        }
        if (s.durataMs > 0) Box(Modifier.align(Alignment.TopStart).fillMaxWidth((s.posizioneMs.toFloat() / s.durataMs).coerceIn(0f, 1f))
            .height(2.dp).background(tema.colori.accento))
    }
}

/**
 * La striscia (finestra sotto 320 dp di altezza): solo il lettore, con la riga cantata del testo al posto dell'artista
 * (se il testo è sincronizzato). Coda e Testo riaprono la finestra grande con quella linguetta ([apriGrande]). Da 200 dp
 * di altezza su più righe, sotto in una riga sola. Senza brano dice come tornare alla finestra grande.
 */
@Composable
fun StrisciaLettore(apriGrande: (Linguetta) -> Unit) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val s = statoLettore(r)
    val b = s.brano
    if (b == null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("Niente in ascolto", style = tema.stileTesto(15.sp, FontWeight.SemiBold), textAlign = TextAlign.Center)
            Text("Allarga la finestra per scegliere la musica.", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), textAlign = TextAlign.Center)
        }
        return
    }
    val sotto = rigaCantata(b, s) ?: b.artisti.joinToString(", ")
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (maxHeight >= 200.dp) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CopertinaETitoli(b, 56.dp, sotto, { apriGrande(Linguetta.IN_ASCOLTO) }, Modifier.weight(1f), accentoSotto = sotto != b.artisti.joinToString(", "))
                CuorePlayer()
            }
            Avanzamento(r, s)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Comandi(r, s, play = 48.dp) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CursoreVolume(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                AzioneTesto(Linguetta.CODA.nome, icona = Icone.coda) { apriGrande(Linguetta.CODA) }
                Spacer(Modifier.width(8.dp))
                AzioneTesto(Linguetta.TESTO.nome, icona = Icone.testo) { apriGrande(Linguetta.TESTO) }
            }
        } else Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            CopertinaETitoli(b, 40.dp, sotto, { apriGrande(Linguetta.IN_ASCOLTO) }, Modifier.weight(1f), accentoSotto = sotto != b.artisti.joinToString(", "))
            TastoBarra(Icone.indietroBrano, "Brano precedente", attivo = s.haPrecedente) { r?.precedente() }
            TastoPlay(s.inRiproduzione, 36.dp) { r?.playPausa() }
            TastoBarra(Icone.avanti, "Brano successivo", attivo = s.haSuccessivo) { r?.successivo() }
            TastoBarra(Icone.coda, Linguetta.CODA.nome) { apriGrande(Linguetta.CODA) }
            TastoBarra(Icone.testo, Linguetta.TESTO.nome) { apriGrande(Linguetta.TESTO) }
        }
        // Nella riga sola non c'è posto per il cursore: l'avanzamento è una linea sottile sul fondo, come nella barra corta.
        if (maxHeight < 200.dp && s.durataMs > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((s.posizioneMs.toFloat() / s.durataMs).coerceIn(0f, 1f))
            .height(2.dp).background(tema.colori.accento))
    }
}

/**
 * La riga del testo sincronizzato che si canta adesso (con lo stesso anticipo di 300 ms del Testo), o null se il
 * brano non ha un testo sincronizzato. Il testo arriva dalla cache dei testi del comune, come nel pannello Testo, ma
 * solo dopo il play: una coda ripristinata e ferma non chiede niente alla rete.
 */
@Composable
private fun rigaCantata(b: Brano, s: StatoPlayer): String? {
    val cartella = LocalServizi.current.cartellaDati
    val testo = remember(b.chiave()) { mutableStateOf<Testo?>(null) }
    LaunchedEffect(b.chiave(), s.inRiproduzione) {
        if (s.inRiproduzione && testo.value == null) testo.value = runCatching { CacheTesti.testo(cartella, b) }.getOrNull()
    }
    val posizioneMs = s.posizioneMs
    val righe = testo.value?.righe?.takeIf { it.isNotEmpty() } ?: return null
    return righe.getOrNull(Lrclib.rigaCorrente(righe, posizioneMs + 300))?.testo?.ifBlank { "♪" }
}

/** Copertina (un clic apre In ascolto), titolo e una riga sotto: l'artista o, nella striscia, la riga cantata. */
@Composable
private fun CopertinaETitoli(b: Brano, copertina: Dp, sotto: String, apriInAscolto: () -> Unit, modifier: Modifier, accentoSotto: Boolean = false,
                             apriPagina: ((Destinazione) -> Unit)? = null) {
    val tema = LocalTema.current
    Row(modifier.clip(tema.forme.piccola).clickable(onClickLabel = "Apri In ascolto", onClick = apriInAscolto).pointerHoverIcon(PointerIcon.Hand).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Copertina(b.copertina, copertina)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val stileTitolo = tema.stileTesto(15.sp, FontWeight.SemiBold)
            val stileSotto = tema.stileTesto(13.sp, FontWeight.Normal, if (accentoSotto) tema.colori.accento else tema.colori.testoTenue)
            // Con [apriPagina] (la barra larga) titolo e artisti portano all'album e agli artisti; copertina e resto della
            // riga aprono In ascolto come prima.
            if (apriPagina != null) {
                TestoCollegato(listOf(collegamentoTitolo(b)), stileTitolo, apriPagina)
                TestoCollegato(collegamentiArtisti(b), stileSotto, apriPagina)
            } else {
                Text(b.titolo, style = stileTitolo, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sotto, style = stileSotto, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Casuale, precedente, play, successivo, ripeti: stesse icone e stesse scritte del player del telefono. */
@Composable
private fun Comandi(r: Lettore?, s: StatoPlayer, play: Dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TastoBarra(Icone.casuale, if (s.casuale) "Casuale attivo" else "Casuale", acceso = s.casuale, dimensione = 18.dp) { r?.casuale() }
        TastoBarra(Icone.indietroBrano, "Brano precedente", attivo = s.haPrecedente) { r?.precedente() }
        TastoPlay(s.inRiproduzione, play) { r?.playPausa() }
        TastoBarra(Icone.avanti, "Brano successivo", attivo = s.haSuccessivo) { r?.successivo() }
        TastoBarra(if (s.ripeti == Ripeti.UNO) Icone.ripetiUno else Icone.ripeti,
            when (s.ripeti) { Ripeti.NO -> "Ripeti"; Ripeti.TUTTO -> "Ripeti tutto attivo"; Ripeti.UNO -> "Ripeti il brano attivo" },
            acceso = s.ripeti != Ripeti.NO, dimensione = 18.dp) { r?.cambiaRipeti() }
    }
}

/** L'avanzamento del player del telefono (trascinabile, un clic salta lì) fra il tempo passato e la durata. */
@Composable
private fun Avanzamento(r: Lettore?, s: StatoPlayer) {
    val tema = LocalTema.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tempo(s.posizioneMs), style = tema.stileNumeri(11.sp), textAlign = TextAlign.End, modifier = Modifier.width(40.dp))
        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) { BarraAvanzamento(s.posizioneMs, s.durataMs) { r?.vaiA(it) } }
        Text(tempo(s.durataMs), style = tema.stileNumeri(11.sp), modifier = Modifier.width(40.dp))
    }
}

/**
 * Un tasto a icona della barra, più piccolo di quello del telefono (40 dp, il mouse non ha bisogno di 48). [attivo]
 * falso lo spegne (precedente e successivo quando non c'è dove andare); [acceso] lo colora d'accento (casuale, ripeti,
 * la linguetta in vista).
 */
@Composable
private fun TastoBarra(icona: ImageVector, descrizione: String, attivo: Boolean = true, acceso: Boolean = false, dimensione: Dp = 20.dp, modifier: Modifier = Modifier, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val colore = when {
        !attivo -> tema.colori.testoTenue.copy(alpha = 0.35f)
        acceso -> tema.colori.accento
        else -> tema.colori.testo
    }
    Box(modifier.size(40.dp).clip(tema.forme.piccola).clickable(enabled = attivo, role = Role.Button, onClickLabel = descrizione, onClick = alTocco)
        .then(if (attivo) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier),
        contentAlignment = Alignment.Center) { Icon(icona, descrizione, Modifier.size(dimensione), tint = colore) }
}

/**
 * Il volume dell'app: l'icona e un cursore (clic o trascinamento) da 0 a 100 %; la rotella del mouse sopra l'uno o
 * l'altro lo cambia a passi del 5 %. Un clic sull'icona mette il muto e lo toglie (torna il volume di prima); l'icona
 * segue il livello: muto, basso, medio, alto (11/12). Senza volume (nessun suono) non compare.
 */
@Composable
private fun CursoreVolume(modifier: Modifier = Modifier) {
    val volume = LocalVolumePc.current ?: return
    val tema = LocalTema.current
    val p = volume.percento
    Row(
        modifier.semantics {
            contentDescription = "Volume $p %"
            progressBarRangeInfo = ProgressBarRangeInfo(p / 100f, 0f..1f, steps = 100 / VolumePc.PASSO - 1)
            setProgress { v -> volume.imposta((v * 100).roundToInt()); true }
        }.pointerInput(volume) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    if (e.type != PointerEventType.Scroll) continue
                    val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (dy < 0f) volume.alza() else if (dy > 0f) volume.abbassa()
                    e.changes.forEach { it.consume() }
                }
            }
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(tema.forme.piccola)
            .clickable(role = Role.Button, onClickLabel = if (p == 0) "Togli il muto" else "Muto", onClick = volume::cambiaMuto)
            .pointerHoverIcon(PointerIcon.Hand), contentAlignment = Alignment.Center) {
            Icon(iconaVolume(p), if (p == 0) "Togli il muto" else "Muto", Modifier.size(18.dp), tint = tema.colori.testoTenue)
        }
        Spacer(Modifier.width(4.dp))
        Canvas(
            Modifier.weight(1f).height(28.dp)
                .pointerInput(volume) { detectTapGestures { o -> volume.imposta((o.x / size.width * 100).roundToInt()) } }
                .pointerInput(volume) {
                    detectHorizontalDragGestures { change, _ -> volume.imposta((change.position.x / size.width * 100).roundToInt()) }
                },
        ) {
            val y = size.height / 2; val h = 3.dp.toPx()
            val x = size.width * p / 100f
            drawRect(tema.colori.bordo.copy(alpha = 0.6f), Offset(0f, y - h / 2), Size(size.width, h))
            drawRect(tema.colori.testoTenue, Offset(0f, y - h / 2), Size(x, h))
            val raggio = 5.dp.toPx()
            drawCircle(tema.colori.testo, raggio, Offset(x.coerceIn(raggio, size.width - raggio), y))
        }
    }
}

/** Icone del PC nello stile di quelle comuni: linee dritte, estremità squadrate, griglia 24 x 24. */
internal fun iconaPc(nome: String, vararg tracciati: String): ImageVector =
    ImageVector.Builder(nome, 24.dp, 24.dp, 24f, 24f).apply {
        tracciati.forEach {
            addPath(addPathNodes(it), stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Square, strokeLineJoin = StrokeJoin.Miter)
        }
    }.build()

/** L'icona del volume secondo il livello: muto (0), basso (fino a 33 %), medio (fino a 66 %), alto. */
internal fun iconaVolume(percento: Int): ImageVector = when {
    percento <= 0 -> ICONA_MUTO
    percento <= 33 -> ICONA_VOLUME_BASSO
    percento <= 66 -> ICONA_VOLUME_MEDIO
    else -> ICONA_VOLUME_ALTO
}

private const val ALTOPARLANTE = "M4 9h4l5-4v14l-5-4H4z"
private val ICONA_VOLUME_BASSO = iconaPc("volumeBasso", ALTOPARLANTE, "M16 10v4")
private val ICONA_VOLUME_MEDIO = iconaPc("volumeMedio", ALTOPARLANTE, "M16 10v4", "M19 7v10")
private val ICONA_VOLUME_ALTO = iconaPc("volumeAlto", ALTOPARLANTE, "M16 10v4", "M19 7v10", "M22 4v16")
private val ICONA_MUTO = iconaPc("volumeMuto", ALTOPARLANTE, "M16 9l5 6", "M21 9l-5 6")
