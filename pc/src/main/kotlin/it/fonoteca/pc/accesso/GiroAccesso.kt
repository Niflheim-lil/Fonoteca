package it.fonoteca.pc.accesso

import it.fonoteca.Marchio
import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.pc.ui.TestiAccessoPc
import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Un momento di una strada che la pagina di accesso mostra. */
sealed interface MomentoAccesso {
    /** La finestra di accesso è aperta in [dove]: "Edge", "Chrome" o Brotify. */
    data class Aperta(val dove: String) : MomentoAccesso
    /** La finestra di [dove] (Edge o Chrome) è stata chiusa: si legge la chiave, senza finestre. */
    data class Chiusa(val dove: String) : MomentoAccesso
}

/**
 * Una strada dell'accesso a YouTube Music: apre la sua finestra, dice alla pagina cosa succede ([momento]), scrive le
 * tappe nel [diario] (mai cookie) e aspetta la chiave. Chiude la sua finestra comunque finisca.
 */
fun interface StradaAccesso {
    suspend fun accedi(diario: (String) -> Unit, momento: (MomentoAccesso) -> Unit): EsitoAccesso
}

/** La strada A (Edge o Chrome come browser normale, profilo nuovo, chiave letta dopo la chiusura), quella normale. */
val STRADA_A = StradaAccesso { diario, momento ->
    BrowserDiAccesso(diario = diario, aperto = { momento(MomentoAccesso.Aperta(it.nome)) }, chiuso = { momento(MomentoAccesso.Chiusa(it.nome)) }).accedi()
}

/** La strada B, il ripiego: la finestra di accesso di Brotify (WebView2 di Windows) in un processo a parte. */
val STRADA_B = StradaAccesso { diario, momento -> accediConFinestraB(diario, aperta = { momento(MomentoAccesso.Aperta(Marchio.NOME)) }) }

/** Dov'è la pagina di accesso del PC. */
sealed interface FaseAccesso {
    /** La spiegazione e "Apri l'accesso". */
    data object Pronta : FaseAccesso
    /**
     * Una finestra di accesso si apre ([dove] null) o è aperta ([dove]: "Edge", "Chrome" o Brotify). Con [chiudiTu]
     * (strada A) la finestra la chiude l'utente dopo l'accesso; [nota] dice perché si è passati da soli alla finestra
     * di Brotify.
     */
    data class InAttesa(val dove: String?, val chiudiTu: Boolean = false, val nota: String? = null) : FaseAccesso
    /** La finestra di [dove] è stata chiusa: Brotify legge la chiave. */
    data class Leggo(val dove: String) : FaseAccesso
    /** La chiave è arrivata (o è stata incollata): la verifica con YouTube Music. */
    data object Collego : FaseAccesso
    /** Account collegato: la pagina torna indietro, come sul telefono. */
    data object Collegato : FaseAccesso
    /**
     * Accesso non completato: [motivo] per chi usa il programma; con [finestraB] si offre la finestra di Brotify; con
     * [incolla] il tasto per incollare la chiave a mano è quello in evidenza (Google ha rifiutato anche la finestra B).
     */
    data class Errore(val motivo: String, val finestraB: Boolean, val incolla: Boolean = false) : FaseAccesso
}

/**
 * Il giro della pagina di accesso del PC (fase 3, X3): strada A (Edge o Chrome), e la strada B (finestra di Brotify)
 * da sola quando A non può partire (nessun browser, browser che non si avvia), quando Google rifiuta A o non le dà la
 * chiave (ACC), o a richiesta dal riquadro di errore; strada C, la chiave incollata a mano, in evidenza se Google
 * rifiuta anche B (un passaggio solo, niente giri infiniti). Tutte finiscono nella stessa verifica di [collegamento]
 * (come Account.collega del telefono), con il diario del tentativo salvato alla fine di ognuno. Le strade e [collega]
 * cambiano solo nelle prove e nelle foto. I lavori girano in [ambito] (quello della pagina: uscendo dalla pagina la
 * finestra si chiude).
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

    /** "Apri l'accesso": la strada A, con la B se A non parte o se Google non le dà la chiave. */
    fun apri() = tentativo(Strada.A, FaseAccesso.InAttesa(null, chiudiTu = true)) { accedi(Strada.A) }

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

    /** "Annulla" mentre si aspetta o si legge la chiave: chiude la finestra di accesso e torna alla spiegazione. */
    fun annulla() {
        if (_fase.value !is FaseAccesso.InAttesa && _fase.value !is FaseAccesso.Leggo) return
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
        var usata = strada
        // Dove si è aperta la finestra della strada A: il nome del browser nella riga del passaggio alla B.
        var browserA: String? = null
        val momento: (MomentoAccesso) -> Unit = { m ->
            when (m) {
                is MomentoAccesso.Aperta -> {
                    if (usata == Strada.A) browserA = m.dove
                    _fase.update { if (it is FaseAccesso.InAttesa) it.copy(dove = m.dove) else it }
                }
                is MomentoAccesso.Chiusa -> _fase.update { if (it is FaseAccesso.InAttesa) FaseAccesso.Leggo(m.dove) else it }
            }
        }
        var esito = (if (strada == Strada.A) stradaA else stradaB).accedi(::tappa, momento)
        // Annulla o Indietro durante le chiusure finali (che non si interrompono): l'esito arrivato dopo non conta.
        currentCoroutineContext().ensureActive()
        if (strada == Strada.A && esito.allaFinestraB) {
            tappa("provo la finestra di accesso di ${Marchio.NOME}")
            usata = Strada.B
            ultima = Strada.B
            val dove = browserA ?: "Edge"
            val nota = (esito as? EsitoAccesso.Rifiutato)?.let { if (it.pagina) TestiAccessoPc.rifiutatoA(dove) else TestiAccessoPc.senzaChiaveA(dove) }
            _fase.value = FaseAccesso.InAttesa(null, nota = nota)
            esito = stradaB.accedi(::tappa, momento)
            currentCoroutineContext().ensureActive()
        }
        when (esito) {
            is EsitoAccesso.ChiaveArrivata -> verifica(esito.cookie, usata)
            EsitoAccesso.FinestraChiusa -> { tappa("finestra chiusa prima della chiave"); errore(TestiAccessoPc.FINESTRA_CHIUSA, usata) }
            EsitoAccesso.TempoScaduto -> errore(TestiAccessoPc.TEMPO_SCADUTO, usata)
            EsitoAccesso.LetturaFerma -> errore(TestiAccessoPc.LETTURA_FERMA, usata, incolla = true)
            EsitoAccesso.FermoSuYouTube -> errore(TestiAccessoPc.FERMO_SU_YOUTUBE, usata)
            // Arriva qui solo dalla finestra di Brotify: la chiave incollata a mano è l'ultima strada.
            is EsitoAccesso.Rifiutato -> errore(TestiAccessoPc.RIFIUTATO_B, usata, incolla = true)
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
    private fun errore(motivo: String, strada: Strada, incolla: Boolean = false) {
        collegamento.salvaDiario()
        _fase.value = FaseAccesso.Errore(motivo, finestraB = strada == Strada.A, incolla = incolla)
    }

    /** Gli esiti della strada A dopo cui si passa da soli alla finestra di Brotify. */
    private val EsitoAccesso.allaFinestraB: Boolean
        get() = this is EsitoAccesso.NessunBrowser || this is EsitoAccesso.NonParte || this is EsitoAccesso.Rifiutato

    private fun tappa(testo: String) {
        collegamento.tappa(testo)
        _tappe.update { (it + testo).takeLast(CollegamentoYtm.MASSIMO_TAPPE) }
    }
}
