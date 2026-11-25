package it.fonoteca.ui.libreria

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.*
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.Testata
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.FilaAlbum
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.RigaBrano
import it.fonoteca.ui.schermate.SelettoreSezioni
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

enum class SezioneLibreria(val nome: String) { GENERALE("Generale"), ALBUM_SCARICATI("Album scaricati"), ALBUM_PREFERITI("Album preferiti"), PLAYLIST("Playlist") }
enum class FiltroPlaylist(val nome: String) { TUTTE("Tutte"), MIE("Mie"), SEGUITE("Seguite") }

fun BranoArchiviato.brano(): Brano = Brano(
    fonte = if (chiave.startsWith("sc:")) it.fonoteca.sorgenti.Fonte.SOUNDCLOUD else it.fonoteca.sorgenti.Fonte.YOUTUBE_MUSIC,
    id = chiave.substringAfter(':'), titolo = titolo, artisti = artisti.split(BranoEntita.SEPARATORE_ARTISTI).filter { it.isNotBlank() },
    album = album, durataSecondi = durataSecondi, copertina = copertina,
)

fun AlbumEntita.album() = Album(id, titolo, artista, anno, copertina, tipo, idArtista)

/** Libreria a sezioni (compito 12, richiesta di Claudio del 25/11). */
@Composable
fun SchermataLibreria(apriAspetto: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalContext.current.applicationContext as FonotecaApp
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    var sezione by rememberSaveable { mutableStateOf(SezioneLibreria.GENERALE) }
    var filtro by rememberSaveable { mutableStateOf(FiltroPlaylist.TUTTE) }
    var nuova by remember { mutableStateOf(false) }
    var testo by rememberSaveable { mutableStateOf("") }
    val preferiti by app.db.preferiti().brani().collectAsState(initial = emptyList())
    val albumPreferiti by app.db.preferiti().albumPreferiti().collectAsState(initial = emptyList())
    val playlist by app.db.playlistViste().tutte().collectAsState(initial = emptyList())
    val archiviati by app.db.catalogo().archiviati().collectAsState(initial = emptyList())
    val albumScaricati = remember(archiviati) { albumDaArchivio(archiviati.filter { it.file != null }) }
    val inAttesa by app.db.catalogo().quantiInAttesa().collectAsState(initial = 0)
    val ambito = rememberCoroutineScope()

    if (nuova) FinestraNome("Nuova playlist", "", "Crea") { nome -> nuova = false; if (nome != null) ambito.launchCrea(app, nome) }

    Column(Modifier.fillMaxSize()) {
        Testata(Scheda.LIBRERIA, apriAspetto)
        SelettoreSezioni(SezioneLibreria.entries, sezione, { it.nome }) { sezione = it }
        when (sezione) {
            SezioneLibreria.GENERALE -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                // Colpo d'occhio sul resto: una riga per sezione con quanti elementi contiene.
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Riassunto("Album scaricati", albumScaricati.size, Modifier.weight(1f)) { sezione = SezioneLibreria.ALBUM_SCARICATI }
                        Riassunto("Album preferiti", albumPreferiti.size, Modifier.weight(1f)) { sezione = SezioneLibreria.ALBUM_PREFERITI }
                        Riassunto("Playlist", playlist.size, Modifier.weight(1f)) { sezione = SezioneLibreria.PLAYLIST }
                    }
                }
                if (inAttesa > 0) item {
                    Text("Archiviazione in corso: $inAttesa brani in attesa (continua anche ad app chiusa).",
                        style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.accento), modifier = Modifier.padding(vertical = 8.dp))
                }
                item { IntestazioneSezione("Preferiti", destra = "${preferiti.size}") }
                if (preferiti.isEmpty()) item {
                    Text("Tocca il cuore su un brano (nel player o nel menu ⋯): lo ritrovi qui, anche senza account.",
                        style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 8.dp))
                } else {
                    item { Row { AzioneTesto("Riproduci tutti") { r?.suona(preferiti.map { it.brano() }, 0) }; AzioneTesto("Casuale") { r?.suona(preferiti.map { it.brano() }.shuffled(), 0) } } }
                    val brani = preferiti.map { it.brano() }
                    itemsIndexed(preferiti, key = { _, p -> p.chiave }) { i, p ->
                        val b = brani[i]
                        RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b) { r?.suona(brani, i) }
                    }
                }
                if (albumPreferiti.isNotEmpty()) {
                    item { IntestazioneSezione("Album preferiti") }
                    item { Box(Modifier.offset(x = (-16).dp)) { FilaAlbum(albumPreferiti.map { it.album() }) { nav.apri(Destinazione.DiAlbum(it.id, it)) } } }
                }
            }
            SezioneLibreria.ALBUM_SCARICATI -> if (albumScaricati.isEmpty())
                StatoVuoto("Nessun album scaricato", "Archivia un album dalla sua pagina: con il suo numero FNT si ascolta anche senza rete.")
            else ElencoAlbum(albumScaricati.map { it.first }, { a -> "${albumScaricati.first { it.first.id == a.id }.second} brani offline" }) {
                nav.apri(Destinazione.DiAlbumScaricato(it.titolo, it.artista))
            }
            SezioneLibreria.ALBUM_PREFERITI -> if (albumPreferiti.isEmpty())
                StatoVuoto("Nessun album preferito", "Tocca il cuore nella pagina di un album: resta qui anche se non lo scarichi.")
            else ElencoAlbum(albumPreferiti.map { it.album() }, { listOfNotNull(it.artista, it.anno).joinToString(" · ") }) { nav.apri(Destinazione.DiAlbum(it.id, it)) }
            SezioneLibreria.PLAYLIST -> {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FiltroPlaylist.entries.forEach { f ->
                        Text(f.nome, style = tema.stileTesto(14.sp, FontWeight.SemiBold, if (f == filtro) tema.colori.accento else tema.colori.testoTenue),
                            modifier = Modifier.clickable(role = Role.Tab) { filtro = f }.padding(horizontal = 8.dp, vertical = 12.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    AzioneTesto("Nuova playlist") { nuova = true }
                }
                val visibili = playlist.filter { when (filtro) { FiltroPlaylist.TUTTE -> true; FiltroPlaylist.MIE -> !it.seguita; FiltroPlaylist.SEGUITE -> it.seguita } }
                if (visibili.isEmpty()) StatoVuoto("Nessuna playlist", "Creane una, o aggiungi brani dal menu ⋯. Le playlist importate da Spotify e YouTube Music compaiono tra le Seguite.")
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(visibili, key = { it.id }) { p ->
                        Row(Modifier.fillMaxWidth().height(68.dp).clickable { nav.apri(Destinazione.DiPlaylistLocale(p.id)) }, verticalAlignment = Alignment.CenterVertically) {
                            Copertina(p.copertina, 52.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.nome, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text((if (p.seguita) "SEGUITA" else "MIA"), style = tema.stileEtichetta(9.sp, tema.colori.accento), modifier = Modifier.padding(end = 6.dp))
                                    Text(listOfNotNull("${p.brani} brani", p.autore, origine(p.origine)).joinToString(" · "),
                                        style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun origine(o: String) = when (o) { "spotify" -> "da Spotify"; "youtube" -> "da YouTube Music"; else -> null }

private fun kotlinx.coroutines.CoroutineScope.launchCrea(app: FonotecaApp, nome: String) = launch { app.libreria.creaPlaylist(nome) }

/** Album con almeno un brano archiviato, ricavati dall'archivio FNT (nome album + artista), con quanti brani. */
fun albumDaArchivio(l: List<BranoArchiviato>): List<Pair<Album, Int>> = l.filter { !it.album.isNullOrBlank() }
    .groupBy { it.album!! to it.artisti.substringBefore(BranoEntita.SEPARATORE_ARTISTI) }
    .map { (k, v) -> Album("locale:${k.first}|${k.second}", k.first, k.second, null, v.firstNotNullOfOrNull { it.copertina }, "Album") to v.size }
    .sortedBy { it.first.titolo.lowercase() }

@Composable
private fun Riassunto(nome: String, quanti: Int, modifier: Modifier, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Pannello(modifier.height(72.dp).clickable(onClick = alTocco)) {
        Column(Modifier.padding(10.dp)) {
            Text("$quanti", style = tema.stileTitolo(22.sp))
            Text(nome, style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ElencoAlbum(l: List<Album>, dettagli: (Album) -> String, apri: (Album) -> Unit) {
    val tema = LocalTema.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        items(l, key = { it.id }) { a ->
            Row(Modifier.fillMaxWidth().height(72.dp).clickable { apri(a) }, verticalAlignment = Alignment.CenterVertically) {
                Copertina(a.copertina, 56.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(dettagli(a), style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
                }
            }
        }
    }
}

/** Una playlist propria: suona, rinomina, elimina, riordina trascinando, togli brani (compito 13). */
@Composable
fun PaginaPlaylistLocale(id: Long) {
    val tema = LocalTema.current
    val app = LocalContext.current.applicationContext as FonotecaApp
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val pl by app.db.playlistViste().playlist(id).collectAsState(initial = null)
    val entita by app.db.playlistViste().brani(id).collectAsState(initial = emptyList())
    var lista by remember(entita) { mutableStateOf(entita) }
    var rinomina by remember { mutableStateOf(false) }
    var conferma by remember { mutableStateOf(false) }
    val statoLista = rememberLazyListState()
    val riordino = rememberReorderableLazyListState(statoLista) { da, a ->
        // Le prime due righe sono intestazione e comandi: gli indici dei brani partono da 2.
        val i = da.index - 2; val j = a.index - 2
        if (i in lista.indices && j in lista.indices) lista = lista.toMutableList().apply { add(j, removeAt(i)) }
    }
    val p = pl ?: return
    if (rinomina) FinestraNome("Rinomina playlist", p.nome, "Salva") { n -> rinomina = false; if (n != null) app.libreria.rinomina(id, n) }
    if (conferma) FinestraConferma("Eliminare «${p.nome}»?", "La playlist sparisce dalla Libreria. I brani restano dove sono (preferiti, archivio).", "Elimina") { si ->
        conferma = false; if (si) { app.libreria.elimina(id); nav.indietro() }
    }
    val brani = lista.map { it.brano() }
    LazyColumn(Modifier.fillMaxSize(), state = statoLista, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item(key = "intestazione") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Copertina(brani.firstOrNull()?.copertina, 104.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (p.seguita) "PLAYLIST SEGUITA" else "LA TUA PLAYLIST", style = tema.stileEtichetta(10.sp, tema.colori.accento))
                    Text(p.nome, style = tema.stileTitolo(22.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${brani.size} brani", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
                }
                if (brani.isNotEmpty()) TastoPlay(false, 52.dp) { r?.suona(brani, 0) }
            }
        }
        item(key = "comandi") {
            Row {
                AzioneTesto("Casuale") { if (brani.isNotEmpty()) r?.suona(brani.shuffled(), 0) }
                AzioneTesto("Rinomina") { rinomina = true }
                AzioneTesto("Elimina") { conferma = true }
            }
        }
        if (brani.isEmpty()) item { Text("Playlist vuota: aggiungi brani dal menu ⋯ di qualunque brano.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue)) }
        itemsIndexed(lista, key = { _, e -> e.chiave }) { i, e ->
            ReorderableItem(riordino, key = e.chiave) { trascinato ->
                val b = brani[i]
                Row(Modifier.fillMaxWidth().background(if (trascinato) tema.colori.pannello else androidx.compose.ui.graphics.Color.Transparent),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b) { r?.suona(brani, i) } }
                    TastoIcona(Icone.togli, "Togli ${b.titolo}", colore = tema.colori.testoTenue, dimensione = 18.dp) {
                        app.libreria.togliDaPlaylist(id, lista.map { it.chiave }, e.chiave)
                    }
                    Box(Modifier.size(44.dp).draggableHandle(onDragStopped = { app.libreria.riordina(id, lista.map { it.chiave }) }),
                        contentAlignment = Alignment.Center) { Icon(Icone.trascina, "Trascina per riordinare", Modifier.size(20.dp), tint = tema.colori.testoTenue) }
                }
            }
        }
    }
}

/** Un album scaricato: i suoi brani archiviati, con il numero FNT, suonabili anche senza rete (compito 11). */
@Composable
fun PaginaAlbumScaricato(titolo: String, artista: String?) {
    val tema = LocalTema.current
    val app = LocalContext.current.applicationContext as FonotecaApp
    val r = LocalRiproduzione.current
    val archiviati by app.db.catalogo().archiviati().collectAsState(initial = emptyList())
    val suoi = remember(archiviati) {
        archiviati.filter { it.album == titolo && (artista == null || it.artisti.substringBefore(BranoEntita.SEPARATORE_ARTISTI) == artista) }.sortedBy { it.fnt }
    }
    val brani = suoi.map { it.brano() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Copertina(brani.firstOrNull()?.copertina, 104.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("ALBUM SCARICATO", style = tema.stileEtichetta(10.sp, tema.colori.accento))
                    Text(titolo, style = tema.stileTitolo(22.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(artista, "${brani.size} brani offline").joinToString(" · "), style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
                }
                if (brani.isNotEmpty()) TastoPlay(false, 52.dp) { r?.suona(brani, 0) }
            }
        }
        itemsIndexed(suoi, key = { _, a -> a.fnt }) { i, a ->
            RigaBrano(a.fnt, a.titolo, a.artisti.replace(BranoEntita.SEPARATORE_ARTISTI, ", "), a.durataSecondi, a.copertina, brano = brani[i]) { r?.suona(brani, i) }
        }
    }
}
