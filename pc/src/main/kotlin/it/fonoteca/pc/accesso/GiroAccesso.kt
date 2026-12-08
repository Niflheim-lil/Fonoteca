package it.fonoteca.pc.accesso

import it.fonoteca.Marchio
import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.pc.ui.TestiAccessoPc
import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Una strada dell'accesso a YouTube Music: apre la sua finestra, dice dove accedere ([aperta], con il nome del browser
 * o di Brotify), scrive le tappe nel [diario] (mai cookie) e aspetta la chiave. Chiude la sua finestra comunque finisca.
 */
fun interface StradaAccesso {
    suspend fun accedi(diario: (String) -> Unit, aperta: (String) -> Unit): EsitoAccesso
}

/** La strada A (Edge o Chrome in una finestra a parte, profilo nuovo), quella normale. */
val STRADA_A = StradaAccesso { diario, aperta -> BrowserDiAccesso(diario = diario, aperto = { aperta(it.nome) }).accedi() }

/** La strada B, il ripiego: la finestra di accesso di Brotify (WebView2 di Windows) in un processo a parte. */
val STRADA_B = StradaAccesso { diario, aperta -> accediConFinestraB(diario, aperta = { aperta(Marchio.NOME) }) }

/** Dov'è la pagina di accesso del PC. */
sealed interface FaseAccesso {
    /** La spiegazione e "Apri l'accesso". */
    data object Pronta : FaseAccesso
    /** Una finestra di accesso si apre ([dove] null) o è aperta ([dove]: "Edge", "Chrome" o Brotify). */
    data class InAttesa(val dove: String?) : FaseAccesso
    /** La chiave è arrivata (o è stata incollata): la verifica con YouTube Music. */
    data object Collego : FaseAccesso
    /** Account collegato: la pagina torna indietro, come sul telefono. */
    data object Collegato : FaseAccesso
    /** Accesso non completato: [motivo] per chi usa il programma; con [finestraB] si offre la finestra di Brotify. */
    data class Errore(val motivo: String, val finestraB: Boolean) : FaseAccesso
}

/**
 * Il giro della pagina di accesso del PC (fase 3, X3): strada A (Edge o Chrome), e la strada B (finestra di Brotify)
 * da sola quando A non può partire (nessun browser, browser che non si avvia) o a richiesta dal riquadro di errore;
 * strada C, la chiave incollata a mano. Tutte finiscono nella stessa verifica di [collegamento] (come Account.collega
 * del telefono), con il diario del tentativo salvato alla fine di ognuno. Le strade e [collega] cambiano solo nelle
 * prove e nelle foto. I lavori girano in [ambito] (quello della pagina: uscendo dalla pagina la finestra si chiude).
 */
class GiroAccesso(
    private val collegamento: CollegamentoYtm,
    private val ambito: CoroutineScope,
    private val stradaA: StradaAccesso = STRADA_A,
    private val stradaB: StradaAccesso = STRADA_B,
    private val collega: suspend (String) -> String? = collegamento::collega,
) {
    private enum class Strada { A, B, C }

    private val _fase = MutableStateFlow<FaseAccesso>(FaseAccesso.Pronta)
    val fase: StateFlow<FaseAccesso> = _fase.asStateFlow()
    private val _tappe = MutableStateFlow<List<String>>(emptyList())
    /** Le tappe dell'ultimo tentativo, le stesse del diario (senza l'ora, mai cookie). */
    val tappe: StateFlow<List<String>> = _tappe.asStateFlow()
    private var lavoro: Job? = null
    @Volatile private var ultima = Strada.A

    /** "Apri l'accesso": la strada A, con la B se A non parte. */
    fun apri() = tentativo(Strada.A, FaseAccesso.InAttesa(null)) { accedi(Strada.A) }

    /** "Usa la finestra di Brotify" del riquadro di errore. */
    fun apriFinestraB() = tentativo(Strada.B, FaseAccesso.InAttesa(null)) { accedi(Strada.B) }

    /** "Incolla la chiave a mano" del riquadro di errore: si torna alla pagina, dove c'è il campo. */
    fun torna() {
        if (_fase.value is FaseAccesso.Errore) _fase.value = FaseAccesso.Pronta
    }

    /** "Riprova": la stessa strada dell'ultimo tentativo; dopo la chiave incollata torna alla pagina, con il campo. */
    fun riprova() {
        when (ultima) {
            Strada.A -> apri()
            Strada.B -> apriFinestraB()
            Strada.C -> _fase.value = FaseAccesso.Pronta
        }
    }

    /**
     * La strada C: la riga dei cookie di music.youtube.com copiata a mano da un browser dove l'accesso c'è già, con la
     * stessa verifica. Va bene anche con "Cookie:" davanti o spezzata su più righe.
     */
    fun incolla(testo: String) {
        val riga = Regex("^cookie:\\s*", RegexOption.IGNORE_CASE).replace(testo.replace(Regex("[\\r\\n]+"), "").trim(), "").trim()
        if (riga.isEmpty()) return
        tentativo(Strada.C, FaseAccesso.Collego) {
            tappa("chiave incollata a mano")
            if (AccountYtm.valido(riga)) verifica(riga, Strada.C) else errore(TestiAccessoPc.SENZA_CHIAVE, Strada.C)
        }
    }

    /** "Annulla" mentre si aspetta: chiude la finestra di accesso e torna alla spiegazione. */
    fun annulla() {
        if (_fase.value !is FaseAccesso.InAttesa) return
        lavoro?.cancel()
        tappa("annullato")
        collegamento.salvaDiario()
        _fase.value = FaseAccesso.Pronta
    }

    /** Uscendo dalla pagina: la finestra di accesso si chiude e il diario del tentativo resta, come sul telefono. */
    fun chiudi() {
        lavoro?.cancel()
        // Durante la verifica il diario lo salva la verifica stessa, che non si interrompe: due salvataggi insieme
        // si perderebbero una scrittura.
        if (_fase.value !is FaseAccesso.Collego) collegamento.salvaDiario()
    }

    private fun tentativo(strada: Strada, inizio: FaseAccesso, blocco: suspend () -> Unit) {
        val prima = lavoro
        ultima = strada
        collegamento.nuovoTentativo()
        _tappe.value = emptyList()
        _fase.value = inizio
        // Il tentativo di prima chiude la sua finestra e cancella il suo profilo prima che il nuovo apra la sua.
        lavoro = ambito.launch { prima?.cancelAndJoin(); blocco() }
    }

    private suspend fun accedi(strada: Strada) {
        val aperta: (String) -> Unit = { dove -> _fase.update { if (it is FaseAccesso.InAttesa) FaseAccesso.InAttesa(dove) else it } }
        var usata = strada
        var esito = (if (strada == Strada.A) stradaA else stradaB).accedi(::tappa, aperta)
        if (strada == Strada.A && (esito is EsitoAccesso.NessunBrowser || esito is EsitoAccesso.NonParte)) {
            tappa("provo la finestra di accesso di ${Marchio.NOME}")
            usata = Strada.B
            ultima = Strada.B
            esito = stradaB.accedi(::tappa, aperta)
        }
        when (esito) {
            is EsitoAccesso.ChiaveArrivata -> verifica(esito.cookie, usata)
            EsitoAccesso.FinestraChiusa -> { tappa("finestra chiusa prima della chiave"); errore(TestiAccessoPc.FINESTRA_CHIUSA, usata) }
            EsitoAccesso.TempoScaduto -> errore(TestiAccessoPc.TEMPO_SCADUTO, usata)
            EsitoAccesso.FermoSuYouTube -> errore(TestiAccessoPc.FERMO_SU_YOUTUBE, usata)
            EsitoAccesso.NessunBrowser -> errore(TestiAccessoPc.nonParte("né Edge né Chrome sul PC"), usata)
            is EsitoAccesso.NonParte -> errore(TestiAccessoPc.nonParte(esito.motivo), usata)
            // Solo le prove degli agenti si fermano alla pagina di Google: si torna alla spiegazione.
            is EsitoAccesso.PaginaRaggiunta -> { collegamento.salvaDiario(); _fase.value = FaseAccesso.Pronta }
        }
    }

    /** La verifica con YouTube Music, come sul telefono: "collegato" e indietro, o il motivo nel riquadro. */
    private suspend fun verifica(cookie: String, strada: Strada) {
        _fase.value = FaseAccesso.Collego
        // Non si interrompe: l'account e il diario si scrivono in un colpo solo anche se chi guarda esce dalla pagina.
        withContext(NonCancellable) {
            val motivo = collega(cookie)
            if (motivo == null) {
                tappa("collegato")
                collegamento.salvaDiario()
                _fase.value = FaseAccesso.Collegato
            } else {
                tappa("non collegato: $motivo")
                errore(motivo, strada)
            }
        }
    }

    /** Il riquadro di errore; la finestra di Brotify si offre dopo la strada A (dopo B e C non servirebbe). */
    private fun errore(motivo: String, strada: Strada) {
        collegamento.salvaDiario()
        _fase.value = FaseAccesso.Errore(motivo, finestraB = strada == Strada.A)
    }

    private fun tappa(testo: String) {
        collegamento.tappa(testo)
        _tappe.update { (it + testo).takeLast(CollegamentoYtm.MASSIMO_TAPPE) }
    }
}
