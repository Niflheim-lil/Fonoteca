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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import it.fonoteca.LocalServizi
import it.fonoteca.home.brano
import it.fonoteca.Registro
import it.fonoteca.sorgenti.*
import it.fonoteca.ui.LocalMisureElenco
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.Testata
import it.fonoteca.ui.FilaOrizzontale
import it.fonoteca.ui.elementiInColonne
import it.fonoteca.ui.manoDelPc
import it.fonoteca.ui.cartaDelPc
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    /** Sezioni già caricate per questa ricerca: la Generale viene dalla sola ricerca mista, le altre a richiesta. */
    val caricate: Set<SezioneRicerca> = emptySet(),
    val sezioneInCarico: SezioneRicerca? = null,
    val sezioneNonRiuscita: SezioneRicerca? = null,
    /** I brani che Genius trova con le parole dei testi, quando la ricerca è dubbia (11/12, [Rilevanza.ricercaDubbia]). */
    val dalTesto: List<Genius.BranoDalTesto> = emptyList(),
)

/**
 * La ricerca, leggera (piano del 26/11, punto 2): mentre si scrive, dopo una pausa, UNA richiesta a YouTube Music (la
 * ricerca mista), più la sezione Brani solo se in cima c'è un brano di cui serve l'album o se SoundCloud ha trovato
 * brani da confrontare (P1c, con in più tutti i brani dell'artista nominato); SoundCloud a parte. Le sezioni
 * Artisti, Album, Brani e Playlist si caricano quando le apri. Le ricerche degli ultimi 10 minuti si riusano senza
 * richiedere nulla; scrivendo altro, le richieste vecchie si annullano davvero.
 */
class CercaViewModel : ViewModel() {
    private val ytm = YouTubeMusic()
    private val sc = SoundCloud()
    private val _stato = MutableStateFlow(StatoCerca())
    val stato: StateFlow<StatoCerca> = _stato
    private var lavoro: Job? = null
    private var lavoroSezione: Job? = null
    /** La sezione Brani in arrivo e il testo per cui è stata chiesta (vedi [sezioneBrani]). */
    private var braniInArrivo: Pair<String, Deferred<RisultatiRicerca>>? = null

    /** Le ultime ricerche, per non richiederle tornando indietro con la cancellazione. */
    private class Ricordo(val stato: StatoCerca, val quando: Long)
    private val memoria = object : LinkedHashMap<String, Ricordo>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ricordo>?) = size > RICORDI
    }
    private fun chiave(t: String) = t.trim().lowercase()

    fun scrivi(t: String) {
        _stato.update { it.copy(testo = t) }
        lavoro?.cancel(); lavoroSezione?.cancel(); braniInArrivo?.second?.cancel()
        if (t.isBlank()) { _stato.update { StatoCerca(sezione = it.sezione, ordini = it.ordini) }; return }
        lavoro = viewModelScope.launch { delay(450); avvia(t) }
    }

    /** Tasto "cerca" o "Riprova": si chiede di nuovo a YouTube, senza usare la ricerca ricordata. */
    fun cercaSubito() {
        lavoro?.cancel(); lavoroSezione?.cancel(); braniInArrivo?.second?.cancel()
        val t = _stato.value.testo
        if (t.isNotBlank()) { memoria.remove(chiave(t)); lavoro = viewModelScope.launch { avvia(t) } }
    }
    /** Un brano trovato dal testo: lo si cerca su YouTube Music col suo titolo e l'artista, subito. */
    fun cercaDalTesto(b: Genius.BranoDalTesto) { scrivi("${b.titolo} ${b.artista}"); cercaSubito() }
    fun sezione(s: SezioneRicerca) { _stato.update { it.copy(sezione = s) }; caricaSezioneSeServe() }
    fun riprovaSezione() { _stato.update { it.copy(sezioneNonRiuscita = null) }; caricaSezioneSeServe() }
    fun cambiaOrdine(s: SezioneRicerca) = _stato.update { st ->
        val possibili = ordiniPer(s); val attuale = st.ordini[s] ?: Rilevanza.Ordine.RILEVANZA
        st.copy(ordini = st.ordini + (s to possibili[(possibili.indexOf(attuale) + 1) % possibili.size]))
    }

    private suspend fun avvia(t: String) {
        val link = Link.riconosci(t)
        if (link != null) {
            _stato.update { it.copy(inCorso = true, errore = null, link = link, braniLink = emptyList()) }
            apriLink(link); return
        }
        memoria[chiave(t)]?.takeIf { System.currentTimeMillis() - it.quando < DURATA_RICORDO_MS }?.let { m ->
            _stato.update { it.copy(inCorso = false, errore = null, link = null, braniLink = emptyList(), risultati = m.stato.risultati,
                generale = m.stato.generale, braniPrincipale = m.stato.braniPrincipale, caricate = m.stato.caricate, dalTesto = m.stato.dalTesto,
                sezioneInCarico = null, sezioneNonRiuscita = null) }
            caricaSezioneSeServe()
            return
        }
        _stato.update { it.copy(inCorso = true, errore = null, link = null, braniLink = emptyList(), caricate = emptySet(),
            sezioneInCarico = null, sezioneNonRiuscita = null, dalTesto = emptyList()) }
        try {
            var r = ytm.cercaMista(t)
            var caricate = emptySet<SezioneRicerca>()
            var g = Rilevanza.generale(r, t)
            // Un brano in cima: la scheda di YouTube Music non dice l'album, la sezione Brani sì (e serve comunque).
            if (Rilevanza.serveSezioneBrani(g)) {
                val conBrani = try { ytm.sezione(t, YouTubeMusic.Filtro.BRANI, r) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                if (conBrani != null) { r = conBrani; caricate = setOf(SezioneRicerca.BRANI); g = Rilevanza.generale(r, t) }
            }
            _stato.update { it.copy(inCorso = false, risultati = r, generale = g, braniPrincipale = emptyList(), caricate = caricate) }
            ricorda(t)
            it.fonoteca.aggiornamenti.Diagnostica.tuttoBene()
            caricaSezioneSeServe()
            // Legati a questa ricerca (si annullano se si scrive altro): SoundCloud e i brani dell'album o della
            // playlist principale.
            coroutineScope {
                // Una frase che nessun risultato contiene: forse sono parole del testo, e lo si chiede a Genius (11/12).
                if (Genius.disponibile && Rilevanza.ricercaDubbia(g, t)) launch {
                    val trovati = try { withContext(Dispatchers.IO) { Genius.cerca(t) } }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { Registro.w("Cerca", "Genius non ha risposto per \"$t\"", e); emptyList() }
                    _stato.update { st -> if (st.testo != t) st else st.copy(dalTesto = trovati) }
                    ricorda(t)
                }
                launch {
                    // Fino a 30 nella sezione Brani, i primi 5 nella Generale (patch 0.9).
                    val brani = runCatching { withContext(Dispatchers.IO) { sc.cercaBrani(r.correzione ?: t, QUANTI_SC) } }.getOrDefault(emptyList())
                    // P1c: col nome di un artista la ricerca mista porta pochi brani di YouTube Music, e quelli famosi
                    // (CENERE di Lazza) passerebbero per "solo su SoundCloud". Prima si aspettano la sezione Brani (la
                    // stessa della linguetta) e tutti i brani dell'artista nominato; intanto la sezione di SoundCloud
                    // non c'è, così compare una volta sola e già filtrata. Quello che non arriva non conta.
                    var dellArtista = emptyList<Brano>()
                    if (brani.isNotEmpty()) coroutineScope {
                        if (SezioneRicerca.BRANI !in _stato.value.caricate) launch {
                            try { sezioneBrani(t, r).await() }
                            catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Exception) { Registro.w("Cerca", "Brani di YouTube Music per SoundCloud non caricati", e) }
                        }
                        RilevanzaSoundCloud.artistaDaConfrontare(r, r.correzione ?: t)?.let { id -> launch {
                            dellArtista = try { withContext(Dispatchers.IO) { ytm.braniArtista(id) } }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) { Registro.w("Cerca", "Brani dell'artista $id non caricati", e); emptyList() }
                        } }
                    }
                    _stato.update { st -> if (st.testo == t) conSoundCloud(st, brani, dellArtista) else st }
                    ricorda(t)
                }
                g.daCaricare?.let { e ->
                    launch {
                        val brani = runCatching { withContext(Dispatchers.IO) {
                            when (e) { is Elemento.DiAlbum -> ytm.braniAlbum(e.album); is Elemento.DiPlaylist -> ytm.braniPlaylist(e.playlist.id); else -> emptyList() }
                        } }.getOrDefault(emptyList())
                        _stato.update { st -> if (st.testo != t) st else st.copy(braniPrincipale = brani) }
                        ricorda(t)
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Registro.w("Cerca", "Ricerca \"$t\" non riuscita", e)
            it.fonoteca.aggiornamenti.Diagnostica.errore()
            _stato.update { it.copy(inCorso = false, errore = if (Vigile.eRifiuto(e))
                "YouTube Music ha ricevuto troppe richieste da questa rete e per qualche minuto non risponde. Riprova più tardi."
                else "Ricerca non riuscita. Controlla la connessione e riprova.") }
        }
    }

    /** Se la sezione aperta non è ancora caricata per questa ricerca, la si chiede (una richiesta). */
    private fun caricaSezioneSeServe() {
        val st = _stato.value
        val sez = st.sezione
        val filtro = filtroDi(sez) ?: return
        val r = st.risultati ?: return
        if (st.link != null || sez in st.caricate || st.sezioneInCarico == sez || st.sezioneNonRiuscita == sez) return
        val t = st.testo
        lavoroSezione?.cancel()
        _stato.update { it.copy(sezioneInCarico = sez) }
        lavoroSezione = viewModelScope.launch {
            val nuovo = try { if (sez == SezioneRicerca.BRANI) sezioneBrani(t, r).await() else ytm.sezione(t, filtro, r) }
                catch (e: kotlinx.coroutines.CancellationException) {
                    _stato.update { if (it.sezioneInCarico == sez) it.copy(sezioneInCarico = null) else it }
                    throw e
                } catch (e: Exception) { Registro.w("Cerca", "Sezione ${sez.nome} non caricata", e); null }
            if (nuovo == null) _stato.update { s2 -> if (s2.testo != t) s2 else s2.copy(sezioneInCarico = null, sezioneNonRiuscita = sez) }
            else aggiungiSezione(t, sez, nuovo)
        }
    }

    /**
     * La sezione Brani di YouTube Music per [t], con una richiesta sola anche se la chiedono sia la linguetta Brani sia
     * il filtro "Solo su SoundCloud" (P1c): chi arriva mentre è in corso aspetta la stessa. Cambiare linguetta non la
     * annulla (il filtro la aspetta ancora); scrivere altro sì. Arrivata, entra subito nei risultati.
     */
    private fun sezioneBrani(t: String, r: RisultatiRicerca): Deferred<RisultatiRicerca> =
        braniInArrivo?.takeIf { it.first == t && it.second.isActive }?.second
            ?: viewModelScope.async { ytm.sezione(t, YouTubeMusic.Filtro.BRANI, r).also { aggiungiSezione(t, SezioneRicerca.BRANI, it) } }
                .also { braniInArrivo = t to it }

    private fun aggiungiSezione(t: String, sez: SezioneRicerca, nuovo: RisultatiRicerca) {
        val filtro = filtroDi(sez) ?: return
        _stato.update { s2 ->
            if (s2.testo != t) s2
            else (s2.risultati?.let { conRisultati(s2, conSezione(it, nuovo, filtro)) } ?: s2)
                .copy(caricate = s2.caricate + sez, sezioneInCarico = s2.sezioneInCarico.takeUnless { it == sez })
        }
        ricorda(t)
    }

    private fun ricorda(t: String) {
        val st = _stato.value
        if (st.testo == t && st.risultati != null && st.errore == null)
            memoria[chiave(t)] = Ricordo(st, memoria[chiave(t)]?.quando ?: System.currentTimeMillis())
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
        private const val RICORDI = 20
        private const val DURATA_RICORDO_MS = 10 * 60_000L
        private const val QUANTI_SC = 30
        private const val QUANTI_SC_GENERALE = 5

        fun filtroDi(s: SezioneRicerca) = when (s) {
            SezioneRicerca.ARTISTI -> YouTubeMusic.Filtro.ARTISTI
            SezioneRicerca.ALBUM -> YouTubeMusic.Filtro.ALBUM
            SezioneRicerca.BRANI -> YouTubeMusic.Filtro.BRANI
            SezioneRicerca.PLAYLIST -> YouTubeMusic.Filtro.PLAYLIST
            SezioneRicerca.GENERALE -> null
        }

        /**
         * Risultati cresciuti dopo la Generale (SoundCloud o una sezione di YouTube Music arrivati dopo, in qualunque
         * ordine): i brani "Solo su SoundCloud" della Generale si rifanno, così un brano che YouTube Music ha non compare.
         */
        fun conRisultati(st: StatoCerca, r: RisultatiRicerca) =
            st.copy(risultati = r, generale = st.generale?.copy(soundcloud = RilevanzaSoundCloud.soloSuSoundCloud(r).take(QUANTI_SC_GENERALE)))

        /** I brani di SoundCloud arrivati, filtrati con tutto quello che YouTube Music ha dato finora e con [dellArtista]. */
        fun conSoundCloud(st: StatoCerca, soundcloud: List<Brano>, dellArtista: List<Brano> = emptyList()) =
            st.risultati?.let { conRisultati(st, it.copy(soundcloud = soundcloud, braniArtista = dellArtista)) } ?: st

        /** Prende da [nuovo] solo la sezione [f], lasciando il resto di [base] (es. SoundCloud arrivato nel frattempo). */
        fun conSezione(base: RisultatiRicerca, nuovo: RisultatiRicerca, f: YouTubeMusic.Filtro) = when (f) {
            YouTubeMusic.Filtro.BRANI -> base.copy(brani = nuovo.brani)
            YouTubeMusic.Filtro.ALBUM -> base.copy(album = nuovo.album)
            YouTubeMusic.Filtro.ARTISTI -> base.copy(artisti = nuovo.artisti)
            YouTubeMusic.Filtro.PLAYLIST -> base.copy(playlist = nuovo.playlist)
        }

        fun ordiniPer(s: SezioneRicerca) = when (s) {
            SezioneRicerca.ARTISTI -> listOf(Rilevanza.Ordine.RILEVANZA, Rilevanza.Ordine.TITOLO)
            SezioneRicerca.ALBUM -> listOf(Rilevanza.Ordine.RILEVANZA, Rilevanza.Ordine.RECENTI, Rilevanza.Ordine.TITOLO, Rilevanza.Ordine.ARTISTA)
            SezioneRicerca.BRANI -> listOf(Rilevanza.Ordine.RILEVANZA, Rilevanza.Ordine.TITOLO, Rilevanza.Ordine.ARTISTA, Rilevanza.Ordine.DURATA)
            SezioneRicerca.PLAYLIST -> listOf(Rilevanza.Ordine.RILEVANZA, Rilevanza.Ordine.TITOLO, Rilevanza.Ordine.ARTISTA)
            SezioneRicerca.GENERALE -> listOf(Rilevanza.Ordine.RILEVANZA)
        }
    }
}

/**
 * Il ViewModel si crea con il costruttore esplicito: sul PC non c'e' una regola ProGuard che protegga quello per riflessione.
 * [fuoco] porta il cursore nella barra di ricerca da fuori (Ctrl+K sul PC); il telefono non lo passa. Con [campo] falso
 * il campo non c'è: sul PC sta nella barra in alto della finestra ([CampoRicerca], lo stesso ViewModel; fase 7, 11/12).
 */
@Composable
fun SchermataCerca(apriAspetto: () -> Unit, vm: CercaViewModel = viewModel { CercaViewModel() }, fuoco: FocusRequester? = null, campo: Boolean = true) {
    val tema = LocalTema.current
    val s by vm.stato.collectAsStateWithLifecycle()
    suonaInit()

    Column(Modifier.fillMaxSize()) {
        Testata(Scheda.CERCA, apriAspetto)
        if (campo) CampoRicerca(fuoco, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(52.dp), vm = vm)
        when {
            s.testo.isBlank() -> RicercaVuota()
            s.link != null -> RisultatiLink(s)
            s.errore != null -> Column(Modifier.padding(16.dp)) {
                Text(s.errore!!, style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
                Text("Riprova", style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.accento),
                    modifier = Modifier.padding(top = 4.dp).clickable(role = Role.Button) { vm.cercaSubito() }.padding(vertical = 12.dp))
            }
            s.risultati == null -> Text("Cerco…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(16.dp))
            else -> {
                SelettoreSezioni(SezioneRicerca.entries, s.sezione, { it.nome }, scegli = vm::sezione)
                if (s.sezione == SezioneRicerca.GENERALE) Generale(s, vm::cercaDalTesto) else Sezione(s, vm)
            }
        }
    }
}

/**
 * Il campo della ricerca: la lente, il testo e la X che lo svuota. Lo usano la scheda Cerca e, sul PC, la barra in alto
 * della finestra; scrivere qui scrive nel ViewModel [vm] della finestra. [allaScrittura] avvisa chi lo ospita (la barra
 * in alto porta in vista la scheda Cerca). Invio cerca subito.
 */
/** Svuota il campo della ricerca quando [svuota] diventa vero (sul PC tornando alla Home, come Spotify: Claudio, 11/12). */
@Composable
fun SvuotaRicercaQuando(svuota: Boolean, vm: CercaViewModel = viewModel { CercaViewModel() }) {
    LaunchedEffect(svuota) { if (svuota && vm.stato.value.testo.isNotEmpty()) vm.scrivi("") }
}

@Composable
fun CampoRicerca(fuoco: FocusRequester?, modifier: Modifier, testoGuida: String = "Artisti, brani, album o un link",
                 dimensione: androidx.compose.ui.unit.TextUnit = 17.sp, allaScrittura: () -> Unit = {},
                 vm: CercaViewModel = viewModel { CercaViewModel() }) {
    val tema = LocalTema.current
    val s by vm.stato.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    Pannello(modifier) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icone.cerca, null, Modifier.size(20.dp), tint = tema.colori.testoTenue)
            Spacer(Modifier.width(12.dp))
            BasicTextField(
                value = s.testo, onValueChange = { vm.scrivi(it); allaScrittura() }, singleLine = true,
                textStyle = tema.stileTesto(dimensione), cursorBrush = SolidColor(tema.colori.accento),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.cercaSubito(); allaScrittura(); focus.clearFocus() }),
                modifier = Modifier.weight(1f).then(if (fuoco != null) Modifier.focusRequester(fuoco) else Modifier),
                decorationBox = { c ->
                    if (s.testo.isEmpty()) Text(testoGuida, style = tema.stileTesto(dimensione, colore = tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    c()
                },
            )
            if (s.testo.isNotEmpty()) TastoIcona(Icone.chiudi, "Cancella", colore = tema.colori.testoTenue, dimensione = 18.dp) { vm.scrivi("") }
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
        val importatore = LocalServizi.current.importatoreSpotify
        var importata by remember(l) { mutableStateOf(false) }
        Column(Modifier.padding(vertical = 4.dp)) {
            s.spotifyNome?.let { Text(it, style = tema.stileTitolo(22.sp)) }
            Text(
                if (l.tipo == "track") "Trovato su YouTube Music:" else "${if (s.braniLink.size == 1) "Trovato" else "Trovati"} su YouTube Music ${s.braniLink.size} " +
                    (if (s.spotifyTotale == 1) "brano su 1." else "dei primi ${minOf(25, s.spotifyTotale)} brani (su ${s.spotifyTotale})."),
                style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue),
            )
            // Senza importatore (il PC) il tasto non compare; sul telefono c'è sempre.
            if (l.tipo != "track" && importatore != null) {
                if (importata) Text("Importazione avviata: la playlist compare in Libreria, tra le Seguite.", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.accento), modifier = Modifier.padding(vertical = 10.dp))
                else it.fonoteca.ui.player.AzioneTesto("Importa tutta come playlist") { importatore.daLink(l.tipo, l.id); importata = true }
            }
        }
    }
    if (s.braniLink.isEmpty()) item { Text("Nessun brano trovato su YouTube Music.", style = LocalTema.current.let { it.stileTesto(14.sp, colore = it.colori.testoTenue) }) }
    else items(s.braniLink, key = { "s" + it.id }) { b -> RigaElemento(Elemento.DiBrano(b)) { suona(s.braniLink, b) } }
}

@Composable
private fun Generale(s: StatoCerca, cercaDalTesto: (Genius.BranoDalTesto) -> Unit) {
    val tema = LocalTema.current
    val g = s.generale ?: return
    // Toccando un brano trovato parte solo lui e poi la radio (suonaTrovato); i brani di un album o di una playlist
    // aperti qui restano invece in coda nel loro ordine.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        if (g.ricercaUsata != s.testo && s.risultati?.correzione != null) item {
            Text("Risultati per «${g.ricercaUsata}»", style = tema.stileTesto(13.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(vertical = 6.dp))
        }
        if (s.dalTesto.isNotEmpty()) {
            item(key = "tdt") { IntestazioneSezione("Dalle parole del testo") }
            items(s.dalTesto, key = { "dt" + it.titolo + "|" + it.artista }) { b -> RigaDalTesto(b) { cercaDalTesto(b) } }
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
                FilaOrizzontale { fila -> LazyRow(state = fila, horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(gruppo.elementi, key = { it.chiave }) { CartaAlbum((it as Elemento.DiAlbum).album) } } }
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
            item(key = "tsc") { IntestazioneSezione("Solo su SoundCloud") }
            items(g.soundcloud, key = { "sc" + it.id }) { b -> RigaElemento(Elemento.DiBrano(b), etichetta = "SOUNDCLOUD") { suonaTrovato(b, g.soundcloud) } }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

/** Un brano che Genius ha trovato dal testo: toccandolo lo si cerca su YouTube Music (titolo e artista). */
@Composable
private fun RigaDalTesto(b: Genius.BranoDalTesto, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val misure = LocalMisureElenco.current
    Row(Modifier.fillMaxWidth().height(misure.altezzaRiga).clickable(onClickLabel = "Cerca ${b.titolo}", onClick = alTocco).manoDelPc(),
        verticalAlignment = Alignment.CenterVertically) {
        Copertina(b.copertina, misure.copertinaRiga)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(b.titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("TESTO", style = tema.stileEtichetta(9.sp, tema.colori.accento), modifier = Modifier.padding(end = 6.dp))
                Text(b.artista, style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icone.cerca, contentDescription = null, tint = tema.colori.testoTenue, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Sezione(s: StatoCerca, vm: CercaViewModel) {
    val tema = LocalTema.current
    val r = s.risultati ?: return
    if (s.sezione !in s.caricate) {
        Column(Modifier.padding(16.dp)) {
            if (s.sezioneNonRiuscita == s.sezione) {
                Text("Non riesco a caricare la sezione ${s.sezione.nome}.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
                Text("Riprova", style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.accento),
                    modifier = Modifier.padding(top = 4.dp).clickable(role = Role.Button) { vm.riprovaSezione() }.padding(vertical = 12.dp))
            } else Text("Cerco ${s.sezione.nome.lowercase()}…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
        }
        return
    }
    val ordine = s.ordini[s.sezione] ?: Rilevanza.Ordine.RILEVANZA
    val principaleArtista = (s.generale?.principale as? Elemento.DiArtista)?.artista
    val q = s.generale?.ricercaUsata ?: s.testo
    val elementi: List<Elemento> = when (s.sezione) {
        SezioneRicerca.ARTISTI -> Rilevanza.ordinaArtisti(Rilevanza.artisti(r.artisti, q), ordine).map(Elemento::DiArtista)
        SezioneRicerca.ALBUM -> Rilevanza.ordinaAlbum(Rilevanza.album(r.album, q, principaleArtista), ordine).map(Elemento::DiAlbum)
        SezioneRicerca.BRANI -> Rilevanza.ordinaBrani(Rilevanza.brani(r.brani, q, principaleArtista), ordine).map { Elemento.DiBrano(it) }
        SezioneRicerca.PLAYLIST -> Rilevanza.ordinaPlaylist(Rilevanza.playlist(r.playlist, q), ordine).map(Elemento::DiPlaylist)
        SezioneRicerca.GENERALE -> emptyList()
    }
    // Sotto i brani di YouTube Music, solo quelli di SoundCloud che YouTube Music non ha (P1b); nessuno, nessuna intestazione.
    val soloSc = remember(r, s.sezione) { if (s.sezione == SezioneRicerca.BRANI) RilevanzaSoundCloud.soloSuSoundCloud(r) else emptyList() }
    val colonne = LocalMisureElenco.current.colonne
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().height(40.dp).clickable(role = Role.Button, onClickLabel = "Cambia ordinamento") { vm.cambiaOrdine(s.sezione) },
                verticalAlignment = Alignment.CenterVertically) {
                Text("${elementi.size + soloSc.size} risultati", style = tema.stileTesto(13.sp, colore = tema.colori.testoTenue), modifier = Modifier.weight(1f))
                Text(ordine.nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold, tema.colori.testo))
                Icon(Icone.giu, null, Modifier.padding(start = 4.dp).size(14.dp), tint = tema.colori.testoTenue)
            }
        }
        if (elementi.isEmpty() && soloSc.isEmpty()) item { Text("Nessun risultato in questa sezione.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue)) }
        // Artisti, album e playlist si affiancano in più colonne dove c'è spazio; i brani restano righe intere.
        elementiInColonne(elementi, if (s.sezione == SezioneRicerca.BRANI) 1 else colonne, { it.chiave }) { e ->
            RigaElemento(e) { (e as? Elemento.DiBrano)?.let { suonaTrovato(it.brano) } }
        }
        if (soloSc.isNotEmpty()) {
            item(key = "tsc") { IntestazioneSezione("Solo su SoundCloud") }
            items(soloSc, key = { "sc" + it.id }) { b -> RigaElemento(Elemento.DiBrano(b), etichetta = "SOUNDCLOUD") { suonaTrovato(b, soloSc) } }
        }
    }
}

/**
 * Il risultato principale in grande: copertina, tipo, nome, dettagli, tasto play. Sul PC, quando è un brano, ha i gesti
 * di una riga (11/12, richiesta di Claudio): tasto destro per il menu, doppio clic suona, si trascina sulla Coda.
 */
@Composable
private fun SchedaPrincipale(e: Elemento, alPlay: () -> Unit) {
    val tema = LocalTema.current
    val nav = it.fonoteca.ui.pagine.LocalNavigazione.current
    val gesti = it.fonoteca.ui.LocalGestiScrivania.current
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
    val mouse = if (gesti != null && e is Elemento.DiBrano) gesti.riga(e.brano, alPlay, { azioni.apriMenu(e.brano) }, null, true).modificatore else Modifier
    Pannello(Modifier.fillMaxWidth().padding(vertical = 8.dp).then(mouse).clickable(enabled = e !is Elemento.DiBrano) { nav.apri(destinazione(e)) }
        .then(if (e !is Elemento.DiBrano) Modifier.manoDelPc() else Modifier)) {
        // Scheda più bassa (piano estetico del 26/11): i risultati sotto si vedono subito.
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            when (e) {
                is Elemento.DiArtista -> CopertinaArtista(e.artista.copertina, 72.dp)
                else -> Copertina(copertinaDi(e), 72.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(tipoDi(e).uppercase(), style = tema.stileEtichetta(10.sp, tema.colori.testoTenue))
                Text(e.nome, style = tema.stileTitolo(20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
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
    val lato = LocalMisureElenco.current.cartaAlbum
    Column(Modifier.width(lato).cartaDelPc().clickable(onClickLabel = "Apri ${a.titolo}") { nav.apri(it.fonoteca.ui.pagine.Destinazione.DiAlbum(a.id, a)) }.manoDelPc()) {
        Copertina(a.copertina, lato)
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
    val misure = LocalMisureElenco.current
    when (e) {
        is Elemento.DiBrano -> RigaBrano(null, e.brano.titolo, dettagliDi(e), e.brano.durataSecondi, e.brano.copertina,
            etichetta = etichetta ?: if (e.video) "VIDEO" else if (conTipo) "BRANO" else null, brano = e.brano, alTocco = alTocco)
        else -> Row(Modifier.fillMaxWidth().height(misure.altezzaRiga).clickable(onClickLabel = "Apri ${e.nome}") { nav.apri(destinazione(e)) }.manoDelPc(), verticalAlignment = Alignment.CenterVertically) {
            if (e is Elemento.DiArtista) CopertinaArtista(e.artista.copertina, misure.copertinaRiga) else Copertina(copertinaDi(e), misure.copertinaRiga)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.nome, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (conTipo) Text(tipoDi(e).uppercase(), style = tema.stileEtichetta(9.sp, tema.colori.testoTenue), modifier = Modifier.padding(end = 6.dp))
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

/**
 * La ricerca col campo vuoto (11/12, Claudio): i brani ascoltati di recente, ognuno una volta, per ritrovarli senza
 * scrivere. Un clic fa partire il brano e poi la radio, come un brano trovato; sul PC hanno il tasto destro come ogni
 * riga. Senza ascolti, la spiegazione di prima.
 */
@Composable
private fun RicercaVuota() {
    val app = LocalServizi.current
    val letti by remember(app) { app.db.ascolti().recenti(RECENTI_IN_RICERCA) }.collectAsState(initial = null)
    val recenti = letti ?: return
    if (recenti.isEmpty()) {
        StatoVuoto("Cerca la tua musica", "YouTube Music e SoundCloud, senza pubblicità. Puoi anche incollare un link.", icona = Icone.cerca)
        return
    }
    val brani = remember(recenti) { recenti.map { it.brano() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item(key = "titolo") { IntestazioneSezione("Ascoltati di recente") }
        items(brani, key = { "rec" + it.fonte + it.id }) { b -> RigaElemento(Elemento.DiBrano(b)) { suonaTrovato(b) } }
    }
}

private const val RECENTI_IN_RICERCA = 30

/** Fa partire [scelto] e mette in coda gli altri brani della stessa lista, nell'ordine in cui si vedono. */
private var riproduzioneCorrente: it.fonoteca.player.Lettore? = null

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
    is Elemento.DiPlaylist -> it.fonoteca.ui.pagine.Destinazione.DiPlaylist(e.playlist.id, e.playlist.titolo, e.playlist.copertina, e.playlist.autore)
    is Elemento.DiBrano -> it.fonoteca.ui.pagine.Destinazione.DiAlbum(e.brano.albumId ?: "", null)
}
