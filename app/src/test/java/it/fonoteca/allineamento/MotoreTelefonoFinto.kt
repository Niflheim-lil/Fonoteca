package it.fonoteca.allineamento

import kotlinx.serialization.json.JsonPrimitive

/**
 * Il motore finto delle prove della porta: a ogni saluto del motore finto del PC risponde con un saluto. Non tocca
 * nessun dato. Nell'app c'è il motore vero ([MotoreTelefonoVero]).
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
