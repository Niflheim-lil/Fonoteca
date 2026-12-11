package it.fonoteca.ui.pagine

import it.fonoteca.conNumero
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.dati.Libreria
import it.fonoteca.dati.chiave
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.*
import it.fonoteca.ui.IntestazioneTabella
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.FilaOrizzontale
import it.fonoteca.ui.LocalMisureElenco
import it.fonoteca.ui.manoDelPc
import it.fonoteca.ui.cartaDelPc
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.CopertinaArtista
import it.fonoteca.ui.schermate.RigaBrano
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.launch

/**
 * La copertina della pagina aperta, per chi colora lo sfondo dietro le pagine (il PC: la luce in testa al contenuto prende
 * il colore della copertina). Vince l'ultima pagina che la dichiara; se ne va con lei.
 */
@Stable
class CopertinaInVista {
    var indirizzo by mutableStateOf<String?>(null)
        private set
    private var di: Any? = null

    fun mostra(chi: Any, url: String?) { di = chi; indirizzo = url }

    fun togli(chi: Any) { if (di === chi) { di = null; indirizzo = null } }
}

/** Fornita dal PC intorno al contenuto; sul telefono è null e le pagine non dichiarano niente. */
val LocalCopertinaInVista = staticCompositionLocalOf<CopertinaInVista?> { null }

/** Album, artista e playlist dichiarano la loro copertina finché sono aperte (anche con l'intestazione fuori vista). */
@Composable
internal fun CopertinaDellaPagina(url: String?) {
    val inVista = LocalCopertinaInVista.current ?: return
    val chi = remember { Any() }
    DisposableEffect(inVista, url) {
        inVista.mostra(chi, url)
        onDispose { inVista.togli(chi) }
    }
}

/**
 * L'intestazione di album, artista e playlist; [disegno] prende il posto della copertina (il cuore dei Preferiti, la
 * copertina modificabile delle playlist). [margine]: 0 dove l'elenco ha già il suo margine ai lati.
 */
@Composable
internal fun Intestazione(copertina: String?, rotonda: Boolean, tipo: String, titolo: String, dettagli: String?, alPlay: (() -> Unit)?,
                          disegno: (@Composable (Dp) -> Unit)? = null, margine: Dp = 16.dp) {
    val tema = LocalTema.current
    if (LocalMisureElenco.current.intestazioneGrande) { IntestazioneGrande(copertina, rotonda, tipo, titolo, dettagli, alPlay, disegno, margine); return }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (disegno != null) disegno(120.dp) else if (rotonda) CopertinaArtista(copertina, 120.dp) else Copertina(copertina, 120.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(tipo.uppercase(), style = tema.stileEtichetta(10.sp, tema.colori.testoTenue))
            Text(titolo, style = tema.stileTitolo(24.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            dettagli?.let { Text(it, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 2) }
        }
        alPlay?.let { TastoPlay(false, 56.dp, alTocco = it) }
    }
}

/**
 * L'intestazione "eroe" del PC con il contenuto largo ([it.fonoteca.ui.MisureElenco.intestazioneGrande]): copertina da
 * 208 dp (tonda per l'artista), etichetta nell'accento, titolo grande e dati sotto, il play più grande a destra.
 */
@Composable
private fun IntestazioneGrande(copertina: String?, rotonda: Boolean, tipo: String, titolo: String, dettagli: String?, alPlay: (() -> Unit)?,
                               disegno: (@Composable (Dp) -> Unit)?, margine: Dp) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().padding(start = margine, end = margine, top = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        if (disegno != null) disegno(208.dp) else if (rotonda) CopertinaArtista(copertina, 208.dp) else Copertina(copertina, 208.dp)
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f).padding(bottom = 6.dp)) {
            Text(tipo.uppercase(), style = tema.stileEtichetta(12.sp, tema.colori.accento))
            Text(titolo, style = tema.stileTitolo(42.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            dettagli?.let { Text(it, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 2, modifier = Modifier.padding(top = 8.dp)) }
        }
        alPlay?.let { Box(Modifier.padding(start = 16.dp, bottom = 4.dp)) { TastoPlay(false, 64.dp, alTocco = it) } }
    }
}

@Composable
internal fun PaginaAlbumVista(p: PaginaAlbum) {
    CopertinaDellaPagina(p.album.copertina)
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val tabella = LocalMisureElenco.current.tabella
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Intestazione(p.album.copertina, false, p.album.tipo ?: "Album", p.album.titolo,
            listOfNotNull(p.album.artista, p.album.anno, p.dettagli).joinToString(" · "), alPlay = { r?.suona(p.brani, 0) }) }
        item { AzioniAlbum(p) }
        item { AvanzamentoScaricamento(p.brani) }
        item { Spacer(Modifier.height(8.dp)) }
        // In tabella l'album è lo stesso per tutte le righe: niente colonna Album.
        if (tabella) item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneTabella(conAlbum = false) } }
        itemsIndexed(p.brani, key = { i, b -> "$i${b.id}" }) { i, b ->
            Box(Modifier.padding(horizontal = 16.dp)) {
                RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, copertina = null, numero = i + 1, brano = b, inTabella = tabella) { r?.suona(p.brani, i) }
            }
        }
        p.album.idArtista?.let { id -> item {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Pulsante("Altro di ${p.album.artista ?: "questo artista"}", icona = Icone.artista) { nav.apri(Destinazione.DiArtista(id, p.album.artista)) }
            }
        } }
    }
}

@Composable
internal fun PaginaArtistaVista(p: PaginaArtista) {
    CopertinaDellaPagina(p.artista.copertina)
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val grande = LocalMisureElenco.current.intestazioneGrande
    val conAlbum = listOf("Album" to p.album, "Singoli ed EP" to p.singoli).filter { it.second.isNotEmpty() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Intestazione(p.artista.copertina, true, "Artista", p.artista.nome, null, alPlay = if (p.braniTop.isNotEmpty()) { { r?.suona(p.braniTop, 0) } } else null) }
        item { AzioniArtista(p) }
        // Sul PC largo brani e album stanno affiancati (lo spazio a destra dei brani restava vuoto); altrimenti uno sotto l'altro.
        if (grande && p.braniTop.isNotEmpty() && conAlbum.isNotEmpty()) item {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= LARGHEZZA_ARTISTA_AFFIANCATO) BraniEAlbumAffiancati(p, conAlbum) { nav.apri(Destinazione.DiAlbum(it.id, it)) }
                else Column { BraniTop(p); conAlbum.forEach { (titolo, l) -> Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneSezione(titolo) }; FilaAlbum(l) { nav.apri(Destinazione.DiAlbum(it.id, it)) } } }
            }
        } else if (p.braniTop.isNotEmpty()) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneSezione("Brani più ascoltati") } }
            itemsIndexed(p.braniTop, key = { i, b -> "t$i${b.id}" }) { i, b ->
                Box(Modifier.padding(horizontal = 16.dp)) { RigaBrano(null, b.titolo, b.album?.let { "album $it" } ?: "", b.durataSecondi, b.copertina, brano = b) { r?.suona(p.braniTop, i) } }
            }
        }
        if (!(grande && p.braniTop.isNotEmpty())) conAlbum.forEach { (titolo, l) ->
            item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneSezione(titolo) } }
            item { FilaAlbum(l) { nav.apri(Destinazione.DiAlbum(it.id, it)) } }
        }
        if (p.simili.isNotEmpty()) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneSezione("Ai fan potrebbe anche piacere") } }
            item {
                FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(p.simili, key = { it.id }) { a ->
                        Column(Modifier.width(104.dp).cartaDelPc().clickable { nav.apri(Destinazione.DiArtista(a.id, a.nome)) }.manoDelPc(), horizontalAlignment = Alignment.CenterHorizontally) {
                            CopertinaArtista(a.copertina, 96.dp)
                            Text(a.nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                } }
            }
        }
        p.descrizione?.takeIf { it.isNotBlank() }?.let { item {
            Column(Modifier.padding(16.dp)) {
                IntestazioneSezione("Biografia")
                Text(it, style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
        } }
    }
}

/**
 * Segui l'artista (11/12, richiesta di Claudio per il filtro Artisti della Libreria): "Segui" e, se già seguito,
 * "Segui già" con la spunta, come su Spotify. Nome e foto si salvano con l'id: l'elenco della Libreria non va in rete.
 */
@Composable
private fun AzioniArtista(p: PaginaArtista) {
    val app = LocalServizi.current
    val avvisi = it.fonoteca.ui.LocalAvvisi.current
    val seguito by app.libreria.artistaSeguito(p.artista.id).collectAsState(initial = false)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Pulsante(if (seguito) "Segui già" else "Segui", icona = if (seguito) Icone.fatto else Icone.aggiungi) {
            app.libreria.cambiaArtistaSeguito(p.artista.id, p.artista.nome, p.artista.copertina, !seguito)
            avvisi.avvisa(if (seguito) "Non segui più ${p.artista.nome}" else "Segui ${p.artista.nome}: è nella Libreria")
        }
        // Come la riga dell'album (rifinitura dell'11/12): il Segui non resta da solo.
        if (p.braniTop.isNotEmpty()) {
            val r = LocalRiproduzione.current
            Pulsante("Casuale", icona = Icone.casuale) { r?.suona(p.braniTop.shuffled(), 0) }
            Pulsante("In coda", icona = Icone.coda) { r?.aggiungiInCoda(p.braniTop) }
        }
    }
}

/** Da questa larghezza del contenuto la pagina dell'artista sul PC mette gli album accanto ai brani più ascoltati. */
private val LARGHEZZA_ARTISTA_AFFIANCATO = 760.dp

/** I brani più ascoltati di un artista, in colonna (la versione non pigra, per la pagina del PC). */
@Composable
private fun BraniTop(p: PaginaArtista) {
    val r = LocalRiproduzione.current
    Column {
        Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneSezione("Brani più ascoltati") }
        p.braniTop.forEachIndexed { i, b ->
            Box(Modifier.padding(horizontal = 16.dp)) { RigaBrano(null, b.titolo, b.album?.let { "album $it" } ?: "", b.durataSecondi, b.copertina, brano = b) { r?.suona(p.braniTop, i) } }
        }
    }
}

/** Pagina dell'artista sul PC largo: a sinistra i brani più ascoltati, a destra album e singoli a griglia. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BraniEAlbumAffiancati(p: PaginaArtista, gruppi: List<Pair<String, List<Album>>>, apri: (Album) -> Unit) {
    val lato = LocalMisureElenco.current.cartaAlbum
    Row(Modifier.fillMaxWidth()) {
        Box(Modifier.weight(1.2f)) { BraniTop(p) }
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            gruppi.forEach { (titolo, l) ->
                IntestazioneSezione(titolo)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    l.forEach { CartaAlbum(it, false, lato, apri) }
                }
            }
        }
    }
}

/** Una carta della fila degli album: copertina, titolo e tipo con l'anno (o l'artista). */
@Composable
private fun CartaAlbum(a: Album, conArtista: Boolean, lato: androidx.compose.ui.unit.Dp, apri: (Album) -> Unit) {
    val tema = LocalTema.current
    Column(Modifier.width(lato).cartaDelPc().clickable(onClickLabel = "Apri ${a.titolo}") { apri(a) }.manoDelPc()) {
        Copertina(a.copertina, lato)
        Text(a.titolo, style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text((if (conArtista) listOfNotNull(a.artista, a.tipo) else listOfNotNull(a.tipo, a.anno)).filter { it.isNotBlank() }.joinToString(" · "), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
    }
}

@Composable
fun FilaAlbum(l: List<Album>, conArtista: Boolean = false, apri: (Album) -> Unit) {
    val lato = LocalMisureElenco.current.cartaAlbum
    FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(l, key = { it.id }) { a -> CartaAlbum(a, conArtista, lato, apri) }
    } }
}

/** La pagina di una playlist di YouTube Music aperta da Cerca, Home o Libreria, con i brani appena caricati. */
@Composable
internal fun PaginaPlaylistEsterna(d: Destinazione.DiPlaylist, brani: List<Brano>) {
    val account by LocalServizi.current.account.stato.collectAsState()
    PaginaPlaylistVista(d.titolo, brani, d.copertina, idDaSalvare(d, account), d.autore)
}

/**
 * L'idEsterno con cui la playlist si salva nella Libreria, o null se non è di un altro utente: aperta dalle playlist
 * dell'account, "Brani che ti piacciono", o con autore uguale al nome dell'account collegato (le proprie in Cerca).
 */
internal fun idDaSalvare(d: Destinazione.DiPlaylist, account: it.fonoteca.account.StatoAccount): String? {
    val propria = d.dellAccount || (account.collegato && !d.autore.isNullOrBlank() &&
        d.autore.trim().equals(account.nome?.trim(), ignoreCase = true))
    return if (propria) null else Libreria.idEsternoYouTube(d.id)
}

/**
 * Una playlist di YouTube Music: in testa la sua miniatura, se arriva da un elenco che la conosce (compito 62). Con
 * [idEsterno] (le playlist di altri, non "Brani che ti piacciono") c'è anche Salva, che la mette nella Libreria (S2).
 */
@Composable
internal fun PaginaPlaylistVista(titolo: String?, brani: List<Brano>, copertina: String?, idEsterno: String? = null, autore: String? = null) {
    val r = LocalRiproduzione.current
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
    val tabella = LocalMisureElenco.current.tabella
    val conAlbum = LocalMisureElenco.current.colonnaAlbum
    if (brani.isEmpty()) { StatoVuoto("Playlist vuota", "Questa playlist non ha brani o non è pubblica.", icona = Icone.playlist); return }
    CopertinaDellaPagina(copertina ?: brani.first().copertina)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Intestazione(copertina ?: brani.first().copertina, false, "Playlist", titolo ?: "Playlist", conNumero(brani.size, "brano", "brani"), alPlay = { r?.suona(brani, 0) }) }
        item {
            // Come la riga dell'album: scorre se sul telefono stretto non ci sta tutta.
            Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (idEsterno != null) PulsanteSalvaPlaylist(idEsterno, titolo ?: "Playlist", autore, copertina, brani)
                Pulsante("Casuale", icona = Icone.casuale) { r?.suona(brani.shuffled(), 0) }
                PulsanteScarica(brani, "Scarica")
                Pulsante("In coda", icona = Icone.coda) { r?.aggiungiInCoda(brani) }
                // "Copia nelle mie playlist": la scelta dell'album, con Nuova playlist in testa.
                Pulsante("In una playlist", icona = Icone.aggiungi) { azioni.aggiungiAPlaylist(brani) }
            }
        }
        item { AvanzamentoScaricamento(brani) }
        if (tabella) item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneTabella(conAlbum = conAlbum, conCopertina = true) } }
        itemsIndexed(brani, key = { i, b -> "$i${b.id}" }) { i, b ->
            Box(Modifier.padding(horizontal = 16.dp)) {
                RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b,
                    numero = if (tabella) i + 1 else null, album = if (tabella && conAlbum) b.album.orEmpty() else null, inTabella = tabella) { r?.suona(brani, i) }
            }
        }
    }
}

/**
 * Salva la playlist di un altro utente nella Libreria come playlist seguita, con i brani già caricati dalla pagina.
 * Salvata mostra "Salvata" con il cuore pieno; un tocco la toglie, dopo la conferma come per eliminare una playlist.
 */
@Composable
private fun PulsanteSalvaPlaylist(idEsterno: String, nome: String, autore: String?, copertina: String?, brani: List<Brano>) {
    val libreria = LocalServizi.current.libreria
    val avvisi = LocalAvvisi.current
    val ambito = rememberCoroutineScope()
    val salvata by remember(idEsterno) { libreria.playlistSalvata(idEsterno) }.collectAsState(initial = null)
    var inCorso by remember { mutableStateOf(false) }
    var conferma by remember { mutableStateOf(false) }
    val id = salvata
    if (conferma && id != null) it.fonoteca.ui.libreria.FinestraConferma("Togliere «$nome» dalla Libreria?",
        "Su YouTube Music non cambia nulla: puoi salvarla di nuovo quando vuoi.", "Togli") { si ->
        conferma = false
        if (si) { libreria.elimina(id); avvisi.avvisa("Tolta dalla Libreria") }
    }
    if (id != null) Pulsante("Salvata", icona = Icone.cuorePieno) { conferma = true }
    else Pulsante("Salva", icona = Icone.cuore) {
        if (!inCorso) {
            inCorso = true
            ambito.launch {
                try {
                    libreria.salvaPlaylistSeguita(idEsterno, nome, autore, copertina, brani).await()
                    avvisi.avvisa("Salvata nella Libreria")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    it.fonoteca.Registro.w("Pagine", "Playlist non salvata: ${e.message}")
                    avvisi.avvisa("Non riesco a salvare la playlist")
                } finally {
                    inCorso = false
                }
            }
        }
    }
}

/**
 * Cuore dell'album (Album preferiti), la puntina "Fissa in cima" per gli album preferiti (11/12), tutto l'album in coda
 * o in una playlist, archiviazione (compito 11).
 */
@Composable
private fun AzioniAlbum(p: PaginaAlbum) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
    val preferito by app.libreria.albumPreferito(p.album.id).collectAsState(initial = false)
    // Una riga di azioni uguale in album, playlist e raccolte: cuore, Casuale, Scarica, In coda, In una playlist.
    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        TastoIcona(if (preferito) Icone.cuorePieno else Icone.cuore, if (preferito) "Togli dagli album preferiti" else "Aggiungi agli album preferiti",
            colore = if (preferito) tema.colori.accento2 else tema.colori.testo) { app.libreria.cambiaAlbumPreferito(p.album, !preferito) }
        // Fissa in cima (11/12): solo un album preferito sta nella Libreria, e quindi si può fissare.
        if (preferito) {
            val fissate by it.fonoteca.ui.libreria.fissateLette()
            val fissa = it.fonoteca.ui.libreria.azioneFissa()
            val chiave = it.fonoteca.ui.libreria.chiaveFissataAlbum(p.album.id)
            val fissato = fissate.orEmpty().any { f -> f.chiave == chiave }
            TastoIcona(if (fissato) Icone.puntinaPiena else Icone.puntina, if (fissato) "Togli da in cima" else "Fissa in cima",
                colore = if (fissato) tema.colori.accento else tema.colori.testo, dimensione = 20.dp) { fissa(chiave, fissato, p.album.titolo) }
        }
        Pulsante("Casuale", icona = Icone.casuale) { r?.suona(p.brani.shuffled(), 0) }
        PulsanteScarica(p.brani, "Scarica")
        Pulsante("In coda", icona = Icone.coda) { r?.aggiungiInCoda(p.brani) }
        Pulsante("In una playlist", icona = Icone.aggiungi) { azioni.aggiungiAPlaylist(p.brani) }
    }
}

/**
 * Quanti brani di questo album (o playlist) sono scaricati, mentre si scaricano e dopo (piano del 26/11, punto 9):
 * "Scarico… 12 di 17", "in attesa del Wi-Fi", oppure i mancanti con "Riprova i mancanti". Non compare finché non si
 * è chiesto di scaricare almeno un brano della lista. Dove non ci sono scaricamenti (il PC) non compare mai.
 */
@Composable
fun AvanzamentoScaricamento(brani: List<Brano>) {
    val app = LocalServizi.current
    val scaricamenti = app.scaricamenti ?: return
    val tema = LocalTema.current
    val chiavi = remember(brani) { brani.map { it.chiave() }.distinct().take(900) }
    val voci by remember(chiavi) { app.db.catalogo().vociAttive(chiavi) }.collectAsState(initial = emptyList())
    val lavoro by remember { scaricamenti.stato() }.collectAsState(initial = it.fonoteca.archivio.StatoLavoro.FERMO)
    val soloWifi by app.preferenze.soloWifi.collectAsState(initial = false)
    if (voci.isEmpty()) return
    val fatti = voci.count { it.file != null }
    val totale = voci.size
    val mancanti = totale - fatti
    val mb = voci.sumOf { it.byte } / 1_000_000.0
    val testo = when {
        mancanti == 0 -> if (totale == chiavi.size) "Tutto scaricato: ${conNumero(totale, "brano", "brani")}, %.0f MB".format(mb)
            else "${if (totale == 1) "Scaricato" else "Scaricati"} ${conNumero(totale, "brano", "brani")} su ${chiavi.size}, %.0f MB".format(mb)
        lavoro == it.fonoteca.archivio.StatoLavoro.IN_CORSO -> "Scarico… $fatti di $totale"
        lavoro == it.fonoteca.archivio.StatoLavoro.IN_ATTESA && soloWifi -> "$fatti di $totale scaricati · in attesa del Wi-Fi"
        lavoro == it.fonoteca.archivio.StatoLavoro.IN_ATTESA -> "$fatti di $totale scaricati · in attesa della rete o del prossimo tentativo"
        else -> "$fatti di $totale scaricati · $mancanti non ancora"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(testo, style = tema.stileTesto(13.sp, FontWeight.Normal, if (mancanti == 0) tema.colori.accento else tema.colori.testoTenue), modifier = Modifier.weight(1f))
            // "Riprova" serve se il lavoro è fermo o aspetta il prossimo tentativo; non se aspetta solo il Wi-Fi.
            val aspettaWifi = soloWifi && lavoro == it.fonoteca.archivio.StatoLavoro.IN_ATTESA
            if (mancanti > 0 && lavoro != it.fonoteca.archivio.StatoLavoro.IN_CORSO && !aspettaWifi)
                it.fonoteca.ui.player.AzioneTesto("Riprova i mancanti") { scaricamenti.riprovaMancanti() }
        }
        if (mancanti > 0) Box(Modifier.padding(top = 2.dp, bottom = 6.dp).fillMaxWidth().height(3.dp).background(tema.colori.bordo)) {
            Box(Modifier.fillMaxWidth(fatti.toFloat() / totale).fillMaxHeight().background(tema.pennelloMateriale()))
        }
    }
}

/**
 * Scarica tutti i brani insieme (album, playlist, preferiti; 26/11, richiesta di Claudio): ognuno riceve subito il suo
 * numero FNT e si scaricano in sottofondo, tre alla volta, anche ad app chiusa. Si ascoltano poi senza rete. Dove non
 * ci sono scaricamenti (il PC) il pulsante non compare.
 */
@Composable
fun PulsanteScarica(brani: List<Brano>, testo: String = "Scarica tutto") {
    val scaricamenti = LocalServizi.current.scaricamenti ?: return
    val avvisi = LocalAvvisi.current
    Pulsante(testo, icona = Icone.scarica) {
        if (brani.isNotEmpty()) {
            scaricamenti.archivia(brani)
            avvisi.avvisa("Scarico ${conNumero(brani.size, "brano", "brani")} in sottofondo")
        }
    }
}
