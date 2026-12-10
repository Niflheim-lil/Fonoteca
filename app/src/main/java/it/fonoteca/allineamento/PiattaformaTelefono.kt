package it.fonoteca.allineamento

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * La sezione "Telefono e PC" sul telefono (fetta Z8): [AllineamentoTelefono] visto come [PiattaformaAllineamento].
 * Il telefono non sceglie (il codice lo scrive) e non apre cartelle; i rifiuti in chiaro non arrivano qui.
 */
class PiattaformaTelefono(private val allineamento: AllineamentoTelefono, ambito: CoroutineScope) : PiattaformaAllineamento {
    override val sulPc = false
    override val nomeQui: StateFlow<String> = allineamento.nome

    override val abbinati: StateFlow<List<VoceAbbinata>> = allineamento.abbinati
        .map { l -> l.map { VoceAbbinata(it.idAltro, it.nomeAltro) } }
        .stateIn(ambito, SharingStarted.Eagerly, emptyList())

    override val collegati: StateFlow<Set<String>> = allineamento.collegati
    override val problemi: StateFlow<Map<String, String>> = MutableStateFlow<Map<String, String>>(emptyMap()).asStateFlow()
    override val passo: StateFlow<PassoAbbinamento?> = allineamento.domanda.passo
    override val messaggio: StateFlow<String?> = allineamento.messaggio
    override val apriCartellaCopie: (() -> Unit)? = null
    override val indirizzoQui: StateFlow<String?> = allineamento.indirizzo

    override fun apriAbbinamento() = allineamento.abbinaUnPc()
    override fun chiudiAbbinamento() = allineamento.chiudiAbbinamento()

    /** Sul telefono non si sceglie: è il PC che chiama. */
    override fun scegli(id: String) = Unit

    override fun scriviCodice(cifre: String) = allineamento.domanda.scrivi(cifre)
    override fun cambiaNomeQui(nome: String) = allineamento.cambiaNome(nome)
    override fun rinomina(id: String, nome: String) = allineamento.rinomina(id, nome)
    override fun togli(id: String) = allineamento.togli(id)
    override fun allineaAdesso(id: String) = allineamento.allineaAdesso(id)
    override fun dimenticaMessaggio() = allineamento.dimenticaMessaggio()
}
