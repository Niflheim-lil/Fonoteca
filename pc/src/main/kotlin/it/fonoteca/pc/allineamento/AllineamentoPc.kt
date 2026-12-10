package it.fonoteca.pc.allineamento

import it.fonoteca.Registro
import it.fonoteca.allineamento.Abbinamento
import it.fonoteca.allineamento.AbbinamentoAllineamento
import it.fonoteca.allineamento.CodiceAbbinamento
import it.fonoteca.allineamento.PassoAbbinamento
import it.fonoteca.allineamento.TelefonoPronto
import it.fonoteca.allineamento.TestiAllineamento
import it.fonoteca.allineamento.TuboSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/** Lo stato dell'allineamento del PC, per la risposta STATO del socket di prova. */
data class StatoAllineamentoPc(
    /** "spenta" (nessun telefono abbinato), "aperta", "non disponibile" (Windows senza DNS-SD) o "indirizzo fisso". */
    val ricerca: String,
    val telefoni: List<StatoTelefono>,
    /** L'impronta dei dati allineati, dal motore. */
    val impronta: String,
    /**
     * "Abbina un telefono" (Z9): il passo, e le cifre del codice mostrato, per la prova con due istanze che le scrive sul
     * telefono con adb. STATO risponde solo nelle cartelle di prova.
     */
    val abbinamento: PassoAbbinamento? = null,
) {
    /** Il JSON dello stato, senza l'impronta (che STATO scrive a parte). */
    fun json(): String = buildJsonObject {
        put("ricerca", ricerca)
        put("telefoni", JsonArray(telefoni.map { t ->
            buildJsonObject {
                put("id", breve(t.id))
                put("nome", t.nome)
                put("stato", t.stato)
                put("strada", t.strada?.parola)
                put("giri", t.giri)
                put("errore", t.ultimoErrore)
            }
        }))
        abbinamento?.let { p ->
            put("abbinamento", buildJsonObject {
                when (p) {
                    is PassoAbbinamento.CercaTelefoni -> { put("passo", "pronti"); put("pronti", p.pronti.size) }
                    is PassoAbbinamento.MostraCodice -> { put("passo", "codice"); put("cifre", p.cifre); put("errore", p.errore) }
                    is PassoAbbinamento.Riuscito -> { put("passo", "riuscito"); put("nome", p.nome) }
                    is PassoAbbinamento.Fermo -> { put("passo", "fermo"); put("testo", p.testo) }
                    is PassoAbbinamento.AttesaPc, is PassoAbbinamento.ScriviCodice -> put("passo", "telefono")
                }
            })
        }
    }.toString()
}

/**
 * L'allineamento del PC con i telefoni abbinati (fase 5, parte 3 del piano). Il PC chiama e basta: nessuna porta in
 * ascolto. Con almeno un telefono abbinato tiene aperta la ricerca DNS-SD di Windows (chi arriva compare all'istante)
 * e un [CollegamentoTelefono] per ogni telefono; senza abbinamenti non fa niente in rete. La ricerca si riapre ogni
 * [TempiCollegamento.rinnovoRicercaMs] finché un telefono non è collegato, così dopo un cambio di rete Windows
 * ridomanda subito. Se Windows non ha DNS-SD restano le strade di riserva (ultimo indirizzo, gateway).
 * [close] chiude ricerca e collegamenti e aspetta poco che i lavori finiscano.
 */
class AllineamentoPc internal constructor(
    private val archivio: ArchivioAbbinamentiPc,
    private val motore: MotoreSessione,
    creaRicerca: ((List<RecordDns>) -> Unit) -> RicercaTelefoni?,
    private val gateway: () -> InetAddress?,
    private val fissa: InetSocketAddress?,
    private val tempi: TempiCollegamento,
    private val dispatcherIo: CoroutineDispatcher = Dispatchers.IO,
    private val connetti: (Socket, InetSocketAddress, Int) -> Unit = { s, a, ms -> s.connect(a, ms) },
    /** Le modifiche del database del PC (Z8): con un telefono abbinato, un giro subito invece di aspettare 30 s. */
    private val modifiche: ModificheDelPc? = null,
) : AutoCloseable {
    /** Brotify sul PC: archivio nella [cartella] dei dati, ricerca di Windows, il [motore] del database del PC. */
    constructor(cartella: File, motore: MotoreSessione, modifiche: ModificheDelPc? = null) : this(
        ArchivioAbbinamentiPc(cartella), motore, RicercaDnsSd::crea, ::gatewayDelPc, indirizzoFisso(cartella), TempiCollegamento(),
        modifiche = modifiche,
    )

    private val ambito = CoroutineScope(SupervisorJob() + dispatcherIo)
    private val elenco = ElencoServizi()
    private val collegamenti = ConcurrentHashMap<String, Pair<CollegamentoTelefono, Job>>()
    private val inRisoluzione: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val ultimaRisoluzione = ConcurrentHashMap<String, Long>()
    private val _telefoni = MutableStateFlow<Map<String, StatoTelefono>>(emptyMap())
    private val _pronti = MutableStateFlow<List<TelefonoPronto>>(emptyList())
    private val _messaggio = MutableStateFlow<String?>(null)
    private val bloccoRicerca = Any()

    /** Chiamano aggiornaCollegamenti sia l'elenco degli abbinamenti sia "Cambia nome": mai due insieme (due collegamenti per lo stesso id). */
    private val bloccoCollegamenti = Any()
    private var lavoroRicerca: Job? = null
    private var lavoroModifiche: Job? = null

    /** "Abbina un telefono" è aperto: la ricerca resta accesa anche senza abbinamenti. */
    @Volatile
    private var abbinando = false

    /** Lo stato di ogni telefono abbinato, per le righe della sezione, la barra laterale e l'area di notifica (Z8). */
    val telefoni: StateFlow<Map<String, StatoTelefono>> = _telefoni.asStateFlow()

    /** Un messaggio per la sezione: "«Redmi 12» non riconosce più questo PC: abbinamento tolto." */
    val messaggio: StateFlow<String?> = _messaggio.asStateFlow()

    /** "Abbina un telefono" (Z8): i telefoni pronti dalla ricerca, un codice nuovo per ogni tentativo. */
    val abbinamento = AbbinamentoDalPc(ambito, _pronti.asStateFlow(), ::cercaPerAbbinare, ::provaAbbinamento, archivio::nomeAbbinato)

    /** I telefoni abbinati: id e nome scelto qui. Senza quelli tolti e non ancora avvisati. */
    val abbinati: StateFlow<List<Abbinamento>> get() = archivio.abbinati

    /** Gli id con la prima unione rimandata ("Non ora", Z8b), salvati nell'archivio: restano dopo un riavvio. */
    val unioniRimandate: StateFlow<Set<String>> get() = archivio.rimandate

    /** "Non ora" o "Unisci" della prima unione con [id]: si ricorda nell'archivio, fuori dal thread della finestra. */
    fun rimandaUnione(id: String, rimandata: Boolean) {
        ambito.launch { archivio.rimanda(id, rimandata) }
    }

    private val _nomeQui = MutableStateFlow("")

    /** Il nome di questo PC come lo vedono i telefoni: letto all'avvio, fuori dal thread della finestra. */
    val nomeQui: StateFlow<String> = _nomeQui.asStateFlow()

    /** Creata solo se serve (fuori dalle prove con l'indirizzo fisso e con almeno un abbinamento). */
    private val ricercaPigra = lazy { creaRicerca(::alRecord) }
    private val ricerca: RicercaTelefoni? by ricercaPigra

    @Volatile
    private var statoRicerca = "spenta"

    @Volatile
    private var chiuso = false

    /**
     * Segue gli abbinamenti: al primo telefono parte, quando non ce ne sono più si ferma. Un telefono tolto e non ancora
     * avvisato (Z8b) tiene accesi ricerca e collegamento, solo per dirglielo; il database del PC si segue solo per gli
     * abbinamenti che valgono.
     */
    fun avvia() {
        ambito.launch { _nomeQui.value = archivio.nomeQui() }
        ambito.launch {
            archivio.tuttiDaChiamare.collect { (lista, tolti) ->
                aggiornaCollegamenti(lista + tolti)
                seguiModifiche(lista.isNotEmpty())
                riconsideraRicerca(lista.isNotEmpty() || tolti.isNotEmpty(), registra = true)
            }
        }
        // A ogni giro di chiamate (Z9): un telefono tolto e mai più visto scade anche con il PC acceso per giorni.
        ambito.launch {
            while (true) {
                delay(tempi.controlloMs)
                archivio.togliScaduti()
            }
        }
    }

    /**
     * La ricerca serve con almeno un telefono abbinato o mentre "Abbina un telefono" è aperto; con l'indirizzo fisso
     * delle prove mai. [registra]: la riga del registro solo quando cambiano gli abbinamenti, come prima della Z8.
     */
    private fun riconsideraRicerca(conAbbinamenti: Boolean, registra: Boolean) = synchronized(bloccoRicerca) {
        lavoroRicerca?.cancel()
        lavoroRicerca = null
        when {
            !conAbbinamenti && !abbinando -> {
                chiudiRicerca("spenta")
                if (registra) Registro.i(ETICHETTA, "nessun telefono abbinato: niente ricerca in rete")
            }
            fissa != null -> {
                statoRicerca = "indirizzo fisso"
                if (registra) Registro.i(ETICHETTA, "indirizzo fisso di prova ${fissa.hostString}:${fissa.port}, nessuna ricerca in rete")
            }
            !chiuso -> lavoroRicerca = ambito.launch { tieniApertaLaRicerca() }
        }
    }

    /** Il database del PC si osserva solo con almeno un telefono abbinato. */
    private fun seguiModifiche(conAbbinamenti: Boolean) {
        val m = modifiche ?: return
        if (!conAbbinamenti) {
            lavoroModifiche?.cancel()
            lavoroModifiche = null
        } else if (lavoroModifiche == null) {
            lavoroModifiche = ambito.launch {
                try {
                    m.segui { collegamenti.values.forEach { it.first.novitaLocali() } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Registro.w(ETICHETTA, "modifiche del PC non osservate (${e::class.simpleName}): resta il controllo ogni 30 s")
                }
            }
        }
    }

    /** Dalla pagina dell'abbinamento: la ricerca dei telefoni pronti si accende e si spegne con lei. */
    private fun cercaPerAbbinare(acceso: Boolean) {
        if (abbinando == acceso) return
        abbinando = acceso
        if (!acceso) {
            _pronti.value = emptyList()
            // Spegnere la ricerca di Windows può aspettare fino a 2 s: non sul thread della finestra.
            ambito.launch { riconsideraRicerca(daCercare(), registra = false) }
            return
        }
        // La ricerca può essere già aperta per i telefoni abbinati: i record arrivati prima vanno mostrati subito.
        aggiornaPronti()
        riconsideraRicerca(daCercare(), registra = false)
    }

    /** Telefoni da cercare in rete: quelli abbinati e quelli tolti da avvisare. */
    private fun daCercare() = archivio.tuttiDaChiamare.value.let { (abbinati, tolti) -> abbinati.isNotEmpty() || tolti.isNotEmpty() }

    /** Il collegamento con un telefono tolto e non ancora avvisato lavora senza comparire nelle righe. */
    private fun visibile(id: String) = !archivio.tolto(id)

    /**
     * Un tentativo di abbinamento con il telefono pronto [telefono] e il [codice] di questo tentativo: si prova a
     * connettersi agli indirizzi della ricerca, poi il protocollo della Z5 una volta sola (il codice serve una volta).
     * Annullare chiude il socket.
     */
    private suspend fun provaAbbinamento(telefono: TelefonoPronto, codice: CodiceAbbinamento): Abbinamento = coroutineScope {
        val aMano = indirizzoIpv4(telefono.id.removePrefix(PREFISSO_A_MANO).takeIf { telefono.id.startsWith(PREFISSO_A_MANO) })
        val indirizzi = when {
            aMano != null -> listOf(aMano)
            fissa != null && telefono.id == ID_FISSO -> listOf(fissa)
            else -> elenco.perId(telefono.id).filter { it.abbina }
                .flatMap { s -> s.porta?.let { p -> s.indirizzi.map { InetSocketAddress(it, p) } }.orEmpty() }.distinct()
        }
        if (indirizzi.isEmpty()) throw IOException("telefono non più in rete")
        val socket = AtomicReference<Socket?>()
        val guardia = launch {
            try {
                awaitCancellation()
            } finally {
                socket.get()?.let { s -> try { s.close() } catch (_: IOException) {} }
            }
        }
        try {
            withContext(dispatcherIo) {
                var ultimo: IOException? = null
                val s = indirizzi.firstNotNullOfOrNull { a ->
                    val s = Socket(Proxy.NO_PROXY).also(socket::set)
                    try {
                        connetti(s, a, tempi.connessioneMs.toInt())
                        s
                    } catch (e: IOException) {
                        ultimo = e
                        try { s.close() } catch (_: IOException) {}
                        null
                    }
                } ?: throw ultimo ?: IOException("telefono non raggiungibile")
                s.tcpNoDelay = true
                s.use { AbbinamentoAllineamento.chiama(TuboSocket(it), archivio.identita(), codice, archivio) }
            }.also { abbinato ->
                // Scritto a mano (la ricerca non lo vede): l'indirizzo che ha funzionato diventa l'ultimo buono, così i
                // collegamenti dopo lo trovano anche senza DNS-SD.
                if (aMano != null) {
                    ricorda(abbinato.idAltro, Strada(aMano, OrigineStrada.ULTIMA))
                    collegamenti[abbinato.idAltro]?.first?.sveglia()
                }
            }
        } finally {
            guardia.cancel()
        }
    }

    /**
     * "Togli abbinamento" (Z8b, parte 4 del piano): da subito niente più giri né riga; la chiave resta solo per dirlo al
     * telefono, nella sessione cifrata, subito se è collegato o alla prossima volta che si collega. Sparisce quando il
     * telefono conferma ([toltoDalTelefono]).
     */
    fun togli(id: String) {
        ambito.launch {
            archivio.segnaTolto(id)
            Registro.i(ETICHETTA, "telefono ${breve(id)}: abbinamento tolto, da avvisare")
            collegamenti[id]?.first?.giroAdesso()
        }
    }

    /**
     * Il telefono ha detto, nella sessione cifrata, che non riconosce più questo PC; oppure ha confermato il "tolto"
     * partito da qui, e allora la chiave si cancella senza messaggi.
     */
    private fun toltoDalTelefono(id: String) {
        val nome = archivio.trova(id)?.nomeAltro ?: return
        val avvisato = archivio.tolto(id)
        archivio.togli(id)
        if (avvisato) {
            Registro.i(ETICHETTA, "telefono ${breve(id)}: avvisato, chiave cancellata")
        } else {
            _messaggio.value = TestiAllineamento.nonRiconosce(nome, sulPc = true)
        }
    }

    /** Il nome con cui il PC mostra il telefono [id]: le righe lo prendono da [abbinati]. */
    fun rinomina(id: String, nome: String) {
        ambito.launch { archivio.rinomina(id, nome) }
    }

    /** "Cambia nome" di questo PC: i collegamenti ripartono, così i telefoni vedono il nome nuovo subito. */
    fun cambiaNomeQui(nome: String) {
        ambito.launch {
            archivio.cambiaNome(nome)
            _nomeQui.value = archivio.nomeQui()
            synchronized(bloccoCollegamenti) {
                collegamenti.keys.toList().forEach { id -> collegamenti.remove(id)?.let { (c, lavoro) -> c.chiudi(); lavoro.cancel() } }
                aggiornaCollegamenti(archivio.tuttiDaChiamare.value.let { (abbinati, tolti) -> abbinati + tolti })
            }
        }
    }

    fun allineaAdesso(id: String) {
        collegamenti[id]?.first?.giroAdesso()
    }

    /** Gli indirizzi scritti a mano per i telefoni abbinati, da provare per primi finché uno non si collega. */
    private val scritti = ConcurrentHashMap<String, InetSocketAddress>()

    /**
     * "Collega" in "Abbina un telefono" (0.10.1): l'abbinamento con il telefono all'indirizzo scritto a mano. Il testo
     * dell'errore se l'indirizzo non è valido, null se il tentativo parte.
     */
    fun abbinaAllIndirizzo(testo: String): String? {
        val indirizzo = indirizzoScritto(testo) ?: return TestiAllineamento.INDIRIZZO_NON_VALIDO
        abbinamento.collegaA(indirizzo)
        return null
    }

    /**
     * "Scrivi l'indirizzo" di un telefono abbinato che il PC non trova più (l'indirizzo cambia): si prova subito e per
     * primo; se si collega diventa l'ultimo indirizzo buono. Il testo dell'errore, o null.
     */
    fun scriviIndirizzo(id: String, testo: String): String? {
        val indirizzo = indirizzoScritto(testo) ?: return TestiAllineamento.INDIRIZZO_NON_VALIDO
        scritti[id] = indirizzo
        collegamenti[id]?.first?.giroAdesso()
        return null
    }

    fun dimenticaMessaggio() {
        _messaggio.value = null
    }

    fun stato() = StatoAllineamentoPc(statoRicerca, collegamenti.values.map { it.first.stato }, motore.impronta(), abbinamento.passo.value)

    private suspend fun tieniApertaLaRicerca() {
        val r = ricerca
        if (r == null) {
            statoRicerca = "non disponibile"
            return
        }
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!r.apri()) {
                // Windows può rifiutare solo per ora (senza rete, servizio DNS non pronto): si riprova al prossimo giro.
                statoRicerca = "non disponibile"
                delay(tempi.rinnovoRicercaMs)
                continue
            }
            if (statoRicerca != "aperta") Registro.i(ETICHETTA, "ricerca DNS-SD aperta")
            statoRicerca = "aperta"
            delay(tempi.rinnovoRicercaMs)
            if (abbinando || collegamenti.values.any { it.first.stato.stato != "collegato" }) r.chiudi()
        }
    }

    /** Chiudere una ricerca già chiusa non fa niente; una ricerca mai creata non si crea per chiuderla. */
    private fun chiudiRicerca(nuovoStato: String) {
        if (ricercaPigra.isInitialized()) ricercaPigra.value?.chiudi()
        statoRicerca = nuovoStato
    }

    private fun aggiornaCollegamenti(lista: List<Abbinamento>) = synchronized(bloccoCollegamenti) {
        val ids = lista.map { it.idAltro }.toSet()
        collegamenti.keys.filter { it !in ids }.forEach { id ->
            collegamenti.remove(id)?.let { (c, lavoro) -> c.chiudi(); lavoro.cancel() }
        }
        _telefoni.update { stati -> stati.filterKeys { it in ids && visibile(it) } }
        if (lista.isEmpty() || chiuso) return@synchronized
        val io = archivio.identita()
        for (a in lista) {
            val esistente = collegamenti[a.idAltro]?.first
            if (esistente != null) {
                // Un telefono tolto e abbinato di nuovo prima dell'avviso: il suo collegamento torna a comparire.
                if (visibile(a.idAltro)) _telefoni.update { if (a.idAltro in it) it else it + (a.idAltro to esistente.stato) }
                continue
            }
            val c = CollegamentoTelefono(
                a.idAltro, a.nomeAltro, io, archivio, motore, tempi,
                strade = { stradeDaProvare(fissa, archivio.ultima(a.idAltro), elenco.perId(a.idAltro), if (fissa == null) gateway() else null, scritti[a.idAltro]) },
                alCollegato = { strada ->
                    scritti.remove(a.idAltro)
                    ricorda(a.idAltro, strada)
                },
                dispatcherIo = dispatcherIo,
                connetti = connetti,
                // Solo il collegamento ancora nell'elenco: uno tolto che finisce dopo non rimette la sua riga.
                alCambioStato = { s -> if (collegamenti[s.id]?.first?.stato === s && visibile(s.id)) _telefoni.update { it + (s.id to s) } },
                alTolto = ::toltoDalTelefono,
                mentreApplica = modifiche?.let { m -> { giro: suspend () -> Unit -> m.mentreApplica(giro) } } ?: { giro -> giro() },
            )
            collegamenti[a.idAltro] = c to ambito.launch { c.esegui() }
            if (visibile(a.idAltro)) _telefoni.update { it + (a.idAltro to c.stato) }
        }
    }

    private fun ricorda(id: String, strada: Strada) {
        if (strada.origine == OrigineStrada.FISSA) return
        try {
            archivio.salvaUltima(id, strada.indirizzo)
        } catch (e: Exception) {
            Registro.w(ETICHETTA, "ultimo indirizzo non salvato: ${e::class.simpleName}")
        }
    }

    /** Dai richiami di Windows: poco lavoro e nessuna chiamata a Windows qui dentro (le risoluzioni vanno in un lavoro a parte). */
    private fun alRecord(record: List<RecordDns>) {
        if (chiuso) return
        val cambi = elenco.aggiungi(record)
        for (id in cambi.nuovi) collegamenti[id]?.first?.sveglia()
        for (id in cambi.andati) {
            if (collegamenti.containsKey(id)) Registro.i(ETICHETTA, "telefono ${breve(id)}: addio dalla rete")
        }
        if (abbinando) aggiornaPronti()
        cambi.daRisolvere.forEach(::risolviPiuTardi)
    }

    /**
     * I telefoni con lo sportello aperto, tranne quelli già abbinati (si abbinerebbero di nuovo con lo stesso id). Uno
     * tolto e non ancora avvisato si può abbinare di nuovo: il nuovo abbinamento prende il suo posto.
     */
    private fun aggiornaPronti() {
        // Con l'indirizzo fisso delle prove (Z9: emulatore dietro adb forward, l'mDNS non arriva) il telefono pronto è
        // quello all'indirizzo fisso: il suo id vero arriva con l'abbinamento.
        if (fissa != null) {
            _pronti.value = listOf(TelefonoPronto(ID_FISSO, TELEFONO_ALL_INDIRIZZO_FISSO))
            return
        }
        _pronti.value = elenco.pronti().mapNotNull { s ->
            val id = s.id?.takeIf { archivio.nomeAbbinato(it) == null } ?: return@mapNotNull null
            TelefonoPronto(id, s.modello ?: "Telefono")
        }
    }

    /**
     * Risolve un'istanza che non ha detto tutto (manca il record A, l'SRV o il TXT): una per volta per istanza, non più
     * di una ogni [TempiCollegamento.controlloMs], e solo se non si sa ancora di chi è o è di un telefono abbinato.
     */
    private fun risolviPiuTardi(istanza: String) {
        val id = elenco.idDi(istanza)
        if (id != null && !collegamenti.containsKey(id) && !abbinando) return
        val adesso = System.nanoTime()
        val prima = ultimaRisoluzione[istanza]
        if (prima != null && adesso - prima < tempi.controlloMs * 1_000_000) return
        if (inRisoluzione.size >= RISOLUZIONI_MASSIME || !inRisoluzione.add(istanza)) return
        ultimaRisoluzione[istanza] = adesso
        // Le istanze che l'elenco non ha più (o mai viste da un'ora) non servono: la mappa non cresce per sempre.
        if (ultimaRisoluzione.size > 64) ultimaRisoluzione.entries.removeIf { adesso - it.value > 60_000_000_000L }
        ambito.launch {
            try {
                ricerca?.risolvi(istanza, tempi.risoluzioneMs)?.let(::alRecord)
            } finally {
                inRisoluzione.remove(istanza)
            }
        }
    }

    override fun close() {
        if (chiuso) return
        chiuso = true
        val lavori = ambito.coroutineContext.job
        lavori.cancel()
        collegamenti.values.forEach { it.first.chiudi() }
        runBlocking { withTimeoutOrNull(ATTESA_CHIUSURA_MS) { lavori.join() } }
        // Dopo i lavori: uno fermato a metà fra chiudi e apri non lascia la ricerca aperta.
        chiudiRicerca("spenta")
        if (!lavori.isCompleted) Registro.w(ETICHETTA, "lavori ancora in corso all'uscita")
        ambito.cancel()
    }

    private companion object {
        const val ATTESA_CHIUSURA_MS = 3_000L

        /** Ogni risoluzione tiene un thread fino a [TempiCollegamento.risoluzioneMs]: poche insieme, anche con una rete ostile. */
        const val RISOLUZIONI_MASSIME = 2

        /** Il telefono pronto all'indirizzo fisso delle prove: non è un id di telefono (quelli sono 32 cifre esadecimali). */
        const val ID_FISSO = "indirizzo-fisso"
        const val TELEFONO_ALL_INDIRIZZO_FISSO = "Telefono all'indirizzo di prova"
    }
}
