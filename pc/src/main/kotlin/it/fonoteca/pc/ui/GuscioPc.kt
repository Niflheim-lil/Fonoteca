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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import it.fonoteca.Marchio
import it.fonoteca.ui.tema.FormaAGradini
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.GestoIndietro
import it.fonoteca.ui.LocalGestiScrivania
import it.fonoteca.ui.LocalMisureElenco
import it.fonoteca.ui.MisureElenco
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.home.SchermataHomePc
import it.fonoteca.ui.libreria.CopertinaPreferiti
import it.fonoteca.ui.libreria.LocalAzioniBrano
import it.fonoteca.ui.libreria.OspiteAzioniBrano
import it.fonoteca.ui.libreria.SchermataLibreria
import it.fonoteca.ui.impostazioni.SchermataImpostazioni
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.player.SchermataCoda
import it.fonoteca.ui.player.SchermataTesto
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.pagine.Navigazione
import it.fonoteca.ui.pagine.PaginaDestinazione
import it.fonoteca.ui.pagine.StatoNavigazione
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.SchermataCerca
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import it.fonoteca.ui.pagine.CopertinaInVista
import it.fonoteca.ui.pagine.LocalCopertinaInVista
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalAnimazioniRidotte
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
 * l'ultimo usato. Una scelta fatta a mano (aperto o chiuso) vale a tutte le misure. Nello schermo largo (da 1560 dp)
 * il Testo si può staccare: sta in una colonna sua accanto al pannello, che tiene le altre linguette.
 */
@Stable
class StatoPannello(private val allaScelta: () -> Unit = {}) {
    var linguetta by mutableStateOf(Linguetta.CODA)
        private set

    /** L'ultima linguetta scelta diversa dal Testo: resta nel pannello quando il Testo sta accanto. */
    private var ultimaAltra by mutableStateOf(Linguetta.CODA)

    /** null finché non si sceglie a mano: allora decide il layout. */
    private var sceltaAMano by mutableStateOf<Boolean?>(null)
    var ultimoUsato by mutableStateOf(Parte.CONTENUTO)
        private set

    /** La scelta a mano (aperto o chiuso; null = decide il layout), che la finestra ricorda fra un avvio e l'altro. */
    val sceltaFatta: Boolean? get() = sceltaAMano

    /** Il Testo staccato a mano: accanto al pannello nello schermo largo, una linguetta come le altre sotto. */
    var testoStaccato by mutableStateOf(false)
        private set

    fun aperto(d: Disposizione): Boolean = sceltaAMano ?: (d.fascia >= LayoutFinestra.BARRA)

    /** Il Testo sta nella sua colonna accanto al pannello: staccato, schermo largo, pannello aperto accanto al contenuto. */
    fun testoAccanto(d: Disposizione): Boolean =
        testoStaccato && d.fascia == LayoutFinestra.LARGO && !d.striscia && d.pannelloAccanto && aperto(d)

    /** La linguetta che si vede con la disposizione [d], o null se il pannello non si vede (anche nella striscia). */
    fun visibile(d: Disposizione): Linguetta? = (if (linguetta == Linguetta.TESTO && testoAccanto(d)) ultimaAltra else linguetta).takeIf {
        !d.striscia && aperto(d) && (d.pannelloAccanto || ultimoUsato == Parte.PANNELLO)
    }

    /** Le linguette in vista con [d]: quella del pannello e il Testo se sta accanto. Accendono i tasti Coda e Testo. */
    fun inVista(d: Disposizione): Set<Linguetta> {
        val l = visibile(d) ?: return emptySet()
        return if (testoAccanto(d)) setOf(l, Linguetta.TESTO) else setOf(l)
    }

    /** Il pannello copre il contenuto (finestra sotto 880 dp): Esc lo chiude prima delle pagine della pila. */
    fun aPaginaIntera(d: Disposizione): Boolean = !d.pannelloAccanto && visibile(d) != null

    /** I tasti Coda e Testo della navigazione: aprono quella linguetta, o chiudono il pannello se è già lei in vista. */
    fun apriOChiudi(l: Linguetta, d: Disposizione) {
        if (l in inVista(d)) chiudi() else scegli(l)
    }

    /** Scegliere una linguetta (anche la stessa) avvisa [allaScelta]: la pagina Timer non resta aperta cambiando linguetta. */
    fun scegli(l: Linguetta) {
        linguetta = l
        if (l != Linguetta.TESTO) ultimaAltra = l
        allaScelta()
        usato(Parte.PANNELLO)
    }

    /** Il tasto "Stacca il testo" del pannello (schermo largo): il Testo va accanto, il pannello torna all'ultima delle altre. */
    fun staccaTesto() {
        testoStaccato = true
        usato(Parte.PANNELLO)
    }

    /** Il tasto della colonna del Testo: il Testo torna una linguetta del pannello, in vista. */
    fun riattaccaTesto() {
        testoStaccato = false
        scegli(Linguetta.TESTO)
    }

    /** Lo stato ricordato dall'avvio di prima: linguetta, scelta a mano (aperto o chiuso) e Testo staccato. */
    fun ripristina(linguetta: Linguetta, aperto: Boolean?, testoStaccato: Boolean) {
        this.linguetta = linguetta
        if (linguetta != Linguetta.TESTO) ultimaAltra = linguetta
        sceltaAMano = aperto
        this.testoStaccato = testoStaccato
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
    val pannello = StatoPannello(allaScelta = { chiudiTimer() })

    /**
     * La vista In ascolto sopra tutta la finestra (clic su copertina o titolo della barra, F11): il contenuto, il
     * pannello e la barra restano composti sotto, così scorrimento, ricerca e pagine aperte non si perdono.
     */
    var inAscolto by mutableStateOf(false)
        private set

    /**
     * La pagina Timer al posto del player (vista In ascolto e linguetta), come sul telefono dove il tasto Timer del
     * player la apre al suo posto. Si chiude con la sua freccia, con Esc nella vista, aprendo o chiudendo la vista e scegliendo un'altra linguetta.
     */
    var timer by mutableStateOf(false)
        private set

    fun apriTimer() { timer = true }

    fun chiudiTimer() { timer = false }

    /**
     * La navigazione delle schermate comuni: aprire una pagina (artista, album, Audio) chiude la vista In ascolto, come
     * sul telefono chiude il player. Il pannello accanto resta com'è.
     */
    val navigazione = Navigazione(apri = { inAscolto = false; nav.navigazione.apri(it) }, indietro = nav.navigazione.indietro)

    /**
     * L'ultima disposizione decisa dal guscio (null prima della prima composizione), per l'isteresi e per STATO. Non è
     * uno stato di Compose: la scrive la composizione stessa e con la stessa misura il risultato non cambia.
     */
    var disposizione: Disposizione? = null
        private set

    /** L'ultima forma della vista In ascolto, per l'isteresi della sua soglia (come [disposizione]). */
    private var forma: FormaInAscolto? = null

    /** La riga selezionata (Invio, Maiusc+F10, Alt+su/giù) e il brano trascinato verso la Coda. */
    val selezione = SelezionePc()
    val trascinamento = TrascinamentoPc()

    /**
     * Un trascinamento col mouse in corso nella finestra (un brano verso la Coda, un riordino, un cursore): finché dura
     * la disposizione non cambia, così un ridimensionamento non sposta da sotto il mouse quello che si sta trascinando.
     */
    var trascinando by mutableStateOf(false)
        internal set

    /** La barra di ricerca della scheda Cerca, per Ctrl+K, Ctrl+L e Ctrl+F. */
    val fuocoRicerca = FocusRequester()

    /** Cresce a ogni Ctrl+K: il guscio, appena la scheda Cerca è composta, porta il cursore nella barra di ricerca. */
    var richiesteRicerca by mutableIntStateOf(0)
        private set

    /** Le sessioni di scrittura aperte (un campo di testo con il fuoco): finché ce n'è una, Spazio e frecce sono del campo. */
    private var sessioniTesto by mutableIntStateOf(0)
    val scrive: Boolean get() = sessioniTesto > 0

    /** Il menu ⋯ o la finestra delle playlist è aperto: i suoi tasti (Spazio, Invio, frecce) sono suoi, come in un campo di testo. */
    var livelloAperto = false
        internal set

    /** Un tasto, un interruttore o una casella ha il fuoco da tastiera (Tab): Invio è suo, non della riga selezionata. */
    var fuocoSuElemento = false
        internal set

    internal fun iniziaScrittura() { sessioniTesto++ }

    internal fun finisciScrittura() { sessioniTesto = (sessioniTesto - 1).coerceAtLeast(0) }

    /**
     * La disposizione per la misura del contenuto e la [larghezzaFinestra] esterna (pannello accanto e tabella).
     * Durante un trascinamento resta quella di prima: il cambio arriva quando il mouse si lascia (il guscio rilegge
     * [trascinando], che è uno stato di Compose, e misura di nuovo).
     */
    fun misura(larghezza: Float, altezza: Float, larghezzaFinestra: Float = larghezza): Disposizione {
        val prima = disposizione
        if (prima != null && (trascinando || trascinamento.inCorso)) return prima
        return disposizione(larghezza, altezza, prima, larghezzaFinestra).also { disposizione = it }
    }

    /**
     * Ctrl+K: la scheda Cerca (sopra anche alla vista In ascolto e al pannello a tutta pagina) con il cursore nella
     * barra. True se la finestra è la striscia e va allargata per vederla.
     */
    fun vaiAllaRicerca(): Boolean {
        val striscia = disposizione?.striscia == true
        scegliScheda(Scheda.CERCA)
        richiesteRicerca++
        return striscia
    }

    /**
     * Ctrl+Q e Ctrl+T: come i tasti Coda e Testo (aprono la linguetta o chiudono il pannello se è lei in vista); sopra
     * la vista In ascolto la chiudono e mostrano la linguetta. True se la finestra è la striscia e va allargata.
     */
    fun mostraLinguetta(l: Linguetta): Boolean {
        val d = disposizione ?: return false
        if (d.striscia || inAscolto) {
            chiudiInAscolto()
            pannello.scegli(l)
        } else pannello.apriOChiudi(l, d)
        return d.striscia
    }

    fun formaInAscolto(larghezza: Float, altezza: Float): FormaInAscolto = formaInAscolto(larghezza, altezza, forma).also { forma = it }

    /** Aprendo si riparte senza la forma di prima: l'isteresi vale solo mentre la vista è in vista. */
    fun apriInAscolto() { forma = null; inAscolto = true; timer = false }

    fun chiudiInAscolto() { forma = null; inAscolto = false; timer = false }

    /**
     * Un tasto premuto nella finestra, prima di chiunque altro: F11 apre o chiude In ascolto. True se è suo. Nella
     * striscia la vista non si disegna: il tasto non fa niente (aprirla è il clic sulla striscia, che allarga la finestra).
     */
    fun premuto(tasto: Key): Boolean {
        if (tasto != Key.F11 || disposizione?.striscia == true) return false
        if (inAscolto) chiudiInAscolto() else apriInAscolto()
        return true
    }

    /** Scegliere una scheda porta in vista il contenuto, anche dove il pannello o la vista In ascolto lo coprivano. */
    fun scegliScheda(s: Scheda) {
        inAscolto = false
        nav.scegliScheda(s)
        pannello.usato(Parte.CONTENUTO)
    }

    /**
     * Le Impostazioni aperte da "Collega" di SoundCloud nella Libreria vanno subito al pannello SoundCloud (W15: dall'alto
     * il pannello è molto più in basso). La pagina, scorsa, lo spegne con [soundCloudMostrato]; se esce prima, lo spegne
     * il guscio.
     */
    var impostazioniSuSoundCloud by mutableStateOf(false)
        private set

    fun collegaSoundCloud() {
        impostazioniSuSoundCloud = true
        nav.apriImpostazioni()
    }

    fun soundCloudMostrato() { impostazioniSuSoundCloud = false }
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
 *
 * Sopra tutto, se aperta, la vista In ascolto ([VistaInAscolto], non nella striscia): nasce con il suo gesto indietro,
 * l'ultimo registrato, così Esc chiude prima lei (dopo i menu aperti sopra di lei), anche con una pagina aperta sotto.
 * Con la [finestra] di Windows (null nelle foto e nelle prove che non la usano): Esc esce dallo schermo intero dopo
 * menu, vista In ascolto e pannello a tutta pagina, prima delle pagine della pila; nella colonna c'è la puntina
 * "sempre in primo piano".
 */
@Composable
fun GuscioPc(
    stato: StatoGuscioPc,
    avvisi: AvvisiFinestra,
    allarga: () -> Unit = {},
    finestra: ComandiFinestra? = null,
    pagina: @Composable (Destinazione) -> Unit = { PaginaDestinazione(it) },
) {
    val tema = LocalTema.current
    val nav = stato.nav
    val pannello = stato.pannello
    val custode = rememberSaveableStateHolder()
    val paginaAttuale by rememberUpdatedState(pagina)
    val corpo = remember(stato, custode) { movableContentOf { CorpoGuscio(stato, custode) { paginaAttuale(it) } } }
    PuliziaPagine(nav, custode)
    val brano = LocalRiproduzione.current?.stato?.collectAsState()?.value?.brano
    // La selezione vale per la pagina in cui si è fatta: cambiando pagina o scheda sparisce.
    LaunchedEffect(stato, nav.scheda, nav.destinazione, nav.pila.size) { stato.selezione.pulisci() }
    LaunchedEffect(stato, stato.richiesteRicerca) {
        if (stato.richiesteRicerca == 0) return@LaunchedEffect
        // Un fotogramma: la scheda Cerca appena scelta deve essere composta perché la barra prenda il fuoco.
        withFrameNanos { }
        runCatching { stato.fuocoRicerca.requestFocus() }
    }
    val scrittura = remember(stato) { SessioniDiScrittura(stato) }

    InterceptPlatformTextInput(scrittura) { BoxWithConstraints(Modifier.fillMaxSize().background(tema.colori.fondo).osservaTrascinamento(stato).onFocusChanged { stato.fuocoSuElemento = it.hasFocus }) {
        val larghezza = maxWidth
        val d = stato.misura(larghezza.value, maxHeight.value, finestra?.larghezzaFinestra ?: larghezza.value)
        val gesti = remember(stato, d.layout == LayoutFinestra.COLONNA) { GestiPc(stato, d.layout == LayoutFinestra.COLONNA) }
        GestoIndietro(!d.striscia && nav.indietroNellaPila) { nav.togliUltima() }
        // Registrato dopo la pila e prima del pannello e della vista: Esc li chiude prima, poi lascia lo schermo intero.
        GestoIndietro(finestra?.schermoIntero == true) { finestra?.impostaSchermoIntero(false) }
        val apriLinguetta: (Linguetta) -> Unit = { pannello.apriOChiudi(it, d) }
        val misurePannello = remember(d.fascia) { misureElencoPc(d.fascia, MisureFinestra.PANNELLO) }
        val apriInAscolto = stato::apriInAscolto
        // La copertina della pagina aperta nel contenuto: dà il colore alla luce in testa all'isola.
        val copertinaInVista = remember { CopertinaInVista() }
        CompositionLocalProvider(LocalNavigazione provides stato.navigazione, LocalGestiScrivania provides gesti, LocalTrascinamentoPc provides stato.trascinamento) {
            OspiteAzioniBrano(alCambioLivello = { stato.livelloAperto = it }) {
                Box(Modifier.fillMaxSize()) {
                    SfondoTema(tema, Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(tema.colori.fondo.copy(alpha = 0.85f)))
                    // Sotto le isole la finestra è più scura: le superfici si staccano dal fondo invece che da una linea.
                    if (d.layout.conIsole) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.38f)))
                    if (d.striscia) {
                        // Il contenuto resta composto anche qui (a misura zero): toglierlo annullerebbe l'aggiornamento della Home in corso.
                        Box(Modifier.size(0.dp).clipToBounds()) { corpo() }
                        StrisciaLettore {
                            if (it == Linguetta.IN_ASCOLTO) stato.apriInAscolto() else { stato.chiudiInAscolto(); pannello.scegli(it) }
                            allarga()
                        }
                    }
                    else Column(Modifier.fillMaxSize()) {
                        val visibile = pannello.visibile(d)
                        val inVista = pannello.inVista(d)
                        val testoAccanto = pannello.testoAccanto(d)
                        if (d.layout == LayoutFinestra.COLONNA) SchedeInAlto(nav.scheda, inVista, stato::scegliScheda, apriLinguetta, finestra)
                        val isole = d.layout.conIsole
                        val spazio = MisureFinestra.SPAZIO_ISOLE
                        Row(
                            Modifier.weight(1f).fillMaxWidth().then(if (isole) Modifier.padding(spazio) else Modifier),
                            horizontalArrangement = Arrangement.spacedBy(if (isole) spazio else 0.dp),
                        ) {
                            when (d.layout) {
                                LayoutFinestra.ICONE -> BarraIcone(nav.scheda, stato::scegliScheda)
                                LayoutFinestra.BARRA, LayoutFinestra.LARGO -> BarraLaterale(nav.scheda, stato::scegliScheda) {
                                    nav.navigazione.apri(it)
                                    pannello.usato(Parte.CONTENUTO)
                                }
                                LayoutFinestra.STRISCIA, LayoutFinestra.COLONNA -> Unit
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().then(if (isole) Modifier.isola() else Modifier)) {
                                if (isole) LuceAmbiente(coloreDellaCopertina(copertinaInVista.indirizzo))
                                Box(Modifier.fillMaxSize().usoDi(Parte.CONTENUTO, pannello), contentAlignment = Alignment.TopCenter) {
                                    val misure = remember(d, larghezza, visibile, testoAccanto) {
                                        misureElencoPc(d.fascia, larghezzaContenuto(larghezza, d, visibile != null, testoAccanto), d.tabella)
                                    }
                                    Box(Modifier.widthIn(max = MisureFinestra.LISTE_MASSIME).fillMaxSize()) {
                                        CompositionLocalProvider(LocalMisureElenco provides misure, LocalCopertinaInVista provides copertinaInVista) { corpo() }
                                    }
                                }
                                // A tutta pagina il pannello sta sopra il contenuto, che resta composto: il gesto va registrato dopo i suoi.
                                GestoIndietro(pannello.aPaginaIntera(d)) { pannello.chiudi() }
                                if (visibile != null && !d.pannelloAccanto) {
                                    PannelloLinguette(stato, custode, d, brano != null, Modifier.fillMaxSize().background(tema.colori.fondo), misurePannello)
                                }
                            }
                            if (visibile != null && d.pannelloAccanto) {
                                if (!isole) Divisore(verticale = true)
                                PannelloLinguette(stato, custode, d, brano != null, Modifier.width(MisureFinestra.PANNELLO).fillMaxHeight().then(if (isole) Modifier.isola() else Modifier), misurePannello)
                            }
                            if (testoAccanto) {
                                if (!isole) Divisore(verticale = true)
                                ColonnaTesto(stato, custode, brano != null, Modifier.width(MisureFinestra.PANNELLO).fillMaxHeight().then(if (isole) Modifier.isola() else Modifier), misurePannello)
                            }
                        }
                        // Titolo e artisti della barra aprono album e artista nel contenuto, che torna in vista sopra il pannello.
                        BarraLettore(d, inVista, apriLinguetta, apriInAscolto) { stato.navigazione.apri(it); pannello.usato(Parte.CONTENUTO) }
                    }
                    if (stato.inAscolto && !d.striscia) VistaInAscolto(stato, Modifier.matchParentSize())
                    AvvisoInBasso(avvisi, Modifier.align(Alignment.BottomCenter))
                    FantasmaTrascinamento(stato.trascinamento)
                }
            }
        }
    } }
}

/**
 * Le sessioni di scrittura dei campi di testo dentro il guscio: un campo con il fuoco ne apre una e la tiene aperta
 * finché lo perde. Così la finestra sa quando Spazio, frecce e Invio sono del campo ([StatoGuscioPc.scrive]).
 */
@OptIn(ExperimentalComposeUiApi::class)
private class SessioniDiScrittura(private val stato: StatoGuscioPc) : PlatformTextInputInterceptor {
    override suspend fun interceptStartInputMethod(request: PlatformTextInputMethodRequest, nextHandler: PlatformTextInputSession): Nothing {
        stato.iniziaScrittura()
        try {
            nextHandler.startInputMethod(request)
        } finally {
            stato.finisciScrittura()
        }
    }
}

/**
 * Annota [StatoGuscioPc.trascinando]: un tasto del mouse premuto e mosso oltre la soglia di trascinamento, ovunque
 * nella finestra. Guarda gli eventi prima di tutti senza prenderli.
 */
private fun Modifier.osservaTrascinamento(stato: StatoGuscioPc): Modifier = pointerInput(stato) {
    awaitPointerEventScope {
        var partenza: Offset? = null
        while (true) {
            val evento = awaitPointerEvent(PointerEventPass.Initial)
            val cambio = evento.changes.firstOrNull() ?: continue
            when {
                // La rotella a tasto premuto (scorrere durante un trascinamento) non è un rilascio.
                !cambio.pressed && evento.type == PointerEventType.Scroll -> Unit
                !cambio.pressed -> { partenza = null; stato.trascinando = false }
                !cambio.previousPressed -> partenza = cambio.position
                partenza != null && (cambio.position - partenza).getDistance() > viewConfiguration.touchSlop -> stato.trascinando = true
            }
        }
    }
}

/** La scheda o la pagina in cima alla pila, ognuna con il suo stato salvato nel [custode]. */
@Composable
private fun CorpoGuscio(stato: StatoGuscioPc, custode: SaveableStateHolder, pagina: @Composable (Destinazione) -> Unit) {
    val nav = stato.nav
    val inCima = nav.destinazione
    val chiave: Any = if (inCima == null) nav.scheda.name else ChiavePagina(nav.pila.lastIndex, inCima)
    // La richiesta di "Collega" vale solo per le Impostazioni che ha aperto: se in cima c'è altro (Indietro prima che la
    // pagina abbia finito di scorrere, che annulla il suo scorsa()) si spegne, e dall'ingranaggio si riparte dall'alto.
    if (stato.impostazioniSuSoundCloud && inCima != Destinazione.Impostazioni) SideEffect { stato.soundCloudMostrato() }
    custode.SaveableStateProvider(chiave) {
        // Le Impostazioni sempre da qui (anche dopo lo scorrimento al pannello SoundCloud): cambiare chi le disegna
        // farebbe ripartire la pagina dall'alto. Sono le stesse del telefono, che le disegna da PaginaDestinazione
        // (Smistamento.kt): cambiandole qui, guardare anche là.
        if (inCima == Destinazione.Impostazioni) SchermataImpostazioni(stato.impostazioniSuSoundCloud, stato::soundCloudMostrato)
        else if (inCima != null) pagina(inCima)
        else when (nav.scheda) {
            // La Home del PC (R2): quella comune con le parti per le finestre larghe.
            Scheda.HOME -> SchermataHomePc(nav.apriImpostazioni, apriCerca = { stato.vaiAllaRicerca() }, apriLibreria = { stato.scegliScheda(Scheda.LIBRERIA) })
            Scheda.CERCA -> SchermataCerca(nav.apriImpostazioni, fuoco = stato.fuocoRicerca)
            Scheda.LIBRERIA -> SchermataLibreria(nav.apriImpostazioni, collegaSoundCloud = stato::collegaSoundCloud)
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

/** I tasti Coda e Testo della navigazione, accesi quando la loro linguetta è in vista ([inVista]). */
@Composable
private fun TastiPannello(inVista: Set<Linguetta>, apri: (Linguetta) -> Unit) {
    for (l in listOf(Linguetta.CODA, Linguetta.TESTO)) {
        TastoIcona(l.icona, l.nome, if (l == Linguetta.CODA) Modifier.bersaglioCoda() else Modifier, colore = coloreVoce(l in inVista), dimensione = 20.dp) { apri(l) }
    }
}

/**
 * Colonna (sotto 640 dp): Home, Cerca e Libreria in alto, con Coda e Testo a destra e, nella finestra vera, la
 * puntina "sempre in primo piano" (accesa nel colore delle voci scelte).
 */
@Composable
private fun SchedeInAlto(attiva: Scheda, inVista: Set<Linguetta>, scegli: (Scheda) -> Unit, apri: (Linguetta) -> Unit, finestra: ComandiFinestra?) {
    val tema = LocalTema.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Scheda.entries.forEach { s ->
                val scelta = s == attiva && inVista.isEmpty()
                val colore = coloreVoce(scelta)
                Column(
                    Modifier.weight(1f).fillMaxHeight().semantics { selected = scelta }
                        .clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) }.pointerHoverIcon(PointerIcon.Hand),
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
            TastiPannello(inVista, apri)
            if (finestra != null) {
                val acceso = finestra.sempreInPrimoPiano
                TastoIcona(ICONA_PUNTINA, if (acceso) "Togli da sempre in primo piano" else "Sempre in primo piano",
                    colore = coloreVoce(acceso), dimensione = 20.dp, alTocco = finestra::cambiaSempreInPrimoPiano)
            }
        }
        Divisore(verticale = false)
    }
}

/**
 * Icone a sinistra (da 640 a 1159 dp): le tre schede con l'etichetta sotto. Coda e Testo stanno solo nella barra del
 * lettore (11/12, Claudio: tolti i doppioni in fondo a questa colonna e alla barra laterale).
 */
@Composable
private fun BarraIcone(attiva: Scheda, scegli: (Scheda) -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxHeight().isola()) {
        Column(Modifier.width(MisureFinestra.BARRA_ICONE).fillMaxHeight().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(IconaBrotify, null, Modifier.padding(top = 4.dp, bottom = 8.dp).size(32.dp))
            Scheda.entries.forEach { s ->
                val scelta = s == attiva
                val colore = coloreVoce(scelta)
                Column(
                    Modifier.fillMaxWidth().height(64.dp).semantics { selected = scelta }
                        .clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) }.pointerHoverIcon(PointerIcon.Hand),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(40.dp, 28.dp).clip(tema.forme.piccola).background(if (scelta) tema.colori.accento.copy(alpha = 0.14f) else Color.Transparent),
                        contentAlignment = Alignment.Center) { Icon(s.icona, null, Modifier.size(20.dp), tint = colore) }
                    Spacer(Modifier.height(4.dp))
                    Text(etichetta(s), maxLines = 1, overflow = TextOverflow.Clip, style = tema.stileEtichetta(10.sp, colore))
                }
            }
        }
    }
}

/**
 * Il marchio in cima alla barra laterale: l'icona del programma e il nome nel carattere dei titoli, con il materiale
 * del tema nelle lettere (in Segnale l'accento acceso, come i suoi titoli).
 */
@Composable
private fun MarchioBarra() {
    val tema = LocalTema.current
    val base = tema.stileTitolo(22.sp)
    val stile = if (tema.id == IdTema.SEGNALE) base.copy(color = tema.colori.accento, shadow = Shadow(tema.colori.accento.copy(alpha = 0.6f), Offset.Zero, 10f))
        else base.copy(brush = tema.pennelloMateriale())
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(IconaBrotify, null, Modifier.size(30.dp))
        Spacer(Modifier.width(12.dp))
        Text(if (tema.caratteri.maiuscoloTitoli) Marchio.NOME.uppercase() else Marchio.NOME, style = stile, maxLines = 1)
    }
}

/**
 * Le isole della finestra (da 640 dp): navigazione, contenuto e pannello sono superfici staccate, nella forma dei
 * pannelli del tema; in Segnale, televideo, gli angoli a gradini.
 */
@Composable
private fun Modifier.isola(): Modifier {
    val tema = LocalTema.current
    val forma = if (tema.id == IdTema.SEGNALE) FORMA_ISOLA_SEGNALE else tema.forme.pannello
    return clip(forma).background(tema.colori.pannello.copy(alpha = 0.5f)).border(1.dp, tema.colori.bordo.copy(alpha = tema.colori.bordo.alpha * 0.8f), forma)
}

private val FORMA_ISOLA_SEGNALE = FormaAGradini(4.dp)

private val SOLIDO_TRASPARENTE = SolidColor(Color.Transparent)

/** La voce attiva della barra laterale: una tacca nell'accento sul bordo sinistro, oltre al fondo acceso. */
private fun Modifier.indicatoreVoce(colore: Color): Modifier = drawBehind {
    val alta = size.height * 0.5f
    drawRect(colore, Offset(0f, (size.height - alta) / 2), Size(3.dp.toPx(), alta))
}

/**
 * La luce in testa al contenuto: una sfumatura che resta ferma dietro le pagine e sfuma nel fondo dell'isola. Nelle pagine
 * di album, artista e playlist prende il [colore] della copertina ([coloreDellaCopertina], già scuro quanto basta per i
 * testi), più presente dell'accento; senza (altre pagine, copertina non ancora arrivata) è l'accento del tema. Il passaggio
 * dall'uno all'altro è morbido, immediato con "Riduci animazioni".
 */
@Composable
private fun LuceAmbiente(colore: Color?) {
    val tema = LocalTema.current
    val passaggio: AnimationSpec<Color> = if (LocalAnimazioniRidotte.current) snap() else tween(600)
    val alta by animateColorAsState(colore?.copy(alpha = ColoreCopertina.OPACITA_LUCE) ?: tema.colori.accento.copy(alpha = 0.13f), passaggio)
    val media by animateColorAsState(colore?.copy(alpha = 0.10f) ?: tema.colori.accento2.copy(alpha = 0.04f), passaggio)
    Box(Modifier.fillMaxWidth().height(340.dp).background(Brush.verticalGradient(listOf(alta, media, Color.Transparent))))
}

/**
 * Barra laterale (da 1160 dp, 240 dp): le schede con le scritte, poi le playlist della Libreria dal database, che
 * scorrono (un clic apre la playlist sopra la scheda), in fondo lo stato dell'allineamento col telefono.
 */
@Composable
private fun BarraLaterale(attiva: Scheda, scegli: (Scheda) -> Unit, apriPagina: (Destinazione) -> Unit) {
    val tema = LocalTema.current
    val playlist by LocalServizi.current.db.playlistViste().tutte().collectAsState(initial = emptyList())
    Row(Modifier.fillMaxHeight().isola()) {
        Column(Modifier.width(MisureFinestra.BARRA_LATERALE).fillMaxHeight().padding(top = 4.dp, bottom = 4.dp)) {
            MarchioBarra()
            Spacer(Modifier.height(4.dp))
            Scheda.entries.forEach { s ->
                val scelta = s == attiva
                val colore = coloreVoce(scelta)
                Row(
                    Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 8.dp).clip(tema.forme.piccola)
                        .background(if (scelta) Brush.horizontalGradient(listOf(tema.colori.accento.copy(alpha = 0.22f), tema.colori.accento.copy(alpha = 0.05f))) else SOLIDO_TRASPARENTE)
                        .then(if (scelta) Modifier.indicatoreVoce(tema.colori.accento) else Modifier)
                        .semantics { selected = scelta }.clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) }.pointerHoverIcon(PointerIcon.Hand)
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
                // I Preferiti in cima, come una playlist in cui si entra (11/12).
                item(key = "preferiti") {
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).clickable(onClickLabel = "Apri Preferiti") { apriPagina(Destinazione.Preferiti) }.pointerHoverIcon(PointerIcon.Hand)
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CopertinaPreferiti(32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Preferiti", style = tema.stileTesto(14.sp, FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (playlist.isEmpty()) item {
                    Text("Nessuna playlist", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
                items(playlist, key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).clickable(onClickLabel = "Apri ${p.nome}") { apriPagina(Destinazione.DiPlaylistLocale(p.id)) }.pointerHoverIcon(PointerIcon.Hand)
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Copertina(p.copertina, 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(p.nome, style = tema.stileTesto(14.sp, FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            RigaAllineamentoPc()
        }
    }
}

/**
 * Il pannello con le linguette Coda, Testo e In ascolto e il tasto che lo chiude. Ogni linguetta ha il suo stato
 * salvato. Senza brano (o senza lettore) il contenuto è uno stato vuoto, nella Coda con le proposte da ascoltare
 * ([CodaVuotaPc]); con un brano le schermate comuni del player:
 * la Coda (righe da 64 dp come sul telefono, "Salva" in una playlist), il Testo e il player stesso in piccolo, i cui
 * tasti Coda e Testo qui cambiano linguetta, Audio apre la pagina nel contenuto e Timer la sua al posto del player.
 * Nello schermo largo il Testo ha il tasto che lo stacca; staccato, la sua linguetta lascia il posto alla colonna
 * accanto ([ColonnaTesto]).
 */
@Composable
private fun PannelloLinguette(
    stato: StatoGuscioPc,
    custode: SaveableStateHolder,
    d: Disposizione,
    conBrano: Boolean,
    modifier: Modifier,
    misure: MisureElenco,
) {
    val tema = LocalTema.current
    val pannello = stato.pannello
    val l = pannello.visibile(d) ?: pannello.linguetta
    val testoAccanto = pannello.testoAccanto(d)
    // Un brano trascinato sul pannello della Coda (o, con un'altra linguetta, sulla linguetta Coda) va in coda.
    val codaInVista = l == Linguetta.CODA
    Column(modifier.usoDi(Parte.PANNELLO, pannello).then(if (codaInVista) Modifier.bersaglioCoda() else Modifier)) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Linguetta.entries.filter { !(testoAccanto && it == Linguetta.TESTO) }.forEach { voce ->
                val scelta = voce == l
                Box(
                    Modifier.fillMaxHeight().then(if (voce == Linguetta.CODA && !codaInVista) Modifier.bersaglioCoda() else Modifier).semantics { selected = scelta }
                        .clickable(role = Role.Tab, onClickLabel = voce.nome) { pannello.scegli(voce) }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(voce.nome, maxLines = 1, style = tema.stileTesto(14.sp, if (scelta) FontWeight.Bold else FontWeight.Normal, coloreVoce(scelta)))
                    Box(Modifier.align(Alignment.BottomCenter).width(24.dp).height(2.dp).background(if (scelta) tema.colori.accento else Color.Transparent))
                }
            }
            Spacer(Modifier.weight(1f))
            if (l == Linguetta.TESTO && d.fascia == LayoutFinestra.LARGO) {
                TastoIcona(ICONA_STACCA, "Stacca il testo accanto alla coda", colore = tema.colori.testoTenue, dimensione = 18.dp, alTocco = pannello::staccaTesto)
            }
            TastoIcona(Icone.chiudi, "Chiudi il pannello", colore = tema.colori.testoTenue, dimensione = 18.dp) { pannello.chiudi() }
        }
        Divisore(verticale = false)
        custode.SaveableStateProvider("pannello ${l.name}") {
            CompositionLocalProvider(LocalMisureElenco provides misure) { Box(Modifier.fillMaxSize()) {
                if (!conBrano && l == Linguetta.CODA) CodaVuotaPc()
                else if (!conBrano) StatoVuoto(l.titoloVuoto, l.spiegazioneVuota)
                else when (l) {
                    Linguetta.CODA -> {
                        val azioni = LocalAzioniBrano.current
                        SchermataCoda(chiudi = pannello::chiudi, indietroAttivo = false, aCapo = true) { brani -> AzioneTesto("Salva") { azioni.aggiungiAPlaylist(brani) } }
                    }
                    Linguetta.TESTO -> SchermataTesto(chiudi = { pannello.scegli(Linguetta.IN_ASCOLTO) }, indietroAttivo = false)
                    Linguetta.IN_ASCOLTO -> PlayerNelPannello(stato)
                }
            } }
        }
    }
}

/**
 * Il Testo staccato, in una colonna accanto al pannello (schermo largo): la stessa schermata della linguetta con lo
 * stesso stato salvato, e il tasto che lo rimette fra le linguette. "Torna al player" porta il pannello sulla
 * linguetta In ascolto, come nella linguetta.
 */
@Composable
private fun ColonnaTesto(stato: StatoGuscioPc, custode: SaveableStateHolder, conBrano: Boolean, modifier: Modifier, misure: MisureElenco) {
    val tema = LocalTema.current
    val pannello = stato.pannello
    Column(modifier.usoDi(Parte.PANNELLO, pannello)) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(Linguetta.TESTO.nome, maxLines = 1, style = tema.stileTesto(14.sp, FontWeight.Bold, coloreVoce(true)))
            Spacer(Modifier.weight(1f))
            TastoIcona(ICONA_RIATTACCA, "Rimetti il testo nel pannello", colore = tema.colori.testoTenue, dimensione = 18.dp, alTocco = pannello::riattaccaTesto)
        }
        Divisore(verticale = false)
        custode.SaveableStateProvider("pannello ${Linguetta.TESTO.name}") {
            CompositionLocalProvider(LocalMisureElenco provides misure) { Box(Modifier.fillMaxSize()) {
                if (!conBrano) StatoVuoto(Linguetta.TESTO.titoloVuoto, Linguetta.TESTO.spiegazioneVuota)
                else SchermataTesto(chiudi = { pannello.scegli(Linguetta.IN_ASCOLTO) }, indietroAttivo = false)
            } }
        }
    }
}

/** Le icone della puntina e del Testo che si stacca e si riattacca, disegnate come le altre del PC (tratti su 24 dp). */
internal val ICONA_PUNTINA = iconaPc("puntina", "M9 4h6", "M10 4v6l-3 4h10l-3-4V4", "M12 14v6")
private val ICONA_STACCA = iconaPc("stacca", "M3 5h8v14H3z", "M14 5h7v14h-7z")
private val ICONA_RIATTACCA = iconaPc("riattacca", "M3 5h18v14H3z", "M16 12H9", "M12 9l-3 3 3 3")

/**
 * La linguetta In ascolto è la versione piccola della vista: il player del comune largo al massimo 420 dp, con la
 * copertina limitata all'altezza che il pannello le lascia (senza copertina se non c'è posto; sotto il minimo del
 * player scorre invece di schiacciarsi). In alto il tasto che apre la vista grande. La freccia giù chiude il pannello.
 */
@Composable
private fun PlayerNelPannello(stato: StatoGuscioPc) {
    val pannello = stato.pannello
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val largo = minOf(maxWidth, 420.dp)
        val copertina = minOf(largo - MisureFinestra.MARGINE_COPERTINA_COLONNA, maxHeight - MisureFinestra.PLAYER_SENZA_COPERTINA).coerceAtLeast(0.dp)
        PlayerScorrevole(copertina, Modifier.width(largo).fillMaxHeight()) {
            PlayerDelPc(stato, chiudi = pannello::chiudi, copertina = copertina, indietroAttivo = false) {
                TastoIcona(ICONA_ALLARGA, "Apri In ascolto a tutta finestra", colore = LocalTema.current.colori.testoTenue, dimensione = 20.dp,
                    alTocco = stato::apriInAscolto)
            }
        }
    }
}
