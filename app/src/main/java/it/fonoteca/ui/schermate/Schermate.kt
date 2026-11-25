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
import androidx.compose.ui.semantics.Role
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

// ------------------------------------------------------------------------------------------------ Home

/** Home (compiti 28-30): per ora l'ingresso; si riempie con ascoltati di recente, consigliati, Novità e raccolte. */
@Composable
fun SchermataHome(apriAspetto: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Testata(Scheda.HOME, apriAspetto)
        StatoVuoto("La tua Home sta per arrivare",
            "Qui troverai gli ascoltati di recente, i consigli in base ai tuoi gusti, le novità e, ogni lunedì, le tue raccolte della settimana.")
    }
}

// ------------------------------------------------------------------------------------------------ Libreria

enum class SezioneLibreria(val nome: String) { GENERALE("Generale"), ALBUM_SCARICATI("Album scaricati"), ALBUM_PREFERITI("Album preferiti"), PLAYLIST("Playlist") }

/** Libreria a sezioni (compito 12): Generale con i Preferiti, Album scaricati, Album preferiti, Playlist. */
@Composable
fun SchermataLibreria(apriAspetto: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalContext.current.applicationContext as FonotecaApp
    val archiviati by app.db.catalogo().archiviati().collectAsState(initial = emptyList())
    var sezione by rememberSaveable { mutableStateOf(SezioneLibreria.GENERALE) }

    Column(Modifier.fillMaxSize()) {
        Testata(Scheda.LIBRERIA, apriAspetto)
        SelettoreSezioni(SezioneLibreria.entries, sezione, { it.nome }) { sezione = it }
        when (sezione) {
            SezioneLibreria.GENERALE -> if (archiviati.isEmpty()) {
                StatoVuoto("I tuoi preferiti", "Tocca il cuore su un brano o su un album: lo ritroverai qui, anche senza account.")
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    item { IntestazioneSezione("Archivio FNT", destra = "${archiviati.size}") }
                    items(archiviati, key = { it.fnt }) { a: BranoArchiviato ->
                        RigaBrano(a.fnt, a.titolo, a.artisti.replace(BranoEntita.SEPARATORE_ARTISTI, ", "), a.durataSecondi, a.copertina)
                    }
                }
            }
            SezioneLibreria.ALBUM_SCARICATI -> StatoVuoto("Nessun album scaricato", "Gli album archiviati, con il loro numero FNT, si ascoltano anche senza rete.")
            SezioneLibreria.ALBUM_PREFERITI -> StatoVuoto("Nessun album preferito", "Salva un album col cuore: resta qui anche se non lo scarichi.")
            SezioneLibreria.PLAYLIST -> StatoVuoto("Nessuna playlist", "Le tue playlist e quelle che segui, anche importate da Spotify e YouTube Music.")
        }
    }
}

// ------------------------------------------------------------------------------------------------ Coda

/** La Coda non è più una scheda: si apre dal mini player e dal player. */
@Composable
fun SchermataCoda(chiudi: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Testata("Coda", "P400", apriAspetto = null, sinistra = { TastoIcona(Icone.indietro, "Chiudi la coda", alTocco = chiudi) })
        StatoVuoto("La coda è vuota", "Tocca un brano per farlo partire: quelli dopo diventano la coda.")
    }
}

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

/** Riga di elenco comune ai tre temi: numero FNT (se archiviato), copertina, titolo, sottotitolo, durata, menu. */
@Composable
fun RigaBrano(
    fnt: Int?, titolo: String, sottotitolo: String, durataSecondi: Int?, copertina: String? = null,
    modifier: Modifier = Modifier, etichetta: String? = null, alTocco: (() -> Unit)? = null,
) {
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
        TastoIcona(Icone.altro, "Altre azioni su $titolo", colore = tema.colori.testoTenue, dimensione = 18.dp) { }
    }
}
