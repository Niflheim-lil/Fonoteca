package it.fonoteca.ui.schermate

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.BranoArchiviato
import it.fonoteca.dati.BranoEntita
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.Testata
import it.fonoteca.ui.tema.*

// ------------------------------------------------------------------------------------------------ Componenti comuni

/**
 * Selettore di sezioni (ricerca e Libreria) nello stile morbido chiesto da Claudio: niente blocchi pieni,
 * la sezione scelta ha un velo leggero e una lineetta sottile, nel carattere e nel colore del tema.
 */
@Composable
fun <T> SelettoreSezioni(voci: List<T>, attiva: T, nome: (T) -> String, scegli: (T) -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        voci.forEach { v ->
            val scelta = v == attiva
            val linea by animateFloatAsState(if (scelta) 1f else 0f, label = "linea")
            val forma = if (tema.id == IdTema.CROMO) PlaccaEsagonale(8.dp) else tema.forme.piccola
            Column(
                Modifier.height(44.dp).clip(forma)
                    .background(if (scelta) tema.colori.accento.copy(alpha = if (tema.id == IdTema.CROMO) 0.10f else 0.09f) else Color.Transparent)
                    .clickable(role = Role.Tab, onClickLabel = nome(v)) { scegli(v) }
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val etichetta = if (tema.id == IdTema.CROMO) nome(v) else nome(v).uppercase()
                Text(etichetta, style = tema.stileEtichetta(12.sp, if (scelta) (if (tema.id == IdTema.SEGNALE) tema.colori.accento else tema.colori.testo) else tema.colori.testoTenue))
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth(linea * 0.7f).height(1.5.dp).background(
                    if (tema.id == IdTema.SEGNALE) Brush.linearGradient(listOf(tema.colori.accento, tema.colori.accento)) else tema.pennelloMateriale()))
            }
        }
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

/**
 * Riga di elenco comune ai tre temi: numero FNT (se archiviato), copertina, titolo, sottotitolo, durata, menu.
 * Trascinata verso destra oltre la soglia mette il brano in coda (26/11, richiesta di Claudio).
 */
@Composable
fun RigaBrano(
    fnt: Int?, titolo: String, sottotitolo: String, durataSecondi: Int?, copertina: String? = null,
    modifier: Modifier = Modifier, etichetta: String? = null, brano: it.fonoteca.sorgenti.Brano? = null, alTocco: (() -> Unit)? = null,
) {
    val tema = LocalTema.current
    val r = it.fonoteca.player.LocalRiproduzione.current
    if (brano == null || r == null) {
        ContenutoRiga(fnt, titolo, sottotitolo, durataSecondi, copertina, modifier, etichetta, brano, alTocco)
        return
    }
    val ctx = LocalContext.current
    val vibra = androidx.compose.ui.platform.LocalHapticFeedback.current
    val densita = androidx.compose.ui.platform.LocalDensity.current
    val soglia = with(densita) { 96.dp.toPx() }
    val spostamento = remember { androidx.compose.animation.core.Animatable(0f) }
    val ambito = rememberCoroutineScope()
    fun inCoda() {
        r.aggiungiInCoda(brano)
        android.widget.Toast.makeText(ctx, "In coda: $titolo", android.widget.Toast.LENGTH_SHORT).show()
    }
    Box(modifier.fillMaxWidth().height(60.dp)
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
            Modifier.offset { androidx.compose.ui.unit.IntOffset(spostamento.value.toInt(), 0) }, etichetta, brano, alTocco)
    }
}

@Composable
private fun ContenutoRiga(
    fnt: Int?, titolo: String, sottotitolo: String, durataSecondi: Int?, copertina: String?,
    modifier: Modifier, etichetta: String?, brano: it.fonoteca.sorgenti.Brano?, alTocco: (() -> Unit)?,
) {
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
    val tema = LocalTema.current
    Row(
        modifier.fillMaxWidth().height(60.dp).then(if (alTocco != null) Modifier.clickable(onClickLabel = "Riproduci $titolo", onClick = alTocco) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (fnt != null) Text("%04d".format(fnt), style = tema.stileNumeri(13.sp), modifier = Modifier.width(44.dp))
        Copertina(copertina, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                etichetta?.let {
                    Text(it, style = tema.stileEtichetta(9.sp, tema.colori.accento), modifier = Modifier.padding(end = 6.dp))
                }
                Text(sottotitolo, style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        durataSecondi?.let { Text("%d:%02d".format(it / 60, it % 60), style = tema.stileNumeri(12.sp), modifier = Modifier.padding(start = 8.dp)) }
        if (brano != null) TastoIcona(Icone.altro, "Altre azioni su $titolo", colore = tema.colori.testoTenue, dimensione = 18.dp) { azioni.apriMenu(brano) }
    }
}
