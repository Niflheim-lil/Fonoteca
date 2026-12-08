package it.fonoteca.pc.allineamento

import it.fonoteca.Registro
import it.fonoteca.allineamento.Abbinamento
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/** Lo stato dell'allineamento del PC, per la risposta STATO del socket di prova. */
data class StatoAllineamentoPc(
    /** "spenta" (nessun telefono abbinato), "aperta", "non disponibile" (Windows senza DNS-SD) o "indirizzo fisso". */
    val ricerca: String,
    val telefoni: List<StatoTelefono>,
    /** L'impronta dei dati allineati, dal motore. */
    val impronta: String,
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
) : AutoCloseable {
    /** Brotify sul PC: archivio nella [cartella] dei dati, ricerca di Windows, il [motore] del database del PC. */
    constructor(cartella: File, motore: MotoreSessione) : this(
        ArchivioAbbinamentiPc(cartella), motore, RicercaDnsSd::crea, ::gatewayDelPc, indirizzoFisso(cartella), TempiCollegamento(),
    )

    private val ambito = CoroutineScope(SupervisorJob() + dispatcherIo)
    private val elenco = ElencoServizi()
    private val collegamenti = ConcurrentHashMap<String, Pair<CollegamentoTelefono, Job>>()
    private val inRisoluzione: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val ultimaRisoluzione = ConcurrentHashMap<String, Long>()

    /** Creata solo se serve (fuori dalle prove con l'indirizzo fisso e con almeno un abbinamento). */
    private val ricercaPigra = lazy { creaRicerca(::alRecord) }
    private val ricerca: RicercaTelefoni? by ricercaPigra

    @Volatile
    private var statoRicerca = "spenta"

    @Volatile
    private var chiuso = false

    /** Segue gli abbinamenti: al primo telefono parte, quando non ce ne sono più si ferma. */
    fun avvia() {
        ambito.launch {
            var lavoroRicerca: Job? = null
            archivio.abbinati.collect { lista ->
                aggiornaCollegamenti(lista)
                lavoroRicerca?.cancel()
                lavoroRicerca = null
                when {
                    lista.isEmpty() -> {
                        chiudiRicerca("spenta")
                        Registro.i(ETICHETTA, "nessun telefono abbinato: niente ricerca in rete")
                    }
                    fissa != null -> {
                        statoRicerca = "indirizzo fisso"
                        Registro.i(ETICHETTA, "indirizzo fisso di prova ${fissa.hostString}:${fissa.port}, nessuna ricerca in rete")
                    }
                    else -> lavoroRicerca = launch { tieniApertaLaRicerca() }
                }
            }
        }
    }

    fun stato() = StatoAllineamentoPc(statoRicerca, collegamenti.values.map { it.first.stato }, motore.impronta())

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
            if (collegamenti.values.any { it.first.stato.stato != "collegato" }) r.chiudi()
        }
    }

    /** Chiudere una ricerca già chiusa non fa niente; una ricerca mai creata non si crea per chiuderla. */
    private fun chiudiRicerca(nuovoStato: String) {
        if (ricercaPigra.isInitialized()) ricercaPigra.value?.chiudi()
        statoRicerca = nuovoStato
    }

    private fun aggiornaCollegamenti(lista: List<Abbinamento>) {
        val ids = lista.map { it.idAltro }.toSet()
        collegamenti.keys.filter { it !in ids }.forEach { id ->
            collegamenti.remove(id)?.let { (c, lavoro) -> c.chiudi(); lavoro.cancel() }
        }
        if (lista.isEmpty() || chiuso) return
        val io = archivio.identita()
        for (a in lista) {
            if (collegamenti.containsKey(a.idAltro)) continue
            val c = CollegamentoTelefono(
                a.idAltro, a.nomeAltro, io, archivio, motore, tempi,
                strade = { stradeDaProvare(fissa, archivio.ultima(a.idAltro), elenco.perId(a.idAltro), if (fissa == null) gateway() else null) },
                alCollegato = { strada -> ricorda(a.idAltro, strada) },
                dispatcherIo = dispatcherIo,
                connetti = connetti,
            )
            collegamenti[a.idAltro] = c to ambito.launch { c.esegui() }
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
        cambi.daRisolvere.forEach(::risolviPiuTardi)
    }

    /**
     * Risolve un'istanza che non ha detto tutto (manca il record A, l'SRV o il TXT): una per volta per istanza, non più
     * di una ogni [TempiCollegamento.controlloMs], e solo se non si sa ancora di chi è o è di un telefono abbinato.
     */
    private fun risolviPiuTardi(istanza: String) {
        val id = elenco.idDi(istanza)
        if (id != null && !collegamenti.containsKey(id)) return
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
    }
}
