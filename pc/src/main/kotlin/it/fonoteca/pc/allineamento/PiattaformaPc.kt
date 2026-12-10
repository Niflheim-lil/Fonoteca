package it.fonoteca.pc.allineamento

import it.fonoteca.Registro
import it.fonoteca.allineamento.PassoAbbinamento
import it.fonoteca.allineamento.PiattaformaAllineamento
import it.fonoteca.allineamento.VoceAbbinata
import it.fonoteca.dati.CopieAutomatiche
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.awt.Desktop
import java.io.File

/**
 * La sezione "Telefono e PC" sul PC (fetta Z8): [AllineamentoPc] visto come [PiattaformaAllineamento]. Le righe dei
 * telefoni vengono dai collegamenti; "versione" è l'unico motivo in chiaro che la sezione mostra, e solo come testo.
 */
class PiattaformaPc(
    private val allineamento: AllineamentoPc,
    private val cartellaDati: File,
    ambito: CoroutineScope,
) : PiattaformaAllineamento {
    override val sulPc = true
    override val nomeQui: StateFlow<String> = allineamento.nomeQui

    override val abbinati: StateFlow<List<VoceAbbinata>> = allineamento.abbinati
        .map { l -> l.map { VoceAbbinata(it.idAltro, it.nomeAltro) } }
        .stateIn(ambito, SharingStarted.Eagerly, allineamento.abbinati.value.map { VoceAbbinata(it.idAltro, it.nomeAltro) })

    override val collegati: StateFlow<Set<String>> = allineamento.telefoni
        .map { t -> t.values.filter { it.stato == "collegato" }.map { it.id }.toSet() }
        .stateIn(ambito, SharingStarted.Eagerly, emptySet())

    override val problemi: StateFlow<Map<String, String>> = allineamento.telefoni
        .map { t -> t.values.mapNotNull { s -> s.ultimoErrore?.let { s.id to it } }.toMap() }
        .stateIn(ambito, SharingStarted.Eagerly, emptyMap())

    override val passo: StateFlow<PassoAbbinamento?> = allineamento.abbinamento.passo
    override val messaggio: StateFlow<String?> = allineamento.messaggio

    /** "Apri la cartella": Esplora risorse su copie-allineamento, in un thread a parte (Desktop.open può attendere). */
    override val apriCartellaCopie: (() -> Unit) = {
        Thread({
            try {
                val cartella = File(cartellaDati, CopieAutomatiche.CARTELLA).apply { mkdirs() }
                Desktop.getDesktop().open(cartella)
            } catch (e: Exception) {
                Registro.w(ETICHETTA, "cartella delle copie non aperta: ${e::class.simpleName}")
            }
        }, "brotify-apri-copie").apply { isDaemon = true }.start()
    }

    override fun apriAbbinamento() = allineamento.abbinamento.apri()
    override fun chiudiAbbinamento() = allineamento.abbinamento.chiudi()
    override fun scegli(id: String) = allineamento.abbinamento.scegli(id)

    /** Sul PC il codice si mostra, non si scrive. */
    override fun scriviCodice(cifre: String) = Unit

    override fun cambiaNomeQui(nome: String) = allineamento.cambiaNomeQui(nome)
    override fun rinomina(id: String, nome: String) = allineamento.rinomina(id, nome)
    override fun togli(id: String) = allineamento.togli(id)
    override fun allineaAdesso(id: String) = allineamento.allineaAdesso(id)
    override fun abbinaAllIndirizzo(testo: String) = allineamento.abbinaAllIndirizzo(testo)
    override fun scriviIndirizzo(id: String, testo: String) = allineamento.scriviIndirizzo(id, testo)
    override fun dimenticaMessaggio() = allineamento.dimenticaMessaggio()
    override val unioniRimandate: StateFlow<Set<String>> = allineamento.unioniRimandate
    override fun rimandaUnione(id: String, rimandata: Boolean) = allineamento.rimandaUnione(id, rimandata)
}
