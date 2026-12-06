package it.fonoteca.pc.accesso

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

/** L'host dei cookie dell'account, quello di `AccountYtm.ORIGINE`. */
val HOST_MUSIC: String = URI(AccountYtm.ORIGINE).host

/** Una tappa del diario come sul telefono: solo host e percorso, mai i parametri (ci possono essere dati dell'accesso). */
fun tappaDi(url: String?, chiave: Boolean? = null): String {
    val u = url?.let { runCatching { URI(it) }.getOrNull() }?.takeIf { it.host != null } ?: return "pagina sconosciuta"
    val segno = when (chiave) { true -> " (chiave: sì)"; false -> " (chiave: no)"; null -> "" }
    return "${u.host}${u.path.orEmpty().take(40)}$segno"
}

/**
 * La regola del controllo a tempo del telefono (`Accesso.kt:83-106`): su YouTube con la chiave si collega; dopo tre
 * controlli su YouTube senza chiave si ripassa una volta dall'accesso di YouTube Music (che con la sessione di Google
 * già aperta si completa senza chiedere nulla); dopo il ripasso, al quarto controllo senza chiave ci si ferma.
 */
class RegolaControllo {
    enum class Mossa { ASPETTA, COLLEGA, RIPASSA, FERMO }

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
}

const val INTERVALLO_CONTROLLO_MS = 1_500L
const val TETTO_ACCESSO_MS = 10 * 60_000L

/**
 * Il controllo dell'accesso su un browser già aperto, uguale per Edge o Chrome (strada A) e per la finestra WebView2
 * (strada B): ogni [intervalloMs] l'indirizzo della scheda e, su YouTube, i cookie di music.youtube.com; la regola del
 * telefono decide. Si ferma da solo dopo [tettoMs]. Non chiude il browser: lo fa chi lo ha aperto.
 * [finoA]: solo per la prova degli agenti, che vanno fino alla pagina di Google e non oltre.
 */
suspend fun attendiChiave(
    devtools: ClientDevTools,
    vivo: () -> Boolean,
    diario: (String) -> Unit,
    intervalloMs: Long = INTERVALLO_CONTROLLO_MS,
    tettoMs: Long = TETTO_ACCESSO_MS,
    finoA: ((String) -> Boolean)? = null,
): EsitoAccesso {
    val regola = RegolaControllo()
    var ultima: String? = null
    fun tappa(t: String) { if (t != ultima) { ultima = t; diario(t) } }

    /** Un controllo: l'esito se l'accesso è finito, null per aspettare il prossimo. */
    suspend fun controlla(): EsitoAccesso? {
        if (!vivo() || !devtools.aperto) return EsitoAccesso.FinestraChiusa
        val pagine = devtools.pagine()
        if (pagine.isEmpty()) return EsitoAccesso.FinestraChiusa
        val pagina = pagine.firstOrNull { AccountYtm.paginaYouTube(it.url) } ?: pagine.first()
        if (finoA?.invoke(pagina.url) == true) return EsitoAccesso.PaginaRaggiunta(tappaDi(pagina.url))
        val suYouTube = AccountYtm.paginaYouTube(pagina.url)
        val riga = if (suYouTube) rigaCookie(devtools.cookie()) else null
        val chiave = AccountYtm.valido(riga)
        tappa(tappaDi(pagina.url, if (suYouTube) chiave else null))
        return when (regola.passo(pagina.url, chiave)) {
            RegolaControllo.Mossa.COLLEGA -> EsitoAccesso.ChiaveArrivata(riga!!).also { diario("chiave trovata") }
            RegolaControllo.Mossa.RIPASSA -> {
                diario("ripasso dall'accesso di YouTube Music")
                devtools.vaiA(pagina.id, AccountYtm.INDIRIZZO_ACCESSO)
                null
            }
            RegolaControllo.Mossa.FERMO -> EsitoAccesso.FermoSuYouTube.also { diario("fermo su YouTube senza chiave") }
            RegolaControllo.Mossa.ASPETTA -> { if (suYouTube) tappa("su YouTube senza chiave"); null }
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
