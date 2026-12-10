package it.fonoteca.ui.home

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.Marchio
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.PlaylistRiassunto
import it.fonoteca.dati.brano
import it.fonoteca.home.Raccolta
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.Scaffale
import it.fonoteca.ui.FilaOrizzontale
import it.fonoteca.ui.LocalMisureElenco
import it.fonoteca.ui.LocalPartiPiattaforma
import it.fonoteca.ui.manoDelPc
import it.fonoteca.ui.cartaDelPc
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.CopertinaArtista
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.TastoIcona
import it.fonoteca.ui.tema.IntestazioneSezione
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.Pannello
import it.fonoteca.ui.tema.Pulsante
import kotlin.math.roundToInt

/**
 * La Home del PC (R2): la stessa del telefono con le [AggiunteHomePc], che riempiono le finestre larghe. [apriCerca] e
 * [apriLibreria] portano alle schede del guscio del PC, che la Home comune non conosce.
 */
@Composable
fun SchermataHomePc(apriAspetto: () -> Unit, apriCerca: () -> Unit, apriLibreria: () -> Unit) {
    val cerca by rememberUpdatedState(apriCerca)
    val libreria by rememberUpdatedState(apriLibreria)
    // I due flussi della libreria si leggono qui, fuori dagli item: un item che esce dallo schermo si smonta e, rientrando,
    // ripartirebbe vuoto (alto 0) allargandosi un fotogramma dopo.
    val db = LocalServizi.current.db
    val playlist = db.playlistViste().tutte().collectAsState(initial = emptyList())
    val preferiti = db.preferiti().brani().collectAsState(initial = emptyList())
    val aggiunte = remember { AggiunteHomePc({ cerca() }, { libreria() }, playlist, preferiti) }
    CompositionLocalProvider(LocalAggiunteHome provides aggiunte) { SchermataHome(apriAspetto) }
}

/** Le playlist della libreria che stanno nella Home: due righe della griglia al massimo, il resto con "Tutte". */
private const val RIGHE_PLAYLIST = 2

/** I preferiti più recenti nella loro fila. */
private const val PREFERITI_IN_FILA = 20

/**
 * Le parti del solo PC: il benvenuto con la libreria vuota, le raccolte larghe quanto la pagina, le playlist a griglia e
 * i preferiti recenti, le playlist e gli artisti degli scaffali di YouTube Music (già nella Home salvata: nessuna
 * richiesta in più).
 */
private class AggiunteHomePc(
    private val apriCerca: () -> Unit,
    private val apriLibreria: () -> Unit,
    private val playlist: State<List<PlaylistRiassunto>>,
    private val preferiti: State<List<BranoEntita>>,
) : AggiunteHome {
    @Composable
    override fun Saluto(saluto: String, apriAspetto: () -> Unit) = SalutoGrande(saluto, apriAspetto)

    override fun LazyListScope.inCima(vuota: Boolean) {
        if (vuota) item(key = "pc benvenuto") { Benvenuto(apriCerca) }
    }

    @Composable
    override fun Raccolte(l: List<Raccolta>, apri: (Raccolta) -> Unit) = RaccolteLarghe(l, apri)

    override fun LazyListScope.libreria() {
        if (playlist.value.isNotEmpty()) item(key = "pc playlist") { PlaylistAGriglia(playlist.value, apriLibreria) }
        if (preferiti.value.isNotEmpty()) item(key = "pc preferiti") { PreferitiRecenti(preferiti.value) }
    }

    override fun LazyListScope.scaffale(s: Scaffale) {
        // Senza chiave, come gli scaffali della Home comune: due scaffali possono avere lo stesso titolo.
        if (s.playlist.isNotEmpty()) item { PlaylistDelloScaffale(s) }
        if (s.artisti.isNotEmpty()) item { ArtistiDelloScaffale(s) }
    }
}

/**
 * Il saluto della Home del PC (Claudio: più grande e d'impatto): "Buonasera" nel carattere dei titoli con il materiale
 * del tema nelle lettere (in Segnale l'accento acceso, con la pagina del televideo), come il marchio della barra
 * laterale. Prende il posto della testata "Home", che ripeteva la voce accesa della barra; le Impostazioni restano a destra.
 */
@Composable
private fun SalutoGrande(saluto: String, apriAspetto: () -> Unit) {
    val tema = LocalTema.current
    val base = tema.stileTitolo(46.sp)
    val stile = if (tema.id == IdTema.SEGNALE) base.copy(color = tema.colori.accento, shadow = Shadow(tema.colori.accento.copy(alpha = 0.6f), Offset.Zero, 14f))
        else base.copy(brush = tema.pennelloMateriale())
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tema.paginaTelevideo) {
            Text(Scheda.HOME.pagina, style = tema.stileNumeri(18.sp, tema.colori.suChiaro),
                modifier = Modifier.clip(tema.forme.piccola).background(tema.colori.accento).padding(horizontal = 6.dp, vertical = 1.dp))
            Spacer(Modifier.width(12.dp))
        }
        Text(if (tema.caratteri.maiuscoloTitoli) saluto.uppercase() else saluto, style = stile, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        TastoIcona(Icone.impostazioni, "Impostazioni", colore = tema.colori.testoTenue, alTocco = apriAspetto)
    }
}

/**
 * Il benvenuto del primo avvio, finché non si ascolta niente: da dove cominciare (YouTube Music se non è collegato,
 * Spotify, la ricerca). Sotto, la Home di YouTube Music che funziona anche senza account.
 */
@Composable
private fun Benvenuto(apriCerca: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    // La Home comune parte con gli ascolti vuoti finché il database non risponde: il benvenuto si mostra solo quando si sa
    // che non ce ne sono, così non lampeggia a chi ha già ascoltato.
    val ascolti by app.db.ascolti().recenti(1).collectAsState(initial = null)
    if (ascolti?.isEmpty() != true) return
    val nav = LocalNavigazione.current
    val parti = LocalPartiPiattaforma.current
    val account by app.account.stato.collectAsState()
    val collega = parti.accessoYtm != null && (!account.collegato || account.daRicollegare)
    val home by app.home.contenuto.collectAsState()
    val daYouTube = home?.let { it.novita.isNotEmpty() || it.scaffali.isNotEmpty() } == true
    Pannello(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            Text("BENVENUTO IN ${Marchio.NOME.uppercase()}", style = tema.stileEtichetta(10.sp, tema.colori.accento))
            Text("Da dove vuoi cominciare?", style = tema.stileTitolo(20.sp), modifier = Modifier.padding(top = 4.dp))
            Text(
                buildList {
                    if (collega) add("Collega YouTube Music per avere qui le tue playlist e i brani che ti piacciono.")
                    if (parti.importaSpotify != null) add("Porta la tua musica da Spotify.")
                    add("Oppure cerca un brano e ascoltalo subito.")
                    if (daYouTube) add("Qui sotto trovi cosa si ascolta adesso su YouTube Music.")
                }.joinToString(" "),
                style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(top = 6.dp),
            )
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.padding(top = 8.dp)) {
                if (collega) Pulsante(if (account.daRicollegare) "Ricollega YouTube Music" else "Collega YouTube Music", primario = true, icona = Icone.play) {
                    nav.apri(Destinazione.AccessoYtm)
                }
                if (parti.importaSpotify != null) Pulsante("Importa da Spotify", primario = !collega, icona = Icone.aggiungi) { nav.apri(Destinazione.ImportaSpotify) }
                Pulsante("Cerca", icona = Icone.cerca, alTocco = apriCerca)
            }
        }
    }
}

/**
 * Le raccolte della settimana: se ci stanno, una accanto all'altra larghe quanto la pagina (fino a tre carte del
 * telefono l'una), con il mosaico che si allunga in più colonne di copertine; altrimenti la fila del telefono.
 */
@Composable
private fun RaccolteLarghe(l: List<Raccolta>, apri: (Raccolta) -> Unit) {
    val lato = LocalMisureElenco.current.cartaRaccolta
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spazio = 12.dp
        val larga = ((maxWidth - 32.dp - spazio * (l.size - 1)) / l.size).coerceAtMost(lato * 3)
        if (larga < lato * 1.25f) FilaOrizzontale { fila ->
            LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(spazio)) {
                items(l, key = { it.id }) { CartaRaccolta(it) { apri(it) } }
            }
        }
        else Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(spazio)) {
            l.forEach { CartaRaccoltaLarga(it, larga, lato) { apri(it) } }
        }
    }
}

/** La carta di una raccolta larga [larga]: due righe di copertine, alte quanto il mosaico del telefono, con il titolo sopra. */
@Composable
private fun CartaRaccoltaLarga(rc: Raccolta, larga: Dp, lato: Dp, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val colonne = (larga / (lato / 2)).roundToInt().coerceAtLeast(2)
    val tessera = larga / colonne
    // Le copertine diverse della raccolta, ripetute se non bastano a riempire il mosaico lungo.
    val copertine = remember(rc) { rc.brani.map { it.copertina }.distinct() }
    Column(Modifier.width(larga).cartaDelPc().clickable(onClickLabel = "Apri ${rc.titolo}", onClick = alTocco).manoDelPc()) {
        Box(Modifier.size(larga, tessera * 2).clip(tema.forme.pannello).border(1.dp, Brush.linearGradient(tema.materiale), tema.forme.pannello)) {
            Column {
                if (copertine.isNotEmpty()) List(colonne * 2) { copertine[it % copertine.size] }.chunked(colonne).forEach { riga ->
                    Row { riga.forEach { Copertina(it, tessera, RectangleShape) } }
                }
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, tema.colori.fondo.copy(alpha = 0.85f)))))
            Text(rc.titolo, style = tema.stileTitolo(17.sp), maxLines = 2, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
        }
        Text(rc.sottotitolo, style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 2, minLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * Le playlist della libreria a griglia, le ultime modificate prima: tante colonne quante ne stanno, due righe al
 * massimo; "Tutte" porta alla Libreria. Un clic apre la playlist. Senza playlist la sezione non c'è.
 */
@Composable
private fun PlaylistAGriglia(playlist: List<PlaylistRiassunto>, apriLibreria: () -> Unit) {
    val tema = LocalTema.current
    val nav = LocalNavigazione.current
    val lato = LocalMisureElenco.current.cartaAlbum
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            val spazio = 12.dp
            val colonne = ((maxWidth + spazio) / (lato + spazio)).toInt().coerceAtLeast(2)
            val carta = (maxWidth - spazio * (colonne - 1)) / colonne
            val inVista = playlist.take(colonne * RIGHE_PLAYLIST)
            Column {
                IntestazioneSezione("Le tue playlist", sotto = "Le ultime che hai cambiato",
                    azione = if (playlist.size > inVista.size) { { Pulsante("Tutte", alTocco = apriLibreria) } } else null)
                inVista.chunked(colonne).forEach { riga ->
                    Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(spazio)) {
                        riga.forEach { p ->
                            Column(Modifier.width(carta).cartaDelPc().clickable(onClickLabel = "Apri ${p.nome}") { nav.apri(Destinazione.DiPlaylistLocale(p.id)) }.manoDelPc()) {
                                Copertina(p.copertina, carta)
                                Text(p.nome, style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                                Text(if (p.brani == 1) "1 brano" else "${p.brani} brani", style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** I brani messi fra i preferiti di recente, in fila come gli ascoltati; senza preferiti la sezione non c'è. */
@Composable
private fun PreferitiRecenti(preferiti: List<BranoEntita>) {
    val r = LocalRiproduzione.current
    val brani = remember(preferiti) { preferiti.take(PREFERITI_IN_FILA).map { it.brano() } }
    Column {
        Titolo("Preferiti recenti", "Gli ultimi brani che ti sono piaciuti") { r?.suona(brani, 0) }
        FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(brani, key = { _, b -> "p" + b.id }) { i, b -> CartaBrano(b) { r?.suona(brani, i) } }
        } }
    }
}

/** Le playlist di uno scaffale di YouTube Music (classifiche, playlist del momento): si aprono come quelle della ricerca. */
@Composable
private fun PlaylistDelloScaffale(s: Scaffale) {
    val tema = LocalTema.current
    val nav = LocalNavigazione.current
    val lato = LocalMisureElenco.current.cartaAlbum
    Column {
        Titolo(s.titolo, "Da YouTube Music")
        FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(s.playlist, key = { "pl" + it.id }) { p ->
                Column(Modifier.width(lato).cartaDelPc().clickable(onClickLabel = "Apri ${p.titolo}") { nav.apri(Destinazione.DiPlaylist(p.id, p.titolo, p.copertina, p.autore)) }.manoDelPc()) {
                    Copertina(p.copertina, lato)
                    Text(p.titolo, style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(p.autore.orEmpty(), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } }
    }
}

/** Gli artisti di uno scaffale di YouTube Music, tondi come nella pagina di un artista. */
@Composable
private fun ArtistiDelloScaffale(s: Scaffale) {
    val tema = LocalTema.current
    val nav = LocalNavigazione.current
    Column {
        Titolo(s.titolo, "Da YouTube Music")
        FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(s.artisti, key = { "ar" + it.id }) { a ->
                Column(Modifier.width(120.dp).cartaDelPc().clickable(onClickLabel = "Apri ${a.nome}") { nav.apri(Destinazione.DiArtista(a.id, a.nome)) }.manoDelPc(),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    CopertinaArtista(a.copertina, 112.dp)
                    Text(a.nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                }
            }
        } }
    }
}
