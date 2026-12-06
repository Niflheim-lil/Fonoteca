package it.fonoteca.pc.lettore

import it.fonoteca.Registro
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Preferenze
import it.fonoteca.player.CostruttoreRadio
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Da dove la radio del PC prende i brani: [CostruttoreRadio] sul database del PC; nelle prove un finto che conta. */
fun interface SorgenteRadio {
    suspend fun brani(seme: Brano, presenti: List<Brano>, modo: ModoRadio): List<Brano>
}

/**
 * La radio del PC (W7b, L6 della mappa lettore-pc): quello che sul telefono fanno radioSeServe di ServizioFonoteca e
 * cambiaModoRadio di Riproduzione fuori dal lettore. La scelta della linguetta sta nelle Preferenze del PC (stessa
 * chiave del telefono); le ricerche girano su [io] e rispondono da lì: il LettorePc le riporta sul suo thread e decide
 * con le regole comuni (RadioAFineCoda, GuidaRadio) se valgono ancora.
 *
 * Ogni ricerca risponde una volta, anche con una lista vuota (rete, YouTube, radio spenta, errore), così la Coda non
 * resta su "Cerco…". Quando il Vigile ha messo YouTube in pausa non si chiede niente: lista vuota subito, senza
 * passare dalla rete e senza avvisi a raffica ("Dai preferiti" non usa la rete e funziona lo stesso).
 */
class RadioPc(
    private val sorgente: SorgenteRadio,
    /** La scelta salvata della radio: quella che la Coda mostra e che vale quando il lettore non ne ha appena scelta una. */
    val modoRadio: Flow<ModoRadio>,
    private val salva: suspend (ModoRadio) -> Unit,
    io: CoroutineDispatcher = Dispatchers.IO,
    private val vigileInPausa: () -> Boolean = { Rete.vigile.inPausa },
) : AutoCloseable {
    /** Le ricerche: alla chiusura si lasciano cadere. */
    private val ambito = CoroutineScope(SupervisorJob() + io)
    /** Le scelte da salvare, in ordine: di più scelte ravvicinate vale l'ultima. */
    private val daSalvare = Channel<ModoRadio>(Channel.CONFLATED)
    /** La radio che si sta rifacendo dopo un cambio di linguetta: un cambio nuovo la annulla, come sul telefono. */
    private var rifacimento: Job? = null
    /** Il ciclo che scrive le scelte: la chiusura lo aspetta, così l'ultima scelta non si perde. */
    private val scrittura: Job

    init {
        // Fuori da [ambito]: una scelta fatta un attimo prima di chiudere si scrive lo stesso, poi il ciclo finisce.
        scrittura = CoroutineScope(io).launch {
            for (m in daSalvare) {
                try { salva(m) } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Registro.w("Radio", "Scelta della radio non salvata: ${e.message}")
                }
            }
        }
    }

    fun salvaModo(m: ModoRadio) { daSalvare.trySend(m) }

    /** La radio a fine coda da [seme], nel modo [modo] (null: quello salvato). [risposta] arriva da [io]. */
    fun aFineCoda(seme: Brano, presenti: List<Brano>, modo: ModoRadio?, risposta: (List<Brano>) -> Unit) {
        ambito.launch {
            // Anche la lettura della scelta salvata è protetta: se fallisce si risponde vuoto, il seme non resta in volo.
            val scelto = modo ?: try { modoRadio.first() } catch (e: Exception) {
                if (e is CancellationException) throw e
                Registro.w("Radio", "Scelta della radio non letta: ${e.message}")
                null
            }
            risposta(if (scelto == null) emptyList() else cerca(seme, presenti, scelto))
        }
    }

    /**
     * La radio rifatta nel modo [modo] dopo un cambio di linguetta. Quella di prima, se non ha ancora risposto, si
     * annulla e non risponde più: il lettore ha già chiuso il suo turno. Si chiama dal thread del lettore.
     */
    fun rifai(seme: Brano, presenti: List<Brano>, modo: ModoRadio, risposta: (List<Brano>) -> Unit) {
        rifacimento?.cancel()
        rifacimento = ambito.launch { risposta(cerca(seme, presenti, modo)) }
    }

    private suspend fun cerca(seme: Brano, presenti: List<Brano>, modo: ModoRadio): List<Brano> {
        if (modo == ModoRadio.SPENTA) return emptyList()
        // Un brano fatto da un file delle cartelle di prova (id "file:...") non è di YouTube: chiedergli la radio
        // sarebbe una richiesta inutile con un id non valido. "Dai preferiti" non usa la rete e vale lo stesso.
        if (modo != ModoRadio.PREFERITI && BraniDiProva.daFile(seme)) {
            Registro.d("Radio", "Brano da un file: niente radio da YouTube")
            return emptyList()
        }
        if (modo != ModoRadio.PREFERITI && vigileInPausa()) {
            Registro.d("Radio", "YouTube in pausa: niente radio da ${seme.id}")
            return emptyList()
        }
        return try {
            sorgente.brani(seme, presenti, modo).also { Registro.d("Radio", "Radio (${modo.name}) da ${seme.id}: ${it.size} brani") }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Registro.w("Radio", "Radio non letta: ${e.message}")
            emptyList()
        }
    }

    override fun close() {
        daSalvare.close()
        runBlocking { withTimeoutOrNull(2_000) { scrittura.join() } }
        ambito.cancel()
    }

    companion object {
        /** La radio vera: [CostruttoreRadio] sul database del PC, la scelta nelle sue Preferenze. */
        fun delPc(db: () -> FonotecaDb, preferenze: Preferenze) = RadioPc(
            SorgenteRadio { seme, presenti, modo -> CostruttoreRadio.brani(seme, presenti, modo, db()) },
            preferenze.modoRadio,
            preferenze::salvaModoRadio,
        )

        /** Senza ricerca né salvataggio (le prove del solo suono): risponde vuoto e ricorda la linguetta finché è aperta. */
        fun senzaRete(): RadioPc {
            val modo = MutableStateFlow(ModoRadio.GENERE)
            return RadioPc({ _, _, _ -> emptyList() }, modo, { modo.value = it })
        }
    }
}
