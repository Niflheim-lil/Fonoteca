package it.fonoteca.archivio

import it.fonoteca.sorgenti.Brano
import kotlinx.coroutines.flow.Flow

enum class StatoLavoro { IN_CORSO, IN_ATTESA, FERMO }

/**
 * Gli scaricamenti come li vedono le schermate: sul telefono li fa l'Archivio con WorkManager, sul PC non ci sono
 * (decisione di Claudio), e lì [it.fonoteca.ServiziApp.scaricamenti] è null.
 */
interface Scaricamenti {
    /** Numero BTY subito, scaricamento in sottofondo. */
    fun archivia(brani: List<Brano>)

    /** Toglie il file dall'archivio; il numero resta riservato a quel brano. */
    fun togli(chiave: String)

    /** In corso, in attesa (della rete o del prossimo tentativo) o fermo. */
    fun stato(): Flow<StatoLavoro>

    /** "Riprova i mancanti": il lavoro si rifà subito da capo, senza aspettare il prossimo tentativo. */
    fun riprovaMancanti()
}
