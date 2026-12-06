package it.fonoteca.account

import it.fonoteca.Registro
import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.CoroutineContext

/**
 * Quello che resta dell'account di YouTube Music oltre ai cookie, con le chiavi delle SharedPreferences "account" del
 * telefono: il nome letto, "da ricollegare" e il diario dell'ultimo tentativo. Niente segreti.
 */
data class AccountYtmSalvato(val nome: String? = null, val daRicollegare: Boolean = false, val diario: String? = null)

/**
 * Dove resta l'account di YouTube Music: sul telefono il file cifrato con il Keystore e le SharedPreferences
 * "account"; sul PC account_ytm.bin e account.json cifrati con DPAPI. Un file che non si legge vale come "nessun
 * account": [cookie] e [leggi] non lanciano.
 */
interface ArchivioAccount {
    /** La riga dei cookie salvata, null se manca o non si decifra. */
    fun cookie(): String?
    fun leggi(): AccountYtmSalvato
    fun salvaCookie(cookie: String)
    fun salva(account: AccountYtmSalvato)
    /** Dimentica cookie, nome, stato e diario. */
    fun cancella()
}

/** Le due letture che provano i cookie appena arrivati, separate perché le prove possano farle senza rete. */
interface VerificaYtm {
    /** Il nome dell'account; null se la risposta non lo porta. */
    fun nomeAccount(): String?
    /** Una lettura qualunque della libreria dell'account: basta che risponda. */
    fun playlistAccount()
}

/**
 * Le letture vere, con i cookie che [AccountYtm.cookie] dà in quel momento: chi usa [CollegamentoYtm] lo collega a
 * [CollegamentoYtm.cookie], come Account.inizializza sul telefono.
 */
object YtmInRete : VerificaYtm {
    override fun nomeAccount(): String? = YouTubeMusic().nomeAccount()
    override fun playlistAccount() { YouTubeMusic().playlistAccount() }
}

/**
 * L'account di YouTube Music del telefono (`Account.kt`) senza le parti di Android, per il PC (fase 3): la verifica
 * dei cookie appena arrivati dalla pagina di accesso, il ritorno allo stato di prima se non vanno, il motivo detto con
 * le parole del telefono, il diario dell'ultimo tentativo (al massimo 40 tappe) e "da ricollegare" quando YouTube
 * rifiuta la chiave. Cambia solo l'[archivio], come per [CollegamentoSoundCloud]. Il telefono per ora tiene il suo
 * `Account.kt`. I cookie stanno in memoria e nell'archivio, mai nel registro, nel diario o nei testi degli errori.
 */
class CollegamentoYtm(
    private val archivio: ArchivioAccount,
    private val verifica: VerificaYtm = YtmInRete,
    private val io: CoroutineContext = Dispatchers.IO,
    private val ora: () -> LocalTime = { LocalTime.now() },
) : ServizioAccount {
    private val _stato = MutableStateFlow(StatoAccount())
    override val stato: StateFlow<StatoAccount> = _stato.asStateFlow()
    private val _diario = MutableStateFlow<String?>(null)
    /** Il diario salvato dell'ultimo tentativo (osservabile: le Impostazioni si aggiornano da sole). */
    override val diario: StateFlow<String?> = _diario.asStateFlow()
    @Volatile private var inUso: String? = null
    private val tappe = CopyOnWriteArrayList<String>()

    /** L'account salvato, all'avvio: cookie che non si leggono o senza la chiave = scollegato. */
    fun inizializza() {
        inUso = archivio.cookie()?.takeIf { AccountYtm.valido(it) }
        val salvato = archivio.leggi()
        _stato.value = StatoAccount(inUso != null, salvato.nome, salvato.daRicollegare)
        _diario.value = salvato.diario?.takeIf { it.isNotBlank() }
    }

    /** I cookie da mandare a YouTube Music, null senza account: è ciò che va in [AccountYtm.cookie]. */
    fun cookie(): String? = inUso

    /**
     * YouTube ha rifiutato i cookie (scaduti o revocati): è ciò che va in [AccountYtm.alRifiuto]. Senza un account in
     * uso (per esempio dopo "Esci", con una richiesta ancora in volo) non c'è nulla da ricollegare.
     */
    fun rifiutato() {
        if (inUso == null || _stato.value.daRicollegare) return
        senzaFermarsi("da ricollegare") { archivio.salva(archivio.leggi().copy(daRicollegare = true)) }
        _stato.value = _stato.value.copy(daRicollegare = true)
        Registro.w("Account", "YouTube Music ha rifiutato la chiave: account da ricollegare")
    }

    /**
     * Dopo l'accesso: prova i cookie [nuovi] con YouTube Music, li salva e legge il nome dell'account. Restituisce
     * null se è andata bene, altrimenti il motivo (detto a chi usa il programma e nel diario). Se il nome non si legge
     * ma la libreria dell'account risponde, l'account si collega lo stesso, come sul telefono dal 26/11.
     */
    suspend fun collega(nuovi: String): String? = withContext(io) {
        if (!AccountYtm.valido(nuovi)) return@withContext "Google non ha dato a YouTube la chiave di accesso."
        val primaCookie = inUso
        val primaStato = _stato.value
        val primaRicollegare = archivio.leggi().daRicollegare
        inUso = nuovi
        val nome = runCatching { verifica.nomeAccount() ?: error("nome dell'account non trovato nella risposta") }
        val prova = if (nome.isSuccess) nome else runCatching { verifica.playlistAccount(); "" }
        if (prova.isFailure) {
            // Si torna com'era: un tentativo fallito non deve far comparire "ricollega" a chi non era collegato.
            inUso = primaCookie
            senzaFermarsi("da ricollegare") { archivio.salva(archivio.leggi().copy(daRicollegare = primaRicollegare)) }
            _stato.value = primaStato
            val e = nome.exceptionOrNull()
            Registro.w("Account", senzaCookie("Collegamento non riuscito: ${e?.message} / ${prova.exceptionOrNull()?.message}", nuovi))
            return@withContext senzaCookie(motivo(e), nuovi)
        }
        val letto = nome.getOrNull()?.takeIf { it.isNotBlank() }
        if (!senzaFermarsi("la chiave di accesso") { archivio.salvaCookie(nuovi) }) {
            // Senza la chiave salvata al prossimo avvio l'account non ci sarebbe: meglio dirlo subito, com'era prima.
            inUso = primaCookie
            _stato.value = primaStato
            return@withContext "Non riesco a salvare la chiave di accesso."
        }
        senzaFermarsi("il nome dell'account") { archivio.salva(archivio.leggi().copy(nome = letto, daRicollegare = false)) }
        _stato.value = StatoAccount(true, letto, false)
        null
    }

    /** Il motivo di una verifica non riuscita, con le parole del telefono. */
    private fun motivo(e: Throwable?): String = when {
        e?.message?.contains("risposto 401") == true || e?.message?.contains("risposto 403") == true ->
            "YouTube Music non accetta l'accesso (${e.message?.substringAfter("risposto ")?.take(3)})."
        e is IOException || e?.cause is IOException -> "Connessione interrotta durante la verifica."
        else -> "YouTube Music ha risposto in un modo che non conosco (${e?.message ?: "?"})."
    }

    // ---------------------------------------------------------------- Diario dell'ultimo accesso

    /** Un tentativo nuovo: il diario in memoria riparte vuoto (quello salvato resta finché non si salva il nuovo). */
    fun nuovoTentativo() { tappe.clear() }

    /**
     * Una tappa del tentativo con l'ora, come sul telefono: niente doppioni di fila, al massimo [MASSIMO_TAPPE] (si
     * tolgono le più vecchie). Il testo non deve portare cookie: la riga dei cookie in uso si toglie comunque.
     */
    fun tappa(testo: String) {
        val pulito = senzaCookie(testo, inUso)
        if (tappe.lastOrNull()?.endsWith(pulito) == true) return
        tappe += "${ora().withNano(0)} $pulito"
        while (tappe.size > MASSIMO_TAPPE) tappe.removeAt(0)
    }

    /** Salva le tappe del tentativo in corso (se ce ne sono) come diario dell'ultimo tentativo. */
    fun salvaDiario() {
        val testo = tappe.joinToString("\n").takeIf { it.isNotBlank() } ?: return
        senzaFermarsi("il diario") { archivio.salva(archivio.leggi().copy(diario = testo)) }
        _diario.value = testo
    }

    /** Dimentica cookie, file e stato. Non esce da Google: l'account resta collegato sugli altri dispositivi. */
    override fun esci() {
        inUso = null
        senzaFermarsi("l'uscita") { archivio.cancella() }
        _stato.value = StatoAccount()
        _diario.value = null
    }

    /**
     * Una scrittura dell'archivio che non deve fermare chi la chiede (il rifiuto arriva da una richiesta di rete, il
     * diario dalla pagina di accesso): se il disco non scrive resta una riga nel registro. Vero se è andata.
     */
    private inline fun senzaFermarsi(cosa: String, scrivi: () -> Unit): Boolean = try {
        scrivi(); true
    } catch (e: Exception) {
        Registro.w("Account", "Non salvato: $cosa (${e.message})")
        false
    }

    companion object {
        const val MASSIMO_TAPPE = 40
    }
}

/**
 * [testo] senza i cookie di [riga] ("a=1; b=2"): un messaggio di errore o una tappa non devono mai portarli nel
 * registro o nel diario, nemmeno per sbaglio. Si tolgono prima le coppie intere "nome=valore", poi i valori da soli;
 * i valori corti (fino a 3 caratteri, come "0" o "YES") da soli restano: non sono segreti e toglierli rovinerebbe il testo.
 */
fun senzaCookie(testo: String, riga: String?): String {
    if (riga == null) return testo
    val coppie = riga.split(';').map { it.trim() }.filter { it.isNotEmpty() }
    val valori = coppie.map { it.substringAfter('=', "") }.filter { it.length > 3 }
    return (coppie + valori).sortedByDescending { it.length }.fold(testo) { t, segreto -> t.replace(segreto, "…") }
}

/** Una tappa del diario dall'indirizzo di una pagina: solo host e percorso, mai i parametri (ci possono essere dati dell'accesso). */
fun tappaAccesso(url: String?, chiave: Boolean? = null): String {
    val u = url?.let { runCatching { URI(it) }.getOrNull() }?.takeIf { it.host != null } ?: return "pagina sconosciuta"
    val segno = when (chiave) { true -> " (chiave: sì)"; false -> " (chiave: no)"; null -> "" }
    return "${u.host}${u.path.orEmpty().take(40)}$segno"
}

/**
 * La regola del controllo a tempo della pagina di accesso del telefono (`Accesso.kt:83-106`), senza browser: a ogni
 * controllo (ogni 1,5 s) l'indirizzo della pagina e se YouTube ha la chiave. Su YouTube con la chiave si collega;
 * dopo tre controlli su YouTube senza chiave si ripassa una volta dall'accesso di YouTube Music (che con la sessione
 * di Google già aperta si completa senza chiedere nulla); dopo il ripasso, al quarto controllo senza chiave ci si
 * ferma con l'errore. Fuori da YouTube il conto riparte. Mentre si verifica la chiave e dopo un errore non si chiama
 * [passo]; "Riprova" chiama [ricomincia].
 */
class ControlloAccessoYtm {
    /** Cosa fare dopo un controllo; [tappa] è la riga del diario del telefono per quella mossa. */
    enum class Mossa(val tappa: String?) {
        ASPETTA(null),
        COLLEGA("chiave trovata, verifico con YouTube Music"),
        RIPASSA("ripasso dall'accesso di YouTube Music"),
        FERMO("fermo su YouTube senza chiave"),
    }

    private var suYouTubeDa = 0
    private var ripassato = false

    fun passo(url: String?, chiave: Boolean): Mossa {
        if (!AccountYtm.paginaYouTube(url)) { suYouTubeDa = 0; return Mossa.ASPETTA }
        if (chiave) return Mossa.COLLEGA
        suYouTubeDa++
        if (suYouTubeDa >= 3) {
            if (!ripassato) { ripassato = true; suYouTubeDa = 0; return Mossa.RIPASSA }
            if (suYouTubeDa >= 4) return Mossa.FERMO
        }
        return Mossa.ASPETTA
    }

    /** Come "Riprova" del telefono: un tentativo nuovo, con il ripasso di nuovo a disposizione. */
    fun ricomincia() { suYouTubeDa = 0; ripassato = false }
}
