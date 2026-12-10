package it.fonoteca.ui.libreria

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.dati.brano
import it.fonoteca.dati.chiave
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.playlist.BranoCercabile
import it.fonoteca.playlist.ConsigliPlaylist
import it.fonoteca.playlist.RicercaPerPlaylist
import it.fonoteca.playlist.StatoRicercaPlaylist
import it.fonoteca.playlist.braniCheCorrispondono
import it.fonoteca.playlist.preparaPerCercare
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.LocalMisureElenco
import it.fonoteca.ui.manoDelPc
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.schermate.RigaBrano
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// S3 (richieste di Claudio): nella pagina di una playlist propria si cercano i brani da aggiungere senza uscire, e in
// fondo ci sono i brani consigliati per lei. Sul telefono la ricerca prende il posto della pagina; sul PC largo sta
// accanto ai brani della playlist.

/** Da questa larghezza la ricerca sta accanto ai brani della playlist (il PC largo); sotto prende tutta la pagina. */
internal val LARGHEZZA_RICERCA_ACCANTO: Dp = 860.dp

/** La larghezza della ricerca accanto ai brani. */
internal val LARGHEZZA_PANNELLO_RICERCA: Dp = 400.dp

/** Con la ricerca accanto, sotto questa larghezza la tabella dei brani perde la colonna Album (come sul PC). */
internal val LARGHEZZA_ALBUM_ACCANTO: Dp = 520.dp

/** Quanti preferiti si vedono fra i risultati, prima di quelli di YouTube Music. */
private const val QUANTI_PREFERITI = 10

/**
 * I brani della playlist ([elenco]) e, se [cercando], la [ricerca]: accanto a destra dove c'è posto (con true, la
 * ricerca in un pannello), altrimenti al posto dei brani. Il punto di scorrimento dei brani sta fuori, in chi chiama.
 */
@Composable
internal fun PlaylistConRicerca(cercando: Boolean, ricerca: @Composable (Modifier, Boolean) -> Unit, elenco: @Composable (Modifier) -> Unit) {
    // Sul PC la finestra che si stringe o si allarga oltre la soglia sposta la ricerca da un ramo all'altro: mobile, si
    // porta dietro testo, risultati e ricerca in corso invece di ripartire vuota.
    val ricercaViva by rememberUpdatedState(ricerca)
    val ricercaMobile = remember { movableContentOf { m: Modifier, accanto: Boolean -> ricercaViva(m, accanto) } }
    if (!cercando) { elenco(Modifier.fillMaxSize()); return }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth < LARGHEZZA_RICERCA_ACCANTO) ricercaMobile(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 4.dp), false)
        else {
            val misure = LocalMisureElenco.current
            val restante = maxWidth - LARGHEZZA_PANNELLO_RICERCA - 16.dp
            Row(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalMisureElenco provides misure.copy(colonnaAlbum = misure.colonnaAlbum && restante >= LARGHEZZA_ALBUM_ACCANTO)) {
                    elenco(Modifier.weight(1f).fillMaxHeight())
                }
                ricercaMobile(Modifier.width(LARGHEZZA_PANNELLO_RICERCA).fillMaxHeight().padding(top = 8.dp, end = 16.dp, bottom = 8.dp), true)
            }
        }
    }
}

/** La riga che apre la ricerca dei brani da aggiungere, sotto i comandi della playlist. */
@Composable
internal fun CampoAggiungiBrani(alTocco: () -> Unit) {
    val tema = LocalTema.current
    Pannello(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(44.dp)) {
        Row(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = "Aggiungi brani", onClick = alTocco).manoDelPc()
            .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icone.aggiungi, null, Modifier.size(18.dp), tint = tema.colori.accento)
            Spacer(Modifier.width(10.dp))
            Text("Cerca brani da aggiungere", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
        }
    }
}

/** Aggiunge [b] in fondo alla playlist e lo dice; un brano già presente non si ripete. */
@Composable
private fun rememberAggiungi(id: Long, nome: String): (Brano) -> Unit {
    val app = LocalServizi.current
    val avvisi = LocalAvvisi.current
    val ambito = rememberCoroutineScope()
    val nomeVivo by rememberUpdatedState(nome)
    return remember(id, app) {
        { b -> ambito.launch {
            val n = app.libreria.aggiungiAPlaylist(id, listOf(b))
            avvisi.avvisa(if (n == 0) "Già presente in «$nomeVivo»" else "Aggiunto a «$nomeVivo»")
        } }
    }
}

/**
 * La ricerca dei brani da aggiungere alla playlist [id]: i preferiti che corrispondono (subito, senza rete), poi YouTube
 * Music e i brani che solo SoundCloud ha, ognuno con "+"; quelli già nella playlist ([presenti], le chiavi) hanno il
 * segno di spunta. Con [incorniciata] (accanto ai brani, sul PC) sta in un pannello del tema.
 */
@Composable
internal fun PannelloAggiungiBrani(id: Long, nome: String, presenti: Set<String>, incorniciata: Boolean, chiudi: () -> Unit, modifier: Modifier = Modifier) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val focus = LocalFocusManager.current
    val ambito = rememberCoroutineScope()
    val ricerca = remember(app) { RicercaPerPlaylist(app.braniPerPlaylist, ambito) }
    val s by ricerca.stato.collectAsState()
    val preferiti by remember(app) { app.db.preferiti().brani() }.collectAsState(initial = emptyList())
    // Normalizzati una volta, fuori dal thread dell'interfaccia: a ogni carattere si normalizza solo il testo cercato.
    val cercabili by produceState(emptyList<BranoCercabile>(), preferiti) {
        value = withContext(Dispatchers.Default) { preparaPerCercare(preferiti.map { it.brano() }) }
    }
    val locali = remember(cercabili, s.testo) { braniCheCorrispondono(cercabili, s.testo, QUANTI_PREFERITI) }
    val giaVisti = remember(locali) { locali.mapTo(HashSet()) { it.chiave() } }
    val aggiungi = rememberAggiungi(id, nome)
    val campo = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { campo.requestFocus() } }

    val contenuto: @Composable (Modifier) -> Unit = { m -> Column(m) {
        Text("AGGIUNGI A ${nome.uppercase()}", style = tema.stileEtichetta(10.sp, tema.colori.accento), maxLines = 1)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Pannello(Modifier.weight(1f).height(48.dp)) {
                Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icone.cerca, null, Modifier.size(18.dp), tint = tema.colori.testoTenue)
                    Spacer(Modifier.width(10.dp))
                    BasicTextField(
                        value = s.testo, onValueChange = ricerca::scrivi, singleLine = true,
                        textStyle = tema.stileTesto(15.sp), cursorBrush = SolidColor(tema.colori.accento),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { ricerca.cercaSubito(); focus.clearFocus() }),
                        modifier = Modifier.weight(1f).focusRequester(campo),
                        decorationBox = { dentro ->
                            if (s.testo.isEmpty()) Text("Brani, artisti o album", style = tema.stileTesto(15.sp, colore = tema.colori.testoTenue), maxLines = 1)
                            dentro()
                        },
                    )
                    if (s.testo.isNotEmpty()) TastoIcona(Icone.chiudi, "Cancella", colore = tema.colori.testoTenue, dimensione = 16.dp) { ricerca.scrivi("") }
                }
            }
            AzioneTesto("Fine", alTocco = chiudi)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (s.testo.isBlank()) item {
                Text("Cerca su YouTube Music e SoundCloud, o fra i tuoi preferiti.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue),
                    modifier = Modifier.padding(vertical = 12.dp))
            }
            if (locali.isNotEmpty()) {
                item(key = "tp") { IntestazioneSezione("Dai tuoi preferiti", destra = "${locali.size}") }
                righe("p", locali, presenti, nome, aggiungi) { b -> r?.suona(listOf(b)) }
            }
            if (s.testo.isNotBlank()) risultatiInRete(s, giaVisti, presenti, nome, aggiungi, riprova = ricerca::cercaSubito) { b -> r?.suona(listOf(b)) }
        }
    } }

    // Righe semplici, mai in tabella: la ricerca è stretta anche sul PC.
    CompositionLocalProvider(LocalMisureElenco provides LocalMisureElenco.current.copy(tabella = false, colonne = 1)) {
        if (incorniciata) Pannello(modifier) { contenuto(Modifier.fillMaxSize().padding(start = 12.dp, top = 12.dp, end = 8.dp)) }
        else contenuto(modifier)
    }
}

/** I risultati di YouTube Music e di SoundCloud, senza i brani già fra i preferiti mostrati sopra ([giaVisti]). */
private fun LazyListScope.risultatiInRete(s: StatoRicercaPlaylist, giaVisti: Set<String>, presenti: Set<String>, nome: String,
                                          aggiungi: (Brano) -> Unit, riprova: () -> Unit, suona: (Brano) -> Unit) {
    val youtube = s.youtube.filter { it.chiave() !in giaVisti }
    val soundcloud = s.soundcloud.filter { it.chiave() !in giaVisti }
    val aggiornati = s.cercato == s.testo && !s.inCorso
    if (!aggiornati && youtube.isEmpty() && soundcloud.isEmpty()) item(key = "cerco") {
        val tema = LocalTema.current
        Text("Cerco…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(vertical = 12.dp))
    }
    s.errore?.takeIf { aggiornati }?.let { errore -> item(key = "errore") {
        val tema = LocalTema.current
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(errore, style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
            AzioneTesto("Riprova", alTocco = riprova)
        }
    } }
    if (youtube.isNotEmpty()) {
        item(key = "ty") { IntestazioneSezione("Da YouTube Music") }
        righe("y", youtube, presenti, nome, aggiungi, suona = suona)
    }
    if (soundcloud.isNotEmpty()) {
        item(key = "ts") { IntestazioneSezione("Solo su SoundCloud") }
        righe("s", soundcloud, presenti, nome, aggiungi, etichetta = "SOUNDCLOUD", suona = suona)
    }
    if (aggiornati && s.errore == null && youtube.isEmpty() && soundcloud.isEmpty() && s.youtube.isEmpty()) item(key = "nessuno") {
        val tema = LocalTema.current
        Text("Nessun altro brano trovato.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(vertical = 12.dp))
    }
}

private fun LazyListScope.righe(prefisso: String, brani: List<Brano>, presenti: Set<String>, nome: String, aggiungi: (Brano) -> Unit,
                                etichetta: String? = null, suona: (Brano) -> Unit) {
    // Una chiave ripetuta fermerebbe l'elenco: ogni brano una volta sola.
    items(brani.distinctBy { it.chiave() }, key = { prefisso + it.chiave() }) { b -> RigaDaAggiungere(b, b.chiave() in presenti, nome, etichetta, { aggiungi(b) }) { suona(b) } }
}

/** Un brano da aggiungere: la riga di sempre (toccandola si ascolta) e, a destra, "+" o la spunta se è già nella playlist. */
@Composable
private fun RigaDaAggiungere(b: Brano, presente: Boolean, nome: String, etichetta: String?, aggiungi: () -> Unit, suona: () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            RigaBrano(null, b.titolo, listOfNotNull(b.artisti.joinToString(", ").ifEmpty { null }, b.album?.let { "album $it" }).joinToString(" · "),
                b.durataSecondi, b.copertina, etichetta = etichetta, brano = b, alTocco = suona)
        }
        if (presente) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icone.fatto, "Già in «$nome»", Modifier.size(20.dp), tint = tema.colori.accento)
        } else TastoIcona(Icone.aggiungi, "Aggiungi ${b.titolo} a «$nome»", colore = tema.colori.accento, dimensione = 20.dp, alTocco = aggiungi)
    }
}

/**
 * In fondo alla pagina di una playlist propria: i brani consigliati per lei ([ConsigliPlaylist], due richieste per
 * playlist ogni mezz'ora), senza quelli già presenti, ognuno con "+". Aggiunto un brano, al suo posto ne compare un
 * altro senza nuove richieste; "Altri" mostra i successivi e, finiti quelli, chiede la radio di altri due brani. Senza
 * brani di YouTube Music da cui partire o senza rete la sezione non c'è.
 */
@Composable
internal fun ConsigliPerPlaylist(id: Long, nome: String, brani: List<Brano>) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val consigli = ConsigliPlaylist.comuni
    val conSemi = brani.any { it.fonte == Fonte.YOUTUBE_MUSIC }
    var giro by remember(id) { mutableIntStateOf(0) }
    var pagina by remember(id) { mutableIntStateOf(0) }
    var raccolta by remember(id) { mutableStateOf(consigli.ricordati(id)) }
    val braniVivi by rememberUpdatedState(brani)
    LaunchedEffect(id, conSemi, giro) { if (conSemi) raccolta = consigli.raccolta(id, braniVivi, app.braniPerPlaylist, giro) }
    val visibili = remember(raccolta, brani) { raccolta?.let { ConsigliPlaylist.escludiPresenti(it, brani) }.orEmpty() }
    val aggiungi = rememberAggiungi(id, nome)
    if (!conSemi || (raccolta != null && visibili.isEmpty())) return
    val inizio = (pagina * ConsigliPlaylist.VISIBILI).takeIf { it < visibili.size } ?: 0
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        IntestazioneSezione("Consigliati per questa playlist", azione = {
            if (raccolta != null) AzioneTesto("Altri") {
                if (inizio + ConsigliPlaylist.VISIBILI < visibili.size) pagina = inizio / ConsigliPlaylist.VISIBILI + 1 else { pagina = 0; giro++ }
            }
        })
        if (raccolta == null) Text("Cerco brani adatti…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(vertical = 8.dp))
        else CompositionLocalProvider(LocalMisureElenco provides LocalMisureElenco.current.copy(tabella = false, colonne = 1)) {
            visibili.drop(inizio).take(ConsigliPlaylist.VISIBILI).forEach { b ->
                key(b.chiave()) { RigaDaAggiungere(b, false, nome, if (b.fonte == Fonte.SOUNDCLOUD) "SOUNDCLOUD" else null, { aggiungi(b) }) { r?.suona(listOf(b)) } }
            }
        }
    }
}
