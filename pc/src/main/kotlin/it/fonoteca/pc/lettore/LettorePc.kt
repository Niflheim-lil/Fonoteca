package it.fonoteca.pc.lettore

import it.fonoteca.dati.chiave
import it.fonoteca.pc.suono.AscoltatoreMotore
import it.fonoteca.pc.suono.MotivoCambio
import it.fonoteca.pc.suono.MotivoFermata
import it.fonoteca.pc.suono.MotoreAudio
import it.fonoteca.player.ArrivoRadio
import it.fonoteca.player.AscoltoAperto
import it.fonoteca.player.CodaRadio
import it.fonoteca.player.GuidaRadio
import it.fonoteca.player.Lettore
import it.fonoteca.player.OrdineCasuale
import it.fonoteca.player.OrdineCoda
import it.fonoteca.player.OrigineVoce
import it.fonoteca.player.PassaggioBrano
import it.fonoteca.player.RadioAFineCoda
import it.fonoteca.player.RegolaAscolto
import it.fonoteca.player.RegolaPrecedente
import it.fonoteca.player.RegoleCoda
import it.fonoteca.player.RicercaRadio
import it.fonoteca.player.Ripeti
import it.fonoteca.player.SceltaSuona
import it.fonoteca.player.StatoCoda
import it.fonoteca.player.StatoPlayer
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Il lettore del PC: la coda, il brano in ascolto e lo stato che leggono le schermate, sopra un [MotoreAudio] che non
 * conosce la coda. Si comporta come il telefono (Riproduzione, ServizioFonoteca e quello che fa Media3) usando le regole
 * comuni di RegoleLettore.kt; dove il telefono si affida a Media3 le regole ne imitano la tabella.
 *
 * Chi comanda è il lettore: a ogni cambio di brano il Motore svuota il posto del successivo, e il lettore risponde
 * sempre con [MotoreAudio.impostaSuccessivo], come dopo ogni cambio di coda, ordine, ripeti o casuale. Gli errori li
 * decide il Motore (terzo brano rotto di fila, YouTube che rifiuta): qui si seguono i suoi eventi.
 *
 * Nessuna richiesta senza play: caricare o ripristinare la coda, cambiare ripeti o casuale, aggiungere in coda non
 * toccano il Motore finché non si preme play; la radio a fine coda si chiede solo quando il brano è nel Motore.
 *
 * Comandi ed eventi si usano solo sul thread di [principale] (sul PC Dispatchers.Main di Swing, nelle prove quello di
 * prova): gli eventi del Motore e le risposte della radio vi si riportano da soli.
 */
class LettorePc(
    private val motore: MotoreAudio,
    principale: CoroutineDispatcher,
    private val ganci: GanciLettore = object : GanciLettore {},
    private val caso: Random = Random.Default,
    private val orologio: () -> Long = System::currentTimeMillis,
) : Lettore, AutoCloseable {
    /** Una voce della coda: lo stesso brano può esserci due volte, la voce è una sola (si confronta per identità). */
    private class Voce(val brano: Brano, val origine: OrigineVoce) {
        val chiave = brano.chiave()
    }

    private val ambito = CoroutineScope(SupervisorJob() + principale)

    private val _stato = MutableStateFlow(StatoPlayer())
    override val stato: StateFlow<StatoPlayer> = _stato.asStateFlow()
    private val _coda = MutableStateFlow(StatoCoda())
    override val coda: StateFlow<StatoCoda> = _coda.asStateFlow()
    private val _inAscolto = MutableStateFlow<String?>(null)
    override val inAscolto: StateFlow<String?> = _inAscolto.asStateFlow()
    override val modoRadio: Flow<ModoRadio> = ganci.modoRadio
    private val guida = GuidaRadio()
    override val ricercaRadio: StateFlow<RicercaRadio?> = guida.stato
    override val alCambioBrano = mutableListOf<(Brano?) -> Unit>()

    // ---- La coda
    private var voci: List<Voce> = emptyList()
    private var corrente: Voce? = null
    private var ripeti = Ripeti.NO
    private var casuale = false
    /** Le chiavi suonate in questo giro del casuale, l'ultima è quella in ascolto. */
    private var giro: List<String> = emptyList()
    /** Il successivo detto al Motore (il brano dopo la fine di questo) e se col casuale apre un giro nuovo. */
    private var piano: Voce? = null
    private var pianoGiroNuovo = false
    /** Gli id dei semi della radio a fine coda già chiesti con questa coda. */
    private val semiUsati = mutableSetOf<String>()
    /**
     * I semi la cui ricerca non ha ancora risposto: a coda finita il telefono richiederebbe lo stesso seme, qui si
     * aspetta la risposta in volo, che trova la coda finita e fa ripartire la musica (una ricerca per seme).
     */
    private val semiInVolo = mutableSetOf<String>()
    /** Cresce a ogni coda nuova: la radio chiesta per una coda di prima, se risponde dopo, non si aggiunge a questa. */
    private var sessione = 0

    // ---- Il suono
    /** Il Motore ha il brano in ascolto: dopo il primo play (prima, coda ripristinata o caricata, nessuna richiesta). */
    private var nelMotore = false
    /** L'ultimo brano aperto nel Motore di cui non è ancora arrivato il cambio: gli eventi di prima non valgono più. */
    private var atteso: Brano? = null
    /** [atteso] è arrivato col tasto Successivo (prossimo() del Motore): vale anche il suo cambio automatico. */
    private var attesoColProssimo = false
    /** Come playWhenReady di Media3: resta vero a coda finita (un salto la fa ripartire). */
    private var vuoleSuonare = false
    /** Coda finita (ENDED del telefono): il brano resta, play lo fa ripartire da capo. */
    private var finita = false
    /** Fermo dopo un errore (IDLE del telefono): terzo brano rotto, YouTube che rifiuta, errore senza brano dopo. */
    private var fermoPerErrore = false
    /** L'ultimo evento è un errore: il cambio che segue non è un brano finito da solo, la fine non è una coda finita. */
    private var dopoErrore = false
    /** La coda vale come pronta anche senza Motore (ripristinata, o "In coda" che sul telefono la prepara). */
    private var pronta = false
    private var inCaricamento = false
    private var posizioneMs = 0L
    /**
     * Il punto di un salto nel brano finché il Motore non lo raggiunge: fino ad allora manda ancora la posizione vecchia
     * (FFmpeg si riapre), e la barra, il Testo e "precedente oltre 3 s" non devono tornarci. Media3 aggiorna subito.
     */
    private var saltoAtteso: Long? = null
    /** L'ultimo modo della radio scelto qui: la lettura del salvato potrebbe non averlo ancora visto. Null = quello salvato. */
    private var modoScelto: ModoRadio? = null
    private var durataMs: Long? = null
    private var ascolto: AscoltoAperto? = null
    /**
     * Il brano in ascolto ha suonato in questa sessione (W7d, decisione di Claudio del 03/12: conta solo l'ascolto
     * vero). Prima, coda ripristinata o brano aperto in pausa, il campione non annota niente e chiudere non scrive.
     */
    private var haSuonato = false
    /**
     * Da dove parte il tratto che sta suonando: 0, o il punto salvato del brano ripristinato (che non è stato ascoltato
     * adesso). Prima che il brano suoni segue ogni salto della barra; dopo, un salto indietro chiude il tratto.
     */
    private var ascoltoDaMs = 0L
    /** Il punto più avanti del tratto in corso (campionato ogni 2 s e al salto), separato dal massimo comune dell'ascolto. */
    private var massimoTrattoMs = 0L
    /** I millisecondi dei tratti già suonati e chiusi da un salto indietro. */
    private var suonatiPrimaMs = 0L
    private var avvisaCambio = false

    private val indice: Int get() = corrente?.let { c -> voci.indexOfFirst { it === c } } ?: -1
    private val chiavi: List<String> get() = voci.map { it.chiave }

    /** Come sul telefono: la coda non è ferma per errore né finita (STATE_IDLE / STATE_ENDED). */
    private val attivo: Boolean get() = corrente != null && !finita && !fermoPerErrore && (nelMotore || pronta)
    private val inRiproduzione: Boolean get() = nelMotore && vuoleSuonare && !finita && !fermoPerErrore

    private val eventi = object : AscoltatoreMotore {
        override fun alCambio(brano: Brano, motivo: MotivoCambio) = sulPrincipale { cambioDalMotore(brano, motivo) }
        override fun allaFine() = sulPrincipale { fineDalMotore() }
        override fun alErrore(brano: Brano, rifiuto: Boolean) = sulPrincipale { if (valido()) dopoErrore = true }
        override fun allaFermata(brano: Brano, motivo: MotivoFermata) = sulPrincipale {
            if (valido()) { vuoleSuonare = false; fermoPerErrore = true; dopoErrore = false; pubblica(); ganci.fermata(motivo) }
        }
        // Come pause() del telefono nel timer: playWhenReady falso, il brano resta e play riprende.
        override fun allaPausaDelTimer() = sulPrincipale { if (valido()) { vuoleSuonare = false; pubblica() } }
        override fun allaPosizione(posizioneMs: Long, durataMs: Long?) = sulPrincipale {
            if (valido() && raggiuntoIlSalto(posizioneMs)) {
                this@LettorePc.posizioneMs = posizioneMs; durataMs?.let { this@LettorePc.durataMs = it }
                // La prova che il suono avanza: non basta aver premuto play (l'apertura può fallire o restare in caricamento).
                if (inRiproduzione && !haSuonato && posizioneMs > ascoltoDaMs) {
                    haSuonato = true
                    ascolto = ascolto?.copy(inizio = orologio())
                }
                pubblica()
            }
        }
        override fun alCaricamento(inCaricamento: Boolean) = sulPrincipale {
            if (nelMotore) { this@LettorePc.inCaricamento = inCaricamento; pubblica() }
        }
    }

    init {
        motore.ascoltatore = eventi
        // Come il telefono: ogni 2 s, anche in pausa, si annota fin dove è arrivato l'ascolto (cronologia); sul PC solo
        // dopo che il brano ha suonato in questa sessione.
        ambito.launch {
            while (isActive) {
                delay(RegolaAscolto.CAMPIONE_MS)
                if (haSuonato) {
                    ascolto = RegolaAscolto.campiona(ascolto, corrente?.chiave, posizioneMs)
                    massimoTrattoMs = maxOf(massimoTrattoMs, posizioneMs)
                }
            }
        }
    }

    private fun sulPrincipale(azione: () -> Unit) { ambito.launch { azione() } }

    /** Un evento del Motore vale se il Motore ha il nostro brano e non c'è un'apertura in volo. */
    private fun valido() = nelMotore && atteso == null

    /** Dopo un salto vale solo una posizione vicina al punto nuovo (la prima azzera l'attesa); senza salto, ogni posizione. */
    private fun raggiuntoIlSalto(ms: Long): Boolean {
        val s = saltoAtteso ?: return true
        if (ms !in s..s + TOLLERANZA_SALTO_MS) return false
        saltoAtteso = null
        return true
    }

    // ---------------------------------------------------------------- Coda ripristinata

    /**
     * La coda salvata (W7a), ferma sul brano [indice] al punto [posizioneMs]: non chiama il Motore e non chiede
     * indirizzi. Come sul telefono vale già come coda pronta: toccare quel brano fa solo play da quel punto. Il punto
     * salvato non conta come ascoltato (W7d): in cronologia vanno solo i secondi suonati da lì in poi.
     */
    fun ripristina(brani: List<Brano>, indice: Int, posizioneMs: Long) {
        // Come ripristinaCoda del telefono: se intanto si è già messo qualcosa in coda non si tocca niente.
        if (brani.isEmpty() || voci.isNotEmpty()) return
        lasciaIlMotore()
        guida.ferma(); codaNuovaPerLaRadio()
        voci = brani.map { Voce(it, OrigineVoce.SCELTA) }
        val v = voci[indice.coerceIn(0, voci.size - 1)]
        vuoleSuonare = false; finita = false; fermoPerErrore = false; dopoErrore = false; pronta = true
        giro = listOf(v.chiave)
        cambiaCorrente(v, PassaggioBrano.CODA_NUOVA, posizioneMs.coerceAtLeast(0))
        pubblica()
    }

    // ---------------------------------------------------------------- Comandi

    override fun suona(brani: List<Brano>, indice: Int) {
        when (val s = RegoleCoda.suona(brani, indice, corrente?.chiave, attivo)) {
            SceltaSuona.Niente -> {}
            SceltaSuona.GiaInAscolto -> if (!inRiproduzione) playPausa()
            is SceltaSuona.CodaNuova -> {
                guida.ferma(); codaNuovaPerLaRadio()
                motore.codaNuova()
                voci = brani.map { Voce(it, OrigineVoce.SCELTA) }
                pronta = true
                giro = listOf(voci[s.indice].chiave)
                passaA(voci[s.indice], PassaggioBrano.CODA_NUOVA, suona = true)
            }
        }
    }

    override fun playPausa() {
        val v = corrente ?: return
        if (inRiproduzione) { vuoleSuonare = false; motore.pausa(); pubblica(); return }
        vuoleSuonare = true
        when {
            // Coda ripristinata o caricata: il primo play apre il brano dal punto salvato.
            !nelMotore -> {
                finita = false; fermoPerErrore = false
                apriNelMotore(v, posizioneMs, suona = true); radioSeServe()
            }
            // Coda finita: da capo (il Motore lo fa da sé).
            finita -> { finita = false; posizioneMs = 0; motore.riprendi() }
            // Fermo per errore: si riprova da dov'era, come prepare() e play() del telefono.
            fermoPerErrore -> { fermoPerErrore = false; dopoErrore = false; motore.salta(posizioneMs); motore.riprendi() }
            else -> motore.riprendi()
        }
        pubblica()
    }

    override fun successivo() {
        if (corrente == null) return
        val dest = if (casuale) {
            val p = piano
            val passo = if (ripeti != Ripeti.UNO && p != null && voci.any { it === p }) OrdineCasuale.Passo(voci.indexOfFirst { it === p }, pianoGiroNuovo)
            else OrdineCasuale.successivo(chiavi, indice, giro, ripeti, caso) ?: return
            voci[passo.indice].also { giro = if (passo.giroNuovo) listOf(it.chiave) else giro + it.chiave }
        } else voci[OrdineCoda.successivo(indice, voci.size, ripeti) ?: return]
        if (dest === corrente) { daCapo(PassaggioBrano.RIPETI_UNO); return }
        // Mentre suona, il brano già detto al Motore come successivo (forse già preparato) passa con prossimo():
        // niente seconda apertura, niente seconda richiesta del suo indirizzo.
        if (inRiproduzione && dest === piano) { passaColProssimo(dest); return }
        passaA(dest, PassaggioBrano.A_MANO, suona = vuoleSuonare && !fermoPerErrore)
    }

    override fun precedente() {
        if (corrente == null) return
        val i = indice
        val prima = if (casuale) OrdineCasuale.precedente(chiavi, i, giro) else OrdineCoda.precedente(i, voci.size, ripeti)
        val dove = RegolaPrecedente.dove(i, posizioneMs, prima)
        if (dove == i) { daCapo(null); return }
        val dest = voci[dove]
        if (casuale) {
            // Si torna indietro nel giro: quello che si lascia non conta più come suonato.
            val k = giro.dropLast(1).lastIndexOf(dest.chiave)
            giro = if (k >= 0) giro.take(k + 1) else listOf(dest.chiave)
        }
        passaA(dest, PassaggioBrano.A_MANO, suona = vuoleSuonare && !fermoPerErrore)
    }

    override fun vaiA(ms: Long) {
        if (corrente == null) return
        saltaNelBrano(ms.coerceAtLeast(0))
        pubblica()
    }

    override fun vaiAlBrano(indice: Int) {
        val v = voci.getOrNull(indice) ?: return
        if (v === corrente) {
            // Lo stesso brano: da capo e play, senza cambio di brano (seekTo del telefono).
            vuoleSuonare = true; finita = false; fermoPerErrore = false; dopoErrore = false
            posizioneMs = 0
            if (nelMotore) { motore.salta(0); motore.riprendi() } else { apriNelMotore(v, 0, suona = true); radioSeServe() }
            pubblica()
            return
        }
        if (casuale) giro = giro + v.chiave
        passaA(v, PassaggioBrano.A_MANO, suona = true)
    }

    override fun suonaDopo(b: Brano) = inserisci(RegoleCoda.posizioneSuonaDopo(indice, voci.size), listOf(Voce(b, OrigineVoce.SCELTA)))

    override fun aggiungiInCoda(b: Brano) = aggiungiInCoda(listOf(b))

    override fun aggiungiInCoda(brani: List<Brano>) {
        if (brani.isEmpty()) return
        // Il telefono prepara la coda ferma (prepare): qui vale come pronta, ma senza chiedere niente.
        if (!nelMotore) pronta = true
        inserisci(RegoleCoda.posizioneInCoda(indice, voci.map { it.origine }), brani.map { Voce(it, OrigineVoce.A_MANO) })
    }

    override fun avviaRadio(b: Brano, m: ModoRadio) {
        modoScelto = m
        ganci.salvaModoRadio(m)
        suona(listOf(b))
    }

    override fun togliSuggerimenti() {
        guida.ferma()
        togliRadioDopoIlCorrente()
        aggiornaSuccessivo()
        pubblica()
    }

    override fun cambiaModoRadio(m: ModoRadio) {
        modoScelto = m
        ganci.salvaModoRadio(m)
        togliRadioDopoIlCorrente()
        val seme = corrente?.brano
        if (m == ModoRadio.SPENTA || seme == null) {
            guida.ferma()
        } else {
            val turno = guida.inizia(m, seme)
            ganci.rifaiRadio(seme, voci.map { it.brano }, m) { nuovi -> sulPrincipale { radioRifatta(turno, nuovi) } }
        }
        aggiornaSuccessivo()
        pubblica()
    }

    /**
     * Toglie la voce [indice]. Il brano in ascolto lascia il posto come in Media3 (removeMediaItem): al brano dopo
     * secondo ripeti (con "ripeti uno" nessuno); se non ce n'è, al primo della coda, fermo come a coda finita.
     */
    override fun togli(indice: Int) {
        val v = voci.getOrNull(indice) ?: return
        if (v !== corrente) {
            voci = voci.filterIndexed { k, _ -> k != indice }
            aggiornaSuccessivo(rifai = piano === v)
            pubblica()
            return
        }
        val dopo = when {
            ripeti == Ripeti.UNO -> null
            casuale -> OrdineCasuale.successivo(chiavi, indice, giro, ripeti, caso)?.let { voci[it.indice] }
            else -> OrdineCoda.successivo(indice, voci.size, ripeti)?.let { voci[it] }
        }?.takeIf { it !== v }
        voci = voci.filterIndexed { k, _ -> k != indice }
        semiUsati.clear()
        when {
            voci.isEmpty() -> {
                codaNuovaPerLaRadio()
                lasciaIlMotore()
                vuoleSuonare = false; finita = false; fermoPerErrore = false; dopoErrore = false; pronta = false
                cambiaCorrente(null, PassaggioBrano.CODA_NUOVA)
                pubblica()
            }
            dopo != null -> {
                if (casuale) giro = giro + dopo.chiave
                passaA(dopo, PassaggioBrano.CODA_NUOVA, suona = vuoleSuonare && !finita && !fermoPerErrore)
            }
            else -> {
                val primo = voci[0]
                if (casuale) giro = listOf(primo.chiave)
                passaA(primo, PassaggioBrano.CODA_NUOVA, suona = false)
                finita = true
                pubblica()
            }
        }
    }

    override fun sposta(da: Int, a: Int) {
        if (da == a || da !in voci.indices || a !in voci.indices) return
        voci = voci.toMutableList().apply { add(a, removeAt(da)) }
        aggiornaSuccessivo()
        pubblica()
    }

    override fun casuale() {
        casuale = !casuale
        giro = listOfNotNull(corrente?.chiave)
        aggiornaSuccessivo(rifai = true)
        pubblica()
    }

    override fun cambiaRipeti() {
        ripeti = OrdineCoda.ripetiDopo(ripeti)
        aggiornaSuccessivo(rifai = true)
        pubblica()
    }

    override fun mescolaIlResto() {
        val da = indice + 1
        if (corrente == null || voci.size - da < 2) return
        val resto = voci.drop(da)
        val ordine = CodaRadio.mescola(resto.map { it.origine == OrigineVoce.RADIO }, caso)
        voci = voci.take(da) + ordine.map { resto[it] }
        aggiornaSuccessivo(rifai = true)
        pubblica()
    }

    override fun svuota() {
        guida.ferma()
        val v = corrente ?: return
        voci = listOf(v)
        aggiornaSuccessivo()
        pubblica()
    }

    /** Chiude l'ascolto in corso (il lettore si chiude, come onDestroy del telefono) e smette di seguire il Motore. */
    override fun close() {
        chiudiAscolto(PassaggioBrano.USCITA)
        if (motore.ascoltatore === eventi) motore.ascoltatore = null
        ambito.cancel()
    }

    // ---------------------------------------------------------------- Eventi del Motore

    private fun cambioDalMotore(b: Brano, motivo: MotivoCambio) {
        if (!nelMotore) return
        val a = atteso
        when {
            // La conferma della nostra apertura (o un cambio di prima, superato da un'apertura in volo). Dopo prossimo()
            // conferma anche il passaggio da solo allo stesso brano, arrivato prima che il Motore leggesse il comando.
            a != null -> if ((motivo == MotivoCambio.COMANDO || attesoColProssimo) && a.chiave() == b.chiave()) atteso = null
            motivo == MotivoCambio.AUTO -> passatoDaSolo(b)
        }
        // Il Motore ha svuotato il posto del successivo: si risponde sempre.
        aggiornaSuccessivo(rifai = true)
        pubblica()
    }

    /** Il Motore è passato da solo al successivo che gli avevamo detto (o, dopo un errore, a quello dopo il rotto). */
    private fun passatoDaSolo(b: Brano) {
        val prima = corrente
        val p = piano
        val nuova = p?.takeIf { v -> v.chiave == b.chiave() && voci.any { it === v } } ?: cercaDopo(b.chiave())
        if (nuova == null) {
            // Il brano del Motore non è più in coda (tolto mentre passava): si va dove dicono le regole adesso.
            val altro = p?.takeIf { v -> voci.any { it === v } }
            if (altro != null) passaA(altro, PassaggioBrano.DA_SOLO, suona = true)
            else { finita = true; prima?.let { apriNelMotore(it, 0, suona = false) } }
            return
        }
        val passaggio = when {
            dopoErrore -> PassaggioBrano.A_MANO
            nuova === prima -> PassaggioBrano.RIPETI_UNO
            else -> PassaggioBrano.DA_SOLO
        }
        if (casuale) giro = if (pianoGiroNuovo && nuova === p) listOf(nuova.chiave) else giro + nuova.chiave
        dopoErrore = false; finita = false; fermoPerErrore = false
        cambiaCorrente(nuova, passaggio)
        radioSeServe()
    }

    private fun fineDalMotore() {
        if (!valido()) return
        if (dopoErrore) {
            // Errore ripetuto senza un brano dopo: il telefono resta fermo sull'errore (IDLE), non è una coda finita.
            dopoErrore = false; fermoPerErrore = true
        } else {
            finita = true
            radioSeServe(ripartiAllaFine = true)
        }
        pubblica()
    }

    // ---------------------------------------------------------------- Radio

    /**
     * La radio a fine coda (ServizioFonoteca.radioSeServe): solo col brano nel Motore, mai prima del play, e una sola
     * ricerca alla volta per seme ([semiInVolo]).
     */
    private fun radioSeServe(ripartiAllaFine: Boolean = false) {
        if (!nelMotore) return
        val brani = voci.map { it.brano }
        val seme = RadioAFineCoda.semeDaChiedere(brani, indice, ripeti, semiUsati, ripartiAllaFine) ?: return
        if (seme.id in semiInVolo) return
        semiUsati += seme.id; semiInVolo += seme.id
        val s = sessione
        ganci.radioAFineCoda(seme, brani, modoScelto) { nuovi -> sulPrincipale { radioArrivata(s, seme, nuovi, ripartiAllaFine) } }
    }

    /**
     * I brani della radio a fine coda chiesti nella sessione [s]. Come il telefono decide sulla coda di adesso; in più
     * una risposta per una coda di prima si scarta e i brani che intanto sono già in coda non si aggiungono di nuovo.
     */
    private fun radioArrivata(s: Int, seme: Brano, nuovi: List<Brano>, ripartiAllaFine: Boolean) {
        if (s != sessione) return
        semiInVolo -= seme.id
        if (corrente == null) return
        val radio = RadioAFineCoda.senzaDoppioni(nuovi, voci.map { it.brano }).map { Voce(it, OrigineVoce.RADIO) }
        when (RadioAFineCoda.arrivo(radio.size, voci.size, indice, finita, ripartiAllaFine)) {
            // Lista vuota: si riprova al prossimo cambio di brano, mai subito (niente giri di richieste).
            ArrivoRadio.RIPROVA_DOPO -> semiUsati -= seme.id
            ArrivoRadio.LASCIA -> {}
            // Il telefono riparte con un salto (seekTo): per la cronologia il brano finito non risulta completato.
            ArrivoRadio.RIPARTI_DAL_SUCCESSIVO ->
                voci.getOrNull(indice + 1)?.let { passaA(it, PassaggioBrano.A_MANO, suona = true, entrataLunga = true) }
            ArrivoRadio.AGGIUNGI -> { voci = voci + radio; aggiornaSuccessivo(); pubblica() }
            ArrivoRadio.AGGIUNGI_E_RIPARTI -> {
                voci = voci + radio
                passaA(radio[0], PassaggioBrano.A_MANO, suona = true, entrataLunga = true)
            }
        }
    }

    /** Una coda nuova: i semi si possono chiedere di nuovo e le risposte per la coda di prima non valgono più. */
    private fun codaNuovaPerLaRadio() {
        semiUsati.clear(); semiInVolo.clear()
        sessione++
    }

    /** I brani della radio rifatta dopo un cambio di modo (Riproduzione.cambiaModoRadio), se il turno è ancora quello. */
    private fun radioRifatta(turno: Int, nuovi: List<Brano>) {
        if (!guida.arrivati(turno, nuovi.size)) return
        togliRadioDopoIlCorrente()
        val radio = RadioAFineCoda.senzaDoppioni(nuovi, voci.map { it.brano }).map { Voce(it, OrigineVoce.RADIO) }
        if (radio.isEmpty()) guida.ferma() else voci = voci + radio
        aggiornaSuccessivo()
        pubblica()
    }

    private fun togliRadioDopoIlCorrente() {
        val via = CodaRadio.daTogliere(indice, voci.map { it.origine == OrigineVoce.RADIO }).toSet()
        if (via.isNotEmpty()) voci = voci.filterIndexed { k, _ -> k !in via }
    }

    // ---------------------------------------------------------------- Interni

    /** Il brano in ascolto diventa [v]: cronologia, posizione, avviso ad [alCambioBrano]. Il Motore non c'entra. */
    private fun cambiaCorrente(v: Voce?, passaggio: PassaggioBrano, daMs: Long = 0) {
        chiudiAscolto(passaggio)
        corrente = v
        ascolto = RegolaAscolto.apri(v?.brano, orologio())
        haSuonato = false
        ascoltoDaMs = daMs
        massimoTrattoMs = daMs
        suonatiPrimaMs = 0
        posizioneMs = daMs
        durataMs = null
        avvisaCambio = true
    }

    /**
     * L'ascolto aperto è sempre quello del brano in ascolto: si chiude una volta sola, poi non c'è più. Le regole della
     * W5b restano quelle comuni ("saltato" dalla posizione raggiunta, come il telefono), ma la soglia dei 5 s e i
     * secondi scritti sono quelli suonati, tratto per tratto da [ascoltoDaMs]: un brano ripristinato a 2:00 e suonato 10 s vale 10 s.
     */
    private fun chiudiAscolto(passaggio: PassaggioBrano) {
        val a = ascolto
        ascolto = null
        val brano = corrente?.brano ?: return
        if (a == null || !haSuonato) return
        val suonati = ((suonatiPrimaMs + maxOf(0L, maxOf(massimoTrattoMs, posizioneMs) - ascoltoDaMs)) / 1000).toInt()
        if (suonati < RegolaAscolto.SOGLIA_SECONDI) return
        RegolaAscolto.chiudi(a, passaggio)?.let { ganci.ascolto(it.copy(secondi = suonati), brano) }
    }

    /**
     * Si passa alla voce [v] dall'inizio. Col brano già nel Motore (o se deve suonare) lo si apre lì; altrimenti si
     * cambia solo la coda, senza richieste. [entrataLunga]: la musica riparte con la radio a coda finita.
     */
    private fun passaA(v: Voce, passaggio: PassaggioBrano, suona: Boolean, entrataLunga: Boolean = false) {
        finita = false; fermoPerErrore = false; dopoErrore = false
        vuoleSuonare = suona
        cambiaCorrente(v, passaggio)
        if (nelMotore || suona) { apriNelMotore(v, 0, suona, entrataLunga); radioSeServe() }
        pubblica()
    }

    /** Lo stesso brano dalla posizione 0 (precedente oltre 3 s; successivo su una coda di un brano con "ripeti tutto"). */
    private fun daCapo(passaggio: PassaggioBrano?) {
        if (passaggio != null) corrente?.let { cambiaCorrente(it, passaggio) }
        saltaNelBrano(0)
        pubblica()
    }

    /** Un salto nel brano; a coda finita, come Media3, il salto fa ripartire la musica se doveva suonare. */
    private fun saltaNelBrano(ms: Long) {
        if (!haSuonato) {
            ascoltoDaMs = ms
            massimoTrattoMs = ms
        } else if (ms < ascoltoDaMs) {
            suonatiPrimaMs += maxOf(0L, maxOf(massimoTrattoMs, posizioneMs) - ascoltoDaMs)
            ascoltoDaMs = ms
            massimoTrattoMs = ms
        }
        posizioneMs = ms
        if (nelMotore) {
            saltoAtteso = ms.coerceAtMost(durataMs?.let { it - 500 } ?: Long.MAX_VALUE).coerceAtLeast(0)
            motore.salta(ms)
            if (finita && vuoleSuonare) motore.riprendi()
        }
        finita = false
    }

    private fun apriNelMotore(v: Voce, daMs: Long, suona: Boolean, entrataLunga: Boolean = false) {
        nelMotore = true
        atteso = v.brano; attesoColProssimo = false; saltoAtteso = null
        piano = null
        inCaricamento = suona
        motore.apri(v.brano, daMs, suona, entrataLunga)
    }

    /**
     * Il tasto Successivo verso [v], il successivo che il Motore conosce già: lo si fa passare lì con prossimo(), come
     * un'apertura (si aspetta il suo cambio di brano). Se nel frattempo il Motore ci è passato da solo, il suo cambio
     * automatico vale come conferma e prossimo() non trova un successivo: non succede altro.
     */
    private fun passaColProssimo(v: Voce) {
        finita = false; fermoPerErrore = false; dopoErrore = false
        cambiaCorrente(v, PassaggioBrano.A_MANO)
        atteso = v.brano; attesoColProssimo = true; saltoAtteso = null
        piano = null
        inCaricamento = true
        motore.prossimo()
        radioSeServe()
        pubblica()
    }

    private fun lasciaIlMotore() {
        if (nelMotore) motore.ferma()
        nelMotore = false; atteso = null; attesoColProssimo = false; saltoAtteso = null; piano = null; inCaricamento = false
    }

    /** La voce con [chiave] dopo quella in ascolto (girando dall'inizio), o null. */
    private fun cercaDopo(chiave: String): Voce? {
        val i = indice
        return (voci.drop(i + 1) + voci.take(i + 1)).firstOrNull { it.chiave == chiave }
    }

    /**
     * Dice al Motore il brano dopo la fine di quello in ascolto. Col casuale il successivo scelto resta lo stesso
     * finché vale (il Motore può averlo già preparato), salvo [rifai].
     */
    private fun aggiornaSuccessivo(rifai: Boolean = false) {
        val v = corrente
        // Con prossimo() in volo il Motore passa al successivo che ha: cambiarglielo adesso lo manderebbe altrove. Si
        // risponde alla conferma, come sempre dopo un cambio.
        if (!nelMotore || v == null || (atteso != null && attesoColProssimo)) { piano = null; return }
        val i = indice
        val p = piano
        val ancoraBuono = !rifai && casuale && ripeti != Ripeti.UNO && p != null && p !== v && voci.any { it === p } &&
            (pianoGiroNuovo || p.chiave !in giro)
        if (!ancoraBuono) {
            if (casuale) {
                val passo = OrdineCasuale.allaFine(chiavi, i, giro, ripeti, caso)
                piano = passo?.let { voci[it.indice] }; pianoGiroNuovo = passo?.giroNuovo == true
            } else {
                piano = OrdineCoda.allaFine(i, voci.size, ripeti)?.let { voci[it] }; pianoGiroNuovo = false
            }
        }
        motore.impostaSuccessivo(piano?.brano)
    }

    /** Inserisce [nuove] a [pos]; in una coda vuota la prima diventa il brano in ascolto, fermo. */
    private fun inserisci(pos: Int, nuove: List<Voce>) {
        voci = voci.take(pos) + nuove + voci.drop(pos)
        if (corrente == null) {
            codaNuovaPerLaRadio()
            finita = false; fermoPerErrore = false; dopoErrore = false
            giro = listOf(voci[0].chiave)
            cambiaCorrente(voci[0], PassaggioBrano.CODA_NUOVA)
        } else aggiornaSuccessivo()
        pubblica()
    }

    private fun pubblica() {
        val v = corrente
        val i = indice
        val n = voci.size
        val prima = if (casuale) OrdineCasuale.precedente(chiavi, i, giro) else OrdineCoda.precedente(i, n, ripeti)
        val dopo = if (casuale) OrdineCasuale.haSuccessivo(chiavi, i, giro, ripeti) else OrdineCoda.successivo(i, n, ripeti) != null
        _stato.value = StatoPlayer(
            brano = v?.brano,
            inRiproduzione = inRiproduzione,
            inCaricamento = nelMotore && inCaricamento,
            posizioneMs = posizioneMs,
            durataMs = durataMs ?: v?.brano?.durataSecondi?.let { it * 1000L } ?: 0L,
            haSuccessivo = dopo,
            haPrecedente = v != null && RegolaPrecedente.haPrecedente(posizioneMs, prima),
            casuale = casuale,
            ripeti = ripeti,
        )
        val daRadio = voci.map { it.origine == OrigineVoce.RADIO }
        _coda.value = StatoCoda(voci.map { it.brano }, i, daRadio)
        _inAscolto.value = v?.chiave
        if (CodaRadio.daTogliere(i, daRadio).isNotEmpty()) guida.radioArrivata()
        if (avvisaCambio) {
            avvisaCambio = false
            alCambioBrano.toList().forEach { it(v?.brano) }
        }
    }
}

/**
 * Quanto una posizione può stare oltre il punto di un salto per valere come "il Motore ci è arrivato". Il Motore vero
 * manda come prima posizione dopo un salto proprio quel punto (MotoreDuePostiTest la vuole entro 500 ms): con un
 * margine stretto un salto indietro di poco non prende per buona una posizione vecchia.
 */
private const val TOLLERANZA_SALTO_MS = 1000L
