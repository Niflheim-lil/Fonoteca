package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.CuorePlayer
import it.fonoteca.ui.GestoIndietro
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.home.SchermataHome
import it.fonoteca.ui.libreria.LocalAzioniBrano
import it.fonoteca.ui.libreria.OspiteAzioniBrano
import it.fonoteca.ui.libreria.SchermataLibreria
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.player.SchermataCoda
import it.fonoteca.ui.player.SchermataPlayer
import it.fonoteca.ui.player.SchermataTesto
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.pagine.PaginaDestinazione
import it.fonoteca.ui.pagine.StatoNavigazione
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.SchermataCerca
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.SfondoTema
import it.fonoteca.ui.tema.TastoIcona

/** Le linguette del pannello a destra; [chiave] è quella che riporta STATO. Senza brano dicono cosa ci sarà. */
enum class Linguetta(val nome: String, val chiave: String, val icona: ImageVector, val titoloVuoto: String, val spiegazioneVuota: String) {
    CODA("Coda", "coda", Icone.coda, "Coda vuota", "Quando suona un brano, qui trovi quelli che vengono dopo."),
    TESTO("Testo", "testo", Icone.testo, "Nessun testo", "Qui compare il testo del brano in ascolto."),
    IN_ASCOLTO("In ascolto", "in ascolto", Icone.play, "Niente in ascolto", "Il brano che suona compare qui, con la sua copertina."),
}

/** Le due parti affiancate della finestra: quando diventano una, resta in vista l'ultima usata. */
enum class Parte { CONTENUTO, PANNELLO }

/**
 * Il pannello a destra con Coda, Testo e In ascolto: aperto o chiuso, quale linguetta e quale parte si è usata per
 * ultima. Da 880 dp sta accanto al contenuto (aperto da sé da 1160), sotto prende tutta la pagina e solo se è stato
 * l'ultimo usato. Una scelta fatta a mano (aperto o chiuso) vale a tutte le misure.
 */
@Stable
class StatoPannello {
    var linguetta by mutableStateOf(Linguetta.CODA)
        private set

    /** null finché non si sceglie a mano: allora decide il layout. */
    private var sceltaAMano by mutableStateOf<Boolean?>(null)
    var ultimoUsato by mutableStateOf(Parte.CONTENUTO)
        private set

    fun aperto(d: Disposizione): Boolean = sceltaAMano ?: (d.fascia >= LayoutFinestra.BARRA)

    /** La linguetta che si vede con la disposizione [d], o null se il pannello non si vede (anche nella striscia). */
    fun visibile(d: Disposizione): Linguetta? = linguetta.takeIf {
        !d.striscia && aperto(d) && (d.pannelloAccanto || ultimoUsato == Parte.PANNELLO)
    }

    /** Il pannello copre il contenuto (sotto 880 dp): Esc lo chiude prima delle pagine della pila. */
    fun aPaginaIntera(d: Disposizione): Boolean = !d.pannelloAccanto && visibile(d) != null

    /** I tasti Coda e Testo della navigazione: aprono quella linguetta, o chiudono il pannello se è già lei in vista. */
    fun apriOChiudi(l: Linguetta, d: Disposizione) {
        if (visibile(d) == l) chiudi() else scegli(l)
    }

    fun scegli(l: Linguetta) {
        linguetta = l
        usato(Parte.PANNELLO)
    }

    fun chiudi() {
        sceltaAMano = false
        ultimoUsato = Parte.CONTENUTO
    }

    /** Un clic in una delle due parti. Usare il pannello vuol dire volerlo aperto, anche dove il layout lo chiuderebbe. */
    fun usato(p: Parte) {
        ultimoUsato = p
        if (p == Parte.PANNELLO) sceltaAMano = true
    }
}

/**
 * Tutto lo stato del guscio del PC, fuori dalla composizione: così vive sopra il layout (ridimensionare non perde
 * niente) e il socket lo legge e lo comanda (STATO, SCHEDA).
 */
@Stable
class StatoGuscioPc(schedaIniziale: Scheda = Scheda.HOME) {
    val nav = StatoNavigazione(schedaIniziale)
    val pannello = StatoPannello()

    /**
     * L'ultima disposizione decisa dal guscio (null prima della prima composizione), per l'isteresi e per STATO. Non è
     * uno stato di Compose: la scrive la composizione stessa e con la stessa misura il risultato non cambia.
     */
    var disposizione: Disposizione? = null
        private set

    fun misura(larghezza: Float, altezza: Float): Disposizione = disposizione(larghezza, altezza, disposizione).also { disposizione = it }

    /** Scegliere una scheda porta in vista il contenuto, anche dove il pannello lo copriva. */
    fun scegliScheda(s: Scheda) {
        nav.scegliScheda(s)
        pannello.usato(Parte.CONTENUTO)
    }
}

/** La chiave dello stato salvato di una pagina della pila: la stessa pagina a un'altra altezza della pila è un'altra. */
private data class ChiavePagina(val indice: Int, val destinazione: Destinazione)

/**
 * Il guscio della finestra secondo il layout del 26/11: la misura (in dp, segue lo zoom di Windows) sceglie striscia,
 * colonna, icone, barra laterale o schermo largo, con l'isteresi di [disposizione]. Il contenuto (scheda o pagina in
 * cima alla pila) è uno solo e si sposta da un layout all'altro senza ricrearsi (movableContentOf); scheda, pagine e
 * pannello tengono il loro stato salvabile (testi, filtri, scorrimento) in un SaveableStateHolder. Il contenuto resta
 * sempre composto, anche sotto il pannello a tutta pagina e (a misura zero) nella striscia: uscirne annullerebbe
 * l'aggiornamento della Home in corso. Esc: menu e finestre delle schermate comuni (stanno sopra), poi il pannello a tutta pagina, poi la
 * pagina in cima alla pila, poi niente: senza pagine aperte non cambia scheda (sul PC Esc si preme anche per lasciare
 * un campo di testo). In basso la barra del lettore ([BarraLettore]); nella striscia solo il lettore, i cui tasti Coda
 * e Testo scelgono la linguetta e chiamano [allarga] (la finestra torna grande). [pagina] disegna la pagina in cima
 * alla pila: lo strumento delle foto ci mette pagine senza rete.
 */
@Composable
fun GuscioPc(
    stato: StatoGuscioPc,
    avvisi: AvvisiFinestra,
    allarga: () -> Unit = {},
    pagina: @Composable (Destinazione) -> Unit = { PaginaDestinazione(it) },
) {
    val tema = LocalTema.current
    val nav = stato.nav
    val pannello = stato.pannello
    val custode = rememberSaveableStateHolder()
    val paginaAttuale by rememberUpdatedState(pagina)
    val corpo = remember(stato, custode) { movableContentOf { CorpoGuscio(nav, custode) { paginaAttuale(it) } } }
    PuliziaPagine(nav, custode)
    val brano = LocalRiproduzione.current?.stato?.collectAsState()?.value?.brano

    BoxWithConstraints(Modifier.fillMaxSize().background(tema.colori.fondo)) {
        val d = stato.misura(maxWidth.value, maxHeight.value)
        GestoIndietro(!d.striscia && nav.indietroNellaPila) { nav.togliUltima() }
        val apriLinguetta: (Linguetta) -> Unit = { pannello.apriOChiudi(it, d) }
        val apriInAscolto = { pannello.scegli(Linguetta.IN_ASCOLTO) }
        CompositionLocalProvider(LocalNavigazione provides nav.navigazione) {
            OspiteAzioniBrano {
                Box(Modifier.fillMaxSize()) {
                    SfondoTema(tema, Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(tema.colori.fondo.copy(alpha = 0.85f)))
                    if (d.striscia) {
                        // Il contenuto resta composto anche qui (a misura zero): toglierlo annullerebbe l'aggiornamento della Home in corso.
                        Box(Modifier.size(0.dp).clipToBounds()) { corpo() }
                        StrisciaLettore { pannello.scegli(it); allarga() }
                    }
                    else Column(Modifier.fillMaxSize()) {
                        val visibile = pannello.visibile(d)
                        if (d.layout == LayoutFinestra.COLONNA) SchedeInAlto(nav.scheda, visibile, stato::scegliScheda, apriLinguetta)
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            when (d.layout) {
                                LayoutFinestra.ICONE -> BarraIcone(nav.scheda, visibile, stato::scegliScheda, apriLinguetta)
                                LayoutFinestra.BARRA, LayoutFinestra.LARGO -> BarraLaterale(nav.scheda, visibile, stato::scegliScheda, apriLinguetta) {
                                    nav.navigazione.apri(it)
                                    pannello.usato(Parte.CONTENUTO)
                                }
                                LayoutFinestra.STRISCIA, LayoutFinestra.COLONNA -> Unit
                            }
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                Box(Modifier.fillMaxSize().usoDi(Parte.CONTENUTO, pannello), contentAlignment = Alignment.TopCenter) {
                                    Box(Modifier.widthIn(max = MisureFinestra.LISTE_MASSIME).fillMaxSize()) { corpo() }
                                }
                                // A tutta pagina il pannello sta sopra il contenuto, che resta composto: il gesto va registrato dopo i suoi.
                                GestoIndietro(pannello.aPaginaIntera(d)) { pannello.chiudi() }
                                if (visibile != null && !d.pannelloAccanto) {
                                    PannelloLinguette(pannello, custode, brano != null, avvisi, Modifier.fillMaxSize().background(tema.colori.fondo)) {
                                        apriDaPannello(stato, it)
                                    }
                                }
                            }
                            if (visibile != null && d.pannelloAccanto) {
                                Divisore(verticale = true)
                                PannelloLinguette(pannello, custode, brano != null, avvisi, Modifier.width(MisureFinestra.PANNELLO).fillMaxHeight()) {
                                    apriDaPannello(stato, it)
                                }
                            }
                        }
                        BarraLettore(d, visibile, apriLinguetta, apriInAscolto)
                    }
                    AvvisoInBasso(avvisi, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }
}

/** La scheda o la pagina in cima alla pila, ognuna con il suo stato salvato nel [custode]. */
@Composable
private fun CorpoGuscio(nav: StatoNavigazione, custode: SaveableStateHolder, pagina: @Composable (Destinazione) -> Unit) {
    val inCima = nav.destinazione
    val chiave: Any = if (inCima == null) nav.scheda.name else ChiavePagina(nav.pila.lastIndex, inCima)
    custode.SaveableStateProvider(chiave) {
        if (inCima != null) pagina(inCima)
        else when (nav.scheda) {
            Scheda.HOME -> SchermataHome(nav.apriImpostazioni)
            Scheda.CERCA -> SchermataCerca(nav.apriImpostazioni)
            Scheda.LIBRERIA -> SchermataLibreria(nav.apriImpostazioni)
        }
    }
}

/** Lo stato salvato delle pagine tolte dalla pila si butta: riaprendo la stessa pagina si riparte da capo, come sul telefono. */
@Composable
private fun PuliziaPagine(nav: StatoNavigazione, custode: SaveableStateHolder) {
    val vive = nav.pila.mapIndexed(::ChiavePagina)
    val note = remember { mutableSetOf<ChiavePagina>() }
    LaunchedEffect(vive) {
        (note - vive.toSet()).forEach(custode::removeState)
        note.clear()
        note += vive
    }
}

/** Annota la [parte] usata a ogni pressione del mouse, senza prenderla: il clic arriva lo stesso a chi sta sotto. */
private fun Modifier.usoDi(parte: Parte, pannello: StatoPannello): Modifier = pointerInput(parte, pannello) {
    awaitPointerEventScope {
        while (true) {
            if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) pannello.usato(parte)
        }
    }
}

/** Il colore di una voce della navigazione, come nella barra delle schede del telefono. */
@Composable
private fun coloreVoce(scelta: Boolean): Color {
    val tema = LocalTema.current
    return when {
        !scelta -> tema.colori.testoTenue
        tema.id == IdTema.SEGNALE -> tema.colori.accento
        else -> tema.colori.testo
    }
}

@Composable
private fun etichetta(s: Scheda): String = if (LocalTema.current.id == IdTema.CROMO) s.nome else s.nome.uppercase()

/** Una riga o una colonna sottile nel colore del bordo, fra navigazione, contenuto e pannello. */
@Composable
private fun Divisore(verticale: Boolean) {
    val tema = LocalTema.current
    val colore = tema.colori.bordo.copy(alpha = tema.colori.bordo.alpha * 0.6f)
    Box(if (verticale) Modifier.width(1.dp).fillMaxHeight().background(colore) else Modifier.fillMaxWidth().height(1.dp).background(colore))
}

/** I tasti Coda e Testo della navigazione, accesi quando la loro linguetta è in vista. */
@Composable
private fun TastiPannello(visibile: Linguetta?, apri: (Linguetta) -> Unit) {
    for (l in listOf(Linguetta.CODA, Linguetta.TESTO)) {
        TastoIcona(l.icona, l.nome, colore = coloreVoce(visibile == l), dimensione = 20.dp) { apri(l) }
    }
}

/** Colonna (sotto 640 dp): Home, Cerca e Libreria in alto, con Coda e Testo a destra. */
@Composable
private fun SchedeInAlto(attiva: Scheda, visibile: Linguetta?, scegli: (Scheda) -> Unit, apri: (Linguetta) -> Unit) {
    val tema = LocalTema.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Scheda.entries.forEach { s ->
                val scelta = s == attiva && visibile == null
                val colore = coloreVoce(scelta)
                Column(
                    Modifier.weight(1f).fillMaxHeight().semantics { selected = scelta }
                        .clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(s.icona, null, Modifier.size(18.dp), tint = colore)
                        Spacer(Modifier.width(8.dp))
                        Text(etichetta(s), maxLines = 1, style = tema.stileEtichetta(11.sp, colore))
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.width(36.dp).height(2.dp).background(if (scelta) tema.colori.accento else Color.Transparent))
                }
            }
            TastiPannello(visibile, apri)
        }
        Divisore(verticale = false)
    }
}

/** Icone a sinistra (da 640 a 1159 dp): le tre schede con l'etichetta sotto, Coda e Testo in fondo. */
@Composable
private fun BarraIcone(attiva: Scheda, visibile: Linguetta?, scegli: (Scheda) -> Unit, apri: (Linguetta) -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxHeight()) {
        Column(Modifier.width(MisureFinestra.BARRA_ICONE).fillMaxHeight().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Scheda.entries.forEach { s ->
                val scelta = s == attiva
                val colore = coloreVoce(scelta)
                Column(
                    Modifier.fillMaxWidth().height(64.dp).semantics { selected = scelta }
                        .clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(40.dp, 28.dp).clip(tema.forme.piccola).background(if (scelta) tema.colori.accento.copy(alpha = 0.14f) else Color.Transparent),
                        contentAlignment = Alignment.Center) { Icon(s.icona, null, Modifier.size(20.dp), tint = colore) }
                    Spacer(Modifier.height(4.dp))
                    Text(etichetta(s), maxLines = 1, overflow = TextOverflow.Clip, style = tema.stileEtichetta(10.sp, colore))
                }
            }
            Spacer(Modifier.weight(1f))
            TastiPannello(visibile, apri)
        }
        Divisore(verticale = true)
    }
}

/**
 * Barra laterale (da 1160 dp, 240 dp): le schede con le scritte, poi le playlist della Libreria dal database, che
 * scorrono (un clic apre la playlist sopra la scheda), Coda e Testo in fondo.
 */
@Composable
private fun BarraLaterale(attiva: Scheda, visibile: Linguetta?, scegli: (Scheda) -> Unit, apri: (Linguetta) -> Unit, apriPagina: (Destinazione) -> Unit) {
    val tema = LocalTema.current
    val playlist by LocalServizi.current.db.playlistViste().tutte().collectAsState(initial = emptyList())
    Row(Modifier.fillMaxHeight()) {
        Column(Modifier.width(MisureFinestra.BARRA_LATERALE).fillMaxHeight().padding(top = 12.dp, bottom = 4.dp)) {
            Scheda.entries.forEach { s ->
                val scelta = s == attiva
                val colore = coloreVoce(scelta)
                Row(
                    Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 8.dp).clip(tema.forme.piccola)
                        .background(if (scelta) tema.colori.accento.copy(alpha = 0.12f) else Color.Transparent)
                        .semantics { selected = scelta }.clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(s.icona, null, Modifier.size(20.dp), tint = colore)
                    Spacer(Modifier.width(14.dp))
                    Text(s.nome, maxLines = 1, style = tema.stileTesto(15.sp, if (scelta) FontWeight.SemiBold else FontWeight.Medium, colore))
                }
            }
            Spacer(Modifier.height(12.dp))
            Divisore(verticale = false)
            Text("Playlist", style = tema.stileEtichetta(11.sp), modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (playlist.isEmpty()) item {
                    Text("Nessuna playlist", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                items(playlist, key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).clickable(onClickLabel = "Apri ${p.nome}") { apriPagina(Destinazione.DiPlaylistLocale(p.id)) }
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Copertina(p.copertina, 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(p.nome, style = tema.stileTesto(14.sp, FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Divisore(verticale = false)
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) { TastiPannello(visibile, apri) }
        }
        Divisore(verticale = true)
    }
}

/** Una pagina aperta dal pannello (l'Audio dal player): va nel contenuto, che torna in vista. */
private fun apriDaPannello(stato: StatoGuscioPc, d: Destinazione) {
    stato.nav.navigazione.apri(d)
    stato.pannello.usato(Parte.CONTENUTO)
}

/**
 * Il pannello con le linguette Coda, Testo e In ascolto e il tasto che lo chiude. Ogni linguetta ha il suo stato
 * salvato. Senza brano (o senza lettore) il contenuto è uno stato vuoto; con un brano le schermate comuni del player:
 * la Coda (righe da 64 dp come sul telefono, "Salva" in una playlist), il Testo e il player stesso, i cui tasti Coda e
 * Testo qui cambiano linguetta e Audio apre la pagina nel contenuto ([apriPagina]).
 */
@Composable
private fun PannelloLinguette(
    pannello: StatoPannello,
    custode: SaveableStateHolder,
    conBrano: Boolean,
    avvisi: AvvisiFinestra,
    modifier: Modifier,
    apriPagina: (Destinazione) -> Unit,
) {
    val tema = LocalTema.current
    Column(modifier.usoDi(Parte.PANNELLO, pannello)) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Linguetta.entries.forEach { l ->
                val scelta = l == pannello.linguetta
                Box(
                    Modifier.fillMaxHeight().semantics { selected = scelta }
                        .clickable(role = Role.Tab, onClickLabel = l.nome) { pannello.scegli(l) }.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(l.nome, maxLines = 1, style = tema.stileTesto(14.sp, if (scelta) FontWeight.Bold else FontWeight.Normal, coloreVoce(scelta)))
                    Box(Modifier.align(Alignment.BottomCenter).width(24.dp).height(2.dp).background(if (scelta) tema.colori.accento else Color.Transparent))
                }
            }
            Spacer(Modifier.weight(1f))
            TastoIcona(Icone.chiudi, "Chiudi il pannello", colore = tema.colori.testoTenue, dimensione = 18.dp) { pannello.chiudi() }
        }
        Divisore(verticale = false)
        val l = pannello.linguetta
        custode.SaveableStateProvider("pannello ${l.name}") {
            Box(Modifier.fillMaxSize()) {
                if (!conBrano) StatoVuoto(l.titoloVuoto, l.spiegazioneVuota)
                else when (l) {
                    Linguetta.CODA -> {
                        val azioni = LocalAzioniBrano.current
                        SchermataCoda(chiudi = pannello::chiudi, indietroAttivo = false) { brani -> AzioneTesto("Salva") { azioni.aggiungiAPlaylist(brani) } }
                    }
                    Linguetta.TESTO -> SchermataTesto(chiudi = { pannello.scegli(Linguetta.IN_ASCOLTO) }, indietroAttivo = false)
                    Linguetta.IN_ASCOLTO -> PlayerNelPannello(pannello, avvisi, apriPagina)
                }
            }
        }
    }
}

/**
 * Il player del telefono nella linguetta In ascolto, largo al massimo 420 dp; dove l'altezza non basta scorre invece di
 * schiacciarsi (la vista In ascolto vera, con la copertina limitata in altezza, arriva nella W6c). Il timer di
 * spegnimento sul PC non c'è ancora: il suo tasto lo dice.
 */
@Composable
private fun PlayerNelPannello(pannello: StatoPannello, avvisi: AvvisiFinestra, apriPagina: (Destinazione) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val largo = minOf(maxWidth, 420.dp)
        val alto = maxOf(maxHeight, largo + 340.dp)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.width(largo).height(alto)) {
                SchermataPlayer(
                    chiudi = pannello::chiudi,
                    apriCoda = { pannello.scegli(Linguetta.CODA) },
                    apriTesto = { pannello.scegli(Linguetta.TESTO) },
                    apriAudio = { apriPagina(Destinazione.Audio) },
                    apriTimer = { avvisi.avvisa("Timer: in arrivo sul PC") },
                    indietroAttivo = false,
                    cuore = { CuorePlayer() },
                )
            }
        }
    }
}
