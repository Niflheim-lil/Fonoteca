package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.ErroreAllineamento
import it.fonoteca.allineamento.MessaggioAllineamento
import it.fonoteca.allineamento.MotivoAllineamento
import kotlinx.serialization.json.JsonPrimitive

/**
 * Il motore finto delle prove del collegamento (quello della Z6): un giro è un saluto mandato e uno ricevuto. Non tocca
 * nessun dato; l'impronta è fissa.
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
