package it.fonoteca.allineamento

import kotlinx.serialization.json.JsonPrimitive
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
) {
    /** L'id del PC, verificato dalla prova: l'unica identità da usare (il nome è solo da mostrare). */
    val idPc: String get() = canale.idAltro

    /** La versione del protocollo comune ai due. */
    val versione: Int get() = canale.versione

    fun ricevi(): MessaggioAllineamento = canale.ricevi()

    fun invia(messaggio: MessaggioAllineamento) {
        val chiusura = guardia.schedule({ canale.close() }, INVIO_MASSIMO_MS, TimeUnit.MILLISECONDS)
        try {
            canale.invia(messaggio)
        } finally {
            chiusura.cancel(false)
        }
    }

    /** Un giro con il PC è finito: il lavoro periodico che lo aspettava può chiudere. */
    fun giroFatto() = alGiro()

    companion object {
        const val INVIO_MASSIMO_MS = 30_000L
    }
}

/**
 * Ciò che il telefono fa con una sessione aperta: risponde ai giri del PC (che parla sempre per primo) finché il
 * collegamento non cade. Lo implementerà la Z4; fino ad allora c'è [MotoreTelefonoFinto]. Ogni IOException chiude il
 * collegamento.
 */
fun interface MotoreTelefono {
    fun conversa(pc: ConversazionePc)
}

/**
 * Il motore finto finché non c'è la Z4: a ogni saluto del motore finto del PC risponde con un saluto. Non tocca nessun
 * dato.
 */
class MotoreTelefonoFinto : MotoreTelefono {
    override fun conversa(pc: ConversazionePc) {
        while (true) {
            if (pc.ricevi().tipo != SALUTO) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
            pc.invia(MessaggioAllineamento(SALUTO, JsonPrimitive("ciao dal telefono")))
            pc.giroFatto()
        }
    }

    companion object {
        /** Lo stesso tipo del motore finto del PC (MotoreFinto.SALUTO nel modulo pc). */
        const val SALUTO = "saluto"
    }
}
