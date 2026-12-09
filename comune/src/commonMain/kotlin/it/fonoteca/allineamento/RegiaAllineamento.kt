package it.fonoteca.allineamento

import it.fonoteca.dati.CopiaAutomatica
import it.fonoteca.dati.CopieAutomatiche
import it.fonoteca.dati.EsitoRipristino
import it.fonoteca.dati.FonotecaDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Un dispositivo abbinato secondo l'archivio di questa piattaforma: l'id e il nome da mostrare (si cambia qui). */
data class VoceAbbinata(val id: String, val nome: String)

/** Un telefono che il PC vede in rete con lo sportello aperto ("Abbina un PC"). */
data class TelefonoPronto(val id: String, val nome: String)

/** Un passo dell'abbinamento come lo mostra la sezione (parte 4 del piano). */
sealed interface PassoAbbinamento {
    /** PC: i telefoni con lo sportello aperto ("Telefoni pronti"). */
    data class CercaTelefoni(val pronti: List<TelefonoPronto>) : PassoAbbinamento

    /** PC: il codice grande da scrivere sul telefono [nomeTelefono]; [errore] dopo un codice sbagliato. */
    data class MostraCodice(val nomeTelefono: String, val cifre: String, val errore: String? = null) : PassoAbbinamento

    /** Telefono: sportello aperto, nessun PC per ora; [errore] dopo un tentativo andato male. */
    data class AttesaPc(val errore: String? = null) : PassoAbbinamento

    /** Telefono: il PC [nomePc] vuole abbinarsi e aspetta il codice; [inProva] dopo "Abbina", finché il PC risponde. */
    data class ScriviCodice(val nomePc: String, val errore: String? = null, val inProva: Boolean = false) : PassoAbbinamento

    data class Riuscito(val nome: String) : PassoAbbinamento

    /** Finito senza abbinamento: si ricomincia dall'inizio, a mano (lo sportello non si riapre da solo). */
    data class Fermo(val testo: String) : PassoAbbinamento
}

/** Una domanda che aspetta chi usa l'app. */
sealed interface DomandaInSezione {
    /** Sul PC: l'anteprima della prima unione, [Unisci] [Non ora]. */
    data class PrimaUnione(val anteprima: AnteprimaPrimaUnione) : DomandaInSezione

    /** Il freno (piano 2.6), dove è scattato: [Sì, togli] [No, tienili]. */
    data class Freno(val domanda: DomandaFreno) : DomandaInSezione
}

/** Un dispositivo abbinato nella sezione: la sua riga di stato ([TestiAllineamento.rigaStato]) e cosa chiede. */
data class DispositivoInSezione(
    val id: String,
    val nome: String,
    /** Collegato adesso (sessione aperta). */
    val raggiungibile: Boolean,
    val ultimoAllineamento: Long?,
    val avanzamento: Avanzamento? = null,
    val domanda: DomandaInSezione? = null,
    /** La domanda c'è ma si è già risposto o si è scelto "Non ora": torna al giro dopo. */
    val domandaNascosta: Boolean = false,
    /** Orologi, versione, freno dell'altro: solo da leggere. */
    val avviso: String? = null,
)

/** Tutto quello che la sezione mostra. */
data class StatoSezione(
    val nomeQui: String = "",
    val dispositivi: List<DispositivoInSezione> = emptyList(),
    val abbinamento: PassoAbbinamento? = null,
    val messaggio: String? = null,
    val copie: List<CopiaAutomatica> = emptyList(),
)

/**
 * Quello che la sezione chiede a una piattaforma (sul telefono AllineamentoTelefono, sul PC AllineamentoPc), senza
 * expect. Le azioni tornano subito: il lavoro di rete gira nei loro ambiti.
 */
interface PiattaformaAllineamento {
    val sulPc: Boolean

    /** Il nome di questo dispositivo, come lo vede l'altro. */
    val nomeQui: StateFlow<String>

    /** I dispositivi abbinati: con la lista vuota la sezione non legge altro (né motore né database). */
    val abbinati: StateFlow<List<VoceAbbinata>>

    /** Gli id con una sessione aperta adesso. */
    val collegati: StateFlow<Set<String>>

    /**
     * Per id, il motivo dell'ultimo collegamento non riuscito, solo da mostrare ("versione"). Arriva in chiaro: mai
     * usarlo per togliere un abbinamento o proporre azioni distruttive.
     */
    val problemi: StateFlow<Map<String, String>>

    val passo: StateFlow<PassoAbbinamento?>

    /** Un messaggio della piattaforma ("«Redmi 12» non riconosce più questo PC: abbinamento tolto."). */
    val messaggio: StateFlow<String?>

    /** Sul PC: apre la cartella delle copie automatiche; null sul telefono. */
    val apriCartellaCopie: (() -> Unit)?

    /** "Abbina un PC" (apre lo sportello) o "Abbina un telefono" (cerca i telefoni pronti). */
    fun apriAbbinamento()

    /** Uscendo dalla pagina o con Annulla: lo sportello si chiude, la ricerca si ferma. */
    fun chiudiAbbinamento()

    /** PC: "Scegli" su un telefono pronto. */
    fun scegli(id: String)

    /** Telefono: "Abbina" con le cifre scritte. */
    fun scriviCodice(cifre: String)

    fun cambiaNomeQui(nome: String)

    /** Il nome con cui qui si mostra il dispositivo [id]. */
    fun rinomina(id: String, nome: String)

    /** Toglie l'abbinamento; se l'altro è collegato glielo dice subito (nella sessione cifrata). */
    fun togli(id: String)

    /** Un giro subito, se l'altro è collegato. */
    fun allineaAdesso(id: String)

    fun dimenticaMessaggio()
}

/**
 * La regia della sezione "Telefono e PC" (fase 5, fetta Z8), la stessa sul telefono e sul PC: mette insieme la
 * [piattaforma], il database (righe dei dispositivi) e il motore (esiti, giri, avanzamento) in [stato], e collega le
 * domande al motore: "Unisci" a [MotoreAllineamento.confermaPrimaUnione], il freno a [MotoreAllineamento.rispondiFreno].
 *
 * Con zero abbinamenti non crea il motore e non osserva il database: legge solo nome, passo dell'abbinamento e copie
 * automatiche. Mai richieste a YouTube o SoundCloud.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RegiaAllineamento(
    val piattaforma: PiattaformaAllineamento,
    private val db: FonotecaDb,
    motore: () -> MotoreAllineamento,
    cartellaDati: File,
    versioneApp: String,
    private val ambito: CoroutineScope,
) {
    private val motore by lazy(motore)
    private val copieAutomatiche = CopieAutomatiche(cartellaDati, versioneApp)

    /** Per id, il numero di giri quando la domanda è stata nascosta ("Non ora", risposta data): torna dal giro dopo. */
    private val nascoste = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val copie = MutableStateFlow<List<CopiaAutomatica>>(emptyList())
    private val messaggioCopie = MutableStateFlow<String?>(null)

    val sulPc: Boolean get() = piattaforma.sulPc

    /** I dispositivi abbinati con il loro stato; vuota senza abbinamenti. */
    val dispositivi: StateFlow<List<DispositivoInSezione>> = piattaforma.abbinati.flatMapLatest { lista ->
        if (lista.isEmpty()) flowOf(emptyList()) else dispositiviDi(lista)
    }.stateIn(ambito, SharingStarted.WhileSubscribed(ATTESA_MS), emptyList())

    val stato: StateFlow<StatoSezione> = combine(
        piattaforma.nomeQui, dispositivi, piattaforma.passo, combine(piattaforma.messaggio, messaggioCopie) { a, b -> a ?: b }, copie,
    ) { nome, d, passo, messaggio, c -> StatoSezione(nome, d, passo, messaggio, c) }
        .stateIn(ambito, SharingStarted.WhileSubscribed(ATTESA_MS), StatoSezione())

    private fun dispositiviDi(lista: List<VoceAbbinata>): Flow<List<DispositivoInSezione>> {
        val m = motore
        val rete = combine(db.allineamento().dispositiviOsservati(), piattaforma.collegati, piattaforma.problemi) { r, c, p -> Triple(r, c, p) }
        val motoreVisto = combine(m.esiti, m.giri, m.avanzamento) { e, g, a -> Triple(e, g, a) }
        return combine(rete, motoreVisto, nascoste) { (righe, collegati, problemi), (esiti, giri, avanzamento), nascoste ->
            val perId = righe.associateBy { it.id }
            lista.map { v ->
                val esito = esiti[v.id]
                val domanda = when (esito) {
                    is EsitoAllineamento.PrimaUnioneDaConfermare -> DomandaInSezione.PrimaUnione(esito.anteprima)
                    is EsitoAllineamento.FrenoDaConfermare -> DomandaInSezione.Freno(esito.domanda)
                    else -> null
                }
                DispositivoInSezione(
                    id = v.id,
                    nome = v.nome,
                    raggiungibile = v.id in collegati,
                    ultimoAllineamento = perId[v.id]?.ultimoAllineamento,
                    avanzamento = avanzamento[v.id],
                    domanda = domanda,
                    domandaNascosta = domanda != null && (nascoste[v.id] ?: -1) >= (giri[v.id] ?: 0),
                    avviso = if (problemi[v.id] == "versione") TestiAllineamento.VERSIONE else TestiAllineamento.esito(esito, sulPc),
                )
            }
        }
    }

    /** "Unisci": la prima unione si fa al giro dopo, che parte subito. */
    fun unisci(id: String) {
        motore.confermaPrimaUnione(id)
        nascondi(id)
        piattaforma.allineaAdesso(id)
    }

    /** "Non ora": non unisce niente; la domanda torna al giro dopo. */
    fun nonOra(id: String) = nascondi(id)

    /** "Sì, togli" ([togli] vero) o "No, tienili": vale al giro dopo, che parte subito. */
    fun rispondiFreno(id: String, togli: Boolean) {
        motore.rispondiFreno(id, togli)
        nascondi(id)
        piattaforma.allineaAdesso(id)
    }

    private fun nascondi(id: String) {
        val giro = motore.giri.value[id] ?: 0
        nascoste.update { it + (id to giro) }
    }

    /** Rilegge l'elenco delle copie automatiche (all'apertura della sezione e dopo ogni ritorno). */
    fun aggiornaCopie() {
        ambito.launch(Dispatchers.IO) { copie.value = copieAutomatiche.elenco() }
    }

    /** "Torna a questa copia": solo senza abbinamenti (controllato di nuovo qui); il testo dell'esito va in [stato]. */
    fun tornaACopia(copia: CopiaAutomatica) {
        ambito.launch {
            messaggioCopie.value = if (piattaforma.abbinati.value.isNotEmpty()) TestiAllineamento.SOLO_SENZA_ABBINAMENTI else {
                when (val e = withContext(Dispatchers.IO) { copieAutomatiche.tornaAQuesta(db, copia) }) {
                    is EsitoRipristino.Fatto -> TestiAllineamento.TORNATO
                    is EsitoRipristino.FileNonValido -> e.motivo
                    EsitoRipristino.LibreriaNonVuota -> TestiAllineamento.NON_RIUSCITO
                }
            }
            copie.value = withContext(Dispatchers.IO) { copieAutomatiche.elenco() }
        }
    }

    fun dimenticaMessaggio() {
        messaggioCopie.value = null
        piattaforma.dimenticaMessaggio()
    }

    private companion object {
        /** Quanto le letture restano accese dopo che la sezione (o la riga della barra) smette di guardare. */
        const val ATTESA_MS = 5_000L
    }
}
