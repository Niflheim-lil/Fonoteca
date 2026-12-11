package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import it.fonoteca.dati.AlbumEntita
import it.fonoteca.dati.ArtistaSeguito
import it.fonoteca.ui.schermate.CopertinaArtista
import it.fonoteca.dati.PlaylistRiassunto
import it.fonoteca.ui.Scheda
import it.fonoteca.dati.RegoleLibreria
import it.fonoteca.ui.libreria.CopertinaPreferiti
import it.fonoteca.ui.libreria.ElementoConMenu
import it.fonoteca.ui.libreria.FinestraNome
import it.fonoteca.ui.libreria.MenuElementoLibreria
import it.fonoteca.ui.libreria.PuntinaFissata
import it.fonoteca.ui.libreria.album
import it.fonoteca.ui.libreria.chiaveFissataAlbum
import it.fonoteca.ui.libreria.chiaveFissataPlaylist
import it.fonoteca.ui.libreria.fissateAttive
import it.fonoteca.ui.libreria.fissateLette
import it.fonoteca.ui.libreria.toccoEMenu
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.TastoIcona
import kotlinx.coroutines.launch

/**
 * I filtri della libreria a sinistra (fase 7, "La tua libreria" di Spotify): nessuno scelto = tutto, Preferiti in cima.
 * Artisti: quelli seguiti con "Segui" nella loro pagina (11/12, decisione di Claudio).
 */
enum class FiltroLibreriaPc(val nome: String) { PLAYLIST("Playlist"), ARTISTI("Artisti"), ALBUM("Album") }

/**
 * Una voce della libreria a sinistra: i Preferiti, una playlist, un artista seguito o un album preferito. Playlist e
 * album si fissano in cima ([chiaveFissata]; [fissata] se lo sono, 11/12).
 */
internal sealed interface VoceLibreriaPc {
    val nome: String
    val chiave: String
    val destinazione: Destinazione
    val chiaveFissata: String? get() = null
    val fissata: Boolean get() = false

    data class Preferiti(val brani: Int) : VoceLibreriaPc {
        override val nome get() = "Preferiti"
        override val chiave get() = "preferiti"
        override val destinazione get() = Destinazione.Preferiti
    }

    data class DiPlaylist(val p: PlaylistRiassunto, override val fissata: Boolean = false) : VoceLibreriaPc {
        override val nome get() = p.nome
        override val chiave get() = "p${p.id}"
        override val destinazione get() = Destinazione.DiPlaylistLocale(p.id)
        override val chiaveFissata get() = chiaveFissataPlaylist(p.uid)
    }

    data class DiArtista(val a: ArtistaSeguito) : VoceLibreriaPc {
        override val nome get() = a.nome
        override val chiave get() = "r${a.id}"
        override val destinazione get() = Destinazione.DiArtista(a.id, a.nome)
    }

    data class DiAlbum(val a: AlbumEntita, override val fissata: Boolean = false) : VoceLibreriaPc {
        override val nome get() = a.titolo
        override val chiave get() = "a${a.id}"
        override val destinazione get() = Destinazione.DiAlbum(a.id, a.album())
        override val chiaveFissata get() = chiaveFissataAlbum(a.id)
    }
}

/**
 * Le voci della libreria con il [filtro] (null = tutte): i Preferiti in cima, poi le playlist e gli album fissati in
 * cima ([fissate]: le chiavi che valgono, nel loro ordine, 11/12), poi le altre playlist (ultime modificate prima), gli
 * artisti seguiti e gli album preferiti (ultimi aggiunti prima).
 */
internal fun vociLibreria(
    filtro: FiltroLibreriaPc?, preferiti: Int, playlist: List<PlaylistRiassunto>, album: List<AlbumEntita>,
    artisti: List<ArtistaSeguito> = emptyList(), fissate: List<String> = emptyList(),
): List<VoceLibreriaPc> {
    fun con(f: FiltroLibreriaPc) = filtro == null || filtro == f
    val inCima = fissate.toHashSet()
    val voci = buildList {
        if (con(FiltroLibreriaPc.PLAYLIST)) playlist.forEach { add(VoceLibreriaPc.DiPlaylist(it, chiaveFissataPlaylist(it.uid) in inCima)) }
        if (con(FiltroLibreriaPc.ARTISTI)) artisti.forEach { add(VoceLibreriaPc.DiArtista(it)) }
        if (con(FiltroLibreriaPc.ALBUM)) album.forEach { add(VoceLibreriaPc.DiAlbum(it, chiaveFissataAlbum(it.id) in inCima)) }
    }
    val testa = if (con(FiltroLibreriaPc.PLAYLIST)) listOf(VoceLibreriaPc.Preferiti(preferiti)) else emptyList()
    return testa + RegoleLibreria.inCima(voci, fissate) { it.chiaveFissata }
}

/** La riga sotto il nome: "Playlist · 12 brani", "Artista", "Album · artista". */
internal fun dettaglioVoce(v: VoceLibreriaPc): String = when (v) {
    is VoceLibreriaPc.Preferiti -> "Playlist · ${conteggioBrani(v.brani)}"
    is VoceLibreriaPc.DiPlaylist -> "Playlist · " + (v.p.autore?.takeIf { v.p.seguita && it.isNotBlank() } ?: conteggioBrani(v.p.brani))
    is VoceLibreriaPc.DiArtista -> "Artista"
    is VoceLibreriaPc.DiAlbum -> listOfNotNull("Album", v.a.artista?.takeIf { it.isNotBlank() }).joinToString(" · ")
}

private fun conteggioBrani(n: Int) = if (n == 1) "1 brano" else "$n brani"

@Composable
private fun CopertinaVoce(v: VoceLibreriaPc, lato: Dp) = when (v) {
    is VoceLibreriaPc.Preferiti -> CopertinaPreferiti(lato)
    is VoceLibreriaPc.DiPlaylist -> Copertina(v.p.copertina, lato)
    is VoceLibreriaPc.DiArtista -> CopertinaArtista(v.a.copertina, lato)
    is VoceLibreriaPc.DiAlbum -> Copertina(v.a.copertina, lato)
}

/** Le voci della libreria lette dal database, in un posto solo per le due forme della barra. */
@Composable
private fun vociDalDatabase(filtro: FiltroLibreriaPc?): List<VoceLibreriaPc> {
    val db = LocalServizi.current.db
    val playlist by remember(db) { db.playlistViste().tutte() }.collectAsState(initial = emptyList())
    val album by remember(db) { db.preferiti().albumPreferiti() }.collectAsState(initial = emptyList())
    val preferiti by remember(db) { db.preferiti().brani() }.collectAsState(initial = emptyList())
    val artisti by remember(db) { db.preferiti().artistiSeguiti() }.collectAsState(initial = emptyList())
    val fissate by fissateLette()
    return remember(filtro, preferiti.size, playlist, album, artisti, fissate) {
        vociLibreria(filtro, preferiti.size, playlist, album, artisti,
            fissateAttive(fissate.orEmpty(), playlist.map { it.uid }, album.map { it.id }))
    }
}

/** Il menu di una voce che si fissa (playlist e album): tasto destro o pressione lunga. Null per le altre voci. */
private fun menuDi(v: VoceLibreriaPc, apriPagina: (Destinazione) -> Unit, apri: (ElementoConMenu) -> Unit): (() -> Unit)? {
    val chiave = v.chiaveFissata ?: return null
    val (tipo, copertina) = when (v) {
        is VoceLibreriaPc.DiPlaylist -> "Playlist" to v.p.copertina
        is VoceLibreriaPc.DiAlbum -> "Album" to v.a.copertina
        else -> return null
    }
    return { apri(ElementoConMenu(v.nome, tipo, copertina, chiave) { apriPagina(v.destinazione) }) }
}

/** Ospita il menu di una voce della libreria a sinistra ([menuDi]): restituisce chi lo apre. */
@Composable
private fun menuVoci(voci: List<VoceLibreriaPc>): (ElementoConMenu) -> Unit {
    var menuPer by remember { mutableStateOf<ElementoConMenu?>(null) }
    menuPer?.let { e ->
        MenuElementoLibreria(e.nome, e.tipo, e.copertina, e.chiave, voci.any { it.chiaveFissata == e.chiave && it.fissata }, e.apri) { menuPer = null }
    }
    return remember { { menuPer = it } }
}

/** La finestra "Nuova playlist" del tasto +: crea la playlist vuota e la apre. */
@Composable
private fun NuovaPlaylist(aperta: Boolean, chiudi: () -> Unit, apriPagina: (Destinazione) -> Unit) {
    val app = LocalServizi.current
    val ambito = rememberCoroutineScope()
    if (aperta) FinestraNome("Nuova playlist", "", "Crea") { nome ->
        chiudi()
        if (nome != null) ambito.launch { apriPagina(Destinazione.DiPlaylistLocale(app.libreria.creaPlaylist(nome))) }
    }
}

/**
 * La libreria a sinistra (da 1160 dp, fase 7): in cima "Libreria", che apre la scheda a tutta pagina (le sezioni, la
 * ricerca, SoundCloud), e il + per una nuova playlist; poi i filtri Playlist, Artisti e Album (scorrono se non
 * ci stanno) e l'elenco: Preferiti, le fissate in cima (con la puntina), playlist, artisti seguiti, album preferiti, con
 * la riga del tipo sotto il nome. Un clic apre la pagina sopra la scheda; il tasto destro su una playlist o un album
 * apre il menu con "Fissa in cima". In fondo lo stato
 * dell'allineamento col telefono. Home e Cerca stanno nella barra in alto ([BarraInAlto]).
 */
@Composable
internal fun BarraLibreria(attiva: Boolean, apriLibreria: () -> Unit, apriPagina: (Destinazione) -> Unit,
                           larghezza: Dp = MisureFinestra.BARRA_LATERALE) {
    val tema = LocalTema.current
    var filtro by rememberSaveable { mutableStateOf<FiltroLibreriaPc?>(null) }
    var nuova by remember { mutableStateOf(false) }
    NuovaPlaylist(nuova, { nuova = false }, apriPagina)
    val voci = vociDalDatabase(filtro)
    val apriMenu = menuVoci(voci)
    Column(Modifier.width(larghezza).fillMaxHeight().padding(top = 4.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val colore = if (attiva) tema.colori.testo else tema.colori.testoTenue
            Row(
                Modifier.weight(1f).fillMaxHeight().clip(tema.forme.piccola).semantics { selected = attiva }
                    .clickable(role = Role.Tab, onClickLabel = "Apri la libreria a tutta pagina", onClick = apriLibreria)
                    .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Scheda.LIBRERIA.icona, null, Modifier.size(22.dp), tint = colore)
                Spacer(Modifier.width(12.dp))
                Text(Scheda.LIBRERIA.nome, maxLines = 1, style = tema.stileTesto(15.sp, FontWeight.Bold, colore))
            }
            TastoIcona(Icone.aggiungi, "Nuova playlist", colore = tema.colori.testoTenue, dimensione = 20.dp) { nuova = true }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FiltroLibreriaPc.entries.forEach { f ->
                Filtro(f.nome, f == filtro) { filtro = if (filtro == f) null else f }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
            items(voci, key = { it.chiave }) { v ->
                Row(
                    Modifier.fillMaxWidth().height(60.dp).toccoEMenu("Apri ${v.nome}", menuDi(v, apriPagina, apriMenu)) { apriPagina(v.destinazione) }
                        .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CopertinaVoce(v, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v.nome, style = tema.stileTesto(14.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // La puntina delle fissate in cima, come il verde di Spotify.
                            if (v.fissata) PuntinaFissata()
                            Text(dettaglioVoce(v), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (voci.size == 1 && filtro == null) item(key = "vuota") {
                Text("Le tue playlist, gli artisti che segui e gli album che ti piacciono compaiono qui.", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
        }
        RigaAllineamentoPc()
    }
}

/** Un filtro a pillola: acceso nell'accento, un altro clic lo spegne. */
@Composable
private fun Filtro(nome: String, acceso: Boolean, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val forma = CircleShape
    Box(
        Modifier.height(32.dp).clip(forma)
            .background(if (acceso) tema.colori.accento else tema.colori.pannello.copy(alpha = 0.8f))
            .border(1.dp, if (acceso) Color.Transparent else tema.colori.bordo, forma)
            .semantics { selected = acceso }
            .clickable(role = Role.Tab, onClickLabel = nome, onClick = alTocco).pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(nome, maxLines = 1, style = tema.stileTesto(13.sp, FontWeight.Medium, if (acceso) tema.colori.suChiaro else tema.colori.testo))
    }
}

/**
 * La libreria a sole copertine (da 640 a 1159 dp, fase 7, come Spotify con la libreria chiusa): in cima il tasto che
 * apre la scheda Libreria, sotto le copertine di Preferiti, playlist, artisti seguiti (tonde) e album preferiti. Il nome sta nella descrizione
 * della copertina (lettori di schermo e prove).
 */
@Composable
internal fun BarraCopertine(attiva: Boolean, apriLibreria: () -> Unit, apriPagina: (Destinazione) -> Unit) {
    val tema = LocalTema.current
    val voci = vociDalDatabase(null)
    val apriMenu = menuVoci(voci)
    Column(Modifier.width(MisureFinestra.BARRA_ICONE).fillMaxHeight().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(48.dp).clip(tema.forme.piccola).background(if (attiva) tema.colori.accento.copy(alpha = 0.14f) else Color.Transparent)
                .semantics { selected = attiva }.clickable(role = Role.Tab, onClickLabel = "Apri la libreria a tutta pagina", onClick = apriLibreria)
                .pointerHoverIcon(PointerIcon.Hand),
            contentAlignment = Alignment.Center,
        ) { Icon(Scheda.LIBRERIA.icona, Scheda.LIBRERIA.nome, Modifier.size(22.dp), tint = if (attiva) tema.colori.testo else tema.colori.testoTenue) }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(voci, key = { it.chiave }) { v ->
                Box(
                    Modifier.size(52.dp).clip(if (v is VoceLibreriaPc.DiArtista) CircleShape else tema.forme.piccola).semantics { contentDescription = v.nome }
                        .toccoEMenu("Apri ${v.nome}", menuDi(v, apriPagina, apriMenu)) { apriPagina(v.destinazione) }.pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center,
                ) { CopertinaVoce(v, 48.dp) }
            }
        }
    }
}
