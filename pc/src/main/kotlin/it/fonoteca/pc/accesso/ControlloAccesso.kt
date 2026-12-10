package it.fonoteca.pc.accesso

import it.fonoteca.account.ControlloAccessoYtm
import it.fonoteca.account.tappaAccesso
import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.URI

/** Come è finito un accesso nella finestra del browser. */
sealed interface EsitoAccesso {
    /**
     * YouTube ha la chiave: [cookie] è la riga "nome=valore; ..." per music.youtube.com, da usare e mai scrivere da
     * nessuna parte; [nomi] sono i soli nomi, che si possono mostrare. Il testo dell'oggetto non porta i valori.
     */
    class ChiaveArrivata(val cookie: String) : EsitoAccesso {
        val nomi: List<String> get() = nomiCookie(cookie)
        override fun toString() = "ChiaveArrivata(nomi=$nomi)"
    }
    /** L'utente ha chiuso la finestra (o il browser è uscito) prima della chiave. */
    data object FinestraChiusa : EsitoAccesso
    /** Passato il tetto (dieci minuti) senza chiave. */
    data object TempoScaduto : EsitoAccesso
    /** Su YouTube senza chiave anche dopo il ripasso dall'accesso di YouTube Music (l'errore del telefono). */
    data object FermoSuYouTube : EsitoAccesso
    /**
     * Google non ha dato la chiave a questo browser: con [pagina] si è vista la sua pagina di rifiuto ("Questo browser
     * o questa app potrebbero non essere sicuri", [paginaRifiuto]); senza, Edge o Chrome chiusi a mano hanno i cookie
     * di Google ma non la chiave di YouTube. Dopo la strada A si passa da soli alla finestra di Brotify.
     */
    data class Rifiutato(val pagina: Boolean) : EsitoAccesso
    /** Edge o Chrome chiusi, ma la lettura della chiave (il secondo tempo, senza finestra) non finisce: si incolla. */
    data object LetturaFerma : EsitoAccesso
    /** Né Edge né Chrome sul PC. */
    data object NessunBrowser : EsitoAccesso
    /** Il browser non è partito o non ha aperto la porta DevTools. */
    data class NonParte(val motivo: String) : EsitoAccesso
    /** Solo per la prova degli agenti: raggiunta la pagina cercata (di solito quella di Google), poi si chiude. */
    data class PaginaRaggiunta(val tappa: String) : EsitoAccesso
}

/** I nomi dei cookie di una riga "a=1; b=2" (mai i valori). */
fun nomiCookie(riga: String): List<String> = riga.split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }

/**
 * La riga dei cookie che il browser manderebbe a https://[host]/, come `CookieManager.getCookie` del telefono: dominio
 * giusto (lo stesso host, o un dominio con il punto che lo comprende), percorso della radice, non scaduti, non
 * partizionati. Null se non ce n'è nessuno.
 */
fun rigaCookie(cookie: List<CookieDevTools>, host: String = HOST_MUSIC, oraSecondi: Double = System.currentTimeMillis() / 1000.0): String? =
    cookie.filter { c ->
        val dominio = c.dominio.lowercase()
        val vale = if (dominio.startsWith(".")) host == dominio.drop(1) || host.endsWith(dominio) else host == dominio
        vale && (c.percorso.isEmpty() || c.percorso == "/") && (c.scadenza <= 0 || c.scadenza > oraSecondi) && !c.partizionato
    }.joinToString("; ") { "${it.nome}=${it.valore}" }.ifEmpty { null }

/**
 * La pagina con cui Google rifiuta l'accesso ("Questo browser o questa app potrebbero non essere sicuri"): un indirizzo
 * di accounts.google.com con "/signin/rejected" nel percorso (/v3/signin/rejected, /signin/rejected), visto il 10/12
 * nell'anteprima 6 con la porta DevTools accesa.
 */
fun paginaRifiuto(url: String?): Boolean {
    val u = url?.let { runCatching { URI(it) }.getOrNull() } ?: return false
    return u.host?.lowercase() == "accounts.google.com" && "/signin/rejected" in u.path.orEmpty()
}

/** L'host dei cookie dell'account, quello di `AccountYtm.ORIGINE`. */
val HOST_MUSIC: String = URI(AccountYtm.ORIGINE).host

const val INTERVALLO_CONTROLLO_MS = 1_500L
const val TETTO_ACCESSO_MS = 10 * 60_000L

/** Dopo l'uscita del browser avviato, quanto può ancora restare occupato il profilo prima di chiudere chi lo tiene. */
const val GRAZIA_PROFILO_MS = 30_000L

/** Il tetto della lettura della chiave a browser chiuso (secondo tempo): mai fermi in silenzio su "leggo la chiave". */
const val TETTO_LETTURA_MS = 60_000L

/**
 * Il controllo dell'accesso su una finestra già aperta e comandata con la porta DevTools (la finestra WebView2 della
 * strada B; la strada A dall'ACC non comanda più il browser mentre si accede): ogni [intervalloMs] l'indirizzo della
 * scheda e, su YouTube, i cookie di music.youtube.com; decide la regola del telefono, la stessa macchina
 * [ControlloAccessoYtm] del comune, con le sue righe del diario. La pagina di rifiuto di Google ferma tutto con
 * [EsitoAccesso.Rifiutato] e la riga "Google ha rifiutato l'accesso [dove]". Si ferma da solo dopo [tettoMs]. Non
 * chiude il browser: lo fa chi lo ha aperto.
 * [finoA]: solo per la prova degli agenti, che vanno fino alla pagina di Google e non oltre.
 */
suspend fun attendiChiave(
    devtools: ClientDevTools,
    vivo: () -> Boolean,
    diario: (String) -> Unit,
    dove: String,
    intervalloMs: Long = INTERVALLO_CONTROLLO_MS,
    tettoMs: Long = TETTO_ACCESSO_MS,
    finoA: ((String) -> Boolean)? = null,
): EsitoAccesso {
    val controllo = ControlloAccessoYtm()
    var ultima: String? = null
    fun tappa(t: String) { if (t != ultima) { ultima = t; diario(t) } }

    /** Un controllo: l'esito se l'accesso è finito, null per aspettare il prossimo. */
    suspend fun controlla(): EsitoAccesso? {
        if (!vivo() || !devtools.aperto) return EsitoAccesso.FinestraChiusa
        val pagine = devtools.pagine()
        if (pagine.isEmpty()) return EsitoAccesso.FinestraChiusa
        val pagina = pagine.firstOrNull { AccountYtm.paginaYouTube(it.url) } ?: pagine.first()
        if (finoA?.invoke(pagina.url) == true) return EsitoAccesso.PaginaRaggiunta(tappaAccesso(pagina.url))
        pagine.firstOrNull { paginaRifiuto(it.url) }?.let {
            tappa(tappaAccesso(it.url))
            diario("Google ha rifiutato l'accesso $dove")
            return EsitoAccesso.Rifiutato(pagina = true)
        }
        val suYouTube = AccountYtm.paginaYouTube(pagina.url)
        val riga = if (suYouTube) rigaCookie(devtools.cookie()) else null
        val chiave = AccountYtm.valido(riga)
        tappa(tappaAccesso(pagina.url, if (suYouTube) chiave else null))
        val mossa = controllo.passo(pagina.url, chiave)
        mossa.tappa?.let(diario)
        return when (mossa) {
            ControlloAccessoYtm.Mossa.COLLEGA -> EsitoAccesso.ChiaveArrivata(riga!!)
            ControlloAccessoYtm.Mossa.RIPASSA -> {
                devtools.vaiA(pagina.id, AccountYtm.INDIRIZZO_ACCESSO)
                null
            }
            ControlloAccessoYtm.Mossa.FERMO -> EsitoAccesso.FermoSuYouTube
            ControlloAccessoYtm.Mossa.ASPETTA -> null
        }
    }

    val esito = withTimeoutOrNull(tettoMs) {
        var fine: EsitoAccesso? = null
        while (fine == null) {
            delay(intervalloMs)
            fine = try {
                controlla()
            } catch (e: IOException) {
                // Il browser non risponde più: per l'utente la finestra si è chiusa.
                diario("il browser non risponde (${e.message})")
                EsitoAccesso.FinestraChiusa
            }
        }
        fine
    }
    return esito ?: EsitoAccesso.TempoScaduto.also { diario("tempo scaduto senza chiave: chiudo") }
}

/** Porta e percorso del browser dal file DevToolsActivePort (prima riga il numero, seconda il percorso). */
fun leggiPorta(file: File): Pair<Int, String>? {
    val righe = runCatching { file.readLines() }.getOrNull() ?: return null
    val porta = righe.getOrNull(0)?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    val percorso = righe.getOrNull(1)?.trim()?.takeIf { it.startsWith("/devtools/browser/") } ?: return null
    return porta to percorso
}

/**
 * Aspetta il file DevToolsActivePort nel [profilo] o nelle sue sottocartelle (WebView2 lo scrive in EBWebView): il
 * browser lo scrive appena la porta è aperta. Null se il browser esce o se passa [attesaMs].
 */
suspend fun aspettaPorta(profilo: File, vivo: () -> Boolean, attesaMs: Long): Pair<Int, String>? {
    val fine = System.nanoTime() + attesaMs * 1_000_000
    while (System.nanoTime() < fine) {
        profilo.walkTopDown().maxDepth(2).firstOrNull { it.isFile && it.name == "DevToolsActivePort" }
            ?.let(::leggiPorta)?.let { return it }
        if (!vivo()) return null
        delay(100)
    }
    return null
}
