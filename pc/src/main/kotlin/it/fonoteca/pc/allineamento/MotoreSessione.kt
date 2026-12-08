package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.CanaleSicuro
import it.fonoteca.allineamento.ErroreAllineamento
import it.fonoteca.allineamento.MessaggioAllineamento
import it.fonoteca.allineamento.MotivoAllineamento
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException

/**
 * Ciò che il collegamento con un telefono chiede al motore dell'allineamento. Lo implementerà la Z4, con un adattatore
 * del suo `MotoreAllineamento` del comune; fino ad allora c'è [MotoreFinto]. Il contratto:
 * - [giro] parte sempre dal PC, che parla per primo: con [ConversazioneTelefono.invia] e [ConversazioneTelefono.ricevi]
 *   manda e riceve [MessaggioAllineamento] (i blocchi di dati con il tipo [MessaggioAllineamento.BLOCCO], gli altri
 *   tipi li sceglie il motore) e torna quando i due dispositivi sono uguali (piano 3.6: prima le novità del telefono,
 *   poi quelle del PC);
 * - ogni risposta del telefono deve arrivare entro [TempiCollegamento.rispostaMs], altrimenti [ConversazioneTelefono.ricevi]
 *   lancia una IOException: un telefono congelato accetta la connessione ma non risponde;
 * - un errore (IOException, [ErroreAllineamento]) chiude il collegamento, che riprova con le attese crescenti: il giro
 *   deve poter ricominciare da dove si era fermato (ogni blocco applicato con il suo punto di arrivo);
 * - un giro senza novità è anche il controllo dei 30 secondi e deve costare un messaggio per verso;
 * - per ogni telefono i giri vanno uno alla volta; telefoni diversi possono fare giri insieme;
 * - [arrivato] è il messaggio che il telefono ha mandato da solo fra un giro e l'altro (il suo avviso "ho novità"),
 *   null se il giro parte dal PC (collegamento nuovo o controllo). Durante un giro il telefono manda solo risposte.
 */
interface MotoreSessione {
    suspend fun giro(conversazione: ConversazioneTelefono, arrivato: MessaggioAllineamento?)

    /** L'impronta dei dati allineati: uguale sui due dispositivi quando sono allineati (STATO del socket, prova della Z9). */
    fun impronta(): String
}

/**
 * La sessione cifrata con un telefono vista dal motore. Un solo lettore riceve tutti i messaggi del telefono e li mette
 * in [arrivi], così fra un giro e l'altro il collegamento sente gli avvisi del telefono senza leggere dal socket con un
 * tempo massimo (che chiuderebbe il canale).
 */
class ConversazioneTelefono internal constructor(
    private val canale: CanaleSicuro,
    private val arrivi: ReceiveChannel<MessaggioAllineamento>,
    private val tempi: TempiCollegamento,
    private val io: CoroutineDispatcher,
) {
    /** L'identità del telefono per l'allineamento: l'id dell'abbinamento, verificato dalla prova. */
    val idTelefono: String get() = canale.idAltro

    /** Solo da mostrare: il telefono può cambiarlo e due telefoni possono averlo uguale, mai usarlo come identità. */
    val nomeTelefono: String get() = canale.nomeAltro

    /** La versione del protocollo comune ai due. */
    val versione: Int get() = canale.versione

    /** Manda un messaggio; se il telefono non lo prende entro [TempiCollegamento.invioMs] il canale si chiude. */
    suspend fun invia(messaggio: MessaggioAllineamento) = coroutineScope {
        // Una scrittura su un socket pieno non ha tempo massimo: la guardia chiude il canale, e la scrittura cade.
        val guardia = launch {
            delay(tempi.invioMs)
            canale.close()
        }
        try {
            withContext(io) { canale.invia(messaggio) }
        } finally {
            guardia.cancel()
        }
    }

    /** La risposta seguente del telefono, entro [TempiCollegamento.rispostaMs]. */
    suspend fun ricevi(): MessaggioAllineamento =
        withTimeoutOrNull(tempi.rispostaMs) { arrivi.receive() }
            ?: throw IOException("nessuna risposta dal telefono entro ${tempi.rispostaMs} ms")
}

/**
 * Il motore finto finché non c'è la Z4: un giro è un saluto mandato e uno ricevuto. Non tocca nessun dato; l'impronta
 * è fissa.
 */
class MotoreFinto : MotoreSessione {
    override suspend fun giro(conversazione: ConversazioneTelefono, arrivato: MessaggioAllineamento?) {
        conversazione.invia(MessaggioAllineamento(SALUTO, JsonPrimitive("ciao")))
        if (conversazione.ricevi().tipo != SALUTO) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
    }

    override fun impronta() = IMPRONTA

    companion object {
        const val SALUTO = "saluto"
        const val IMPRONTA = "finta"
    }
}
