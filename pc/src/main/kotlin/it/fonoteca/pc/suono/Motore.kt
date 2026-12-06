package it.fonoteca.pc.suono

import it.fonoteca.player.audio.CatenaEffetti
import it.fonoteca.player.audio.Dissolvenza
import it.fonoteca.player.audio.TimerSpegnimento
import it.fonoteca.player.audio.guadagnoUniforme
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.YouTubeInPausa
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** L'indirizzo vero di un brano, con la durata e il volume percepito se si conoscono. */
data class Sorgente(val url: String, val durataMs: Long?, val loudnessDb: Double?)

/** Numeri raccolti mentre suona, per le prove (fase 0) e per il diario. */
class Misure {
    private fun <T> lista(): MutableList<T> = Collections.synchronizedList(mutableListOf())
    val aperture: MutableList<Long> = lista()     // ms dal comando al primo suono di un brano
    val salti: MutableList<Long> = lista()        // ms dal comando di salto al primo suono nuovo
    val passaggi: MutableList<Long> = lista()     // ms di silenzio fra la fine di un brano e l'inizio del successivo
    @Volatile var sottoalimentazioni = 0          // blocchi da 10 ms senza suono mentre si suonava
    @Volatile var ffmpegProcessoreMs = 0L         // processore usato dai processi FFmpeg chiusi
    val errori: MutableList<String> = lista()
    /** Cosa è successo e a che fotogramma della linea (per analizzare la registrazione). */
    val eventi: MutableList<Pair<String, Long>> = lista()
}

/**
 * Il motore del suono di Brotify per il PC. Un solo thread "audio" possiede tutto: i due posti (il brano in ascolto e
 * il successivo), la linea. Ogni 10 ms prende il suono da FFmpeg, applica gli effetti del telefono ([CatenaEffetti]),
 * la dissolvenza e il volume dell'app campione per campione, e lo scrive sulla linea. I comandi arrivano in coda e si
 * eseguono nel thread audio; gli eventi escono in ordine sul dispatcher [eventi].
 *
 * Il Motore non conosce la coda: il successivo lo sceglie sempre chi comanda ([impostaSuccessivo]), e cambiarlo a
 * metà brano vale per il passaggio. A fine coda il brano resta quello di prima ([AscoltatoreMotore.allaFine]).
 *
 * Pausa, salto, successivo, apertura e stop passano sempre da una rampa di 8 ms a zero (niente clic): lo stato dice
 * dove deve andare la rampa, e l'azione si compie quando la rampa è a zero. Il successivo si prepara in anticipo con
 * un secondo FFmpeg, così il passaggio è senza pause. Ogni FFmpeg aperto è registrato: fermando si chiudono tutti,
 * anche quelli nati mentre si fermava (revisione con ChatGPT del 26/11).
 *
 * Errori (come il telefono, mappa lettore-pc 2.15): ogni brano si riprova una volta con un indirizzo nuovo
 * ([RisolutoreAudio.dimentica] prima), da dov'era se si interrompe e dall'inizio se non si apre; al secondo errore si
 * passa al successivo, ma al terzo brano di fila il Motore si ferma in pausa; se YouTube chiede una pausa si ferma
 * subito, senza altre richieste. I brani già riprovati si dimenticano a ogni coda nuova ([codaNuova]).
 *
 * L'uscita si apre con [apriUscita] al primo play, non prima. Se non si apre, o si perde mentre suona ([UscitaPersa]:
 * cuffie staccate, dispositivo cambiato), il Motore si ferma in pausa dove si era ([MotivoFermata.USCITA_AUDIO]) e al
 * play dopo riprova ad aprirla: mai in silenzio per sempre su un'uscita finta. Dopo una pausa più lunga di
 * [pausaLungaMs] l'indirizzo può essere scaduto: il play riapre il brano da dov'era con un indirizzo nuovo.
 *
 * Timer di spegnimento (W7c, mappa lettore-pc 2.13): il Motore legge [TimerSpegnimento] (lo imposta la pagina Timer del
 * comune) a ogni blocco e lo applica come guadagno in più ([RegolaTimer]), che insegue il voluto come il volume
 * dell'app. A minuti sfumano gli ultimi 10 s, allo scadere pausa e timer annullato; "alla fine del brano" sfumano gli
 * ultimi 8 s del brano e al passaggio da solo il brano dopo diventa quello in ascolto ma resta fermo, senza chiedere
 * niente alla rete. In tutti e due i casi chi comanda lo sa da [AscoltatoreMotore.allaPausaDelTimer]. [orologio] dà
 * l'ora del timer (nelle prove una di prova).
 *
 * Incrocio vero (W13, come il telefono dalla 0.9): con la dissolvenza accesa, la durata nota, un successivo diverso dal
 * brano in ascolto (con "ripeti uno" è lo stesso) e senza il timer "a fine brano", i due brani suonano insieme per
 * [Dissolvenza.durataIncrocio]: quello che esce con [Dissolvenza.uscitaIncrociata] (coseno), quello che entra con
 * [Dissolvenza.entrataIncrociata] (seno), ognuno con la sua catena di effetti come i due lettori del telefono, sommati
 * prima del volume dell'app. Il successivo è già pronto (si prepara 15 s prima); se non lo è all'inizio dell'incrocio
 * questo resta pieno e lo si aspetta fino a metà, poi l'incrocio si fa nel tempo che resta; se non arriva o non si apre,
 * uscita ed entrata in fila come prima. Il cambio di brano ([AscoltatoreMotore.alCambio] automatico) avviene una volta
 * sola, all'inizio dell'incrocio, come sul telefono: da lì il brano in ascolto, la posizione, la coda salvata, la
 * cronologia e i controlli di Windows sono quelli del brano che entra; quello che esce finisce di sfumare da solo.
 *
 * Successivo rapido (W13): appena il brano in ascolto suona, l'indirizzo del successivo si chiede in anticipo (una sola
 * richiesta alla volta, sul thread "brotify-anticipo": se intanto il successivo cambia, quella vecchia si abbandona e
 * non ne parte un'altra finché non è finita), così il tasto Successivo costa solo l'apertura di FFmpeg. Mai prima del
 * primo play, mai col timer "a fine brano" o con "ripeti uno", e mai con la precarica spenta ([anticipo]).
 */
class Motore(
    private val apriUscita: () -> Linea,
    private val risolutore: RisolutoreAudio,
    private val userAgent: String,
    eventi: CoroutineDispatcher,
    private val registratore: RegistratoreWav? = null,
    private val diario: (String) -> Unit = {},
    private val pausaLungaMs: Long = PAUSA_LUNGA_MS,
    private val orologio: () -> Long = System::currentTimeMillis,
) : MotoreAudio, AutoCloseable {
    companion object {
        private const val F = Decodificatore.FREQUENZA
        private const val C = Decodificatore.CANALI
        /** Un blocco: 10 ms. */
        private const val BLOCCO = F / 100
        private const val RAMPA_PASSO = 1f / (F * 8 / 1000)
        /** Il volume dell'app insegue quello scelto con una costante di 10 ms: in 30 ms è arrivato, senza scatti. */
        private val PASSO_VOLUME = 1f - exp(-1f / (0.010f * F))
        /** Il successivo si prepara quando mancano 15 s (più la dissolvenza). */
        private const val ANTICIPO_MS = 15_000L
        /** Senza suono per tanto tempo, FFmpeg si considera bloccato: si chiude e si riapre il brano. */
        private const val BLOCCATO_NS = 20_000_000_000L
        /** Quanto si aspetta la risposta di chi comanda (il successivo) dopo un cambio di brano. */
        private const val ATTESA_SUCCESSIVO_NS = 2_000_000_000L
        /** Come il telefono: al terzo brano di fila che non si apre ci si ferma. */
        const val BRANI_ROTTI_DI_FILA = 3
        private const val POSIZIONE_OGNI_NS = 250_000_000L
        /** Il livello dell'uscita è la media dell'ultimo secondo circa (costante di tempo di 1 s, un blocco ogni 10 ms). */
        private val PASSO_LIVELLO = 1.0 - exp(-0.01)
        /** Il livello dell'uscita quando non esce niente (pausa, fermo): un numero, non -infinito, per il JSON di STATO. */
        const val SILENZIO_DB = -120.0
        /**
         * Oltre questa pausa la connessione di FFmpeg è caduta da tempo e l'indirizzo (vale circa 6 ore, la cache 4)
         * può essere scaduto: si riapre con uno nuovo invece di scoprirlo con un errore.
         */
        const val PAUSA_LUNGA_MS = 30 * 60 * 1000L
        /** Un indirizzo chiesto in anticipo vale un'ora (YouTube lo tiene circa 6), un errore chiesto in anticipo un minuto. */
        private const val ANTICIPO_VALE_MS = 60 * 60 * 1000L
        private const val ERRORE_ANTICIPATO_VALE_MS = 60 * 1000L
    }

    /**
     * Equalizzatore e compressione scelti (li scrive chi comanda): valgono per i due brani di un incrocio, che hanno
     * ciascuno la sua catena di effetti e il suo volume uniforme, come i due lettori del telefono.
     */
    val effetti = CatenaEffetti()
    @Volatile var dissolvenzaSecondi = 0
    /**
     * Precarica delle Impostazioni (W13): l'indirizzo del successivo si chiede mentre suona il brano prima. Sul PC non
     * c'è la rete a consumo: "Con il Wi-Fi" e "Anche con i dati" la accendono, "Mai" la spegne.
     */
    @Volatile var anticipo = true
    /** Due brani suonano insieme (per STATO del socket). */
    @Volatile var inIncrocio = false; private set
    /** L'indirizzo del successivo è già pronto: Successivo parte subito (per STATO del socket). */
    @Volatile var successivoPronto = false; private set
    /** Volume uniforme dei brani: vale subito, anche a metà brano (il guadagno cambia piano, in mezzo secondo). */
    @Volatile var volumeUniforme = true
    /** Volume dell'app, da 0 a 100 % (curva di [VolumeApp]). */
    @Volatile var volume = 100
        set(v) { field = v.coerceIn(0, 100) }
    /** Muto verso le casse (il registratore riceve comunque il suono): per le prove senza disturbare. */
    @Volatile var muto = false
    @Volatile override var ascoltatore: AscoltatoreMotore? = null
    val misure = Misure()

    /** Quello che l'interfaccia legge: brano, durata e i dati per calcolare la posizione, pubblicati insieme. */
    private class Istantanea(val brano: Brano, val durataMs: Long?, val inizioMs: Long, val fotogrammi: Long,
                             val primoNellaLinea: Long, val silenzi: Long, val suona: Boolean, val ferma: Boolean)
    @Volatile private var istantanea: Istantanea? = null

    /** Il brano in ascolto: anche mentre si apre e dopo la fine della coda; null solo dopo [ferma]. */
    val branoCorrente: Brano? get() = istantanea?.brano
    val suona: Boolean get() = istantanea?.suona == true
    val durataMs: Long? get() = istantanea?.durataMs
    /** Posizione di quello che si sente adesso (tolto quello che è ancora nella linea). */
    val posizioneMs: Long get() = istantanea?.let { s ->
        val l = linea
        if (s.ferma || l == null) return@let s.inizioMs
        val suonati = (l.suonati() - s.primoNellaLinea - s.silenzi).coerceIn(0, s.fotogrammi)
        s.inizioMs + suonati * 1000 / F
    } ?: 0L
    @Volatile var inCaricamento = false; private set

    @Volatile private var ultimoSuonoNs = 0L
    @Volatile private var energiaUscita = 0.0

    /**
     * Il livello della musica da 0 a 1 per gli sfondi che si muovono (RadiceTema): quello degli effetti mentre suona;
     * quando la musica si ferma scende piano, come sul telefono (che lo moltiplica per 0,8 ogni 33 ms).
     */
    val livelloMusica: Float get() {
        val fermoMs = (System.nanoTime() - ultimoSuonoNs) / 1_000_000
        val l = catena.livello
        return if (fermoMs <= 100) l else l * 0.8f.pow((fermoMs - 100) / 33f)
    }

    /**
     * Il livello medio di quello che esce (dopo effetti e volume, prima del muto), in dBFS sull'ultimo secondo circa:
     * per le prove senza casse (STATO del socket). [SILENZIO_DB] se da più di 300 ms non esce niente.
     */
    val livelloUscitaDb: Double get() =
        if (System.nanoTime() - ultimoSuonoNs > 300_000_000L) SILENZIO_DB
        else (10 * log10(energiaUscita.coerceAtLeast(1e-12))).coerceAtLeast(SILENZIO_DB)

    private sealed interface Comando {
        data class Apri(val brano: Brano, val daMs: Long, val suona: Boolean, val entrataLunga: Boolean) : Comando
        data class ImpostaSuccessivo(val brano: Brano?) : Comando
        data object Pausa : Comando
        data object Riprendi : Comando
        data class Salta(val ms: Long, val chiestoNs: Long = System.nanoTime()) : Comando
        data object Prossimo : Comando
        data object Ferma : Comando
        data object CodaNuova : Comando
    }

    private inner class Traccia(val brano: Brano, val sorgente: Sorgente, var dec: Decodificatore) {
        /** Indirizzo in uso: dopo un 403 se ne chiede uno nuovo, e i salti successivi usano quello. */
        var url = sorgente.url
        var inizioMs = dec.inizioMs
        var avvioMs = dec.inizioMs   // da dove è partito (l'entrata si conta da qui, anche partendo a metà brano)
        var fotogrammi = 0L          // fotogrammi presi dal decodificatore da inizioMs
        var primoNellaLinea = 0L     // fotogrammi scritti sulla linea prima di questo brano (o di questo salto)
        var silenzi = 0L             // fotogrammi di silenzio scritti durante questo brano (rete lenta)
        var entrataMs = 0L
        var tentativi = 0
        var chiestoNs = 0L           // per misurare apertura e salto al primo suono vero
        var misuraSalto = false
        var ultimoSuonoNs = System.nanoTime()
        var inSottoalimentazione = false
        /** Entrato con un incrocio: l'entrata segue la curva a potenza costante ([Dissolvenza.entrataIncrociata]). */
        var incrociata = false
        /**
         * L'uscita in fila, fissata quando comincia (null: non ancora). Se si stava aspettando un incrocio che poi non si
         * fa, dura il tempo che resta, così parte da volume pieno senza scatti.
         */
        var filaMs: Long? = null
        /** Nella zona dell'uscita si è tenuto il volume pieno aspettando l'incrocio. */
        var incrocioAtteso = false
        val durata: Long? get() = sorgente.durataMs ?: dec.durataMs
        fun posizioneDecodificataMs() = inizioMs + fotogrammi * 1000 / F
    }

    /** Il brano che esce durante un incrocio, con la sua catena di effetti, la durata dell'incrocio e la sua durata. */
    private class Uscente(val traccia: Traccia, val catena: CatenaEffetti, val incrocioMs: Long, val durataMs: Long)

    /**
     * L'indirizzo del successivo chiesto in anticipo sul thread "brotify-anticipo". Una sola alla volta: quella
     * sostituita prima di partire non chiede niente; quella già partita finisce, ma nessuno la aspetta più.
     * Un'apertura dello stesso brano la prende ([prendiAnticipo]) e ne aspetta l'esito invece di chiedere di nuovo.
     */
    private inner class Anticipo(val brano: Brano) {
        val chiave = chiave(brano)
        private val fatto = CountDownLatch(1)
        /** Presa da un'apertura: deve finire anche se nel frattempo non è più quella voluta. */
        var presa = false
        @Volatile var sorgente: Sorgente? = null; private set
        @Volatile var errore: Throwable? = null; private set
        @Volatile private var finitaMs = 0L
        val finita: Boolean get() = fatto.count == 0L
        /** Ha già cominciato a chiedere: una richiesta in coda, non ancora partita, si lascia abbandonare. */
        var partita = false

        fun lavora() {
            val abbandonata = synchronized(bloccoAnticipo) { (anticipato !== this && !presa).also { if (!it) partita = true } }
            if (abbandonata) { fatto.countDown(); return }
            try { sorgente = risolutore.risolvi(brano) } catch (e: Throwable) { errore = e }
            finitaMs = System.currentTimeMillis()
            fatto.countDown()
            errore?.let { diario("Indirizzo in anticipo di \"${brano.titolo}\" non trovato: $it") }
                ?: diario("… indirizzo del successivo pronto: ${brano.titolo}")
        }

        /** Ancora buona: in corso, o finita da poco (un errore vale meno di un indirizzo). */
        fun valida(): Boolean {
            if (!finita) return true
            val e = errore
            val adesso = System.currentTimeMillis()
            // Una pausa del Vigile vale solo finché dura: finita quella, l'apertura rifà il controllo e prova.
            if (e is YouTubeInPausa) return e.finoA > adesso
            return adesso - finitaMs < (if (e != null) ERRORE_ANTICIPATO_VALE_MS else ANTICIPO_VALE_MS)
        }

        /** Finito con un errore che non è una pausa del Vigile: per questo brano non si chiede più da soli. */
        val fallito: Boolean get() = finita && errore.let { it != null && it !is YouTubeInPausa }

        fun aspetta(): Sorgente {
            fatto.await()
            errore?.let { throw it }
            return checkNotNull(sorgente)
        }
    }

    /**
     * Indirizzo e FFmpeg di un brano, preparati sul thread "brotify-prepara" (una cosa alla volta: bene per il ritmo
     * verso YouTube). Annullata, non chiede più niente e chiude il suo FFmpeg anche se nasce dopo.
     */
    private inner class Preparazione(val brano: Brano, val daMs: Long, private val dimenticaPrima: Boolean) {
        @Volatile var finita = false; private set
        var traccia: Traccia? = null; private set
        var errore: Throwable? = null; private set
        private var annullata = false

        init {
            try { preparatore.execute(::lavora) } catch (e: Exception) { errore = e; finita = true }
        }

        private fun annullataOra() = synchronized(this) { annullata }

        private fun lavora() {
            var t: Traccia? = null
            var e: Throwable? = null
            try {
                if (!annullataOra()) {
                    if (dimenticaPrima) risolutore.dimentica(brano)
                    // L'indirizzo già chiesto in anticipo (o la richiesta ancora in corso) vale, salvo quando ne serve uno nuovo.
                    val anticipata = if (dimenticaPrima) { scartaAnticipo(brano); null } else prendiAnticipo(brano)
                    val s = anticipata?.aspetta() ?: risolutore.risolvi(brano)
                    if (!annullataOra()) {
                        val inizio = daMs.coerceIn(0, maxOf(0, (s.durataMs ?: Long.MAX_VALUE) - 1000))
                        t = Traccia(brano, s, nuovoDecodificatore(s.url, inizio))
                    }
                }
            } catch (x: Throwable) { e = x }
            synchronized(this) {
                if (annullata) t?.let { chiudi(it.dec) } else { traccia = t; errore = e }
                finita = true
            }
            e?.let { misure.errori += "${brano.titolo}: $it"; diario("Non riesco ad aprire \"${brano.titolo}\": $it") }
        }

        fun annulla() = synchronized(this) { annullata = true; traccia?.let { chiudi(it.dec) }; traccia = null }
    }

    private val comandi = LinkedBlockingQueue<Comando>()
    private val preparatore: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "brotify-prepara").apply { isDaemon = true } }
    /** Le richieste in anticipo, separate dalle aperture: un brano scelto a mano non aspetta il successivo di un altro. */
    private val anticipatore: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "brotify-anticipo").apply { isDaemon = true } }
    private val bloccoAnticipo = Any()
    /** L'ultima richiesta in anticipo (una sola), finché un'apertura non la prende o un'altra non la sostituisce. */
    private var anticipato: Anticipo? = null
    /** La catena di effetti del brano in ascolto; la legge anche [livelloMusica] da altri thread. */
    @Volatile private var catena = CatenaEffetti().apply { configura(F, C) }
    /** L'altra catena, libera fuori dagli incroci (durante un incrocio è di chi esce). */
    private var catenaLibera: CatenaEffetti? = CatenaEffetti().apply { configura(F, C) }
    private var uscente: Uscente? = null
    /** Quando è arrivato l'ultimo Successivo: l'apertura si misura da lì (Misure.aperture). */
    private var prossimoChiestoNs = 0L
    private val ambitoEventi = CoroutineScope(SupervisorJob() + eventi +
        CoroutineExceptionHandler { _, e -> diario("ERRORE in chi ascolta il motore: $e") })
    @Volatile private var attivo = true
    /** Tutti gli FFmpeg aperti e non ancora chiusi. */
    private val vivi: MutableSet<Decodificatore> = ConcurrentHashMap.newKeySet()

    // Posto 1: il brano in ascolto. Può non avere una traccia: mentre si apre, fermo (pausa senza FFmpeg) o finito.
    private var posto: Brano? = null
    private var durataPosto: Long? = null
    private var corrente: Traccia? = null
    /** Posizione del posto quando non c'è una traccia che suona (apertura, fermo, fine). */
    private var fermoMs = 0L
    /** La coda è finita su questo brano: play lo fa ripartire da capo. */
    private var finito = false
    // Posto 2: il successivo, deciso da chi comanda.
    private var successivo: Brano? = null
    /** Chi comanda ha detto il successivo dopo l'ultimo cambio (anche null). */
    private var successivoNoto = true
    private var cambioNs = 0L
    private var inArrivo: Preparazione? = null               // il successivo, in preparazione
    private var inArrivoRifatto = false
    private var inApertura: Preparazione? = null             // il brano da suonare adesso, in preparazione
    private var aperturaAutomatica = false
    private var aperturaChiestaNs = 0L
    private var rinnovo: Preparazione? = null                // riapertura dopo una caduta di rete
    /** Un passaggio che aspetta che chi comanda dica il successivo. */
    private var decisione: (() -> Unit)? = null
    private var erroriDiFila = 0
    /** I brani già riprovati con un indirizzo nuovo in questa coda (`riprovati` del telefono): un secondo errore conta. */
    private val riprovati = mutableSetOf<String>()
    private var salto: Comando.Salta? = null
    private var decSalto: Decodificatore? = null
    /** Prossimo, apertura o stop: aspettano che la rampa arrivi a zero. */
    private var cambioInAttesa: Comando? = null
    /** L'uscita aperta; null prima del primo play e dopo averla persa. La legge anche [posizioneMs] da altri thread. */
    @Volatile private var linea: Linea? = null
    private var inPausa = false
    private var lineaFerma = false
    /** Quando la linea si è fermata per la pausa (per riconoscere una pausa lunga). */
    private var pausaDaNs = 0L
    private var rampa = 1f
    private var rampaVerso = 1f
    private var volumeVoluto = 1f
    private var volumeAttuale = 1f
    private var uniformeUsato: Boolean? = null
    private var eqUsato: Boolean? = null
    private var compressioneUsata: Boolean? = null
    /** Il timer messo in pausa dal Motore: il suo guadagno resta a zero finché la musica non riparte. */
    private var spentoDalTimer = false
    /** Il timer era attivo al blocco prima: se si spegne senza che l'abbia fatto il Motore, è stato annullato. */
    private var timerVisto = false
    private var scrittiTotali = 0L
    private var silenzioDalPassaggio = -1L                  // >= 0: si contano i fotogrammi di silenzio dopo un passaggio
    private var ultimaPosizioneNs = 0L
    private var ultimaPosizione: Pair<Long, Long?>? = null

    private val campioni = FloatArray(BLOCCO * C)
    private val campioniUscente = FloatArray(BLOCCO * C)
    private val pcm = ByteArray(BLOCCO * C * 2)
    private val pcmRegistro = ByteArray(BLOCCO * C * 2)
    private val silenzio = ByteArray(BLOCCO * C * 2)

    private val filo = thread(name = "brotify-audio", isDaemon = true) { ciclo() }

    // ---- Comandi (da qualunque thread) ----
    /**
     * Mette [brano] in ascolto da [daMs]; con [suona] falso resta fermo lì senza chiedere niente alla rete. Il posto del
     * successivo si svuota: chi comanda lo imposta rispondendo ad `alCambio`, non subito dopo questa chiamata. Con
     * [entrataLunga] entra come dopo un passaggio da solo.
     */
    override fun apri(brano: Brano, daMs: Long, suona: Boolean, entrataLunga: Boolean) =
        comandi.put(Comando.Apri(brano, daMs, suona, entrataLunga))
    /** Il brano che verrà dopo quello in ascolto (null: nessuno, la coda finisce lì). */
    override fun impostaSuccessivo(brano: Brano?) = comandi.put(Comando.ImpostaSuccessivo(brano))
    override fun pausa() = comandi.put(Comando.Pausa)
    override fun riprendi() = comandi.put(Comando.Riprendi)
    override fun salta(ms: Long) = comandi.put(Comando.Salta(ms))
    /** Passa subito al successivo (se chi comanda ne ha impostato uno); quello nuovo si imposta rispondendo ad `alCambio`. */
    override fun prossimo() = comandi.put(Comando.Prossimo)
    /** Ferma tutto e dimentica i due posti. */
    override fun ferma() = comandi.put(Comando.Ferma)
    override fun codaNuova() = comandi.put(Comando.CodaNuova)

    // ---- Thread audio ----
    private fun ciclo() {
        try {
            while (attivo) {
                try { passo(); segnala() } catch (e: InterruptedException) { break } catch (e: UscitaPersa) { uscitaPersa(e) } catch (e: Throwable) {
                    misure.errori += "Motore: $e"; diario("ERRORE nel motore: $e"); Thread.sleep(50)
                }
            }
        } finally { chiudiTutto() }
    }

    private fun passo() {
        while (true) esegui(comandi.poll() ?: break)
        if (!inPausa) spentoDalTimer = false
        controllaTimer()
        decisione?.let { d ->
            if (successivoNoto || System.nanoTime() - cambioNs > ATTESA_SUCCESSIVO_NS) { decisione = null; d() } else aspetta()
            return
        }
        inApertura?.let { p ->
            if (!p.finita) { aspetta(); return }
            inApertura = null
            val t = p.traccia ?: run { erroreBrano(p.brano, p.errore, p.daMs); return }
            avvia(t, aperturaAutomatica)
        }
        val t = corrente ?: run { aspetta(); return }
        // Senza uscita (persa durante una pausa o mentre si riprendeva): in pausa si aspetta, altrimenti se ne apre una.
        if (linea == null) {
            if (inPausa) { rampa = 0f; aspetta(); return }
            if (uscita() == null) { fermati(t.brano, t.posizioneDecodificataMs(), MotivoFermata.USCITA_AUDIO); return }
        }

        rinnovo?.let { p ->
            if (!p.finita) { aspetta(); return }
            rinnovo = null
            val nuova = p.traccia ?: run {
                // Il comando dato nel frattempo ha la precedenza sull'errore: lo si esegue, non lo si lascia al brano dopo.
                val c = cambioInAttesa
                if (c != null && (c != Comando.Prossimo || successivo != null)) { cambioInAttesa = null; eseguiCambio(c) }
                else erroreBrano(t.brano, p.errore, salto?.ms ?: t.posizioneDecodificataMs())
                return
            }
            t.url = nuova.sorgente.url; decSalto = nuova.dec
        }
        controllaInArrivo()

        rampaVerso = if (inPausa || salto != null || cambioInAttesa != null) 0f else 1f
        if (rampa == 0f) {
            cambioInAttesa?.let { c -> cambioInAttesa = null; eseguiCambio(c); return }
            salto?.let { s ->
                val nuovo = decSalto!!
                if (nuovo.campioniPronti == 0) {
                    if (nuovo.finito) {
                        // Il salto non è riuscito (FFmpeg uscito senza suono): si resta dov'eri.
                        diario("⚠ salto non riuscito: ${nuovo.errore}"); misure.errori += "Salto: ${nuovo.errore}"
                        chiudi(nuovo); salto = null; decSalto = null
                    } else if (inPausa) completaPausa() else scriviSilenzio(t)
                    return
                }
                chiudi(t.dec)
                // Un salto durante un incrocio lo chiude: con la rampa a zero quello che esce smette senza scatti.
                chiudiUscente()
                t.dec = nuovo; t.inizioMs = s.ms; t.avvioMs = s.ms; t.fotogrammi = 0; t.silenzi = 0
                t.primoNellaLinea = scrittiTotali; t.entrataMs = 0; t.chiestoNs = s.chiestoNs; t.misuraSalto = true
                t.ultimoSuonoNs = System.nanoTime()
                t.filaMs = null; t.incrocioAtteso = false
                salto = null; decSalto = null
                misure.eventi += "salto a ${s.ms / 1000} s" to scrittiTotali
                pubblica()
                return
            }
            if (inPausa) { completaPausa(); aspetta(); return }
        }

        // L'incrocio comincia fra un blocco e l'altro: al passo dopo il brano in ascolto è già quello che entra.
        val incrocioMs = incrocioPer(t)
        if (incrocioMs != null && controllaIncrocio(t, incrocioMs)) return

        val u = uscente
        var n = t.dec.leggi(campioni, 0, campioni.size)
        // Durante un incrocio il brano che entra può restare un attimo senza suono (rete lenta): per lui è silenzio, che
        // non fa avanzare la sua posizione, ma quello che esce continua a sfumare.
        val entranteMuto = n == 0 && u != null && !t.dec.esaurito
        if (n == 0 && !entranteMuto) {
            chiudiUscente()
            // Niente suono da sfumare: se si stava andando a zero, si è già a zero. Un comando in attesa vince sulla
            // fine da sola: al passo dopo si esegue lui, e il brano dopo non lo eredita.
            if (cambioInAttesa != null) { rampa = 0f; return }
            if (t.dec.esaurito) { fineBrano(t); return }
            if (rampaVerso == 0f) { rampa = 0f; return }
            if (System.nanoTime() - t.ultimoSuonoNs > BLOCCATO_NS) {
                diario("⚠ FFmpeg non manda suono da 20 s: lo chiudo e riapro"); t.dec.abbandona("bloccato senza suono"); return
            }
            // Brano appena aperto: si aspetta il primo suono senza riempire la linea di silenzio (arriverebbe dopo).
            // Java Sound, se la linea resta vuota, suona silenzio da solo (DS_clearBuffer nel sorgente di OpenJDK).
            if (t.fotogrammi == 0L && t.silenzi == 0L) { aspettaUnPo(); return }
            scriviSilenzio(t)
            if (t.fotogrammi > 0) {
                misure.sottoalimentazioni++
                if (!t.inSottoalimentazione) { t.inSottoalimentazione = true; misure.eventi += "senza suono a ${t.posizioneDecodificataMs() / 1000} s" to scrittiTotali }
            }
            return
        }
        if (entranteMuto) {
            campioni.fill(0f); n = campioni.size
        } else {
            t.inSottoalimentazione = false
            t.ultimoSuonoNs = System.nanoTime()
        }
        val fotogrammi = n / C
        aggiornaGuadagni(t)
        catena.elabora(campioni, n)
        val lettiUscente = u?.let { leggiUscente(it, n) } ?: 0
        val durata = t.durata
        val uscitaMs = uscitaInFila(t, incrocioMs != null)
        val scadenza = TimerSpegnimento.scadenzaMs
        val aFineBrano = TimerSpegnimento.aFineBrano
        val adesso = orologio()
        for (k in 0 until fotogrammi) {
            val pos = t.inizioMs + (t.fotogrammi + k) * 1000 / F
            var g = if (t.incrociata) Dissolvenza.entrataIncrociata(pos - t.avvioMs, t.entrataMs) else Dissolvenza.entrata(pos - t.avvioMs, t.entrataMs)
            if (uscitaMs > 0 && durata != null) g *= Dissolvenza.uscita(durata - pos, uscitaMs)
            if (rampa != rampaVerso) rampa = if (rampaVerso > rampa) minOf(1f, rampa + RAMPA_PASSO) else maxOf(0f, rampa - RAMPA_PASSO)
            val timer = if (spentoDalTimer) 0f else RegolaTimer.fattore(scadenza, aFineBrano, adesso + k * 1000L / F, durata, pos)
            volumeAttuale += (volumeVoluto * timer - volumeAttuale) * PASSO_VOLUME
            var sx = campioni[C * k] * g
            var dx = campioni[C * k + 1] * g
            if (u != null) {
                // Quello che esce: coseno sul tempo che gli resta, così le due curve restano complementari.
                val posUscente = u.traccia.inizioMs + (u.traccia.fotogrammi + k) * 1000 / F
                val gu = Dissolvenza.uscitaIncrociata(u.durataMs - posUscente, u.incrocioMs)
                sx += campioniUscente[C * k] * gu; dx += campioniUscente[C * k + 1] * gu
            }
            val comune = rampa * volumeAttuale
            campioni[C * k] = sx * comune; campioni[C * k + 1] = dx * comune
        }
        u?.let { finisciUscente(it, lettiUscente) }
        var energia = 0.0
        for (i in 0 until n) energia += campioni[i] * campioni[i]
        misuraUscita(energia / n)
        ultimoSuonoNs = System.nanoTime()
        val l = checkNotNull(linea)
        if (entranteMuto) {
            t.silenzi += fotogrammi
        } else {
            // La linea può aver contato del silenzio suo mentre era vuota: la posizione parte da dove si è davvero.
            if (t.fotogrammi == 0L) t.primoNellaLinea = maxOf(t.primoNellaLinea, l.suonati())
            if (t.fotogrammi == 0L && t.chiestoNs > 0) {
                (if (t.misuraSalto) misure.salti else misure.aperture) += (System.nanoTime() - t.chiestoNs) / 1_000_000
                t.chiestoNs = 0; t.misuraSalto = false
            }
            // Qualcosa suona: i brani rotti non sono più "di fila".
            erroriDiFila = 0
            t.fotogrammi += fotogrammi
            if (silenzioDalPassaggio >= 0) { misure.passaggi += silenzioDalPassaggio * 1000 / F; silenzioDalPassaggio = -1 }
        }
        aPcm16(campioni, n, pcm, muto)
        registratore?.let { r -> if (muto) { aPcm16(campioni, n, pcmRegistro); r.scrivi(pcmRegistro, fotogrammi) } else r.scrivi(pcm, fotogrammi) }
        l.scrivi(pcm, fotogrammi); scrittiTotali += fotogrammi
        pubblica()
        preparaProssimo(t)
        anticipaSuccessivo(t)
    }

    /**
     * Volume uniforme e volume dell'app letti a ogni blocco: un cambio vale subito, anche a metà brano (equalizzatore e
     * compressione li legge da sé [CatenaEffetti]). I cambi finiscono negli eventi delle misure, per le prove.
     */
    private fun aggiornaGuadagni(t: Traccia) {
        val uniforme = volumeUniforme
        impostaCatena(catena, t.sorgente.loudnessDb)
        if (uniformeUsato != null && uniformeUsato != uniforme) misure.eventi += "volume uniforme ${if (uniforme) "acceso" else "spento"}" to scrittiTotali
        uniformeUsato = uniforme
        val eq = effetti.eqAttivo
        if (eqUsato != null && eqUsato != eq) misure.eventi += "equalizzatore ${if (eq) "acceso" else "spento"}" to scrittiTotali
        eqUsato = eq
        val compressione = effetti.compressione
        if (compressioneUsata != null && compressioneUsata != compressione) misure.eventi += "compressione ${if (compressione) "accesa" else "spenta"}" to scrittiTotali
        compressioneUsata = compressione
        val timer = TimerSpegnimento.attivo
        if (timerVisto && !timer) { misure.eventi += "timer annullato" to scrittiTotali; diario("Timer annullato") }
        timerVisto = timer
        val v = volume
        val voluto = VolumeApp.ampiezza(v)
        if (voluto != volumeVoluto) { volumeVoluto = voluto; misure.eventi += "volume $v %" to scrittiTotali }
    }

    /** Le scelte di [effetti] e il volume uniforme di un brano (dal suo volume percepito) sulla catena [c]. */
    private fun impostaCatena(c: CatenaEffetti, loudnessDb: Double?) {
        c.guadagni = effetti.guadagni
        c.eqAttivo = effetti.eqAttivo
        c.compressione = effetti.compressione
        c.guadagnoBranoDb = if (volumeUniforme) guadagnoUniforme(loudnessDb) else 0f
    }

    // ---- Incrocio (W13)

    /**
     * La durata dell'incrocio fra [t] e il successivo, se adesso si può fare (le condizioni del telefono, mappa
     * lettore-pc 2.11), altrimenti null: dissolvenza accesa, niente timer "a fine brano", nessun incrocio già in corso,
     * uscita in fila non ancora cominciata, durata nota, un successivo diverso da [t] (con "ripeti uno" chi comanda
     * ridice lo stesso brano) che non sia già fallito due volte.
     */
    private fun incrocioPer(t: Traccia): Long? {
        if (dissolvenzaSecondi <= 0 || TimerSpegnimento.aFineBrano || uscente != null || t.filaMs != null) return null
        val durata = t.durata ?: return null
        val b = successivo ?: return null
        if (chiave(b) == chiave(t.brano) || successivoFallito(b)) return null
        val entrante = b.durataSecondi?.takeIf { it > 0 }?.times(1000L) ?: 0L
        return Dissolvenza.durataIncrocio(dissolvenzaSecondi, durata, entrante).takeIf { it > 0 }
    }

    /** Il successivo [b] preparato non si è aperto nemmeno riprovando (o YouTube rifiuta): niente incrocio. */
    private fun successivoFallito(b: Brano): Boolean {
        val p = inArrivo ?: return false
        if (!p.finita || chiave(p.brano) != chiave(b)) return false
        val dec = p.traccia?.dec
        val fallito = dec == null || (dec.finito && dec.campioniPronti == 0)
        return fallito && (inArrivoRifatto || p.errore?.let(Vigile::eRifiuto) == true)
    }

    /**
     * Nella zona dell'incrocio (gli ultimi [incrocioMs] di [t]): parte se il successivo preparato ha già suono; se no si
     * aspetta fino a metà incrocio, poi [t] esce in fila nel tempo che resta. Mai mentre si va verso una pausa, un salto o
     * un comando. true se l'incrocio è partito.
     */
    private fun controllaIncrocio(t: Traccia, incrocioMs: Long): Boolean {
        if (rampaVerso == 0f || inPausa) return false
        val resta = checkNotNull(t.durata) - t.posizioneDecodificataMs()
        if (resta > incrocioMs) return false
        val b = checkNotNull(successivo)
        val pronta = inArrivo?.takeIf { it.finita && chiave(it.brano) == chiave(b) }?.traccia?.takeIf { it.dec.campioniPronti > 0 }
        if (pronta != null) { incrocia(t, pronta, minOf(incrocioMs, resta.coerceAtLeast(1))); return true }
        if (resta <= incrocioMs / 2) {
            t.filaMs = resta.coerceAtLeast(1)
            misure.eventi += "incrocio mancato" to scrittiTotali
            diario("⚠ il successivo non è pronto a metà dell'incrocio: \"${t.brano.titolo}\" esce da solo")
        }
        return false
    }

    /**
     * L'incrocio comincia: [nuova] (il successivo preparato) diventa il brano in ascolto, con la catena libera azzerata, e
     * [t] diventa quello che esce, con la sua catena. Il cambio di brano si annuncia adesso, una volta sola.
     */
    private fun incrocia(t: Traccia, nuova: Traccia, incrocioMs: Long) {
        inArrivo = null
        val libera = catenaLibera ?: CatenaEffetti().apply { configura(F, C) }
        catenaLibera = null
        libera.azzera()
        uscente = Uscente(t, catena, incrocioMs, checkNotNull(t.durata))
        catena = libera
        inIncrocio = true
        misure.eventi += "incrocio di $incrocioMs ms" to scrittiTotali
        diario("⤫ incrocio di $incrocioMs ms: ${t.brano.titolo} → ${nuova.brano.titolo}")
        cambiaPosto(nuova.brano, MotivoCambio.AUTO)
        avvia(nuova, automatica = true)
        nuova.incrociata = true
        nuova.entrataMs = incrocioMs
    }

    /** Il suono di chi esce per questo blocco, già con i suoi effetti; zeri dove non ne ha più. Fotogrammi letti. */
    private fun leggiUscente(u: Uscente, n: Int): Int {
        val letti = u.traccia.dec.leggi(campioniUscente, 0, n)
        if (letti < n) campioniUscente.fill(0f, letti, n)
        impostaCatena(u.catena, u.traccia.sorgente.loudnessDb)
        u.catena.elabora(campioniUscente, n)
        return letti / C
    }

    /** Chi esce avanza di [letti] fotogrammi; arrivato alla fine (o senza più suono) l'incrocio è finito. */
    private fun finisciUscente(u: Uscente, letti: Int) {
        u.traccia.fotogrammi += letti
        if (u.traccia.dec.esaurito || u.traccia.posizioneDecodificataMs() >= u.durataMs) chiudiUscente()
    }

    /** Chiude chi esce (fine dell'incrocio, o un comando che lo interrompe a rampa ferma) e libera la sua catena. */
    private fun chiudiUscente() {
        val u = uscente ?: return
        uscente = null
        inIncrocio = false
        chiudi(u.traccia.dec)
        catenaLibera = u.catena
        misure.eventi += "fine dell'incrocio" to scrittiTotali
    }

    /**
     * La durata dell'uscita in fila di [t] per questo blocco (0: nessuna). Finché si può fare l'incrocio resta pieno;
     * quando comincia a sfumare la durata si fissa, così cambiare idea dopo non fa scatti: se si stava aspettando
     * l'incrocio, sfuma nel tempo che resta.
     */
    private fun uscitaInFila(t: Traccia, incrocioPossibile: Boolean): Long {
        t.filaMs?.let { return it }
        val durata = t.durata ?: return 0L
        val uscitaMs = Dissolvenza.durata(dissolvenzaSecondi, durata)
        if (uscitaMs <= 0) return 0L
        val resta = durata - t.posizioneDecodificataMs()
        if (incrocioPossibile) { if (resta < uscitaMs) t.incrocioAtteso = true; return 0L }
        if (resta >= uscitaMs) return uscitaMs
        val fila = if (t.incrocioAtteso) resta.coerceIn(1, uscitaMs) else uscitaMs
        t.filaMs = fila
        return fila
    }

    // ---- Successivo rapido (W13)

    /**
     * Mentre [t] suona davvero, l'indirizzo del successivo si chiede in anticipo (vedi [Anticipo]), se la precarica è
     * accesa e se il successivo potrà suonare: non col timer "a fine brano", non se è lo stesso brano ("ripeti uno"),
     * non se è già in preparazione con FFmpeg.
     */
    private fun anticipaSuccessivo(t: Traccia) {
        val b = successivo ?: return
        if (!anticipo || t.fotogrammi == 0L || TimerSpegnimento.aFineBrano || chiave(b) == chiave(t.brano)) return
        if (inArrivo?.let { chiave(it.brano) == chiave(b) } == true) return
        synchronized(bloccoAnticipo) {
            val a = anticipato
            // Un errore non si rinnova da solo per lo stesso brano: il secondo tentativo spetta a chi apre (niente ciclo di richieste).
            if (a != null && a.chiave == chiave(b) && (a.valida() || a.fallito)) return
            if (a != null && !a.finita) diario("… abbandono l'indirizzo in anticipo di \"${a.brano.titolo}\"")
            val nuovo = Anticipo(b)
            anticipato = nuovo
            try { anticipatore.execute(nuovo::lavora) } catch (e: Exception) { anticipato = null }
        }
    }

    /** L'anticipo di [b], se c'è ed è ancora buono: chi lo prende ne aspetta l'esito, e nessun altro lo usa. */
    private fun prendiAnticipo(b: Brano): Anticipo? {
        synchronized(bloccoAnticipo) {
            val a = anticipato?.takeIf { it.chiave == chiave(b) && it.valida() } ?: return null
            anticipato = null
            // Non ancora partita: aspettare la coda dell'anticipatore costerebbe più di una richiesta diretta.
            if (!a.partita) return null
            a.presa = true
            return a
        }
    }

    /** L'anticipo di [b] non serve più (serve un indirizzo nuovo): se non è ancora partito, non chiede niente. */
    private fun scartaAnticipo(b: Brano) {
        synchronized(bloccoAnticipo) { if (anticipato?.chiave == chiave(b)) anticipato = null }
    }

    /** L'indirizzo del successivo è pronto: preparato con FFmpeg o chiesto in anticipo (per STATO). */
    private fun calcolaSuccessivoPronto(): Boolean {
        val b = successivo ?: return false
        val k = chiave(b)
        if (inArrivo?.let { it.finita && it.traccia != null && chiave(it.brano) == k } == true) return true
        val a = synchronized(bloccoAnticipo) { anticipato }
        return a != null && a.chiave == k && a.finita && a.sorgente != null
    }

    /**
     * Il timer a minuti scaduto: se la musica va (o si sta aprendo) pausa con il guadagno del timer fermo a zero, così la
     * rampa della pausa parte dal silenzio; in pausa o senza brano si annulla e basta, come il telefono (la sua pausa non
     * fa niente). Si controlla a ogni giro, anche in pausa: un timer scaduto non ferma la musica fatta ripartire dopo.
     */
    private fun controllaTimer() {
        val t = TimerSpegnimento
        if (!RegolaTimer.scaduto(t.scadenzaMs, orologio())) return
        t.annulla()
        timerVisto = false
        if (inPausa || posto == null) { diario("Timer scaduto con la musica ferma: annullato"); return }
        misure.eventi += "pausa del timer" to scrittiTotali
        diario("■ Timer scaduto: pausa")
        spentoDalTimer = true
        pausaOra()
        avvisa { allaPausaDelTimer() }
    }

    private fun pausaOra() {
        if (!inPausa) pausaDaNs = System.nanoTime()
        inPausa = true
        pubblica()
    }

    /** Eventi di caricamento e posizione, dopo ogni passo del ciclo. */
    private fun segnala() {
        val carica = calcolaCaricamento()
        if (carica != inCaricamento) { inCaricamento = carica; avvisa { alCaricamento(carica) } }
        successivoPronto = calcolaSuccessivoPronto()
        val adesso = System.nanoTime()
        if (posto == null || adesso - ultimaPosizioneNs < POSIZIONE_OGNI_NS) return
        ultimaPosizioneNs = adesso
        val p = posizioneMs to durataMs
        if (p == ultimaPosizione) return
        ultimaPosizione = p
        avvisa { allaPosizione(p.first, p.second) }
    }

    private fun calcolaCaricamento(): Boolean {
        if (posto == null) return false
        if (inApertura != null || rinnovo != null || decisione != null || salto != null) return true
        val t = corrente ?: return false
        // Il brano entrato con un incrocio non è "in caricamento" nel blocco prima del suo primo suono: si sente già chi esce.
        return !inPausa && ((t.fotogrammi == 0L && uscente == null) || t.inSottoalimentazione)
    }

    private fun avvisa(evento: AscoltatoreMotore.() -> Unit) {
        val a = ascoltatore ?: return
        ambitoEventi.launch { a.evento() }
    }

    private fun aspetta() { comandi.poll(20, TimeUnit.MILLISECONDS)?.let(::esegui) }
    private fun aspettaUnPo() { comandi.poll(3, TimeUnit.MILLISECONDS)?.let(::esegui) }

    private fun pubblica() {
        val b = posto ?: run { istantanea = null; return }
        val t = corrente
        val s = salto
        istantanea = when {
            t == null -> Istantanea(b, durataPosto, fermoMs, 0, 0, 0, !inPausa, true)
            // In attesa di un salto (anche il rinnovo dopo una pausa lunga) si mostra già il punto d'arrivo: il silenzio
            // scritto nell'attesa, contato prima che suoni, farebbe tornare indietro la posizione.
            s != null -> Istantanea(b, t.durata ?: durataPosto, s.ms, 0, 0, 0, !inPausa, false)
            else -> Istantanea(b, t.durata ?: durataPosto, t.inizioMs, t.fotogrammi, t.primoNellaLinea, t.silenzi, !inPausa, false)
        }
    }

    private fun scriviSilenzio(t: Traccia) {
        // La linea non resta mai a secco (niente suoni vecchi ripetuti), ma la posizione del brano non avanza.
        checkNotNull(linea).scrivi(silenzio, BLOCCO); scrittiTotali += BLOCCO
        registratore?.scrivi(silenzio, BLOCCO)
        misuraUscita(0.0)
        t.silenzi += BLOCCO; pubblica()
        if (silenzioDalPassaggio >= 0) silenzioDalPassaggio += BLOCCO
    }

    /** Un blocco di 10 ms con questa energia media per campione entra nella media del livello dell'uscita. */
    private fun misuraUscita(energia: Double) { energiaUscita += (energia - energiaUscita) * PASSO_LIVELLO }

    /** La pausa arrivata a zero: la linea suona quello che ha e si ferma. Una linea persa qui si chiude in silenzio. */
    private fun completaPausa() {
        if (lineaFerma) return
        val l = linea ?: return
        misure.eventi += "pausa" to scrittiTotali
        try { l.svuotaSuonando(); l.ferma(); lineaFerma = true } catch (e: UscitaPersa) { lasciaUscita(e) }
        pubblica()
    }

    private fun ripartiLinea() {
        val l = linea ?: return
        if (!lineaFerma) return
        try { l.riparti(); lineaFerma = false; misure.eventi += "ripresa" to scrittiTotali } catch (e: UscitaPersa) { lasciaUscita(e) }
    }

    /** Butta quello che la linea ha in coda (cambio di brano, stop) e riparte a contare da lì. */
    private fun buttaLinea() {
        val l = linea ?: return
        try { l.butta(); scrittiTotali = l.suonati() } catch (e: UscitaPersa) { lasciaUscita(e) }
    }

    /**
     * L'uscita aperta, o una nuova se non c'è (null se non si apre, per esempio senza dispositivi). Una linea nuova conta
     * da capo: il brano in ascolto riparte a contare da dov'era.
     */
    private fun uscita(): Linea? {
        linea?.let { return it }
        val l = try { apriUscita() } catch (e: Exception) {
            diario("⚠ l'uscita audio non si apre: $e"); misure.errori += "Uscita: $e"
            return null
        }
        diario("Uscita audio: ${l.descrizione}")
        linea = l; lineaFerma = false; scrittiTotali = l.suonati()
        corrente?.let { t -> t.inizioMs = t.posizioneDecodificataMs(); t.fotogrammi = 0; t.silenzi = 0; t.primoNellaLinea = scrittiTotali }
        return l
    }

    /** Chiude una linea che non risponde più senza fermare niente: il prossimo suono ne apre una nuova. */
    private fun lasciaUscita(e: UscitaPersa) {
        diario("⚠ uscita audio persa: ${e.message}"); misure.errori += "Uscita persa: ${e.message}"
        linea?.let { l -> runCatching { l.close() } }
        linea = null; lineaFerma = false
    }

    /**
     * L'uscita si è persa mentre suonava (cuffie staccate, dispositivo cambiato): pausa dove si era, avviso a chi comanda,
     * e al play un'uscita nuova. Un comando dato nel frattempo (un altro brano, stop) vale lo stesso.
     */
    private fun uscitaPersa(e: UscitaPersa) {
        val dove = posizioneMs
        val comando = cambioInAttesa
        cambioInAttesa = null
        lasciaUscita(e)
        posto?.let { b -> fermati(b, dove, MotivoFermata.USCITA_AUDIO) }
        comando?.let(::eseguiCambio)
    }

    private fun esegui(c: Comando) {
        when (c) {
            is Comando.Apri, Comando.Ferma ->
                // Se qualcosa suona, prima la rampa a zero; altrimenti subito.
                if (corrente != null && rampa > 0f && !lineaFerma) cambioInAttesa = c else eseguiCambio(c)
            is Comando.ImpostaSuccessivo -> impostaSuccessivoOra(c.brano)
            Comando.CodaNuova -> riprovati.clear()
            Comando.Pausa -> pausaOra()
            Comando.Riprendi -> riprendiOra()
            is Comando.Salta -> saltaOra(c)
            Comando.Prossimo -> when {
                successivo == null -> diario("Successivo: nessuno, resto dove sono")
                // Da qui si misura quanto ci mette il successivo a suonare (con l'indirizzo pronto, solo FFmpeg).
                else -> { prossimoChiestoNs = System.nanoTime(); prossimoOra() }
            }
        }
    }

    private fun prossimoOra() {
        when {
            // In apertura, fermo o in attesa: si passa subito, non c'è niente da sfumare.
            // Prossimo arriva solo da un lettore che vuole suonare: se il Motore si era appena fermato da solo, riparte.
            corrente == null -> if (posto != null) {
                if (inPausa) { inPausa = false; ripartiLinea() }
                passa(MotivoCambio.COMANDO)
            }
            else -> {
                decSalto?.let(::chiudi); decSalto = null; salto = null
                if (cambioInAttesa == null) cambioInAttesa = Comando.Prossimo
            }
        }
    }

    private fun impostaSuccessivoOra(b: Brano?) {
        successivoNoto = true
        val p = inArrivo
        if (p != null && (b == null || chiave(p.brano) != chiave(b))) {
            p.annulla(); inArrivo = null
            diario("… il successivo cambia: ${b?.titolo ?: "nessuno"}")
        }
        successivo = b
    }

    private fun riprendiOra() {
        val fermo = posto != null && corrente == null && inApertura == null && decisione == null
        if (fermo) {
            // Fermo (fine della coda, brano aperto senza suonare, stop per errori): si apre adesso.
            inPausa = false; erroriDiFila = 0
            ripartiLinea()
            aperturaChiestaNs = System.nanoTime()
            apriPosto(if (finito) 0 else fermoMs, automatica = false)
        } else if (inPausa) {
            inPausa = false
            corrente?.takeIf { System.nanoTime() - pausaDaNs > pausaLungaMs * 1_000_000 }?.let(::rinnovaDopoLaPausa)
            ripartiLinea()
            pubblica()
        }
    }

    /**
     * Dopo una pausa lunga: lo stesso brano da dov'era, con un indirizzo nuovo ([RisolutoreAudio.dimentica] prima). Non è
     * un errore: il brano tiene il suo secondo tentativo. Se l'apertura fallisce vale la regola degli errori.
     */
    private fun rinnovaDopoLaPausa(t: Traccia) {
        if (rinnovo != null) return
        val pos = salto?.ms ?: t.posizioneDecodificataMs()
        decSalto?.let(::chiudi); decSalto = null
        diario("… pausa lunga: riapro \"${t.brano.titolo}\" da ${pos / 1000} s con un indirizzo nuovo")
        chiudi(t.dec)
        // Anche il successivo già preparato ha un indirizzo e una connessione di prima della pausa: preparaProssimo lo rifà.
        inArrivo?.annulla(); inArrivo = null
        rinnovo = Preparazione(t.brano, pos, dimenticaPrima = true)
        salto = Comando.Salta(pos); rampa = 0f
    }

    private fun saltaOra(c: Comando.Salta) {
        val t = corrente
        when {
            posto == null || decisione != null -> {}
            // Salto mentre il brano si apre: si riapre dalla posizione nuova.
            t == null && inApertura != null -> { chiudiApertura(); aperturaChiestaNs = System.nanoTime(); apriPosto(c.ms, automatica = false) }
            // Fermo: si sposta il punto da cui ripartirà, senza aprire niente.
            t == null -> { fermoMs = c.ms.coerceAtLeast(0); finito = false; pubblica() }
            rinnovo != null -> {}
            else -> {
                decSalto?.let(::chiudi)
                val ms = c.ms.coerceIn(0, maxOf(0, (t.durata ?: Long.MAX_VALUE) - 500))
                decSalto = nuovoDecodificatore(t.url, ms)
                salto = c.copy(ms = ms)
                if (cambioInAttesa == Comando.Prossimo) cambioInAttesa = null // vince il comando più recente
            }
        }
    }

    /** Apertura, stop o successivo: con la rampa già a zero. */
    private fun eseguiCambio(c: Comando) {
        when (c) {
            is Comando.Apri -> {
                chiudiTutto(); buttaLinea()
                ripartiLinea()
                erroriDiFila = 0
                cambiaPosto(c.brano, MotivoCambio.COMANDO)
                inPausa = !c.suona
                if (c.suona) { aperturaChiestaNs = System.nanoTime(); apriPosto(c.daMs, automatica = c.entrataLunga) } else fermo(c.daMs)
            }
            Comando.Ferma -> {
                chiudiTutto(); buttaLinea()
                posto = null; successivo = null; successivoNoto = true; inPausa = false
                pubblica()
            }
            Comando.Prossimo -> passa(MotivoCambio.COMANDO)
            else -> {}
        }
    }

    private fun chiave(b: Brano) = "${b.fonte}:${b.id}"

    private fun nuovoDecodificatore(url: String, daMs: Long): Decodificatore =
        Decodificatore(url, daMs, userAgent).also { d -> vivi += d }

    private fun chiudi(d: Decodificatore) {
        d.close()
        if (vivi.remove(d)) d.processoreMs()?.let { misure.ffmpegProcessoreMs += it }
    }

    /** Il brano in ascolto diventa [b]: il posto del successivo si svuota finché chi comanda non risponde. */
    private fun cambiaPosto(b: Brano, motivo: MotivoCambio) {
        posto = b
        durataPosto = b.durataSecondi?.takeIf { it > 0 }?.times(1000L)
        fermoMs = 0; finito = false
        successivo = null; successivoNoto = false; cambioNs = System.nanoTime()
        avvisa { alCambio(b, motivo) }
    }

    /**
     * Prepara il brano in ascolto da [daMs] (indirizzo e FFmpeg) senza bloccare il thread audio; con [dimenticaPrima]
     * con un indirizzo nuovo. Prima l'uscita: senza, ci si ferma lì senza chiedere niente alla rete.
     */
    private fun apriPosto(daMs: Long, automatica: Boolean, dimenticaPrima: Boolean = false) {
        val b = posto ?: return
        if (uscita() == null) { aperturaChiestaNs = 0; fermati(b, daMs, MotivoFermata.USCITA_AUDIO); return }
        fermoMs = daMs.coerceAtLeast(0); finito = false
        aperturaAutomatica = automatica
        if (aperturaChiestaNs == 0L) aperturaChiestaNs = System.nanoTime()
        inApertura = Preparazione(b, fermoMs, dimenticaPrima)
        pubblica()
    }

    /** Il posto resta lì, in pausa e senza FFmpeg, a [daMs]: nessuna richiesta finché non si preme play. */
    private fun fermo(daMs: Long) {
        lasciaCorrente()
        fermoMs = daMs.coerceAtLeast(0)
        inPausa = true
        pubblica()
    }

    private fun avvia(t: Traccia, automatica: Boolean) {
        corrente = t
        // Dopo un passaggio da solo l'entrata dura quanto la dissolvenza anche se la durata non si sa ancora (compito
        // 60, come il telefono); dopo un comando è breve, solo per evitare lo scatto.
        t.entrataMs = if (automatica) Dissolvenza.entrataAutomatica(dissolvenzaSecondi, t.durata ?: 0L) else Dissolvenza.ENTRATA_A_MANO_MS
        t.primoNellaLinea = scrittiTotali
        t.ultimoSuonoNs = System.nanoTime()
        t.durata?.let { durataPosto = it }
        // In pausa (pausa premuta mentre si apriva): il brano parte già a zero e la pausa si compie subito.
        rampa = if (inPausa) 0f else 1f
        if (aperturaChiestaNs > 0) { t.chiestoNs = aperturaChiestaNs; aperturaChiestaNs = 0 }
        misure.eventi += "inizio di \"${t.brano.titolo}\"" to scrittiTotali
        pubblica()
        diario("▶ ${t.brano.titolo} — ${t.brano.artisti.joinToString()} (durata ${t.durata?.let { it / 1000 }} s, da ${t.inizioMs / 1000} s)")
    }

    /** Col timer "alla fine del brano" il successivo non suonerà: non si chiede il suo indirizzo. */
    private fun preparaProssimo(t: Traccia) {
        val b = successivo ?: return
        if (inArrivo != null || TimerSpegnimento.aFineBrano) return
        val durata = t.durata ?: return
        val uscitaMs = Dissolvenza.durata(dissolvenzaSecondi, durata)
        if (durata - t.posizioneDecodificataMs() > ANTICIPO_MS + uscitaMs) return
        diario("… preparo il successivo: ${b.titolo}")
        inArrivoRifatto = false
        inArrivo = Preparazione(b, 0, dimenticaPrima = false)
    }

    /**
     * Il successivo preparato in anticipo non si è aperto (per esempio YouTube ha risposto 403): lo si rifà subito
     * con un indirizzo nuovo, invece di accorgersene al passaggio (prova del 26/11: 2,2 s di silenzio). Se è YouTube
     * che rifiuta non si riprova: al passaggio il Motore si ferma.
     */
    private fun controllaInArrivo() {
        val p = inArrivo ?: return
        if (!p.finita || inArrivoRifatto) return
        val dec = p.traccia?.dec
        val fallito = dec == null || (dec.finito && dec.campioniPronti == 0)
        if (!fallito) return
        if (p.errore?.let(Vigile::eRifiuto) == true) return
        diario("⚠ il successivo non si è aperto (${dec?.errore ?: p.errore ?: "indirizzo non trovato"}): lo riapro")
        misure.errori += "Successivo: ${dec?.errore ?: p.errore}"
        p.annulla()
        // È già il suo secondo tentativo: se fallisce anche questo, al passaggio conta come brano rotto.
        riprovati += chiave(p.brano)
        inArrivoRifatto = true
        inArrivo = Preparazione(p.brano, 0, dimenticaPrima = true)
    }

    /** FFmpeg ha finito di mandare suono: fine vera, oppure rete caduta (si riprova una volta da dov'era). */
    private fun fineBrano(t: Traccia) {
        val durata = t.durata
        val pos = t.posizioneDecodificataMs()
        val presto = t.dec.errore != null || (durata != null && pos < durata - 3000)
        if (!presto) { passa(MotivoCambio.AUTO, branoFinito = true); return }
        if (t.tentativi >= 1) { erroreBrano(t.brano, IOException(t.dec.errore ?: "fine anticipata"), pos); return }
        t.tentativi++
        riprovati += chiave(t.brano)
        diario("⚠ \"${t.brano.titolo}\" interrotto a ${pos / 1000} s (${t.dec.errore ?: "fine anticipata"}): riprovo da lì")
        misure.errori += "Interrotto a ${pos / 1000} s: ${t.dec.errore}"
        chiudi(t.dec)
        // Indirizzo nuovo (quello vecchio può essere scaduto: chi risolve lo dimentica) e FFmpeg da dov'era, senza
        // fermare il thread audio.
        rinnovo = Preparazione(t.brano, pos, dimenticaPrima = true)
        salto = Comando.Salta(pos); rampa = 0f
    }

    /**
     * [b] (il brano in ascolto) non si apre o si è rotto: YouTube che rifiuta ferma subito; la prima volta in questa
     * coda lo si riapre da [daMs] con un indirizzo nuovo, come il telefono, senza avvisare chi comanda (per lui è sempre
     * lo stesso brano che si apre); poi al terzo brano di fila ci si ferma in pausa su [b], altrimenti si passa al
     * successivo.
     */
    private fun erroreBrano(b: Brano, e: Throwable?, daMs: Long) {
        lasciaCorrente()
        val rifiuto = e != null && Vigile.eRifiuto(e)
        if (!rifiuto && riprovati.add(chiave(b))) {
            diario("⚠ \"${b.titolo}\" non si apre (${e ?: "errore"}): riprovo con un indirizzo nuovo")
            misure.errori += "Riprovo ${b.titolo}: $e"
            aperturaChiestaNs = System.nanoTime()
            apriPosto(daMs, aperturaAutomatica, dimenticaPrima = true)
            return
        }
        erroriDiFila++
        diario("⚠ \"${b.titolo}\" non si apre (${e ?: "errore"}), ${erroriDiFila}° di fila")
        avvisa { alErrore(b, rifiuto) }
        when {
            rifiuto -> fermati(b, daMs, MotivoFermata.YOUTUBE_IN_PAUSA)
            erroriDiFila >= BRANI_ROTTI_DI_FILA -> fermati(b, daMs, MotivoFermata.TRE_BRANI_ROTTI)
            else -> passa(MotivoCambio.AUTO)
        }
    }

    private fun fermati(b: Brano, daMs: Long, motivo: MotivoFermata) {
        inArrivo?.annulla(); inArrivo = null
        fermo(daMs)
        diario("■ Mi fermo su \"${b.titolo}\": $motivo")
        avvisa { allaFermata(b, motivo) }
    }

    /**
     * Passa al successivo scelto da chi comanda. Da solo ([MotivoCambio.AUTO]) senza successivo: se chi comanda non
     * ha ancora risposto all'ultimo cambio lo si aspetta, altrimenti la coda è finita. A mano senza successivo: niente.
     * Col timer "alla fine del brano" e un brano arrivato in fondo ([branoFinito]; non uno rotto, come il telefono che
     * si ferma solo al passaggio AUTO) il successivo diventa quello in ascolto, fermo, e il timer si annulla.
     */
    private fun passa(motivo: MotivoCambio, branoFinito: Boolean = false) {
        val b = successivo
        if (b == null && motivo == MotivoCambio.COMANDO) return
        lasciaCorrente()
        if (b == null) {
            if (!successivoNoto && System.nanoTime() - cambioNs < ATTESA_SUCCESSIVO_NS) decisione = { passa(MotivoCambio.AUTO, branoFinito) } else fine()
            return
        }
        val fermaIlTimer = branoFinito && TimerSpegnimento.aFineBrano
        if (fermaIlTimer) {
            TimerSpegnimento.annulla()
            timerVisto = false
            misure.eventi += "pausa del timer a fine brano" to scrittiTotali
            diario("■ Timer: il brano è finito, pausa")
            pausaOra()
        }
        val pronto = inArrivo?.takeIf { chiave(it.brano) == chiave(b) }
        inArrivo?.takeIf { it !== pronto }?.annulla(); inArrivo = null
        cambiaPosto(b, motivo)
        val automatica = motivo == MotivoCambio.AUTO
        // Col tasto Successivo l'apertura si misura dal comando.
        val chiestoNs = prossimoChiestoNs.takeIf { !automatica && it > 0 } ?: System.nanoTime()
        prossimoChiestoNs = 0
        when {
            // In pausa (per esempio un brano rotto mentre si era in pausa): il nuovo resta fermo, niente rete.
            inPausa -> { pronto?.annulla(); fermo(0) }
            pronto == null -> { aperturaChiestaNs = chiestoNs; apriPosto(0, automatica) }
            !pronto.finita -> { aperturaChiestaNs = chiestoNs; aperturaAutomatica = automatica; inApertura = pronto; pubblica() }
            else -> {
                val t = pronto.traccia ?: run { aperturaAutomatica = automatica; erroreBrano(b, pronto.errore, 0); return }
                if (!automatica) aperturaChiestaNs = chiestoNs
                avvia(t, automatica)
                if (automatica) silenzioDalPassaggio = 0
            }
        }
        // Dopo alCambio: chi comanda ha già il brano nuovo quando sa della pausa.
        if (fermaIlTimer) avvisa { allaPausaDelTimer() }
    }

    /** Coda finita: il brano resta quello di prima, fermo alla fine. */
    private fun fine() {
        finito = true
        inPausa = true
        pubblica()
        diario("■ Fine della coda")
        avvisa { allaFine() }
    }

    /** Chiude la traccia in ascolto (ricordando dov'era) e tutto quello che la riguarda: salto, rinnovo, apertura. */
    private fun lasciaCorrente() {
        corrente?.let { t -> fermoMs = t.posizioneDecodificataMs(); t.durata?.let { durataPosto = it }; chiudi(t.dec) }
        corrente = null
        decSalto?.let(::chiudi); decSalto = null; salto = null
        rinnovo?.annulla(); rinnovo = null
        chiudiApertura()
        chiudiUscente()
        decisione = null
        pubblica()
    }

    private fun chiudiApertura() { inApertura?.annulla(); inApertura = null }

    /** Chiude ogni FFmpeg (anche quelli in preparazione) e dimentica salti e attese. */
    private fun chiudiTutto() {
        lasciaCorrente()
        inArrivo?.annulla(); inArrivo = null
        cambioInAttesa = null
        vivi.toList().forEach(::chiudi)
    }

    override fun close() {
        attivo = false
        filo.interrupt()
        filo.join(3000)
        vivi.toList().forEach(::chiudi)
        preparatore.shutdownNow()
        anticipatore.shutdownNow()
        linea?.let { l -> runCatching { l.close() } }
        ambitoEventi.cancel()
    }
}
