package it.fonoteca.pc.importa

import it.fonoteca.Registro
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.importa.EsitoImportazione
import it.fonoteca.importa.ImportatoreSpotify
import it.fonoteca.importa.LavoroSpotify
import it.fonoteca.importa.StatoImportazione
import it.fonoteca.pc.interfacceAttive
import it.fonoteca.pc.scriviSicuro
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.CoroutineContext

/**
 * Un'esecuzione del motore dell'importazione, come MotoreImportaSpotify.esegui: separata perché le prove e le foto
 * la fingano senza database né rete.
 */
fun interface EsecutoreImportazione {
    suspend fun esegui(
        lavoro: LavoroSpotify,
        tentativo: Int,
        avanzamento: suspend (StatoImportazione) -> Unit,
        fermato: () -> Boolean,
    ): EsitoImportazione
}

/**
 * Quello che la pagina Importa del PC e il suggerimento dell'area di notifica mostrano: il lavoro in corso o, se non
 * c'è, l'ultimo finito, come ImportaSpotify.daMostrare sul telefono. [avanzamento] è l'ultimo avanzamento del motore
 * (in corso) o il suo esito (fatta); [motivo] il motivo dell'errore (non riuscita) o il sito che ha chiesto di
 * rallentare (in pausa; null dopo ricerche non riuscite per la rete); [riprendeAlle] l'ora in cui una pausa finisce;
 * [inCoda] le importazioni chieste nel frattempo, che partono dopo questa.
 */
data class StatoImportazionePc(
    val fase: Fase = Fase.NESSUNA,
    val lavoro: LavoroSpotify? = null,
    val avanzamento: StatoImportazione? = null,
    val motivo: String? = null,
    val riprendeAlle: Long = 0,
    val inCoda: Int = 0,
) {
    enum class Fase {
        NESSUNA, ATTESA_RETE, IN_PAUSA, IN_CORSO, FATTA, NON_RIUSCITA, INTERROTTA;

        /** Avviata e non ancora finita. */
        val attiva: Boolean get() = this == ATTESA_RETE || this == IN_PAUSA || this == IN_CORSO
    }

    val ricontrollo: Boolean get() = lavoro is LavoroSpotify.Ricontrollo

    /** Avviata e non ancora finita: nella pagina al posto di "Scegli il file zip" c'è Interrompi. */
    val inCorso: Boolean get() = fase.attiva
}

/**
 * L'importazione da Spotify del PC: fa per il motore comune quello che WorkManager fa sul telefono con il lavoro unico
 * "importa-spotify".
 * - Uno alla volta: un'importazione chiesta durante un'altra si mette in fila e parte quando quella finisce
 *   (APPEND_OR_REPLACE); se quella non riesce, cade anche la fila, come i lavori che dipendono da un lavoro fallito.
 *   Una richiesta uguale a una già in fila non si aggiunge (per esempio due "Togli" di seguito).
 * - Aspetta la rete (il vincolo "rete collegata"): le interfacce di rete del PC, con [rete] che avvisa al ritorno.
 * - Dopo "riprova" o "rallenta" riparte con le attese di WorkManager: 30 s che raddoppiano a ogni tentativo, al massimo
 *   5 ore. Il numero del tentativo va al motore, che decide quando arrendersi (20 rifiuti, 5 altri errori).
 * - Interrompi ferma il lavoro e svuota la fila, come cancelUniqueWork.
 * - Se Brotify si chiude a metà, fila, tentativo e pausa restano in lavoro.json nella [cartella] (con lo zip copiato,
 *   spotify.zip) e il lavoro riprende al prossimo avvio con [riprendi]: il motore salva ogni 50 brani, quindi non
 *   ricerca quelli già fatti; il ricontrollo tiene la sua ora di partenza.
 *
 * Lo stato e la fila cambiano solo sul thread dell'[interfaccia]; il controllo delle interfacce di rete e la copia dello zip su [io], il motore sul suo. Il file lavoro.json (pochi byte) si scrive
 * dal thread dell'[interfaccia]: una fsync breve a ogni cambio della fila. [orologio] e
 * [controlloReteMs] si cambiano nelle prove (tempo virtuale); [attesaChiusuraMs] è quanto [close] aspetta che il
 * lavoro si fermi prima che il database si chiuda.
 */
class ImportazionePc(
    private val cartella: File,
    private val esecutore: EsecutoreImportazione,
    private val rete: OsservatoreRete,
    private val reteAttiva: () -> Boolean = ::interfacceAttive,
    private val interfaccia: CoroutineContext = Dispatchers.Main,
    private val io: CoroutineContext = Dispatchers.IO,
    private val orologio: () -> Long = System::currentTimeMillis,
    private val controlloReteMs: Long = 30_000,
    private val attesaChiusuraMs: Long = 3_000,
) : ImportatoreSpotify, AutoCloseable {
    companion object {
        private const val ETICHETTA = "Importa"
        private const val PRIMA_ATTESA_MS = 30_000L
        private const val ATTESA_MASSIMA_MS = 5 * 60 * 60 * 1000L

        /** L'attesa prima del [tentativo] (1 = il primo dopo l'errore): l'attesa esponenziale di WorkManager da 30 s. */
        fun attesaPrima(tentativo: Int): Long =
            if (tentativo <= 0) 0 else minOf(PRIMA_ATTESA_MS shl minOf(tentativo - 1, 20), ATTESA_MASSIMA_MS)
    }

    /** Lo zip scelto, copiato qui: il motore lo rilegge per riapplicare e per il ricontrollo. */
    val zip = File(cartella, "spotify.zip")
    private val archivio = FileLavoro(File(cartella, "lavoro.json"))
    private val ambito = CoroutineScope(SupervisorJob() + interfaccia)

    private val _stato = MutableStateFlow(StatoImportazionePc())
    val stato: StateFlow<StatoImportazionePc> = _stato.asStateFlow()

    /** La fila del lavoro unico: il primo è quello in corso (o in pausa), gli altri aspettano. */
    private val fila = ArrayDeque<LavoroSpotify>()
    private var tentativo = 0
    private var riprendiDopo = 0L
    private var pausaPer: String? = null
    private var lavoratore: Job? = null

    /**
     * Copia lo zip scelto in [zip] (file parziale e rinomina: un'interruzione lascia quello di prima) e lo importa. Se il
     * file non si legge l'errore arriva a chi chiama, che lo mostra.
     */
    suspend fun daZip(scelto: File) {
        copiaZip(scelto)
        withContext(interfaccia) { accoda(LavoroSpotify.Zip(zip)) }
    }

    /**
     * Come [daZip] ma nell'ambito del lavoro e non in quello di chi chiama: se la pagina si chiude durante la copia,
     * l'importazione parte lo stesso. Un errore di lettura va a [errore], sul thread dell'interfaccia.
     */
    fun importaZip(scelto: File, errore: (Throwable) -> Unit) {
        ambito.launch {
            try {
                copiaZip(scelto)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errore(e)
                return@launch
            }
            accoda(LavoroSpotify.Zip(zip))
        }
    }

    private suspend fun copiaZip(scelto: File) = withContext(io) {
        cartella.mkdirs()
        scriviSicuro(zip) { uscita -> scelto.inputStream().use { it.copyTo(uscita) } }
    }

    /** Riapplica l'ultimo zip (dopo aver tolto un abbinamento sbagliato): veloce, le ricerche sono già fatte. */
    fun riapplica() { ambito.launch { if (zip.exists()) accoda(LavoroSpotify.Zip(zip)) } }

    /** Playlist (o album) da un link di Spotify, dalla ricerca: diventa una playlist seguita. */
    override fun daLink(tipo: String, id: String) { ambito.launch { accoda(LavoroSpotify.Link(tipo, id)) } }

    /** Ricontrolla i non trovati: l'ora di partenza resta nel lavoro (e nel file), così una ripresa non li ricerca. */
    fun ricontrolla() { ambito.launch { accoda(LavoroSpotify.Ricontrollo(orologio())) } }

    /** Interrompi: ferma il lavoro in corso e lascia cadere la fila. Le ricerche già salvate restano. */
    fun annulla() {
        ambito.launch {
            val attuale = fila.firstOrNull() ?: return@launch
            fila.clear()
            azzera()
            salva()
            lavoratore?.cancel()
            _stato.value = StatoImportazionePc(StatoImportazionePc.Fase.INTERROTTA, attuale)
            Registro.i(ETICHETTA, "Interrotta: ${descrivi(attuale)}")
        }
    }

    /** All'avvio di Brotify: riprende il lavoro rimasto a metà alla chiusura di prima, se c'è. */
    fun riprendi() {
        ambito.launch {
            val salvato = withContext(io) { archivio.leggi() } ?: return@launch
            val nuovi = salvato.lavori.filter { it !in fila }
            if (nuovi.isEmpty()) return@launch
            fila.addAll(nuovi)
            tentativo = salvato.tentativo
            riprendiDopo = salvato.riprendiDopo
            pausaPer = salvato.pausaPer
            Registro.i(ETICHETTA, "Riprendo il lavoro lasciato a metà: ${nuovi.joinToString { descrivi(it) }} (tentativo $tentativo)")
            if (lavoratore?.isActive != true) parti()
        }
    }

    /** Alla chiusura di Brotify: il lavoro si ferma (il file resta, per riprenderlo) e si aspetta che lasci il database. */
    override fun close() {
        val ultimo = lavoratore
        ambito.cancel()
        if (ultimo != null && !ultimo.isCompleted && attesaChiusuraMs > 0) runBlocking { withTimeoutOrNull(attesaChiusuraMs) { ultimo.join() } }
    }

    private fun accoda(lavoro: LavoroSpotify) {
        if (fila.drop(1).contains(lavoro)) return
        fila.addLast(lavoro)
        salva()
        if (lavoratore?.isActive == true) {
            _stato.value = _stato.value.copy(inCoda = fila.size - 1)
            Registro.i(ETICHETTA, "In fila dopo il lavoro in corso: ${descrivi(lavoro)}")
        } else {
            parti()
        }
    }

    /** Un lavoratore solo: quello nuovo aspetta che il precedente (appena interrotto) abbia lasciato il database. */
    private fun parti() {
        val precedente = lavoratore
        lavoratore = ambito.launch {
            precedente?.cancelAndJoin()
            lavora()
        }
    }

    private suspend fun lavora() {
        val questo = currentCoroutineContext().job
        while (fila.isNotEmpty()) {
            val lavoro = fila.first()
            val attesa = riprendiDopo - orologio()
            if (attesa > 0) {
                mostra(StatoImportazionePc.Fase.IN_PAUSA, lavoro, motivo = pausaPer)
                delay(attesa)
            }
            if (!withContext(io) { reteAttiva() }) {
                mostra(StatoImportazionePc.Fase.ATTESA_RETE, lavoro)
                Registro.i(ETICHETTA, "In attesa della rete")
                aspettaRete()
            }
            mostra(StatoImportazionePc.Fase.IN_CORSO, lavoro, StatoImportazione("leggo"))
            Registro.i(ETICHETTA, "Parte: ${descrivi(lavoro)} (tentativo $tentativo)")
            val esito = esecutore.esegui(lavoro, tentativo, { s ->
                withContext(interfaccia) { if (questo.isActive) mostra(StatoImportazionePc.Fase.IN_CORSO, lavoro, s) }
            }) { !questo.isActive }
            currentCoroutineContext().ensureActive()
            when (esito) {
                is EsitoImportazione.Fatto -> {
                    fila.removeFirst()
                    azzera()
                    salva()
                    mostra(StatoImportazionePc.Fase.FATTA, lavoro, esito.stato)
                }
                is EsitoImportazione.Rallenta, EsitoImportazione.Riprova -> {
                    tentativo++
                    riprendiDopo = orologio() + attesaPrima(tentativo)
                    pausaPer = (esito as? EsitoImportazione.Rallenta)?.sito
                    salva()
                    Registro.i(ETICHETTA, "Riprendo fra ${attesaPrima(tentativo) / 1000} s (tentativo $tentativo)")
                }
                is EsitoImportazione.Fallito -> {
                    val caduti = fila.size - 1
                    fila.clear()
                    azzera()
                    salva()
                    mostra(StatoImportazionePc.Fase.NON_RIUSCITA, lavoro, motivo = esito.motivo)
                    Registro.w(ETICHETTA, "Non riuscita: ${esito.motivo}${if (caduti > 0) " ($caduti in fila annullate)" else ""}")
                }
            }
        }
    }

    /**
     * Fino al ritorno della rete: l'osservatore avvisa al passaggio da "senza" a "con"; il controllo a intervalli copre
     * il ritorno avvenuto mentre l'osservatore partiva.
     */
    private suspend fun aspettaRete() {
        val tornata = Channel<Unit>(Channel.CONFLATED)
        val osservazione = rete.allaRiconnessione { tornata.trySend(Unit) }
        try {
            while (!withContext(io) { reteAttiva() }) withTimeoutOrNull(controlloReteMs) { tornata.receive() }
        } finally {
            osservazione.close()
        }
    }

    private fun mostra(fase: StatoImportazionePc.Fase, lavoro: LavoroSpotify, avanzamento: StatoImportazione? = null, motivo: String? = null) {
        _stato.value = StatoImportazionePc(fase, lavoro, avanzamento, motivo,
            riprendeAlle = if (fase == StatoImportazionePc.Fase.IN_PAUSA) riprendiDopo else 0,
            inCoda = if (fase.attiva) (fila.size - 1).coerceAtLeast(0) else 0)
    }

    private fun azzera() {
        tentativo = 0
        riprendiDopo = 0
        pausaPer = null
    }

    /** Il file si scrive a ogni cambio della fila (pochi byte): con la fila vuota sparisce. */
    private fun salva() {
        try {
            if (fila.isEmpty()) archivio.cancella() else archivio.scrivi(LavoroSalvato(fila.toList(), tentativo, riprendiDopo, pausaPer))
        } catch (e: Exception) {
            Registro.w(ETICHETTA, "lavoro.json non scritto: alla prossima apertura il lavoro non riprenderà da solo", e)
        }
    }

    private fun descrivi(l: LavoroSpotify) = when (l) {
        is LavoroSpotify.Zip -> "zip"
        is LavoroSpotify.Link -> "link ${l.tipo}"
        is LavoroSpotify.Ricontrollo -> "ricontrollo"
    }
}
