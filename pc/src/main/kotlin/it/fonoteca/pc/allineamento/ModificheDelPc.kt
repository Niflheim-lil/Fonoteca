package it.fonoteca.pc.allineamento

import it.fonoteca.dati.FonotecaDb
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Le modifiche fatte sul PC (fetta Z8, piano 3.4: "una modifica su uno arriva all'altro in 1-3 secondi"): come l'avviso
 * del telefono ([it.fonoteca.allineamento.CicloTelefono]), segue le tabelle dei segni e degli ascolti del database del
 * PC e, quando chi usa il PC cambia qualcosa, sveglia i collegamenti con [segui], che fanno un giro subito invece di
 * aspettare il controllo dei 30 secondi.
 *
 * - al massimo una sveglia ogni [pausaMs]: dieci cuori di fila sono un giro subito e uno dopo la pausa;
 * - niente eco: conta solo un segno nuovo con la versione del PC (un segno ricevuto porta quella di chi l'ha fatto) o un
 *   ascolto nuovo scritto fuori da un giro; quello che il motore applica in [mentreApplica] non sveglia nessuno. Un
 *   ascolto scritto proprio durante un giro va al giro dopo, come sul telefono;
 * - solo con almeno un telefono abbinato (lo decide AllineamentoPc): senza, il database non si osserva.
 *
 * [letture] dà il numero più alto fra i segni del PC e l'id più alto degli ascolti; [cambi] arriva a ogni scrittura
 * delle due tabelle.
 */
class ModificheDelPc(
    private val letture: suspend () -> Pair<Long, Long>,
    private val cambi: Flow<Unit>,
    private val pausaMs: Long = PAUSA_MS,
) {
    private val applicando = AtomicInteger()
    private val segniVisti = AtomicLong(-1)
    private val ascoltiVisti = AtomicLong(-1)

    /** Il giro di un collegamento: quello che scrive non è una modifica del PC. */
    suspend fun <T> mentreApplica(giro: suspend () -> T): T {
        applicando.incrementAndGet()
        try {
            return giro()
        } finally {
            try {
                ricorda(letture())
            } finally {
                applicando.decrementAndGet()
            }
        }
    }

    /** Finché la coroutine vive: [alCambio] a ogni modifica fatta sul PC, al massimo una volta ogni [pausaMs]. */
    suspend fun segui(alCambio: () -> Unit) {
        ricorda(letture())
        var ultimaSveglia = 0L
        cambi.conflate().collect {
            aspettaIlMotore()
            val (segni, ascolti) = letture()
            if (segni <= segniVisti.get() && ascolti <= ascoltiVisti.get()) return@collect
            val resta = ultimaSveglia + pausaMs - System.currentTimeMillis()
            if (resta > 0) delay(resta)
            aspettaIlMotore()
            // Rilette dopo la pausa: le modifiche arrivate intanto partono con questa sveglia, non con un'altra.
            ricorda(letture())
            alCambio()
            ultimaSveglia = System.currentTimeMillis()
        }
    }

    private suspend fun aspettaIlMotore() {
        while (applicando.get() > 0) delay(ATTESA_MOTORE_MS)
    }

    private fun ricorda(valori: Pair<Long, Long>) {
        segniVisti.accumulateAndGet(valori.first, ::maxOf)
        ascoltiVisti.accumulateAndGet(valori.second, ::maxOf)
    }

    companion object {
        /** Come l'avviso del telefono ([it.fonoteca.allineamento.CicloTelefono.PAUSA_AVVISI_MS]). */
        const val PAUSA_MS = 2_000L
        private const val ATTESA_MOTORE_MS = 100L

        /** Sul database del PC: i segni con la versione del PC e gli ascolti. */
        fun di(db: FonotecaDb) = ModificheDelPc(
            letture = { db.allineamento().ultimoSegnoMio() to (db.allineamento().ultimoAscolto() ?: 0L) },
            cambi = db.invalidationTracker.createFlow("allinea_righe", "ascolti").map { },
        )
    }
}
