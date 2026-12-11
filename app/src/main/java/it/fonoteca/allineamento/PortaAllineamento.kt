package it.fonoteca.allineamento

import it.fonoteca.Registro
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import kotlin.concurrent.thread

/**
 * Lo sportello dell'abbinamento aperto da "Abbina un PC": lo [sportello] della Z5 (un tentativo alla volta, chiuso dopo
 * 3 codici sbagliati o un abbinamento riuscito) e la domanda del codice a chi usa il telefono, che riceve il nome del PC
 * e restituisce le 6 cifre o null. [generazione]: la pagina "Abbina un PC" che l'ha aperto (Z8b, [DomandaCodice]), così
 * l'esito di un tentativo arriva solo a quella pagina.
 */
class SportelloTelefono(
    val sportello: SportelloAbbinamento,
    val generazione: Int = 0,
    val chiediCodice: suspend (nomePc: String) -> String?,
)

/**
 * La porta del telefono: UN solo [ServerSocket] per processo (lo tiene [AllineamentoTelefono], non un'attività: una
 * seconda apertura sulla stessa porta fallirebbe, prova Z0d). Ogni collegamento in arrivo passa prima da
 * [LimiteTentativi] (5 al minuto per indirizzo, per prefisso /64 con IPv6), poi da [RisponditoreAllineamento]; una
 * sessione va al [motore]. [chiudi] chiude porta e collegamenti da qualunque thread: un'app che smette di rispondere non
 * deve lasciare porte aperte che accettano senza rispondere.
 */
class PortaAllineamento(
    private val io: IdentitaDispositivo,
    private val archivio: ArchivioAbbinamenti,
    private val motore: MotoreTelefono,
    /** Lo sportello aperto adesso, null se il telefono non aspetta un abbinamento. */
    private val sportello: () -> SportelloTelefono?,
    /**
     * Dopo ogni tentativo di abbinamento allo sportello che c'era quando il PC si è collegato: riuscito ([Abbinamento]) o
     * no (null, con il motivo se il protocollo l'ha dato: codice sbagliato, troppi tentativi...).
     */
    private val dopoAbbinamento: (SportelloTelefono?, Abbinamento?, MotivoAllineamento?) -> Unit,
    /** Un giro riuscito con il PC di quell'id (11/12: il lavoro periodico aspetta tutti i PC collegati). */
    private val alGiro: (idPc: String) -> Unit,
    private val limite: LimiteTentativi = LimiteTentativi(),
    private val adesso: () -> Long = System::currentTimeMillis,
    /** Il tempo massimo della domanda del codice; le prove lo accorciano. */
    private val durataCodiceMs: Long = ProtocolloAllineamento.DURATA_CODICE_MS,
    /** Una sessione con un PC si è aperta o chiusa (Z8: le righe "adesso" della sezione). */
    private val alCambioSessioni: () -> Unit = {},
) {
    private val aperti = HashSet<Socket>()

    /** Le sessioni aperte per id del PC (verificato dalla prova): "Allinea adesso" e "Togli abbinamento" passano da qui. */
    private val sessioni = ConcurrentHashMap<String, ConversazionePc>()

    /** Gli id dei PC con una sessione aperta adesso. */
    val idCollegati: Set<String> get() = sessioni.keys.toSet()

    /** La sessione aperta con il PC [idPc], se c'è. */
    fun sessione(idPc: String): ConversazionePc? = sessioni[idPc]
    private val attese = HashSet<() -> Unit>()
    private var server: ServerSocket? = null
    private var guardia: ScheduledExecutorService? = null

    @Volatile
    private var chiusa = false

    /** I collegamenti aperti adesso. */
    val collegati: Int get() = synchronized(aperti) { aperti.size }

    /**
     * Apre la prima delle [porte] libera (0: una qualunque) su [indirizzo] (null: tutte le reti del telefono; le prove
     * usano il loopback) e comincia ad accettare. Restituisce la porta, o null se nessuna si apre.
     */
    fun apri(porte: List<Int>, indirizzo: InetAddress? = null): Int? {
        check(server == null && !chiusa) { "porta già usata" }
        for (p in porte) {
            val s = ServerSocket()
            try {
                s.reuseAddress = true
                s.bind(InetSocketAddress(indirizzo, p), CODA_ACCETTAZIONE)
            } catch (e: IOException) {
                try { s.close() } catch (_: IOException) {}
                Registro.w(ETICHETTA_TELEFONO, "porta ${if (p == 0) "a caso" else p} non disponibile (${e::class.simpleName})")
                continue
            }
            server = s
            guardia = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "allineamento: guardia").apply { isDaemon = true } }
            thread(name = "allineamento: porta", isDaemon = true) { accetta(s) }
            return s.localPort
        }
        return null
    }

    private fun accetta(s: ServerSocket) {
        while (!chiusa) {
            val c = try {
                s.accept()
            } catch (e: IOException) {
                if (chiusa || s.isClosed) break
                // Un errore passeggero (troppi file aperti): la porta resta, si riprova fra poco.
                Registro.w(ETICHETTA_TELEFONO, "accettazione non riuscita (${e::class.simpleName})")
                try { Thread.sleep(PAUSA_ERRORE_MS) } catch (_: InterruptedException) { break }
                continue
            }
            val chiave = AccensioneAllineamento.chiaveIndirizzo(c.inetAddress.address)
            // Prima del protocollo: chi è oltre il limite non riceve nemmeno un byte.
            val ammesso = limite.permesso(chiave, adesso()) && synchronized(aperti) {
                (!chiusa && aperti.size < COLLEGAMENTI_MASSIMI).also { if (it) aperti += c }
            }
            if (!ammesso) {
                try { c.close() } catch (_: IOException) {}
                continue
            }
            thread(name = "allineamento: collegamento", isDaemon = true) { servi(c) }
        }
    }

    /** Tutto dentro il try: un errore su questo thread non deve mai uscire (su Android chiuderebbe l'app). */
    private fun servi(c: Socket) {
        var tubo: TuboSocket? = null
        // Un tentativo di abbinamento c'è stato se il protocollo ha chiesto il codice: finito male, lo sportello può
        // essersi chiuso (terzo codice sbagliato) e chi lo tiene deve saperlo.
        var tentato = false
        var motivo: MotivoAllineamento? = null
        var sp: SportelloTelefono? = null
        try {
            // Prima del tubo: senza scadenza (dopo la prova) la lettura aspetta al massimo questo silenzio.
            c.soTimeout = SILENZIO_MASSIMO_MS
            c.tcpNoDelay = true
            tubo = TuboSocket(c)
            val aperto = sportello()
            sp = aperto
            val chiedi: (String) -> String? = { nome ->
                tentato = true
                aperto?.let { chiediEntro(it, nome, c) }
            }
            when (val r = RisponditoreAllineamento.rispondi(tubo, io, archivio, aperto?.sportello, chiedi, SecureRandom())) {
                is CollegamentoRicevuto.Abbinato -> {
                    tentato = false
                    dopoAbbinamento(aperto, r.abbinamento, null)
                }
                is CollegamentoRicevuto.Sessione -> {
                    Registro.i(ETICHETTA_TELEFONO, "PC ${r.canale.idAltro.take(8)} collegato")
                    val g = guardia ?: throw IOException("porta chiusa")
                    val idPc = r.canale.idAltro
                    r.canale.use { canale -> conversa(ConversazionePc(canale, g) { alGiro(idPc) }) }
                }
            }
        } catch (e: Exception) {
            if (e is ErroreAllineamento) motivo = e.motivo
            // Nel registro solo il motivo: la pila delle cause può contenere pezzi del JSON ricevuto. Il PC che chiude fra
            // un messaggio e l'altro è la fine normale, non un errore di protocollo.
            val perche = when {
                fineNormale(e) -> "fine"
                e is ErroreAllineamento -> e.motivo.name.lowercase()
                else -> e::class.simpleName
            }
            Registro.d(ETICHETTA_TELEFONO, "collegamento chiuso ($perche)")
        } finally {
            if (tubo != null) tubo.close() else try { c.close() } catch (_: IOException) {}
            synchronized(aperti) { aperti -= c }
            if (tentato) dopoAbbinamento(sp, null, motivo)
        }
    }

    /** La sessione con un PC, segnata fra quelle aperte finché dura. */
    private fun conversa(pc: ConversazionePc) {
        sessioni[pc.idPc] = pc
        alCambioSessioni()
        try {
            motore.conversa(pc)
        } finally {
            sessioni.remove(pc.idPc, pc)
            alCambioSessioni()
        }
    }

    /**
     * La domanda del codice ha un tempo massimo: deve tornare (null compreso) entro la durata del codice del PC, altrimenti
     * lo sportello resterebbe occupato per sempre (revisione di sicurezza della Z5). Se la porta si chiude la domanda si
     * annulla.
     */
    private fun chiediEntro(sp: SportelloTelefono, nome: String, c: Socket): String? = runBlocking {
        val attesa = async { withTimeoutOrNull(durataCodiceMs) { sp.chiediCodice(nome) } }
        val annulla = { attesa.cancel() }
        synchronized(aperti) {
            if (c !in aperti) attesa.cancel()
            attese += annulla
        }
        try {
            attesa.await()
        } catch (_: CancellationException) {
            null
        } finally {
            synchronized(aperti) { attese -= annulla }
        }
    }

    /** Chiude la porta, i collegamenti aperti e le domande del codice in attesa. Si può chiamare da qualunque thread. */
    fun chiudi() {
        chiusa = true
        try { server?.close() } catch (_: IOException) {}
        val (socket, domande) = synchronized(aperti) { aperti.toList().also { aperti.clear() } to attese.toList() }
        socket.forEach { try { it.close() } catch (_: IOException) {} }
        domande.forEach { it() }
        guardia?.shutdownNow()
    }

    companion object {
        /** Più di così insieme no: uno sportello occupato e i PC abbinati, al massimo [ProtocolloAllineamento.PC_MASSIMI]. */
        const val COLLEGAMENTI_MASSIMI = ProtocolloAllineamento.PC_MASSIMI + 1

        private const val PAUSA_ERRORE_MS = 200L

        /** Il silenzio massimo di un PC collegato: fa un giro almeno ogni 30 secondi. */
        const val SILENZIO_MASSIMO_MS = 90_000

        private const val CODA_ACCETTAZIONE = 8
    }
}
