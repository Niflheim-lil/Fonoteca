package it.fonoteca.allineamento

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * L'abbinamento sul telefono come lo vede la sezione (fetta Z8): la domanda del codice del protocollo
 * ([RisponditoreAllineamento], `chiediCodice`) diventa il passo [PassoAbbinamento.ScriviCodice] e aspetta "Abbina";
 * l'esito di ogni tentativo cambia il passo.
 *
 * - [apri] solo da "Abbina un PC"; [chiudi] uscendo dalla pagina o con Annulla: la domanda in corso riceve null;
 * - un codice sbagliato torna ad aspettare il PC con "Codice sbagliato. Sul PC c'è un codice nuovo: riprova.";
 * - al terzo "Troppi tentativi: ricomincia dall'inizio." e il passo resta fermo: nessuna domanda nuova finché chi usa il
 *   telefono non ricomincia a mano (lo sportello del protocollo è già chiuso).
 *
 * Ogni [apri] e ogni [chiudi] cambia la [generazione] (Z8b): domande ed esiti portano quella del loro sportello, e uno
 * di una generazione passata (un tentativo ancora in corso quando si è toccato Annulla e poi "Abbina un PC") non tocca
 * la pagina riaperta.
 */
class DomandaCodice {
    private val _passo = MutableStateFlow<PassoAbbinamento?>(null)

    /** null: la pagina dell'abbinamento è chiusa. */
    val passo: StateFlow<PassoAbbinamento?> = _passo.asStateFlow()

    private var attesa: CompletableDeferred<String?>? = null
    private var errore: String? = null

    /** La pagina di adesso: cresce a ogni apertura e chiusura. */
    @Volatile
    var generazione = 0
        private set

    /** Apre la pagina e restituisce la sua generazione, da dare allo sportello. */
    @Synchronized
    fun apri(): Int {
        attesa?.complete(null)
        attesa = null
        errore = null
        generazione++
        _passo.value = PassoAbbinamento.AttesaPc()
        return generazione
    }

    /**
     * La domanda del protocollo: le 6 cifre scritte, o null se la pagina si chiude (o è ferma, o è di un'altra
     * [generazione] da quella dello sportello che chiede).
     */
    suspend fun chiedi(nomePc: String, generazione: Int = this.generazione): String? {
        val risposta = CompletableDeferred<String?>()
        synchronized(this) {
            if (generazione != this.generazione) return null
            if (_passo.value !is PassoAbbinamento.AttesaPc && _passo.value !is PassoAbbinamento.ScriviCodice) return null
            attesa?.complete(null)
            attesa = risposta
            _passo.value = PassoAbbinamento.ScriviCodice(nomePc, errore)
        }
        try {
            return risposta.await()
        } finally {
            synchronized(this) { if (attesa === risposta) attesa = null }
        }
    }

    /** "Abbina": solo 6 cifre; il passo resta in prova finché arriva l'esito. */
    @Synchronized
    fun scrivi(cifre: String) {
        val p = _passo.value as? PassoAbbinamento.ScriviCodice ?: return
        if (!CodiceAbbinamento.benFormato(cifre)) {
            _passo.value = p.copy(errore = TestiAllineamento.SEI_CIFRE)
            return
        }
        val a = attesa ?: return
        errore = null
        _passo.value = p.copy(errore = null, inProva = true)
        a.complete(cifre)
    }

    /**
     * L'esito di un tentativo in cui il codice è stato chiesto: [abbinamento] se è riuscito, altrimenti il [motivo]. Vale
     * solo per la pagina della sua [generazione]: quello di un tentativo partito prima di Annulla non tocca la pagina
     * riaperta.
     */
    @Synchronized
    fun esito(abbinamento: Abbinamento?, motivo: MotivoAllineamento?, generazione: Int = this.generazione) {
        if (generazione != this.generazione || _passo.value == null) return
        _passo.value = when {
            abbinamento != null -> PassoAbbinamento.Riuscito(abbinamento.nomeAltro)
            motivo == MotivoAllineamento.TROPPI_TENTATIVI -> PassoAbbinamento.Fermo(TestiAllineamento.TROPPI_TENTATIVI)
            motivo == MotivoAllineamento.CODICE_SBAGLIATO -> {
                errore = TestiAllineamento.CODICE_SBAGLIATO
                PassoAbbinamento.AttesaPc(TestiAllineamento.CODICE_SBAGLIATO)
            }
            motivo == MotivoAllineamento.ID_GIA_ABBINATO -> PassoAbbinamento.Fermo(TestiAllineamento.giaAbbinato(null))
            // Un tentativo interrotto (codice scaduto, collegamento caduto): lo sportello resta aperto per il PC.
            else -> PassoAbbinamento.AttesaPc(TestiAllineamento.NON_RIUSCITO)
        }
    }

    /**
     * La pagina si apre già ferma su [testo], senza sportello (11/12: il telefono ha già [ProtocolloAllineamento.PC_MASSIMI]
     * PC abbinati). Cambia la generazione come [apri]: un tentativo vecchio non la tocca.
     */
    @Synchronized
    fun ferma(testo: String) {
        attesa?.complete(null)
        attesa = null
        errore = null
        generazione++
        _passo.value = PassoAbbinamento.Fermo(testo)
    }

    @Synchronized
    fun chiudi() {
        attesa?.complete(null)
        attesa = null
        errore = null
        generazione++
        _passo.value = null
    }
}
