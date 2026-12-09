package it.fonoteca.pc.allineamento

import it.fonoteca.Registro
import it.fonoteca.allineamento.AbbinamentoToltoDallAltro
import it.fonoteca.allineamento.ArchivioAbbinamenti
import it.fonoteca.allineamento.AvvisiSessione
import it.fonoteca.allineamento.CanaleSicuro
import it.fonoteca.allineamento.ErroreAllineamento
import it.fonoteca.allineamento.IdentitaDispositivo
import it.fonoteca.allineamento.MessaggioAllineamento
import it.fonoteca.allineamento.SessioneAllineamento
import it.fonoteca.allineamento.TuboSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket

/** Lo stato di un telefono abbinato, per STATO del socket e per l'interfaccia (Z8). */
data class StatoTelefono(
    val id: String,
    val nome: String,
    /** "cerca" (sta provando le strade), "collegato" o "in attesa" (del prossimo tentativo). */
    val stato: String,
    /** La strada dell'ultimo collegamento riuscito. */
    val strada: OrigineStrada? = null,
    /** I giri del motore riusciti da quando Brotify è aperto. */
    val giri: Int = 0,
    /**
     * Perché l'ultimo tentativo o l'ultimo collegamento non sono andati (mai byte ricevuti o chiavi). Solo da mostrare:
     * "non_abbinato", "versione", "occupato", "id_gia_abbinato" arrivano prima della prova, non firmati, e chiunque sulla
     * rete può mandarli, quindi non devono mai togliere l'abbinamento né portare ad azioni distruttive.
     */
    val ultimoErrore: String? = null,
)

/**
 * Il collegamento con un telefono abbinato: prova le [strade] in ordine (connessione TCP con tempo breve, poi la
 * sessione sicura della Z5 con l'id atteso), resta collegato facendo un giro del [motore] subito, a ogni avviso del
 * telefono e almeno ogni [TempiCollegamento.controlloMs]; quando cade riprova dopo 2, 4, 8... secondi fino a 60.
 * [sveglia] (il telefono appena comparso nella ricerca) accorcia l'attesa. Il PC chiama soltanto: nessuna porta in
 * ascolto. [chiudi] chiude il socket aperto, così niente resta bloccato in una lettura o in una connessione.
 *
 * Dalla Z8: un giro subito anche quando cambia il database del PC ([novitaLocali]) o con "Allinea adesso"
 * ([giroAdesso]); il telefono che dice di aver tolto l'abbinamento ([AvvisiSessione.tolto], solo nella sessione
 * cifrata) chiude il collegamento con [alTolto], dopo la conferma. I rifiuti in chiaro restano in
 * [StatoTelefono.ultimoErrore] e non tolgono niente.
 *
 * Dalla Z8b un telefono tolto qui ([ArchivioAbbinamenti.tolto]) non fa più giri: alla prima sessione (subito se è
 * collegato) il PC gli manda [AvvisiSessione.tolto] e aspetta la conferma; solo allora [alTolto] cancella la chiave.
 * Senza conferma (un telefono della Z7 risponde "ignoto", o tace) resta da avvisare per la sessione dopo.
 */
internal class CollegamentoTelefono(
    private val idTelefono: String,
    nomeTelefono: String,
    private val io: IdentitaDispositivo,
    private val archivio: ArchivioAbbinamenti,
    private val motore: MotoreSessione,
    private val tempi: TempiCollegamento,
    private val strade: () -> List<Strada>,
    private val alCollegato: (Strada) -> Unit,
    private val dispatcherIo: CoroutineDispatcher,
    private val connetti: (Socket, InetSocketAddress, Int) -> Unit = { s, a, ms -> s.connect(a, ms) },
    /** Ogni cambio dello [stato] (Z8: righe di stato, barra laterale, area di notifica). */
    private val alCambioStato: (StatoTelefono) -> Unit = {},
    /**
     * Il telefono ha mandato [AvvisiSessione.tolto] nella sessione cifrata (rifiuto firmato, o la conferma del nostro):
     * l'abbinamento si toglie.
     */
    private val alTolto: (String) -> Unit = {},
    /** Avvolge ogni giro del motore: quello che il giro scrive non è una modifica del PC ([ModificheDelPc]). */
    private val mentreApplica: suspend (suspend () -> Unit) -> Unit = { it() },
) {
    @Volatile
    var stato = StatoTelefono(idTelefono, nomeTelefono, "cerca")
        private set(valore) {
            field = valore
            alCambioStato(valore)
        }

    private val svegliato = Channel<Unit>(Channel.CONFLATED)
    private val locali = Channel<Unit>(Channel.CONFLATED)
    private val bloccoSocket = Any()
    private var socket: Socket? = null
    private var chiuso = false

    @Volatile
    private var canaleAperto: CanaleSicuro? = null

    /** Il telefono è appena comparso (o ha cambiato indirizzo): se il collegamento aspetta, riprova subito. */
    fun sveglia() {
        svegliato.trySend(Unit)
    }

    /** Il database del PC è cambiato ([ModificheDelPc]): con la sessione aperta, un giro subito. */
    fun novitaLocali() {
        locali.trySend(Unit)
    }

    /** "Allinea adesso": un giro subito se collegato, altrimenti un tentativo subito. */
    fun giroAdesso() {
        if (canaleAperto != null) locali.trySend(Unit) else sveglia()
    }

    fun chiudi() = synchronized(bloccoSocket) {
        chiuso = true
        try { socket?.close() } catch (_: IOException) {}
    }

    /** Il ciclo del collegamento, finché il lavoro non si annulla. */
    suspend fun esegui() {
        var falliti = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            // Un avviso arrivato durante il tentativo non deve saltare l'attesa che segue.
            svegliato.tryReceive()
            stato = stato.copy(stato = "cerca")
            falliti = if (tentaStrade()) 1 else falliti + 1
            val attesa = tempi.attesa(falliti)
            stato = stato.copy(stato = "in attesa")
            withTimeoutOrNull(attesa) { svegliato.receive() }
        }
    }

    /**
     * Prova le strade in ordine; true solo se il collegamento è stato davvero buono, cioè ha fatto almeno un giro. Una
     * sessione che si apre e cade subito conta come tentativo fallito: le attese continuano a crescere.
     */
    private suspend fun tentaStrade(): Boolean {
        for (strada in strade()) {
            currentCoroutineContext().ensureActive()
            val canale = apri(strada) ?: continue
            Registro.i(ETICHETTA, "telefono ${breve(idTelefono)} collegato (${strada.origine.parola} ${strada.indirizzo.inTesto()})")
            stato = stato.copy(stato = "collegato", strada = strada.origine, ultimoErrore = null)
            alCollegato(strada)
            val giriPrima = stato.giri
            conversa(canale)
            return stato.giri > giriPrima
        }
        return false
    }

    /** Connessione e sessione su una strada, o null (con il motivo nello stato). */
    private suspend fun apri(strada: Strada): CanaleSicuro? = withContext(dispatcherIo) {
        val s = synchronized(bloccoSocket) {
            if (chiuso) return@withContext null
            // Il telefono è nella rete locale: mai attraverso un proxy di sistema (che lo raggiungerebbe da fuori o per niente).
            Socket(Proxy.NO_PROXY).also { socket = it }
        }
        try {
            val attesa = if (strada.origine == OrigineStrada.GATEWAY) tempi.connessioneGatewayMs else tempi.connessioneMs
            connetti(s, strada.indirizzo, attesa.toInt())
            s.tcpNoDelay = true
            SessioneAllineamento.chiama(TuboSocket(s), io, archivio, idAtteso = idTelefono)
        } catch (e: Exception) {
            try { s.close() } catch (_: IOException) {}
            stato = stato.copy(ultimoErrore = motivo(e))
            Registro.d(ETICHETTA, "telefono ${breve(idTelefono)}: ${strada.origine.parola} ${strada.indirizzo.inTesto()} non va (${motivo(e)})")
            null
        }
    }

    /**
     * La sessione aperta: un lettore mette i messaggi del telefono in un canale; il motore fa un giro subito, poi a ogni
     * messaggio arrivato da solo o allo scadere del controllo. Finisce al primo errore, chiudendo il canale.
     */
    private suspend fun conversa(canale: CanaleSicuro) = coroutineScope {
        val arrivi = Channel<MessaggioAllineamento>(Channel.BUFFERED)
        val lettore = launch(dispatcherIo) {
            try {
                while (true) arrivi.send(canale.ricevi())
            } catch (e: Exception) {
                arrivi.close(e)
            }
        }
        val conversazione = ConversazioneTelefono(canale, arrivi, tempi, dispatcherIo)
        canaleAperto = canale
        try {
            var arrivato: MessaggioAllineamento? = null
            while (true) {
                // Tolto qui (anche mentre la sessione era aperta): niente più giri, solo l'avviso.
                if (archivio.tolto(idTelefono)) return@coroutineScope congeda(conversazione)
                mentreApplica { motore.giro(conversazione, arrivato) }
                stato = stato.copy(giri = stato.giri + 1)
                // Il prossimo giro: un messaggio del telefono, una modifica del PC o il controllo dei 30 secondi.
                arrivato = withTimeoutOrNull(tempi.controlloMs) {
                    select<MessaggioAllineamento?> {
                        arrivi.onReceive { it }
                        locali.onReceive { null }
                    }
                }
                if (arrivato != null && AvvisiSessione.eTolto(arrivato)) throw AbbinamentoToltoDallAltro()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (e is AbbinamentoToltoDallAltro) {
                // Il "tolto" che arriva per primo dal telefono vuole la conferma; dopo il nostro è già la conferma.
                if (!archivio.tolto(idTelefono)) {
                    try {
                        conversazione.invia(AvvisiSessione.tolto())
                    } catch (_: IOException) {
                        // Il telefono ha già chiuso: ha tolto comunque, la conferma serviva solo a lui.
                    }
                }
                Registro.i(ETICHETTA, "telefono ${breve(idTelefono)}: ha tolto l'abbinamento")
                alTolto(idTelefono)
            } else {
                stato = stato.copy(ultimoErrore = motivo(e))
                Registro.i(ETICHETTA, "telefono ${breve(idTelefono)} scollegato (${motivo(e)})")
            }
        } finally {
            canaleAperto = null
            canale.close()
            lettore.cancel()
        }
    }

    /**
     * Dice al telefono che qui è stato tolto e aspetta la conferma, saltando i suoi avvisi "ho novità". La conferma
     * arriva come [AbbinamentoToltoDallAltro], che chiude come un "tolto" del telefono; qualunque altra risposta (un
     * telefono della Z7 dice "ignoto") lascia l'abbinamento da avvisare per la volta dopo.
     */
    private suspend fun congeda(conversazione: ConversazioneTelefono) {
        conversazione.invia(AvvisiSessione.tolto())
        while (true) {
            val risposta = conversazione.ricevi(lunga = false)
            if (AvvisiSessione.eTolto(risposta)) throw AbbinamentoToltoDallAltro()
            if (AvvisiSessione.eNovita(risposta)) continue
            Registro.i(ETICHETTA, "telefono ${breve(idTelefono)}: tolto qui, non ancora avvisato (${risposta.tipo})")
            return
        }
    }

    private fun motivo(e: Exception): String = when (e) {
        is ErroreAllineamento -> e.motivo.name.lowercase()
        else -> e::class.simpleName ?: "errore"
    }
}

/** I primi caratteri dell'id di un dispositivo: abbastanza per riconoscerlo nel registro. */
internal fun breve(id: String) = id.take(8)
