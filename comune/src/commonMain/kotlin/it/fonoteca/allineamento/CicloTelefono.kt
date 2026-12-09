package it.fonoteca.allineamento

import it.fonoteca.Registro
import it.fonoteca.dati.FonotecaDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * La sessione aperta con un PC vista dal ciclo del telefono: bloccante, sul thread del collegamento (nell'app la
 * ConversazionePc della Z7). [invia] si può chiamare da due thread insieme (il ciclo e l'avviso).
 */
interface SessioneConPc {
    /** L'id del PC verificato dalla prova: l'unica identità. */
    val idPc: String

    /** Solo da mostrare. */
    val nomePc: String

    fun ricevi(): MessaggioAllineamento

    fun invia(messaggio: MessaggioAllineamento)

    /** Un giro con il PC è finito (il lavoro periodico che lo aspettava può chiudere). */
    fun giroFatto()
}

/**
 * Il telefono con una sessione aperta (fase 5, fetta Z4t): il ciclo del KDoc di [MotoreAllineamento] (una risposta di
 * [MotoreAllineamento.rispondi] a ogni messaggio del PC, [MotoreAllineamento.chiuso] alla fine) più l'avviso "ho
 * novità" quando chi usa il telefono cambia il database (un cuore, una playlist, un ascolto, un tema).
 *
 * L'avviso:
 * - parte solo con una sessione aperta: con zero abbinamenti non c'è sessione e non si osserva niente;
 * - al massimo uno ogni [pausaAvvisiMs]: dieci cuori di fila sono un avviso subito e uno dopo la pausa;
 * - mai mentre il motore risponde (e applica quello che è arrivato), e mai per quello che è arrivato (niente eco): conta
 *   solo un segno nuovo con la versione di questo dispositivo ([it.fonoteca.dati.AllineamentoDao.ultimoSegnoMio]; un
 *   segno ricevuto porta la versione di chi l'ha fatto) o un ascolto nuovo scritto fuori dal motore. Un ascolto scritto
 *   proprio mentre il motore risponde non si distingue da quelli arrivati: va al giro dopo (il PC ne fa uno ogni 30
 *   secondi).
 *
 * La fine del giro per [SessioneConPc.giroFatto]: la risposta all'ultimo blocco del PC, il PONG, oppure l'ultimo blocco
 * del telefono se il PC poi non manda niente entro [attesaSpintaMs] (non aveva novità o aspetta una conferma).
 *
 * Il PC che manda [AvvisiSessione.tolto] (ha tolto l'abbinamento, Z8) chiude il collegamento: prima [alTolto] con il suo
 * id, che toglie l'abbinamento anche qui, e la conferma (lo stesso messaggio) al PC. Arriva nella sessione cifrata,
 * quindi è firmato.
 *
 * Il PC che qui è stato tolto mentre non era collegato ([daCongedare], Z8b): appena la sessione si apre il telefono gli
 * manda [AvvisiSessione.tolto] e non risponde più ai giri (niente motore, niente dati, niente avvisi); quando il PC
 * conferma, [alTolto] cancella anche la chiave. Senza conferma l'abbinamento resta "da avvisare" per la volta dopo.
 *
 * Uno per database nel processo, come il motore: [applicando] vale per tutte le sessioni.
 */
class CicloTelefono(
    private val motore: MotoreAllineamento,
    private val db: FonotecaDb,
    private val pausaAvvisiMs: Long = PAUSA_AVVISI_MS,
    private val attesaSpintaMs: Long = ATTESA_SPINTA_MS,
    private val alTolto: (idPc: String) -> Unit = {},
    /** L'abbinamento con questo PC è stato tolto qui e il PC non lo sa ancora. */
    private val daCongedare: (idPc: String) -> Boolean = { false },
) {
    private val applicando = AtomicInteger()

    /** Risponde al PC [pc] finché il collegamento non cade: l'errore (anche la fine normale) esce come IOException. */
    fun conversa(pc: SessioneConPc): Unit = runBlocking {
        val congedo = daCongedare(pc.idPc)
        if (congedo) pc.invia(AvvisiSessione.tolto())
        val visti = Visti(db.allineamento().ultimoSegnoMio(), db.allineamento().ultimoAscolto() ?: 0)
        val osservatore = if (congedo) null else launch(Dispatchers.IO) { avvisa(pc, visti) }
        var attesaSpinta: Job? = null
        try {
            while (true) {
                // Il thread di runBlocking aspetta qui: quello che deve correre intanto ha il suo dispatcher.
                val m = pc.ricevi()
                if (AvvisiSessione.eTolto(m)) {
                    // Il PC non ci riconosce più, oppure conferma il "tolto" partito da qui: in tutti e due i casi si toglie.
                    val confermaDelNostro = daCongedare(pc.idPc)
                    alTolto(pc.idPc)
                    if (!confermaDelNostro) {
                        try {
                            pc.invia(AvvisiSessione.tolto())
                        } catch (_: IOException) {
                            // Il PC ha già chiuso: ha tolto comunque, la conferma serviva solo a lui.
                        }
                    }
                    throw AbbinamentoToltoDallAltro()
                }
                // Tolto qui (anche a sessione aperta): si aspetta solo la conferma del PC, senza giri.
                if (daCongedare(pc.idPc)) continue
                attesaSpinta?.let { a ->
                    val inAttesa = a.isActive
                    a.cancel()
                    // Il PC non ha mandato blocchi dopo l'ultimo del telefono: quel giro era finito.
                    if (inAttesa && m.tipo != MessaggioAllineamento.BLOCCO) pc.giroFatto()
                }
                attesaSpinta = null
                val risposta = rispondi(pc, m, visti)
                pc.invia(risposta)
                when {
                    risposta.tipo == TipiMotore.FATTO -> {
                        Registro.i(ETICHETTA_ALLINEAMENTO, "giro con il PC ${pc.idPc.take(8)}: ${descrivi(motore.esiti.value[pc.idPc])}")
                        pc.giroFatto()
                    }
                    risposta.tipo == TipiMotore.PONG -> pc.giroFatto()
                    risposta.tipo == MessaggioAllineamento.BLOCCO && ultimoBlocco(risposta) -> attesaSpinta = launch(Dispatchers.Default) {
                        delay(attesaSpintaMs)
                        pc.giroFatto()
                    }
                }
            }
        } finally {
            osservatore?.cancel()
            attesaSpinta?.cancel()
            motore.chiuso(pc.idPc)
        }
    }

    /** La risposta del motore; dopo, gli ascolti scritti intanto (quelli arrivati dal PC) non sono novità da avvisare. */
    private suspend fun rispondi(pc: SessioneConPc, m: MessaggioAllineamento, visti: Visti): MessaggioAllineamento {
        applicando.incrementAndGet()
        try {
            return motore.rispondi(pc.idPc, pc.nomePc, m).also {
                visti.ascolti.set(maxOf(visti.ascolti.get(), db.allineamento().ultimoAscolto() ?: 0))
            }
        } finally {
            applicando.decrementAndGet()
        }
    }

    /** Segue le tabelle dei segni e degli ascolti e manda [MotoreAllineamento.avviso] quando cambiano per mano di chi usa il telefono. */
    private suspend fun avvisa(pc: SessioneConPc, visti: Visti) {
        var ultimoAvviso = 0L
        try {
            // Con lo stato iniziale: una modifica fra l'apertura della sessione e l'iscrizione non si perde.
            db.invalidationTracker.createFlow(TABELLA_SEGNI, TABELLA_ASCOLTI, emitInitialState = true).conflate().collect {
                // Mai mentre il motore risponde: finito, quello che ha scritto non conta (vedi [rispondi]).
                while (applicando.get() > 0) delay(ATTESA_MOTORE_MS)
                val segni = db.allineamento().ultimoSegnoMio()
                val ascolti = db.allineamento().ultimoAscolto() ?: 0
                if (segni <= visti.segni.get() && ascolti <= visti.ascolti.get()) return@collect
                val resta = ultimoAvviso + pausaAvvisiMs - System.currentTimeMillis()
                if (resta > 0) delay(resta)
                // Dopo la pausa il motore può aver ripreso: l'avviso aspetta che finisca.
                while (applicando.get() > 0) delay(ATTESA_MOTORE_MS)
                // Riletti dopo la pausa: le modifiche arrivate intanto partono con questo avviso, non con un terzo.
                visti.segni.set(maxOf(visti.segni.get(), segni, db.allineamento().ultimoSegnoMio()))
                visti.ascolti.set(maxOf(visti.ascolti.get(), ascolti, db.allineamento().ultimoAscolto() ?: 0))
                if (daCongedare(pc.idPc)) return@collect
                pc.invia(motore.avviso())
                ultimoAvviso = System.currentTimeMillis()
            }
        } catch (_: IOException) {
            // Il collegamento è caduto: lo vede anche la lettura del ciclo, che chiude.
        }
    }

    /** Fin dove il telefono ha già avvisato (o ricevuto): segni con la sua versione e id degli ascolti. */
    private class Visti(segni: Long, ascolti: Long) {
        val segni = AtomicLong(segni)
        val ascolti = AtomicLong(ascolti)
    }

    private fun ultimoBlocco(m: MessaggioAllineamento): Boolean {
        val o = m.dati as? JsonObject ?: return false
        fun vero(campo: String) = (o[campo] as? JsonPrimitive)?.content == "true"
        return !vero("altriSegni") && !vero("altriAscolti")
    }

    /** L'esito per il registro: solo tipo e numeri, mai dati. */
    private fun descrivi(e: EsitoAllineamento?): String = when (e) {
        is EsitoAllineamento.Allineati -> "allineati, ricevuti ${e.ricevuti}"
        null -> "nessun esito"
        else -> e::class.simpleName.orEmpty().lowercase()
    }

    companion object {
        /** Al massimo un avviso ogni tanto: il PC fa comunque un giro ogni 30 secondi. */
        const val PAUSA_AVVISI_MS = 2_000L

        /** Dopo l'ultimo blocco del telefono, quanto aspettare i blocchi del PC prima di dire il giro finito. */
        const val ATTESA_SPINTA_MS = 10_000L

        private const val ATTESA_MOTORE_MS = 100L
        private const val TABELLA_SEGNI = "allinea_righe"
        private const val TABELLA_ASCOLTI = "ascolti"
    }
}
