package it.fonoteca.allineamento

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * La sessione sicura con un PC vista dal motore del telefono. Dopo la prova il canale non ha più scadenza (revisione di
 * sicurezza della Z5): la lettura si ferma dopo il silenzio massimo del socket (il PC fa un giro almeno ogni 30
 * secondi), e una scrittura che il PC non prende entro [INVIO_MASSIMO_MS] la chiude un altro thread, la [guardia].
 */
class ConversazionePc internal constructor(
    private val canale: CanaleSicuro,
    private val guardia: ScheduledExecutorService,
    private val alGiro: () -> Unit,
) : SessioneConPc {
    /** L'id del PC, verificato dalla prova: l'unica identità da usare (il nome è solo da mostrare). */
    override val idPc: String get() = canale.idAltro

    override val nomePc: String get() = canale.nomeAltro

    /** La versione del protocollo comune ai due. */
    val versione: Int get() = canale.versione

    override fun ricevi(): MessaggioAllineamento = canale.ricevi()

    /** Dal ciclo e dall'avviso, anche insieme: il canale manda un messaggio alla volta. */
    override fun invia(messaggio: MessaggioAllineamento) {
        val chiusura = guardia.schedule({ canale.close() }, INVIO_MASSIMO_MS, TimeUnit.MILLISECONDS)
        try {
            canale.invia(messaggio)
        } finally {
            chiusura.cancel(false)
        }
    }

    /** Un giro con il PC è finito: il lavoro periodico che lo aspettava può chiudere. */
    override fun giroFatto() = alGiro()

    /** Chiude la sessione da un altro thread (Z8, dopo "Togli abbinamento"): la lettura del ciclo finisce. */
    fun chiudi() = canale.close()

    companion object {
        const val INVIO_MASSIMO_MS = 30_000L
    }
}

/**
 * Ciò che il telefono fa con una sessione aperta: risponde ai giri del PC (che parla sempre per primo) finché il
 * collegamento non cade. Ogni IOException chiude il collegamento.
 */
fun interface MotoreTelefono {
    fun conversa(pc: ConversazionePc)
}

/**
 * Il motore vero (Z4t): il [CicloTelefono] del comune, con il motore dell'allineamento del database del telefono. Il
 * ciclo si crea solo al primo PC collegato: con zero abbinamenti non si crea mai.
 */
class MotoreTelefonoVero(private val ciclo: () -> CicloTelefono) : MotoreTelefono {
    override fun conversa(pc: ConversazionePc) = ciclo().conversa(pc)
}
