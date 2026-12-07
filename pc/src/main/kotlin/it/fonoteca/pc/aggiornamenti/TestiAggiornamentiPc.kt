package it.fonoteca.pc.aggiornamenti

import it.fonoteca.Marchio

/**
 * Le scritte degli aggiornamenti del PC, in un posto solo (sezione delle Impostazioni, avviso, controlli, prove e
 * foto). Uguali a quelle del telefono dove si può; dove il telefono dice "scaricato" o "tocca" (parole che sul PC non
 * si usano) la frase cambia.
 */
object TestiAggiornamentiPc {
    const val SEZIONE = "Aggiornamenti"
    const val CONTROLLA = "Controlla adesso"
    const val SPENTO = "In questa versione di prova il controllo degli aggiornamenti è spento."
    const val CONTROLLO = "Controllo…"
    const val ULTIMA = "Hai già l'ultima versione."
    const val SENZA_RETE = "Non riesco a controllare: manca la rete?"
    val SPIEGAZIONE = "${Marchio.NOME} controlla da solo all'apertura, al massimo ogni 6 ore. Prima di installare verifica che il file sia completo " +
        "e uguale a quello pubblicato."

    fun installata(versione: String) = "Versione installata: $versione"
    fun disponibile(versione: String) = "È disponibile la $versione."

    // L'avviso all'apertura.
    const val TITOLO = "È disponibile un aggiornamento"
    val SOPRA = "Si installa sopra la versione attuale: libreria, playlist e impostazioni restano. ${Marchio.NOME} si chiude e si riapre da solo."
    const val PIU_TARDI = "Più tardi"
    const val AGGIORNA = "Aggiorna e riavvia"
    const val NON_RIUSCITO = "Download non riuscito. Controlla la connessione e riprova."
    const val NON_PARTE = "Non riesco ad avviare l'installazione: riprova."
    fun avanzamento(frazione: Float) = "Download… ${(frazione * 100).toInt()}%"

    // I controlli del file arrivato (RegoleAggiornamenti.problema): cinque problemi, cinque messaggi.
    const val INTERROTTO = "Il download si è interrotto (%.1f MB su %.1f): riprova."
    const val SENZA_IMPRONTA = "GitHub non ha dato l'impronta del file: senza, per sicurezza, l'aggiornamento non si installa."
    const val IMPRONTA_DIVERSA = "Il file ricevuto non è quello pubblicato (l'impronta è diversa): non lo installo."
    const val NON_PROGRAMMA = "Il file ricevuto non è un programma per Windows: riprova più tardi."
    const val NON_PIU_NUOVO = "Il file ricevuto non è più nuovo della versione installata: non serve installarlo."
}
