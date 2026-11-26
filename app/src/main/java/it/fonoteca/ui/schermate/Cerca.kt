package it.fonoteca.ui.schermate

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import it.fonoteca.sorgenti.*
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.Testata
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

enum class SezioneRicerca(val nome: String) { GENERALE("Generale"), ARTISTI("Artisti"), ALBUM("Album"), BRANI("Brani"), PLAYLIST("Playlist") }

data class StatoCerca(
    val testo: String = "",
    val inCorso: Boolean = false,
    val errore: String? = null,
    val risultati: RisultatiRicerca? = null,
    val generale: Rilevanza.Generale? = null,
    /** Brani dell'album o della playlist che è il risultato principale (caricati a parte). */
    val braniPrincipale: List<Brano> = emptyList(),
    val link: Collegamento? = null,
    val braniLink: List<Brano> = emptyList(),
    /** Link di Spotify (compito 21): nome della playlist o dell'album e quanti brani ha. */
    val spotifyNome: String? = null,
    val spotifyTotale: Int = 0,
    val sezione: SezioneRicerca = SezioneRicerca.GENERALE,
    val ordini: Map<SezioneRicerca, Rilevanza.Ordine> = emptyMap(),
)

/** La ricerca: cinque chiamate a YouTube Music in parallelo, SoundCloud a parte, mentre si scrive (con una pausa). */
class CercaViewModel : ViewModel() {
    private val ytm = YouTubeMusic()
    private val sc = SoundCloud()
    private val _stato = MutableStateFlow(StatoCerca())
    val stato: StateFlow<StatoCerca> = _stato
    private var lavoro: Job? = null

    fun scrivi(t: String) {
        _stato.update { it.copy(testo = t) }
        lavoro?.cancel()
        if (t.isBlank()) { _stato.update { StatoCerca(sezione = it.sezione, ordini = it.ordini) }; return }
        lavoro = viewModelScope.launch { delay(450); avvia(t) }
    }

    fun cercaSubito() { lavoro?.cancel(); val t = _stato.value.testo; if (t.isNotBlank()) lavoro = viewModelScope.launch { avvia(t) } }
    fun sezione(s: SezioneRicerca) = _stato.update { it.copy(sezione = s) }
    fun cambiaOrdine(s: SezioneRicerca) = _stato.update { st ->
        val possibili = ordiniPer(s); val attuale = st.ordini[s] ?: Rilevanza.Ordine.RILEVANZA
        st.copy(ordini = st.ordini + (s to possibili[(possibili.indexOf(attuale) + 1) % possibili.size]))
    }

    private suspend fun avvia(t: String) {
        val link = Link.riconosci(t)
        _stato.update { it.copy(inCorso = true, errore = null, link = link, braniLink = emptyList()) }
        if (link != null) { apriLink(link); return }
        try {
            val r = ytm.cercaTutto(t)
            val g = Rilevanza.generale(r, t)
            _stato.update { it.copy(inCorso = false, risultati = r, generale = g, braniPrincipale = emptyList()) }
            it.fonoteca.aggiornamenti.Diagnostica.tuttoBene()
            // In parallelo: SoundCloud e i brani dell'album o della playlist principale.
            viewModelScope.launch {
                val brani = runCatching { withContext(Dispatchers.IO) { sc.cercaBrani(r.correzione ?: t, 8) } }.getOrDefault(emptyList())
                _stato.update { st -> if (st.testo != t) st else st.copy(risultati = st.risultati?.copy(soundcloud = brani), generale = st.generale?.copy(soundcloud = brani.take(3))) }
            }
            g.daCaricare?.let { e ->
                viewModelScope.launch {
                    val brani = runCatching { withContext(Dispatchers.IO) {
                        when (e) { is Elemento.DiAlbum -> ytm.braniAlbum(e.album); is Elemento.DiPlaylist -> ytm.braniPlaylist(e.playlist.id); else -> emptyList() }
                    } }.getOrDefault(emptyList())
                    _stato.update { st -> if (st.testo != t) st else st.copy(braniPrincipale = brani) }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Cerca", "Ricerca \"$t\" non riuscita", e)
            it.fonoteca.aggiornamenti.Diagnostica.errore()
            val bloccata = generateSequence<Throwable>(e) { it.cause }.any { it.message?.let { m -> "risposto 403" in m || "risposto 429" in m } == true }
            _stato.update { it.copy(inCorso = false, errore = if (bloccata)
                "YouTube Music ha ricevuto troppe richieste da questa rete e per qualche minuto non risponde. Riprova più tardi."
                else "Ricerca non riuscita. Controlla la connessione e riprova.") }
        }
    }

    private suspend fun apriLink(c: Collegamento) {
        val brani = runCatching {
            withContext(Dispatchers.IO) {
                when (c) {
                    is Collegamento.BranoYouTube, is Collegamento.SoundCloud -> listOfNotNull(Flussi.branoDaLink(c))
                    is Collegamento.AlbumYouTube -> ytm.braniAlbum(Album(c.browseId, "", null, null, null))
                    is Collegamento.PlaylistYouTube -> ytm.braniPlaylist(c.id)
                    is Collegamento.Spotify -> spotify(c)
                    else -> emptyList()
                }
            }
        }
        _stato.update { it.copy(inCorso = false, braniLink = brani.getOrDefault(emptyList()),
            errore = if (brani.isFailure) "Non riesco ad aprire il link. Controlla la connessione e riprova." else null) }
    }

    /**
     * Link di Spotify: si leggono titolo e artisti dalla pagina embed e si cercano su YouTube Music i primi 25 brani,
     * 5 alla volta. La playlist intera (fino a 100 brani, limite di Spotify) si importa in sottofondo con il tasto.
     */
    private suspend fun spotify(c: Collegamento.Spotify): List<Brano> {
        if (c.tipo == "artist") return emptyList()
        val contenuto = it.fonoteca.sorgenti.spotify.Embed.leggi(c.tipo, c.id)
        _stato.update { it.copy(spotifyNome = contenuto.nome, spotifyTotale = contenuto.brani.size) }
        val insieme = kotlinx.coroutines.sync.Semaphore(5)
        return kotlinx.coroutines.coroutineScope {
            contenuto.brani.take(25).map { s ->
                async { insieme.withPermit { runCatching { it.fonoteca.sorgenti.spotify.Abbinatore.scegli(s, ytm.cercaBrani(it.fonoteca.sorgenti.spotify.Abbinatore.ricerca(s))) }.getOrNull() } }
            }.awaitAll().mapNotNull { it?.brano }.distinctBy { it.id }
        }
    }

    companion object {
        fun ordiniPer(s: SezioneRicerca) = when (s) {
            SezioneRicerca.ARTISTI -> listOf(Rilevanza.Ordine.RILEVANZA, Rilevanza.Ordine.TITOLO)
            SezioneRicerca.ALBUM -> listOf(Rilevanza.Ordine.RILEVANZA, Rilevanza.Ordine.RECENTI, Rilevanza.Ordine.TITOLO, Rilevanza.Ordine.ARTISTA)
            SezioneRicerca.BRANI -> listOf(Rilevanza.Ordine.RILEVANZA, Rilevanza.Ordine.TITOLO, Rilevanza.Ordine.ARTISTA, Rilevanza.Ordine.DURATA)
            SezioneRicerca.PLAYLIST -> listOf(Rilevanza.Ordine.RILEVANZA, Rilevanza.Ordine.TITOLO, Rilevanza.Ordine.ARTISTA)
            SezioneRicerca.GENERALE -> listOf(Rilevanza.Ordine.RILEVANZA)
        }
    }
}

@Composable
fun SchermataCerca(apriAspetto: () -> Unit, vm: CercaViewModel = viewModel()) {
    val tema = LocalTema.current
    val s by vm.stato.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    suonaInit()

    Column(Modifier.fillMaxSize()) {
        Testata(Scheda.CERCA, apriAspetto)
        Pannello(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(52.dp)) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icone.cerca, null, Modifier.size(20.dp), tint = tema.colori.testoTenue)
                Spacer(Modifier.width(12.dp))
                BasicTextField(
                    value = s.testo, onValueChange = vm::scrivi, singleLine = true,
                    textStyle = tema.stileTesto(17.sp), cursorBrush = SolidColor(tema.colori.accento),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.cercaSubito(); focus.clearFocus() }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { campo ->
                        if (s.testo.isEmpty()) Text("Artisti, brani, album o un link", style = tema.stileTesto(17.sp, colore = tema.colori.testoTenue))
                        campo()
                    },
                )
                if (s.testo.isNotEmpty()) TastoIcona(Icone.chiudi, "Cancella", colore = tema.colori.testoTenue, dimensione = 18.dp) { vm.scrivi("") }
            }
        }
        when {
            s.testo.isBlank() -> StatoVuoto("Cerca la tua musica", "YouTube Music e SoundCloud, senza pubblicità. Puoi anche incollare un link.")
            s.link != null -> RisultatiLink(s)
            s.errore != null -> Column(Modifier.padding(16.dp)) {
                Text(s.errore!!, style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
                Text("Riprova", style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.accento),
                    modifier = Modifier.padding(top = 4.dp).clickable(role = Role.Button) { vm.cercaSubito() }.padding(vertical = 12.dp))
            }
            s.risultati == null -> Text("Cerco…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(16.dp))
            else -> {
                SelettoreSezioni(SezioneRicerca.entries, s.sezione, { it.nome }, vm::sezione)
                if (s.sezione == SezioneRicerca.GENERALE) Generale(s) else Sezione(s, vm)
            }
        }
    }
}

@Composable
private fun RisultatiLink(s: StatoCerca) {
    val tema = LocalTema.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item {
            val cosa = when (val l = s.link) {
                is Collegamento.BranoYouTube -> "Brano da YouTube"
                is Collegamento.AlbumYouTube -> "Album da YouTube Music"
                is Collegamento.PlaylistYouTube -> "Playlist da YouTube"
                is Collegamento.SoundCloud -> if (l.set) "Playlist da SoundCloud" else "Brano da SoundCloud"
                is Collegamento.ArtistaYouTube -> "Artista da YouTube Music"
                is Collegamento.Spotify -> "Link di Spotify"
                null -> ""
            }
            IntestazioneSezione(cosa)
        }
        when {
            s.inCorso -> item { Text("Apro il link…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue)) }
            s.errore != null -> item { Text(s.errore, style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue)) }
            s.link is Collegamento.Spotify -> spotifyLink(s, s.link)
            s.braniLink.isEmpty() -> item { Text("Questo tipo di link si apre con le pagine di artisti e playlist (in arrivo).", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue)) }
            else -> items(s.braniLink, key = { "l" + it.id }) { b -> RigaElemento(Elemento.DiBrano(b)) { suona(s.braniLink, b) } }
        }
    }
}

/** Link di Spotify: i brani già trovati su YouTube Music e, per playlist e album, il tasto per importarli tutti. */
private fun LazyListScope.spotifyLink(s: StatoCerca, l: Collegamento.Spotify) {
    if (l.tipo == "artist") {
        item { Text("I link di artisti di Spotify non si aprono: cerca il nome dell'artista.", style = LocalTema.current.let { it.stileTesto(14.sp, colore = it.colori.testoTenue) }) }
        return
    }
    item {
        val tema = LocalTema.current
        val ctx = androidx.compose.ui.platform.LocalContext.current
        var importata by remember(l) { mutableStateOf(false) }
        Column(Modifier.padding(vertical = 4.dp)) {
            s.spotifyNome?.let { Text(it, style = tema.stileTitolo(22.sp)) }
            Text(
                if (l.tipo == "track") "Trovato su YouTube Music:" else "Trovati su YouTube Music ${s.braniLink.size} dei primi ${minOf(25, s.spotifyTotale)} brani (su ${s.spotifyTotale}).",
                style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue),
            )
            if (l.tipo != "track") {
                if (importata) Text("Importazione avviata: la playlist compare in Libreria, tra le Seguite.", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.accento), modifier = Modifier.padding(vertical = 10.dp))
                else it.fonoteca.ui.player.AzioneTesto("Importa tutta come playlist") { it.fonoteca.importa.ImportaSpotify.daLink(ctx, l.tipo, l.id); importata = true }
            }
        }
    }
    if (s.braniLink.isEmpty()) item { Text("Nessun brano trovato su YouTube Music.", style = LocalTema.current.let { it.stileTesto(14.sp, colore = it.colori.testoTenue) }) }
    else items(s.braniLink, key = { "s" + it.id }) { b -> RigaElemento(Elemento.DiBrano(b)) { suona(s.braniLink, b) } }
}

@Composable
private fun Generale(s: StatoCerca) {
    val tema = LocalTema.current
    val g = s.generale ?: return
    // Toccando un brano trovato parte solo lui e poi la radio (suonaTrovato); i brani di un album o di una playlist
    // aperti qui restano invece in coda nel loro ordine.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        if (g.ricercaUsata != s.testo && s.risultati?.correzione != null) item {
            Text("Risultati per «${g.ricercaUsata}»", style = tema.stileTesto(13.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(vertical = 6.dp))
        }
        g.principale?.let { p -> item(key = "principale") { SchedaPrincipale(p) {
            when (p) {
                is Elemento.DiBrano -> suonaTrovato(p.brano, g.soundcloud)
                is Elemento.DiAlbum, is Elemento.DiPlaylist -> if (s.braniPrincipale.isNotEmpty()) suona(s.braniPrincipale, s.braniPrincipale.first())
                is Elemento.DiArtista -> g.collegati.firstOrNull { it.legame == Rilevanza.Legame.BRANI_ARTISTA }?.elementi
                    ?.filterIsInstance<Elemento.DiBrano>()?.map { it.brano }?.let { l -> if (l.isNotEmpty()) suona(l, l.first()) }
            }
        } } }
        g.collegati.forEach { gruppo ->
            item(key = "t" + gruppo.legame) { IntestazioneSezione(gruppo.legame.titolo) }
            if (gruppo.elementi.all { it is Elemento.DiAlbum } && gruppo.elementi.size > 1) item(key = "r" + gruppo.legame) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(gruppo.elementi, key = { it.chiave }) { CartaAlbum((it as Elemento.DiAlbum).album) } }
            } else items(gruppo.elementi, key = { gruppo.legame.name + it.chiave }) { e -> RigaElemento(e) { (e as? Elemento.DiBrano)?.let { suonaTrovato(it.brano, g.soundcloud) } } }
        }
        if (s.braniPrincipale.isNotEmpty()) {
            item(key = "tbp") { IntestazioneSezione(if (g.principale is Elemento.DiPlaylist) "Brani della playlist" else "Brani dell'album", destra = "${s.braniPrincipale.size}") }
            items(s.braniPrincipale.take(12), key = { "bp" + it.id }) { b -> RigaElemento(Elemento.DiBrano(b)) { suona(s.braniPrincipale, b) } }
        }
        if (g.resto.isNotEmpty()) {
            item(key = "tr") { IntestazioneSezione("Altri risultati") }
            items(g.resto, key = { "r" + it.chiave }) { e -> RigaElemento(e, conTipo = true) { (e as? Elemento.DiBrano)?.let { suonaTrovato(it.brano, g.soundcloud) } } }
        }
        if (g.soundcloud.isNotEmpty()) {
            item(key = "tsc") { IntestazioneSezione("Da SoundCloud") }
            items(g.soundcloud, key = { "sc" + it.id }) { b -> RigaElemento(Elemento.DiBrano(b), etichetta = "SOUNDCLOUD") { suonaTrovato(b, g.soundcloud) } }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun Sezione(s: StatoCerca, vm: CercaViewModel) {
    val tema = LocalTema.current
    val r = s.risultati ?: return
    val ordine = s.ordini[s.sezione] ?: Rilevanza.Ordine.RILEVANZA
    val principaleArtista = (s.generale?.principale as? Elemento.DiArtista)?.artista
    val q = s.generale?.ricercaUsata ?: s.testo
    val elementi: List<Elemento> = when (s.sezione) {
        SezioneRicerca.ARTISTI -> Rilevanza.ordinaArtisti(Rilevanza.artisti(r.artisti, q), ordine).map(Elemento::DiArtista)
        SezioneRicerca.ALBUM -> Rilevanza.ordinaAlbum(Rilevanza.album(r.album, q, principaleArtista), ordine).map(Elemento::DiAlbum)
        SezioneRicerca.BRANI -> Rilevanza.ordinaBrani(Rilevanza.brani(r.brani, q, principaleArtista), ordine).map { Elemento.DiBrano(it) } +
            r.soundcloud.map { Elemento.DiBrano(it) }
        SezioneRicerca.PLAYLIST -> Rilevanza.ordinaPlaylist(Rilevanza.playlist(r.playlist, q), ordine).map(Elemento::DiPlaylist)
        SezioneRicerca.GENERALE -> emptyList()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().height(40.dp).clickable(role = Role.Button, onClickLabel = "Cambia ordinamento") { vm.cambiaOrdine(s.sezione) },
                verticalAlignment = Alignment.CenterVertically) {
                Text("${elementi.size} risultati", style = tema.stileTesto(13.sp, colore = tema.colori.testoTenue), modifier = Modifier.weight(1f))
                Text("ORDINA  ", style = tema.stileEtichetta(10.sp))
                Text(ordine.nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold, tema.colori.accento))
            }
        }
        if (elementi.isEmpty()) item { Text("Nessun risultato in questa sezione.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue)) }
        val brani = elementi.filterIsInstance<Elemento.DiBrano>().map { it.brano }
        items(elementi, key = { it.chiave }) { e ->
            RigaElemento(e, etichetta = if (e is Elemento.DiBrano && e.brano.fonte == Fonte.SOUNDCLOUD) "SOUNDCLOUD" else null) {
                (e as? Elemento.DiBrano)?.let { suonaTrovato(it.brano, brani.filter { b -> b.fonte == Fonte.SOUNDCLOUD }) }
            }
        }
    }
}

/** Il risultato principale in grande: copertina, tipo, nome, dettagli, tasto play. */
@Composable
private fun SchedaPrincipale(e: Elemento, alPlay: () -> Unit) {
    val tema = LocalTema.current
    val nav = it.fonoteca.ui.pagine.LocalNavigazione.current
    Pannello(Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable(enabled = e !is Elemento.DiBrano) { nav.apri(destinazione(e)) }) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            when (e) {
                is Elemento.DiArtista -> CopertinaArtista(e.artista.copertina, 92.dp)
                else -> Copertina(copertinaDi(e), 92.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(tipoDi(e).uppercase(), style = tema.stileEtichetta(10.sp, tema.colori.accento))
                Text(e.nome, style = tema.stileTitolo(22.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(dettagliDi(e), style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TastoPlay(inRiproduzione = false, dimensione = 52.dp, alTocco = alPlay)
        }
    }
}

@Composable
private fun CartaAlbum(a: Album) {
    val tema = LocalTema.current
    val nav = it.fonoteca.ui.pagine.LocalNavigazione.current
    Column(Modifier.width(132.dp).clickable(onClickLabel = "Apri ${a.titolo}") { nav.apri(it.fonoteca.ui.pagine.Destinazione.DiAlbum(a.id, a)) }) {
        Copertina(a.copertina, 132.dp)
        Spacer(Modifier.height(6.dp))
        Text(a.titolo, style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(a.tipo, a.anno).joinToString(" · "), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
    }
}

/** Una riga per qualunque tipo di risultato. Con [conTipo] il tipo è scritto davanti ai dettagli (lista mista). */
@Composable
fun RigaElemento(e: Elemento, conTipo: Boolean = false, etichetta: String? = null, alTocco: (() -> Unit)? = null) {
    val tema = LocalTema.current
    val nav = it.fonoteca.ui.pagine.LocalNavigazione.current
    when (e) {
        is Elemento.DiBrano -> RigaBrano(null, e.brano.titolo, dettagliDi(e), e.brano.durataSecondi, e.brano.copertina,
            etichetta = etichetta ?: if (e.video) "VIDEO" else if (conTipo) "BRANO" else null, brano = e.brano, alTocco = alTocco)
        else -> Row(Modifier.fillMaxWidth().height(64.dp).clickable(onClickLabel = "Apri ${e.nome}") { nav.apri(destinazione(e)) }, verticalAlignment = Alignment.CenterVertically) {
            if (e is Elemento.DiArtista) CopertinaArtista(e.artista.copertina, 48.dp) else Copertina(copertinaDi(e), 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.nome, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (conTipo) Text(tipoDi(e).uppercase(), style = tema.stileEtichetta(9.sp, tema.colori.accento), modifier = Modifier.padding(end = 6.dp))
                    Text(dettagliDi(e), style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun tipoDi(e: Elemento) = when (e) {
    is Elemento.DiArtista -> "Artista"
    is Elemento.DiAlbum -> e.album.tipo ?: "Album"
    is Elemento.DiBrano -> if (e.video) "Video" else "Brano"
    is Elemento.DiPlaylist -> "Playlist"
}

private fun copertinaDi(e: Elemento) = when (e) {
    is Elemento.DiArtista -> e.artista.copertina
    is Elemento.DiAlbum -> e.album.copertina
    is Elemento.DiBrano -> e.brano.copertina
    is Elemento.DiPlaylist -> e.playlist.copertina
}

/** Sottotitolo: per i brani si scrive "album X" (così l'album di Salmo intitolato "Playlist" non confonde). */
private fun dettagliDi(e: Elemento) = when (e) {
    is Elemento.DiArtista -> e.artista.ascoltatori ?: "Artista"
    is Elemento.DiAlbum -> listOfNotNull(e.album.artista, e.album.anno).joinToString(" · ")
    is Elemento.DiBrano -> listOfNotNull(e.brano.artisti.joinToString(", ").ifEmpty { null }, e.brano.album?.let { "album $it" }).joinToString(" · ")
    is Elemento.DiPlaylist -> listOfNotNull(e.playlist.autore, e.playlist.visualizzazioni).joinToString(" · ")
}

/** Fa partire [scelto] e mette in coda gli altri brani della stessa lista, nell'ordine in cui si vedono. */
private var riproduzioneCorrente: it.fonoteca.player.Riproduzione? = null

@Composable
private fun suonaInit() { riproduzioneCorrente = it.fonoteca.player.LocalRiproduzione.current }

private fun suona(lista: List<Brano>, scelto: Brano) {
    val i = lista.indexOfFirst { it.id == scelto.id && it.fonte == scelto.fonte }
    riproduzioneCorrente?.suona(if (i >= 0) lista else listOf(scelto) + lista, if (i >= 0) i else 0)
}

/**
 * Un brano trovato con la ricerca (26/11, richiesta di Claudio): parte solo lui e poi continua la radio (stesso genere o
 * stesso artista, scelta nella Coda), invece degli altri risultati che sono spesso altre versioni dello stesso brano.
 * SoundCloud non ha la radio: lì restano in coda gli altri risultati di SoundCloud.
 */
private fun suonaTrovato(scelto: Brano, soundcloud: List<Brano> = emptyList()) {
    if (scelto.fonte == Fonte.SOUNDCLOUD) suona(soundcloud.ifEmpty { listOf(scelto) }, scelto)
    else riproduzioneCorrente?.suona(listOf(scelto))
}

fun destinazione(e: Elemento): it.fonoteca.ui.pagine.Destinazione = when (e) {
    is Elemento.DiAlbum -> it.fonoteca.ui.pagine.Destinazione.DiAlbum(e.album.id, e.album)
    is Elemento.DiArtista -> it.fonoteca.ui.pagine.Destinazione.DiArtista(e.artista.id, e.artista.nome)
    is Elemento.DiPlaylist -> it.fonoteca.ui.pagine.Destinazione.DiPlaylist(e.playlist.id, e.playlist.titolo)
    is Elemento.DiBrano -> it.fonoteca.ui.pagine.Destinazione.DiAlbum(e.brano.albumId ?: "", null)
}
