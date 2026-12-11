package it.fonoteca.ui.libreria

import it.fonoteca.Marchio
import it.fonoteca.conNumero
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.dati.*
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.Album
import it.fonoteca.ui.GestoIndietro
import it.fonoteca.ui.cartaDelPc
import it.fonoteca.ui.IntestazioneTabella
import it.fonoteca.ui.LocalMisureElenco
import it.fonoteca.ui.LocalPartiPiattaforma
import it.fonoteca.ui.LocalTestiPiattaforma
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.Testata
import it.fonoteca.ui.elementiInColonne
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
import sh.calvin.reorderable.ReorderableLazyListState
import sh.calvin.reorderable.rememberReorderableLazyListState

enum class SezioneLibreria(val nome: String) {
    GENERALE("Generale"), ALBUM_SCARICATI("Album scaricati"), ALBUM_PREFERITI("Album preferiti"), PLAYLIST("Playlist"),
    /** Gli artisti seguiti con "Segui" nella loro pagina (11/12). */
    ARTISTI("Artisti"),
}
enum class FiltroPlaylist(val nome: String) { TUTTE("Tutte"), MIE("Mie"), SEGUITE("Seguite") }

private fun corrisponde(testo: String, vararg campi: String?): Boolean {
    if (testo.isBlank()) return true
    val q = it.fonoteca.sorgenti.Rilevanza.normalizza(testo)
    return campi.any { campo -> campo != null && it.fonoteca.sorgenti.Rilevanza.normalizza(campo).contains(q) }
}

fun AlbumEntita.album() = Album(id, titolo, artista, anno, copertina, tipo, idArtista)

/**
 * Libreria a sezioni (compito 12, richiesta di Claudio del 25/11). [collegaSoundCloud] è "Collega" di SoundCloud non
 * collegato: null apre le Impostazioni (il telefono); il PC le apre già scorse al pannello SoundCloud.
 */
@Composable
fun SchermataLibreria(apriAspetto: () -> Unit, collegaSoundCloud: (() -> Unit)? = null) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val parti = LocalPartiPiattaforma.current
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val misure = LocalMisureElenco.current
    val testi = LocalTestiPiattaforma.current
    var sezione by rememberSaveable { mutableStateOf(SezioneLibreria.GENERALE) }
    var filtro by rememberSaveable { mutableStateOf(FiltroPlaylist.TUTTE) }
    var nuova by remember { mutableStateOf(false) }
    var testo by rememberSaveable { mutableStateOf("") }
    // L'ordine resta nelle preferenze del dispositivo (R1). Preferiti, album preferiti, playlist e ordine partono da null
    // e le liste si mostrano solo quando sono arrivati: tornando alla Libreria (dalla Coda, dal player, da una pagina) una
    // lista vuota per un fotogramma faceva perdere il punto di scorrimento salvato, e un ordine che arriva dopo la
    // spostava.
    val ordineSalvato by remember(app) { app.preferenze.ordineLibreria }.collectAsState(initial = null)
    val ordine = ordineSalvato ?: OrdineLibreria.RECENTI
    val preferitiLetti by app.db.preferiti().brani().collectAsState(initial = null)
    val albumPreferitiLetti by app.db.preferiti().albumPreferiti().collectAsState(initial = null)
    val playlistLette by app.db.playlistViste().tutte().collectAsState(initial = null)
    val artistiLetti by app.db.preferiti().artistiSeguiti().collectAsState(initial = null)
    val artisti = artistiLetti.orEmpty()
    val preferiti = preferitiLetti.orEmpty()
    val albumPreferiti = albumPreferitiLetti.orEmpty()
    val playlist = playlistLette.orEmpty()
    val fissateLette by fissateLette()
    val personale by remember(app) { app.libreria.ordinePreferiti() }.collectAsState(initial = null)
    val quando by remember(app) { app.libreria.quandoPreferiti() }.collectAsState(initial = emptyMap())
    val pronte = ordineSalvato != null && preferitiLetti != null && albumPreferitiLetti != null && playlistLette != null &&
        artistiLetti != null && fissateLette != null
    // Le fissate in cima che valgono (playlist e album che ci sono), nel loro ordine.
    val attive = remember(fissateLette, playlist, albumPreferiti) {
        fissateAttive(fissateLette.orEmpty(), playlist.map { it.uid }, albumPreferiti.map { it.id })
    }
    // Il menu di una playlist o di un album (pressione lunga, tasto destro): "Fissa in cima" o "Togli da in cima".
    var menuPer by remember { mutableStateOf<ElementoConMenu?>(null) }
    menuPer?.let { e -> MenuElementoLibreria(e.nome, e.tipo, e.copertina, e.chiave, e.chiave in attive, e.apri) { menuPer = null } }
    val archiviati by app.db.catalogo().archiviati().collectAsState(initial = emptyList())
    val albumScaricati = remember(archiviati) { albumDaArchivio(archiviati.filter { it.file != null }) }
    val inAttesa by app.db.catalogo().quantiInAttesa().collectAsState(initial = 0)
    val ambito = rememberCoroutineScope()

    if (nuova) FinestraNome("Nuova playlist", "", "Crea") { nome -> nuova = false; if (nome != null) ambito.launchCrea(app.libreria, nome) }

    Column(Modifier.fillMaxSize()) {
        Testata(Scheda.LIBRERIA, apriAspetto)
        // Dove gli scaricamenti non ci sono (il PC) la linguetta Album scaricati non compare; sul telefono c'è sempre.
        val sezioni = remember(app) { if (app.scaricamenti != null) SezioneLibreria.entries else SezioneLibreria.entries - SezioneLibreria.ALBUM_SCARICATI }
        SelettoreSezioni(sezioni, sezione, { it.nome }) { sezione = it }
        CercaEOrdina(testo, { testo = it }, ordine) { scelto -> ambito.launch { app.preferenze.salvaOrdineLibreria(scelto) } }
        if (!pronte) return@Column
        // Ricerca e ordinamento valgono per la sezione aperta (preferiti, album, playlist); le fissate stanno in cima.
        val preferitiVisti = remember(preferiti, testo, ordine, quando, personale) {
            ordinaPreferiti(preferiti.filter { corrisponde(testo, it.titolo, it.artisti, it.album) }, ordine, quando, personale)
        }
        fun ordinaAlbum(l: List<Album>) = ordinaElenco(l.filter { corrisponde(testo, it.titolo, it.artista) }, ordine, { it.titolo }, { it.artista })
        when (sezione) {
            SezioneLibreria.GENERALE -> {
              val statoGenerale = rememberLazyListState()
              // Nell'ordine personalizzato, senza ricerca, i preferiti si trascinano con la maniglia.
              val trascina = trascinaPreferiti(statoGenerale, preferitiVisti, attiva = ordine == OrdineLibreria.PERSONALIZZATO && testo.isBlank())
              val inCima = remember(attive, playlist, albumPreferiti, nav) { elementiInCima(attive, playlist, albumPreferiti, nav) }
                  .filter { corrisponde(testo, it.nome) }
              LazyColumn(Modifier.fillMaxSize(), state = statoGenerale, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                // Le playlist e gli album fissati in cima (11/12, come su Spotify), prima di tutto il resto.
                if (inCima.isNotEmpty()) {
                    item(key = "in-cima") { IntestazioneSezione("In cima", destra = "${inCima.size}") }
                    items(inCima, key = { "in-cima-" + it.chiave }) { e -> RigaInCima(e) { menuPer = e } }
                }
                // Scorciatoie (piano estetico del 26/11, al posto dei riquadri con i numeri): una riga per sezione.
                item {
                    val account by app.account.stato.collectAsState()
                    Column(Modifier.padding(top = 4.dp)) {
                        if (app.scaricamenti != null) Scorciatoia(Icone.scarica, "Scaricati", if (inAttesa > 0) "${albumScaricati.size} album · ${conNumero(inAttesa, "brano in arrivo", "brani in arrivo")}" else "${albumScaricati.size} album") { sezione = SezioneLibreria.ALBUM_SCARICATI }
                        Scorciatoia(Icone.cuore, "Album preferiti", "${albumPreferiti.size}") { sezione = SezioneLibreria.ALBUM_PREFERITI }
                        Scorciatoia(Icone.playlist, "Playlist", "${playlist.size}") { sezione = SezioneLibreria.PLAYLIST }
                        Scorciatoia(Icone.artista, "Artisti", "${artisti.size}") { sezione = SezioneLibreria.ARTISTI }
                        when {
                            account.collegato && !account.daRicollegare ->
                                Scorciatoia(Icone.play, "YouTube Music", account.nome ?: "Collegato") { nav.apri(Destinazione.DiPlaylist("VLLM", "Brani che ti piacciono")) }
                            // Senza la pagina di accesso (il PC) non c'è niente da collegare: la riga non compare.
                            parti.accessoYtm != null -> Scorciatoia(Icone.play, "YouTube Music", if (account.daRicollegare) "Accesso scaduto" else null,
                                azione = { Pulsante(if (account.daRicollegare) "Ricollega" else "Collega") { nav.apri(Destinazione.AccessoYtm) } }) { nav.apri(Destinazione.AccessoYtm) }
                        }
                        val sc by app.soundCloud.stato.collectAsState()
                        if (sc.collegato) Scorciatoia(Icone.audio, "SoundCloud", sc.inCorso ?: sc.nome) { filtro = FiltroPlaylist.SEGUITE; sezione = SezioneLibreria.PLAYLIST }
                        else {
                            val collega = collegaSoundCloud ?: { nav.apri(Destinazione.Impostazioni) }
                            Scorciatoia(Icone.audio, "SoundCloud", null, azione = { Pulsante("Collega", alTocco = collega) }, alTocco = collega)
                        }
                    }
                }
                item { IntestazioneSezione("Brani preferiti", destra = if (testo.isBlank()) "${preferiti.size}" else "${preferitiVisti.size} di ${preferiti.size}") }
                if (preferiti.isEmpty()) item {
                    Column {
                        Text(testi.preferitiVuoti,
                            style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(bottom = 4.dp))
                        // Senza la pagina dello zip (il PC) il tasto non compare.
                        if (parti.importaSpotify != null) Pulsante("Importa da Spotify") { nav.apri(Destinazione.ImportaSpotify) }
                    }
                } else {
                    val brani = trascina.brani
                    item { Row(verticalAlignment = Alignment.CenterVertically) {
                        Pulsante("Riproduci", primario = true, icona = Icone.play) { r?.suona(brani, 0) }
                        Pulsante("Casuale", icona = Icone.casuale) { r?.suona(brani.shuffled(), 0) }
                        it.fonoteca.ui.pagine.PulsanteScarica(brani, "Scarica tutti")
                    } }
                    if (misure.tabella) item { IntestazioneTabella(conAlbum = misure.colonnaAlbum, conCopertina = true, codaExtra = if (trascina.attiva) 44.dp else 0.dp) }
                    righePreferiti(trascina, misure.tabella, misure.colonnaAlbum) { lista, i -> r?.suona(lista, i) }
                }
                if (albumPreferiti.isNotEmpty()) {
                    item { IntestazioneSezione("Album preferiti") }
                    item { Box(Modifier.offset(x = (-16).dp)) { FilaAlbum(albumPreferiti.map { it.album() }) { nav.apri(Destinazione.DiAlbum(it.id, it)) } } }
                }
              }
            }
            SezioneLibreria.ALBUM_SCARICATI -> if (albumScaricati.isEmpty())
                StatoVuoto("Nessun album scaricato", "Apri un album e tocca «Scarica l'album»: con il suo numero ${Marchio.SIGLA} si ascolta anche senza rete.", icona = Icone.scarica)
            else ElencoAlbum(ordinaAlbum(albumScaricati.map { it.first }), { a -> conNumero(albumScaricati.first { it.first.id == a.id }.second, "brano offline", "brani offline") }) {
                nav.apri(Destinazione.DiAlbumScaricato(it.titolo, it.artista))
            }
            SezioneLibreria.ALBUM_PREFERITI -> if (albumPreferiti.isEmpty())
                StatoVuoto("Nessun album preferito", testi.albumPreferitiVuoti, icona = Icone.cuore)
            else ElencoAlbum(RegoleLibreria.inCima(ordinaAlbum(albumPreferiti.map { it.album() }), attive) { chiaveFissataAlbum(it.id) },
                { listOfNotNull(it.artista, it.anno).joinToString(" · ") }, fissate = attive.toSet(), chiave = { chiaveFissataAlbum(it.id) },
                menu = { a -> menuPer = ElementoConMenu(a.titolo, "Album", a.copertina, chiaveFissataAlbum(a.id)) { nav.apri(Destinazione.DiAlbum(a.id, a)) } },
            ) { nav.apri(Destinazione.DiAlbum(it.id, it)) }
            SezioneLibreria.ARTISTI -> if (artisti.isEmpty())
                StatoVuoto("Nessun artista seguito", "Apri la pagina di un artista e tocca «Segui»: lo ritrovi qui.", icona = Icone.artista)
            else ElencoArtisti(ordinaElenco(artisti.filter { corrisponde(testo, it.nome) }, ordine, { it.nome }, { it.nome })) {
                nav.apri(Destinazione.DiArtista(it.id, it.nome))
            }
            SezioneLibreria.PLAYLIST -> {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Filtro come testo neutro con la scelta in grassetto; le azioni come pulsanti.
                    FiltroPlaylist.entries.forEach { f ->
                        Text(f.nome, style = tema.stileTesto(14.sp, if (f == filtro) FontWeight.Bold else FontWeight.Normal, if (f == filtro) tema.colori.testo else tema.colori.testoTenue),
                            modifier = Modifier.clickable(role = Role.Tab) { filtro = f }.padding(end = 14.dp, top = 12.dp, bottom = 12.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Pulsante("Nuova", icona = Icone.aggiungi) { nuova = true }
                }
                val visibili = playlist.filter { when (filtro) { FiltroPlaylist.TUTTE -> true; FiltroPlaylist.MIE -> !it.seguita; FiltroPlaylist.SEGUITE -> it.seguita } }
                    .filter { corrisponde(testo, it.nome, it.autore) }
                    .let { l -> RegoleLibreria.inCima(ordinaElenco(l, ordine, { it.nome }, { it.autore }), attive) { chiaveFissataPlaylist(it.uid) } }
                val account by app.account.stato.collectAsState()
                val conAccount = account.collegato && filtro != FiltroPlaylist.MIE
                if (conAccount) PlaylistAccount(visibili.isEmpty())
                if (visibili.isEmpty() && !conAccount) StatoVuoto("Nessuna playlist", testi.playlistVuote, icona = Icone.playlist)
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    elementiInColonne(visibili, misure.colonne, { it.id }) { p ->
                        val chiave = chiaveFissataPlaylist(p.uid)
                        val apri = { nav.apri(Destinazione.DiPlaylistLocale(p.id)) }
                        Row(Modifier.fillMaxWidth().height(68.dp).toccoEMenu("Apri ${p.nome}",
                            chiave?.let { k -> { menuPer = ElementoConMenu(p.nome, "Playlist", p.copertina, k, apri) } }, apri),
                            verticalAlignment = Alignment.CenterVertically) {
                            Copertina(p.copertina, 52.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.nome, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (chiave != null && chiave in attive) PuntinaFissata()
                                    Text((if (p.seguita) "SEGUITA" else "MIA"), style = tema.stileEtichetta(9.sp, tema.colori.testoTenue), modifier = Modifier.padding(end = 6.dp))
                                    Text(listOfNotNull(conNumero(p.brani, "brano", "brani"), p.autore, origine(p.origine)).joinToString(" · "),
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

/** Una scorciatoia della Libreria: icona, nome, quanti (tenue) o un'azione, freccia. 56 dp. */
@Composable
private fun Scorciatoia(icona: androidx.compose.ui.graphics.vector.ImageVector, titolo: String, dettaglio: String?,
                        azione: (@Composable () -> Unit)? = null, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().height(56.dp).clickable(onClickLabel = "Apri $titolo", onClick = alTocco), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(tema.forme.piccola).background(tema.colori.pannello), contentAlignment = Alignment.Center) {
            Icon(icona, null, Modifier.size(20.dp), tint = tema.colori.testo)
        }
        Spacer(Modifier.width(14.dp))
        Text(titolo, style = tema.stileTesto(16.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f))
        dettaglio?.let { Text(it, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, modifier = Modifier.padding(start = 8.dp)) }
        if (azione != null) azione()
        else Icon(Icone.indietro, null, Modifier.padding(start = 8.dp).size(16.dp).graphicsLayer(rotationZ = 180f), tint = tema.colori.testoTenue)
    }
}

/** Ricerca nella libreria (sul telefono, istantanea anche con migliaia di brani) e ordine della sezione. */
@Composable
private fun CercaEOrdina(testo: String, cambia: (String) -> Unit, ordine: OrdineLibreria, suggerimento: String = "Cerca nella libreria",
                        scegli: (OrdineLibreria) -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icone.cerca, null, Modifier.size(18.dp), tint = tema.colori.testoTenue)
        Spacer(Modifier.width(10.dp))
        androidx.compose.foundation.text.BasicTextField(
            value = testo, onValueChange = cambia, singleLine = true,
            textStyle = tema.stileTesto(15.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(tema.colori.accento),
            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
            decorationBox = { campo ->
                if (testo.isEmpty()) Text(suggerimento, style = tema.stileTesto(15.sp, colore = tema.colori.testoTenue))
                campo()
            },
        )
        if (testo.isNotEmpty()) TastoIcona(Icone.chiudi, "Cancella", colore = tema.colori.testoTenue, dimensione = 16.dp) { cambia("") }
        SceltaOrdine(ordine, scegli)
    }
}

/**
 * I brani preferiti come una playlist in cui si entra (11/12, Claudio): la copertina col cuore, play, casuale e scarica,
 * la ricerca fra i preferiti e l'ordine (lo stesso della Libreria, che resta nelle preferenze). Si apre dalla barra
 * laterale del PC. Si mostra solo quando preferiti e ordine sono arrivati, come la Libreria (lo scorrimento salvato
 * non si perde su una lista vuota).
 */
@Composable
fun PaginaPreferiti() {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val misure = LocalMisureElenco.current
    val testi = LocalTestiPiattaforma.current
    val parti = LocalPartiPiattaforma.current
    val ambito = rememberCoroutineScope()
    var testo by rememberSaveable { mutableStateOf("") }
    val ordineSalvato by remember(app) { app.preferenze.ordineLibreria }.collectAsState(initial = null)
    val letti by app.db.preferiti().brani().collectAsState(initial = null)
    val personale by remember(app) { app.libreria.ordinePreferiti() }.collectAsState(initial = null)
    val quando by remember(app) { app.libreria.quandoPreferiti() }.collectAsState(initial = emptyMap())
    val statoLista = rememberLazyListState()
    it.fonoteca.ui.pagine.CopertinaDellaPagina(null)
    val preferiti = letti ?: return
    val ordine = ordineSalvato ?: return
    val visti = remember(preferiti, testo, ordine, quando, personale) {
        ordinaPreferiti(preferiti.filter { corrisponde(testo, it.titolo, it.artisti, it.album) }, ordine, quando, personale)
    }
    // Nell'ordine personalizzato, senza ricerca, i preferiti si trascinano con la maniglia (11/12).
    val trascina = trascinaPreferiti(statoLista, visti, attiva = ordine == OrdineLibreria.PERSONALIZZATO && testo.isBlank())
    val brani = trascina.brani
    LazyColumn(Modifier.fillMaxSize(), state = statoLista, contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "intestazione") {
            it.fonoteca.ui.pagine.Intestazione(null, false, "Playlist", "Preferiti", conNumero(preferiti.size, "brano", "brani"),
                alPlay = if (brani.isEmpty()) null else { { r?.suona(brani, 0) } }, disegno = { CopertinaPreferiti(it) })
        }
        item(key = "comandi") {
            Column {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AzioneTesto("Casuale") { if (brani.isNotEmpty()) r?.suona(brani.shuffled(), 0) }
                    it.fonoteca.ui.pagine.PulsanteScarica(brani, "Scarica tutti")
                }
                CercaEOrdina(testo, { testo = it }, ordine, "Cerca nei preferiti") { scelto -> ambito.launch { app.preferenze.salvaOrdineLibreria(scelto) } }
                if (trascina.attiva && brani.size > 1) Text("Trascina i brani con la maniglia per metterli nell'ordine che vuoi.",
                    style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                if (misure.tabella && brani.isNotEmpty()) Box(Modifier.padding(horizontal = 16.dp)) {
                    IntestazioneTabella(conAlbum = misure.colonnaAlbum, conCopertina = true, codaExtra = if (trascina.attiva) 44.dp else 0.dp)
                }
            }
        }
        if (preferiti.isEmpty()) item(key = "vuoto") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(testi.preferitiVuoti, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(bottom = 4.dp))
                if (parti.importaSpotify != null) Pulsante("Importa da Spotify") { nav.apri(Destinazione.ImportaSpotify) }
            }
        } else if (brani.isEmpty()) item(key = "nessuno") {
            Text("Nessun preferito con «$testo».", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(16.dp))
        }
        righePreferiti(trascina, misure.tabella, misure.colonnaAlbum, margine = 16.dp) { lista, i -> r?.suona(lista, i) }
    }
}

/**
 * I preferiti come si vedono ([brani], nell'ordine trascinato mentre si trascina) e il trascinamento con la maniglia
 * dell'ordine personalizzato ([attiva]: solo nel personalizzato e senza ricerca, quando l'elenco è intero).
 */
internal class TrascinaPreferiti(
    val lista: List<BranoEntita>,
    val brani: List<it.fonoteca.sorgenti.Brano>,
    val stato: ReorderableLazyListState,
    val attiva: Boolean,
    val inizia: () -> Unit,
    val finisci: () -> Unit,
)

/**
 * Il riordino dei preferiti trascinando, come quello delle playlist: l'ordine del trascinamento (null: quello letto) in
 * uno stato che non si ricrea quando arriva l'ordine nuovo (la maniglia tiene le lambda della composizione in cui il
 * gesto è nato, come nella Coda, R1), e un'emissione del database durante il gesto non rimette la riga a posto. Le
 * righe si riconoscono dalla chiave del brano: nella Libreria sopra i preferiti ci sono altre righe. Lasciata la
 * riga si salva l'elenco intero ([it.fonoteca.dati.Libreria.riordinaPreferiti]).
 */
@Composable
internal fun trascinaPreferiti(statoLista: LazyListState, visti: List<BranoEntita>, attiva: Boolean): TrascinaPreferiti {
    val app = LocalServizi.current
    var ordine by remember { mutableStateOf<List<BranoEntita>?>(null) }
    var trascinando by remember { mutableStateOf(false) }
    val vivi by rememberUpdatedState(visti)
    LaunchedEffect(visti) { if (!trascinando) ordine = null }
    val stato = rememberReorderableLazyListState(statoLista) { da, a ->
        val attuale = ordine ?: vivi
        val i = attuale.indexOfFirst { it.chiave == da.key }
        val j = attuale.indexOfFirst { it.chiave == a.key }
        if (i >= 0 && j >= 0) ordine = attuale.toMutableList().apply { add(j, removeAt(i)) }
    }
    val lista = ordine ?: visti
    val brani = remember(lista) { lista.map { it.brano() } }
    return TrascinaPreferiti(lista, brani, stato, attiva, inizia = { trascinando = true }, finisci = {
        trascinando = false
        ordine?.let { o -> app.libreria.riordinaPreferiti(o.map { it.chiave }) }
    })
}

/** Le righe dei preferiti, con la maniglia a destra quando si trascinano ([TrascinaPreferiti.attiva]). */
internal fun androidx.compose.foundation.lazy.LazyListScope.righePreferiti(
    t: TrascinaPreferiti, tabella: Boolean, conAlbum: Boolean, margine: androidx.compose.ui.unit.Dp = 0.dp,
    suona: (List<it.fonoteca.sorgenti.Brano>, Int) -> Unit,
) {
    itemsIndexed(t.lista, key = { _, p -> p.chiave }) { i, p ->
        ReorderableItem(t.stato, key = p.chiave, enabled = t.attiva) { trascinato ->
            val tema = LocalTema.current
            val b = t.brani[i]
            Row(Modifier.fillMaxWidth().padding(horizontal = margine)
                .background(if (trascinato) tema.colori.pannello else androidx.compose.ui.graphics.Color.Transparent),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b,
                        numero = if (tabella) i + 1 else null, album = if (tabella && conAlbum) b.album.orEmpty() else null,
                        inTabella = tabella) { suona(t.brani, i) }
                }
                if (t.attiva) Box(Modifier.size(44.dp).draggableHandle(onDragStarted = { t.inizia() }, onDragStopped = { t.finisci() }),
                    contentAlignment = Alignment.Center) { Icon(Icone.trascina, "Trascina per riordinare", Modifier.size(20.dp), tint = tema.colori.testoTenue) }
            }
        }
    }
}

/** Gli elementi fissati in cima che ci sono ([attive], nel loro ordine): playlist e album preferiti, per le righe "In cima". */
private fun elementiInCima(attive: List<String>, playlist: List<PlaylistRiassunto>, album: List<AlbumEntita>,
                           nav: it.fonoteca.ui.pagine.Navigazione): List<ElementoConMenu> {
    val perPlaylist = playlist.mapNotNull { p -> chiaveFissataPlaylist(p.uid)?.let { it to p } }.toMap()
    val perAlbum = album.associateBy { chiaveFissataAlbum(it.id) }
    return attive.mapNotNull { k ->
        perPlaylist[k]?.let { p ->
            ElementoConMenu(p.nome, "Playlist · " + (p.autore?.takeIf { p.seguita && it.isNotBlank() } ?: conNumero(p.brani, "brano", "brani")),
                p.copertina, k) { nav.apri(Destinazione.DiPlaylistLocale(p.id)) }
        } ?: perAlbum[k]?.let { a ->
            ElementoConMenu(a.titolo, listOfNotNull("Album", a.artista?.takeIf { it.isNotBlank() }).joinToString(" · "), a.copertina, k) {
                nav.apri(Destinazione.DiAlbum(a.id, a.album()))
            }
        }
    }
}

/** Una riga "In cima" della Libreria del telefono: copertina, nome, la puntina e il tipo; il tocco apre, la pressione lunga il menu. */
@Composable
private fun RigaInCima(e: ElementoConMenu, menu: () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().height(60.dp).toccoEMenu("Apri ${e.nome}", menu, e.apri), verticalAlignment = Alignment.CenterVertically) {
        Copertina(e.copertina, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.nome, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PuntinaFissata()
                Text(e.tipo, style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** La copertina dei Preferiti: il cuore su una sfumatura dei colori del tema, larga [lato]. */
@Composable
fun CopertinaPreferiti(lato: androidx.compose.ui.unit.Dp) {
    val tema = LocalTema.current
    Box(Modifier.size(lato).clip(tema.forme.piccola)
        .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(tema.colori.accento, tema.colori.accento2))),
        contentAlignment = Alignment.Center) {
        Icon(Icone.cuorePieno, null, Modifier.size(lato * 0.42f), tint = androidx.compose.ui.graphics.Color.White)
    }
}

/** Libreria Generale: collegare l'account di YouTube Music, o chi e' collegato (compiti 18-19). */
@Composable
fun PannelloAccount() {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val parti = LocalPartiPiattaforma.current
    val nav = LocalNavigazione.current
    val testi = LocalTestiPiattaforma.current
    val account by app.account.stato.collectAsState()
    // Senza account né pagina di accesso (il PC) non c'è niente da collegare: al posto del pannello, una riga che dice
    // quando arriva. Sul telefono la riga non c'è (testo null) e il pannello resta com'è.
    val inArrivo = testi.accessoYtmInArrivo
    if (inArrivo != null && parti.accessoYtm == null && !account.collegato) {
        Text(inArrivo, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 4.dp))
        return
    }
    var conferma by remember { mutableStateOf(false) }
    if (conferma) FinestraConferma("Scollegare YouTube Music?", testi.scollegaYtm, "Scollega") { si ->
        conferma = false; if (si) app.account.esci()
    }
    Pannello(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("YOUTUBE MUSIC", style = tema.stileEtichetta(10.sp, tema.colori.testoTenue))
                Text(when {
                    account.daRicollegare -> "L\u2019accesso \u00e8 scaduto: ricollega l\u2019account."
                    account.collegato -> "Collegato come ${account.nome ?: "account Google"}"
                    else -> "Collega il tuo account per avere qui le tue playlist e i brani che ti piacciono."
                }, style = tema.stileTesto(13.5.sp, FontWeight.Normal, if (account.collegato && !account.daRicollegare) tema.colori.testo else tema.colori.testoTenue))
            }
            when {
                !account.collegato || account.daRicollegare -> if (parti.accessoYtm != null) AzioneTesto(if (account.daRicollegare) "Ricollega" else "Collega") { nav.apri(Destinazione.AccessoYtm) }
                else -> {
                    AzioneTesto("Piaciuti") { nav.apri(Destinazione.DiPlaylist("VLLM", "Brani che ti piacciono")) }
                    AzioneTesto("Esci") { conferma = true }
                }
            }
        }
    }
}

/** Le playlist della libreria di YouTube Music, lette dall'account (si aprono e suonano come le altre). */
@Composable
private fun PlaylistAccount(soloQuesta: Boolean) {
    val tema = LocalTema.current
    val nav = LocalNavigazione.current
    var lista by remember { mutableStateOf<List<it.fonoteca.sorgenti.PlaylistTrovata>?>(null) }
    var errore by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { it.fonoteca.sorgenti.YouTubeMusic().playlistAccount() } }
            .onSuccess { lista = it }.onFailure { errore = true }
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        IntestazioneSezione("Da YouTube Music", destra = lista?.size?.toString())
        val l = lista
        when {
            errore -> Text("Non riesco a leggere le playlist dell\u2019account adesso.", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
            l == null -> Text("Leggo le playlist dell\u2019account\u2026", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
            else -> androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                items(l, key = { it.id }) { p ->
                    Column(Modifier.width(120.dp).cartaDelPc().clickable { nav.apri(Destinazione.DiPlaylist(p.id, p.titolo, p.copertina, dellAccount = true)) }) {
                        Copertina(p.copertina, 120.dp)
                        Text(p.titolo, style = tema.stileTesto(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        if (!soloQuesta) IntestazioneSezione(LocalTestiPiattaforma.current.playlistQui)
    }
}

private fun origine(o: String) = when (o) { "spotify" -> "da Spotify"; "youtube" -> "da YouTube Music"; "soundcloud" -> "da SoundCloud"; else -> null }

private fun kotlinx.coroutines.CoroutineScope.launchCrea(libreria: Libreria, nome: String) = launch { libreria.creaPlaylist(nome) }

/** Album con almeno un brano archiviato, ricavati dall'archivio FNT (nome album + artista), con quanti brani. */
fun albumDaArchivio(l: List<BranoArchiviato>): List<Pair<Album, Int>> = l.filter { !it.album.isNullOrBlank() }
    .groupBy { it.album!! to it.artisti.substringBefore(BranoEntita.SEPARATORE_ARTISTI) }
    .map { (k, v) -> Album("locale:${k.first}|${k.second}", k.first, k.second, null, v.firstNotNullOfOrNull { it.copertina }, "Album") to v.size }
    .sortedBy { it.first.titolo.lowercase() }

/**
 * Un elenco di album. Con [menu] (gli album preferiti) la pressione lunga o il tasto destro aprono il menu, e quelli con
 * [chiave] fra le [fissate] hanno la puntina.
 */
@Composable
private fun ElencoAlbum(l: List<Album>, dettagli: (Album) -> String, fissate: Set<String> = emptySet(), chiave: ((Album) -> String)? = null,
                        menu: ((Album) -> Unit)? = null, apri: (Album) -> Unit) {
    val tema = LocalTema.current
    val colonne = LocalMisureElenco.current.colonne
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        elementiInColonne(l, colonne, { it.id }) { a ->
            Row(Modifier.fillMaxWidth().height(72.dp).toccoEMenu("Apri ${a.titolo}", menu?.let { m -> { m(a) } }) { apri(a) },
                verticalAlignment = Alignment.CenterVertically) {
                Copertina(a.copertina, 56.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (chiave != null && chiave(a) in fissate) PuntinaFissata()
                        Text(dettagli(a), style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Gli artisti seguiti: foto tonda e nome, il tocco apre la pagina dell'artista. */
@Composable
private fun ElencoArtisti(l: List<it.fonoteca.dati.ArtistaSeguito>, apri: (it.fonoteca.dati.ArtistaSeguito) -> Unit) {
    val tema = LocalTema.current
    val colonne = LocalMisureElenco.current.colonne
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        elementiInColonne(l, colonne, { it.id }) { a ->
            Row(Modifier.fillMaxWidth().height(72.dp).clickable(onClickLabel = "Apri ${a.nome}") { apri(a) }, verticalAlignment = Alignment.CenterVertically) {
                it.fonoteca.ui.schermate.CopertinaArtista(a.copertina, 56.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.nome, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Artista", style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
                }
            }
        }
    }
}

/**
 * Una playlist della Libreria: suona, rinomina, elimina, riordina trascinando, togli brani (compito 13); in quelle
 * proprie toccando la copertina si cambia l'immagine (compito 62).
 */
@Composable
fun PaginaPlaylistLocale(id: Long) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val pl by app.db.playlistViste().playlist(id).collectAsState(initial = null)
    // Null finché il database non risponde: la pagina si mostra solo con i brani, così tornandoci il punto di
    // scorrimento salvato non si perde su una lista vuota.
    val entitaLette by app.db.playlistViste().brani(id).collectAsState(initial = null)
    val entita = entitaLette.orEmpty()
    // L'ordine del trascinamento (null: quello del database) in uno stato che non si ricrea quando arrivano i brani
    // riordinati: la maniglia tiene le lambda della composizione in cui il gesto è nato, e con `remember(entita)` dal
    // secondo trascinamento salvava l'ordine vecchio (come nella Coda, R1).
    var ordine by remember { mutableStateOf<List<BranoEntita>?>(null) }
    val entitaVive by rememberUpdatedState(entita)
    val lista = ordine ?: entita
    // Durante il gesto un'emissione del database (per esempio la misura del volume di un brano) non deve rimettere la riga a posto.
    var trascinando by remember { mutableStateOf(false) }
    LaunchedEffect(entita) { if (!trascinando) ordine = null }
    var rinomina by remember { mutableStateOf(false) }
    var conferma by remember { mutableStateOf(false) }
    val statoLista = rememberLazyListState()
    val riordino = rememberReorderableLazyListState(statoLista) { da, a ->
        // Le prime due righe sono intestazione e comandi: gli indici dei brani partono da 2.
        val attuale = ordine ?: entitaVive
        val i = da.index - 2; val j = a.index - 2
        if (i in attuale.indices && j in attuale.indices) ordine = attuale.toMutableList().apply { add(j, removeAt(i)) }
    }
    // L'immagine si cambia solo nelle playlist proprie e dove c'è un selettore di foto (il telefono, non il PC).
    val sceltaImmagine = LocalPartiPiattaforma.current.sceltaImmagine
    val apriGalleria = sceltaImmagine?.invoke { jpeg -> app.libreria.cambiaImmagine(id, jpeg) }
    var finestraImmagine by remember { mutableStateOf(false) }
    // La ricerca dei brani da aggiungere (S3): indietro (Esc sul PC) la chiude prima di uscire dalla playlist.
    var cercando by rememberSaveable(id) { mutableStateOf(false) }
    GestoIndietro(cercando) { cercando = false }
    val fissate by fissateLette()
    val fissa = azioneFissa()
    val p = pl?.takeIf { entitaLette != null } ?: return
    if (finestraImmagine && apriGalleria != null) FinestraImmaginePlaylist(ImmaginiPlaylist.sceltaAMano(p.copertina), scegli = apriGalleria,
        automatica = { app.libreria.immagineAutomatica(id) }, chiudi = { finestraImmagine = false })
    if (rinomina) FinestraNome("Rinomina playlist", p.nome, "Salva") { n -> rinomina = false; if (n != null) app.libreria.rinomina(id, n) }
    if (conferma) FinestraConferma("Eliminare «${p.nome}»?", LocalTestiPiattaforma.current.eliminaPlaylist, "Elimina") { si ->
        conferma = false; if (si) { app.libreria.elimina(id); nav.indietro() }
    }
    val brani = lista.map { it.brano() }
    it.fonoteca.ui.pagine.CopertinaDellaPagina(p.copertina ?: brani.firstOrNull()?.copertina)
    // Cercare e farsi consigliare brani (S3) solo nelle playlist proprie: quelle seguite vengono da fuori.
    val propria = !p.seguita
    val chiavi = remember(entita) { entita.mapTo(HashSet()) { it.chiave } }
    PlaylistConRicerca(propria && cercando,
        ricerca = { m, accanto -> PannelloAggiungiBrani(id, p.nome, chiavi, accanto, { cercando = false }, m) }) { modifier ->
        // Lette qui: con la ricerca accanto la tabella può perdere la colonna Album.
        val tabella = LocalMisureElenco.current.tabella
        val conAlbum = LocalMisureElenco.current.colonnaAlbum
        LazyColumn(modifier, state = statoLista, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            item(key = "intestazione") {
                val copertina = p.copertina ?: brani.firstOrNull()?.copertina
                // La copertina con la matita (playlist proprie, dove si può scegliere l'immagine), a qualunque misura.
                val disegnoCopertina: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { lato ->
                    if (apriGalleria != null && !p.seguita) Box(Modifier.clickable(role = Role.Button, onClickLabel = "Cambia immagine") { finestraImmagine = true }) {
                        Copertina(copertina, lato)
                        val grande = lato > 150.dp
                        Box(Modifier.align(Alignment.BottomEnd).padding(if (grande) 10.dp else 6.dp).size(if (grande) 34.dp else 26.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(tema.colori.fondo2.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
                            Icon(Icone.modifica, "Cambia immagine", Modifier.size(if (grande) 17.dp else 14.dp), tint = tema.colori.testo)
                        }
                    } else Copertina(copertina, lato)
                }
                // Sul PC largo la stessa intestazione grande di album e artisti (rifinitura dell'11/12).
                if (LocalMisureElenco.current.intestazioneGrande) it.fonoteca.ui.pagine.Intestazione(copertina, false,
                    if (p.seguita) "Playlist seguita" else "La tua playlist", p.nome, conNumero(brani.size, "brano", "brani"),
                    alPlay = if (brani.isEmpty()) null else { { r?.suona(brani, 0) } }, disegno = disegnoCopertina, margine = 0.dp)
                else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    disegnoCopertina(104.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (p.seguita) "PLAYLIST SEGUITA" else "LA TUA PLAYLIST", style = tema.stileEtichetta(10.sp, tema.colori.accento))
                        Text(p.nome, style = tema.stileTitolo(22.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(conNumero(brani.size, "brano", "brani"), style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
                    }
                    if (brani.isNotEmpty()) TastoPlay(false, 52.dp) { r?.suona(brani, 0) }
                }
            }
            item(key = "comandi") {
                Column {
                    // Scorre: con "Fissa in cima" sul telefono stretto i comandi non stanno tutti.
                    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        AzioneTesto("Casuale") { if (brani.isNotEmpty()) r?.suona(brani.shuffled(), 0) }
                        it.fonoteca.ui.pagine.PulsanteScarica(brani)
                        chiaveFissataPlaylist(p.uid)?.let { k ->
                            val fissata = fissate.orEmpty().any { it.chiave == k }
                            AzioneTesto(if (fissata) "Togli da in cima" else "Fissa in cima", icona = if (fissata) Icone.puntinaPiena else Icone.puntina) {
                                fissa(k, fissata, p.nome)
                            }
                        }
                        AzioneTesto("Rinomina") { rinomina = true }
                        AzioneTesto("Elimina") { conferma = true }
                    }
                    // Nello stesso elemento dei comandi: gli indici dei brani, che il riordino conta, non cambiano. Con la
                    // ricerca già aperta accanto il campo non serve.
                    if (propria && !cercando) CampoAggiungiBrani { cercando = true }
                    // Dopo il menu ⋯ della riga hanno posto i tasti Togli (48 dp) e Trascina (44 dp).
                    if (tabella && brani.isNotEmpty()) IntestazioneTabella(conAlbum = conAlbum, conCopertina = true, codaExtra = 92.dp)
                }
            }
            if (brani.isEmpty()) item {
                Text(if (propria) "Playlist vuota: cerca qui sopra i brani da aggiungere, o usa il menu ⋯ di qualunque brano."
                    else "Playlist vuota: aggiungi brani dal menu ⋯ di qualunque brano.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
            }
            itemsIndexed(lista, key = { _, e -> e.chiave }) { i, e ->
                ReorderableItem(riordino, key = e.chiave) { trascinato ->
                    val b = brani[i]
                    Row(Modifier.fillMaxWidth().background(if (trascinato) tema.colori.pannello else androidx.compose.ui.graphics.Color.Transparent),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b,
                                numero = if (tabella) i + 1 else null, album = if (tabella && conAlbum) b.album.orEmpty() else null, inTabella = tabella) { r?.suona(brani, i) }
                        }
                        TastoIcona(Icone.togli, "Togli ${b.titolo}", colore = tema.colori.testoTenue, dimensione = 18.dp) {
                            app.libreria.togliDaPlaylist(id, lista.map { it.chiave }, e.chiave)
                        }
                        Box(Modifier.size(44.dp).draggableHandle(onDragStarted = { trascinando = true },
                            onDragStopped = { trascinando = false; ordine?.let { o -> app.libreria.riordina(id, o.map { it.chiave }) } }),
                            contentAlignment = Alignment.Center) { Icon(Icone.trascina, "Trascina per riordinare", Modifier.size(20.dp), tint = tema.colori.testoTenue) }
                    }
                }
            }
            // In fondo, dopo i brani: gli indici del riordino non cambiano.
            if (propria && brani.isNotEmpty()) item(key = "consigli") { ConsigliPerPlaylist(id, p.nome, brani) }
        }
    }
}

/** Un album scaricato: i suoi brani archiviati, con il numero FNT, suonabili anche senza rete (compito 11). */
@Composable
fun PaginaAlbumScaricato(titolo: String, artista: String?) {
    val tema = LocalTema.current
    val app = LocalServizi.current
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
                    Text("ALBUM SCARICATO", style = tema.stileEtichetta(10.sp, tema.colori.testoTenue))
                    Text(titolo, style = tema.stileTitolo(22.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(artista, conNumero(brani.size, "brano offline", "brani offline")).joinToString(" · "), style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
                }
                if (brani.isNotEmpty()) TastoPlay(false, 52.dp) { r?.suona(brani, 0) }
            }
        }
        itemsIndexed(suoi, key = { _, a -> a.fnt }) { i, a ->
            RigaBrano(a.fnt, a.titolo, a.artisti.replace(BranoEntita.SEPARATORE_ARTISTI, ", "), a.durataSecondi, copertina = null, numero = i + 1, brano = brani[i]) { r?.suona(brani, i) }
        }
    }
}
