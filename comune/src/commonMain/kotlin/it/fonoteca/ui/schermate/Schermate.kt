package it.fonoteca.ui.schermate

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.manoDelPc
import it.fonoteca.ui.tema.*

// ------------------------------------------------------------------------------------------------ Componenti comuni

/**
 * Linguette (ricerca, Libreria): chip scorrevoli con l'etichetta intera, la scelta piena nel colore d'accento
 * (piano estetico del 26/11: prima erano scritte minuscole spaziate e l'ultima usciva dallo schermo). Con [aCapo] (il
 * pannello stretto del PC, dove col mouse una fila non si scorre) i chip vanno a capo su più righe invece di scorrere.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> SelettoreSezioni(voci: List<T>, attiva: T, nome: (T) -> String, aCapo: Boolean = false, scegli: (T) -> Unit) {
    if (aCapo) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        voci.forEach { v -> ChipSezione(nome(v), v == attiva) { scegli(v) } }
    }
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        voci.forEach { v -> ChipSezione(nome(v), v == attiva) { scegli(v) } }
    }
}

/** Un chip di [SelettoreSezioni]: pieno nel colore d'accento se è la [scelta]. */
@Composable
private fun ChipSezione(nome: String, scelta: Boolean, scegli: () -> Unit) {
    val tema = LocalTema.current
    val forma = tema.forme.tasto
    Box(
        Modifier.height(36.dp).clip(forma)
            .background(if (scelta) tema.colori.accento else tema.colori.pannello.copy(alpha = 0.92f))
            .border(1.dp, if (scelta) Color.Transparent else tema.colori.bordo, forma)
            .clickable(role = Role.Tab, onClickLabel = nome, onClick = scegli).manoDelPc()
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        val colore = if (scelta) tema.colori.suChiaro else tema.colori.testo
        if (tema.id == IdTema.SEGNALE) Text(nome.uppercase(), style = tema.stileEtichetta(12.sp, colore))
        else Text(nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold, colore))
    }
}

/** Copertina con segnaposto nel materiale del tema mentre si carica (o se manca). */
@Composable
fun Copertina(url: String?, dimensione: Dp, forma: Shape = LocalTema.current.forme.piccola, modifier: Modifier = Modifier) {
    val tema = LocalTema.current
    Box(modifier.size(dimensione).clip(forma)
        .background(Brush.linearGradient(tema.materiale.map { it.copy(alpha = 0.30f) }))
        .border(1.dp, tema.colori.bordo, forma)) {
        if (url != null) AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
    }
}

@Composable
fun CopertinaArtista(url: String?, dimensione: Dp) = Copertina(url, dimensione, CircleShape)

/** Sul PC, al passaggio del mouse: la copertina velata con il play sopra; un clic sul play suona. */
@Composable
internal fun CopertinaConPlay(url: String?, dimensione: Dp, titolo: String, suona: () -> Unit) {
    val tema = LocalTema.current
    Box(contentAlignment = Alignment.Center) {
        Copertina(url, dimensione)
        PlaySullaRiga(titolo, suona, Modifier.matchParentSize().clip(tema.forme.piccola).background(tema.colori.fondo.copy(alpha = 0.62f)))
    }
}

/** Il play di una riga sul PC (al posto del numero, o sopra la copertina in [CopertinaConPlay]). */
@Composable
internal fun PlaySullaRiga(titolo: String, suona: () -> Unit, modifier: Modifier = Modifier) {
    val tema = LocalTema.current
    Box(modifier.clickable(role = Role.Button, onClickLabel = "Riproduci $titolo", onClick = suona).manoDelPc(),
        contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(Icone.play, "Riproduci $titolo", Modifier.size(18.dp), tint = tema.colori.accento)
    }
}

/**
 * Riga di elenco comune ai tre temi: numero FNT (se archiviato), copertina, titolo, sottotitolo, durata, menu.
 * Con [inTabella] (le pagine che mostrano l'intestazione della tabella, solo sul PC) le colonne sono quelle di
 * [it.fonoteca.ui.ColonneTabella]: [numero], copertina, titolo e artista, [album] (se non null), durata.
 * Trascinata verso destra oltre la soglia mette il brano in coda (26/11, richiesta di Claudio).
 */
@Composable
fun RigaBrano(
    fnt: Int?, titolo: String, sottotitolo: String, durataSecondi: Int?, copertina: String? = null,
    modifier: Modifier = Modifier, etichetta: String? = null, brano: it.fonoteca.sorgenti.Brano? = null,
    numero: Int? = null, album: String? = null, inTabella: Boolean = false, alTocco: (() -> Unit)? = null,
) {
    val tema = LocalTema.current
    val r = it.fonoteca.player.LocalRiproduzione.current
    if (brano == null || r == null) {
        ContenutoRiga(fnt, titolo, sottotitolo, durataSecondi, copertina, modifier, etichetta, brano, numero, alTocco, album, inTabella)
        return
    }
    // Sul PC i gesti del mouse al posto del tocco e del trascinamento a destra (che col mouse è scomodo).
    val gesti = it.fonoteca.ui.LocalGestiScrivania.current
    if (gesti != null) {
        val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
        val avvisiPc = LocalAvvisi.current
        val pc = gesti.riga(brano, alTocco, { azioni.apriMenu(brano) }, null, true)
        ContenutoRiga(fnt, titolo, sottotitolo, durataSecondi, copertina,
            modifier.semantics { customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction("Aggiungi in coda") { r.aggiungiInCoda(brano); avvisiPc.avvisa("In coda: $titolo"); true }) },
            etichetta, brano, numero, alTocco, album, inTabella, pc)
        return
    }
    val altezza = it.fonoteca.ui.LocalMisureElenco.current.altezzaRiga
    val avvisi = LocalAvvisi.current
    val vibra = androidx.compose.ui.platform.LocalHapticFeedback.current
    val densita = androidx.compose.ui.platform.LocalDensity.current
    val soglia = with(densita) { 96.dp.toPx() }
    val spostamento = remember { androidx.compose.animation.core.Animatable(0f) }
    val ambito = rememberCoroutineScope()
    fun inCoda() {
        r.aggiungiInCoda(brano)
        avvisi.avvisa("In coda: $titolo")
    }
    Box(modifier.fillMaxWidth().height(altezza)
        .semantics { customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction("Aggiungi in coda") { inCoda(); true }) }
        .pointerInput(brano) {
            var oltre = false
            detectHorizontalDragGestures(
                onDragEnd = {
                    if (spostamento.value >= soglia) inCoda()
                    oltre = false
                    ambito.launch { spostamento.animateTo(0f) }
                },
                onDragCancel = { oltre = false; ambito.launch { spostamento.animateTo(0f) } },
            ) { cambio, dx ->
                cambio.consume()
                val nuovo = (spostamento.value + dx).coerceIn(0f, soglia * 1.4f)
                if (!oltre && nuovo >= soglia) { oltre = true; vibra.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
                if (oltre && nuovo < soglia) oltre = false
                ambito.launch { spostamento.snapTo(nuovo) }
            }
        }) {
        // Nello spazio che si apre a sinistra: l'icona della coda, piena quando si è oltre la soglia.
        if (spostamento.value > 0f) {
            val pronto = spostamento.value >= soglia
            Row(Modifier.width(with(densita) { spostamento.value.toDp() }).fillMaxHeight().clip(tema.forme.piccola)
                .background(tema.colori.accento.copy(alpha = if (pronto) 0.22f else 0.10f)), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(14.dp))
                androidx.compose.material3.Icon(Icone.coda, contentDescription = null, tint = tema.colori.accento, modifier = Modifier.size(22.dp))
                if (pronto) Text("  IN CODA", style = tema.stileEtichetta(10.sp, tema.colori.accento), maxLines = 1)
            }
        }
        ContenutoRiga(fnt, titolo, sottotitolo, durataSecondi, copertina,
            Modifier.offset { androidx.compose.ui.unit.IntOffset(spostamento.value.toInt(), 0) }, etichetta, brano, numero, alTocco, album, inTabella)
    }
}

@Composable
private fun ContenutoRiga(
    fnt: Int?, titolo: String, sottotitolo: String, durataSecondi: Int?, copertina: String?,
    modifier: Modifier, etichetta: String?, brano: it.fonoteca.sorgenti.Brano?, numero: Int?, alTocco: (() -> Unit)?, album: String?, inTabella: Boolean,
    pc: it.fonoteca.ui.GestiRiga? = null,
) {
    val misure = it.fonoteca.ui.LocalMisureElenco.current
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
    val tema = LocalTema.current
    val r = it.fonoteca.player.LocalRiproduzione.current
    val corrente by (r?.inAscolto ?: remember { kotlinx.coroutines.flow.MutableStateFlow<String?>(null) }).collectAsState()
    val inAscolto = brano != null && corrente == (if (brano.fonte == it.fonoteca.sorgenti.Fonte.SOUNDCLOUD) "sc:${brano.id}" else "yt:${brano.id}")
    val vibra = androidx.compose.ui.platform.LocalHapticFeedback.current
    // Il play del PC sopra la copertina (o al posto del numero) quando il mouse è sulla riga.
    val playSopra = alTocco != null && pc?.play == it.fonoteca.ui.PlayRiga.SOPRA
    Row(
        modifier.fillMaxWidth().height(misure.altezzaRiga).then(if (pc != null) pc.modificatore else if (alTocco != null) Modifier.clickable(onClickLabel = "Riproduci $titolo") {
            // Un tocco leggero: il brano è stato scelto (prima non ci si accorgeva e lo si toccava di nuovo).
            vibra.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); alTocco()
        } else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Negli album il numero della traccia al posto della copertina (che è già in testa alla pagina).
        // In tabella il numero ha la sua colonna (la stessa dell'intestazione) e la copertina un lato più piccolo. Le righe
        // senza numero (preferiti, playlist) hanno sempre la colonna, anche con la copertina mancante (segnaposto), come
        // l'intestazione; quelle con il numero (l'album) non l'hanno.
        if (inTabella) {
            if (playSopra) PlaySullaRiga(titolo, alTocco, Modifier.width(it.fonoteca.ui.ColonneTabella.NUMERO))
            else Text(numero?.toString() ?: "", style = tema.stileNumeri(14.sp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.width(it.fonoteca.ui.ColonneTabella.NUMERO))
            if (copertina != null || numero == null) { Copertina(copertina, misure.copertinaTabella); Spacer(Modifier.width(it.fonoteca.ui.ColonneTabella.COPERTINA_E_SPAZIO - misure.copertinaTabella)) }
        } else {
            if (numero != null && copertina == null) {
                if (playSopra) PlaySullaRiga(titolo, alTocco, Modifier.width(36.dp))
                else Text("$numero", style = tema.stileNumeri(14.sp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(36.dp))
            }
            else if (playSopra) CopertinaConPlay(copertina, misure.copertinaRiga, titolo, alTocco)
            else Copertina(copertina, misure.copertinaRiga)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(if (inTabella) it.fonoteca.ui.ColonneTabella.PESO_TITOLO else 1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (inAscolto) { BarreInAscolto(); Spacer(Modifier.width(6.dp)) }
                Text(titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold, if (inAscolto) tema.colori.accento else tema.colori.testo),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (fnt != null) Text(it.fonoteca.Marchio.numero(fnt), style = tema.stileNumeri(11.sp), modifier = Modifier.padding(end = 6.dp))
                etichetta?.let {
                    Text(it, style = tema.stileEtichetta(9.sp, tema.colori.testoTenue), modifier = Modifier.padding(end = 6.dp))
                }
                Text(sottotitolo, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (inTabella) {
            if (album != null) Text(album, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(it.fonoteca.ui.ColonneTabella.PESO_ALBUM).padding(start = 8.dp))
            Text(durataSecondi?.let { "%d:%02d".format(it / 60, it % 60) } ?: "", style = tema.stileNumeri(12.sp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.width(it.fonoteca.ui.ColonneTabella.DURATA))
        } else durataSecondi?.let { Text("%d:%02d".format(it / 60, it % 60), style = tema.stileNumeri(12.sp), modifier = Modifier.padding(start = 8.dp)) }
        if (alTocco != null && pc?.play == it.fonoteca.ui.PlayRiga.IN_FONDO) TastoIcona(Icone.play, "Riproduci $titolo", colore = tema.colori.accento, dimensione = 18.dp, alTocco = alTocco)
        if (brano != null) TastoIcona(Icone.altro, "Altre azioni su $titolo", colore = tema.colori.testoTenue, dimensione = 18.dp) { azioni.apriMenu(brano) }
    }
}

/** Tre barre che si muovono accanto al titolo del brano in ascolto (ferme se suona in pausa o con animazioni ridotte). */
@Composable
fun BarreInAscolto() {
    val tema = LocalTema.current
    val r = it.fonoteca.player.LocalRiproduzione.current
    val stato by (r?.stato ?: remember { kotlinx.coroutines.flow.MutableStateFlow(it.fonoteca.player.StatoPlayer()) }).collectAsState()
    val ferme = !stato.inRiproduzione || it.fonoteca.ui.tema.LocalAnimazioniRidotte.current
    // La transizione esiste solo quando le barre si muovono: da ferme (pausa, animazioni ridotte, finestra ridotta sul PC)
    // non aspetta fotogrammi e la finestra non disegna.
    val t: State<Float> = if (ferme) remember { mutableFloatStateOf(0f) } else androidx.compose.animation.core.rememberInfiniteTransition(label = "barre").animateFloat(
        0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "t")
    androidx.compose.foundation.Canvas(Modifier.size(width = 14.dp, height = 12.dp).semantics { contentDescription = "In ascolto" }) {
        val w = size.width / 5
        listOf(0f, 0.33f, 0.66f).forEachIndexed { i, fase ->
            val h = if (ferme) size.height * (0.45f + 0.2f * i) else size.height * (0.3f + 0.7f * kotlin.math.abs(kotlin.math.sin((t.value + fase) * Math.PI.toFloat())))
            drawRect(tema.colori.accento, androidx.compose.ui.geometry.Offset(i * 2 * w, size.height - h), androidx.compose.ui.geometry.Size(w, h))
        }
    }
}
