package it.fonoteca.pc.accesso

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Una scheda del browser: il suo numero per il protocollo e l'indirizzo che mostra. */
class PaginaAperta(val id: String, val url: String)

/**
 * Un cookie come lo dà il browser. Il valore non compare mai nel testo dell'oggetto: un cookie scritto per sbaglio
 * in un registro o in un messaggio di errore basterebbe a entrare nell'account.
 */
class CookieDevTools(
    val nome: String,
    val valore: String,
    val dominio: String,
    val percorso: String,
    /** Secondi dal 1970; zero o meno per i cookie della sessione. */
    val scadenza: Double,
    val partizionato: Boolean = false,
) {
    override fun toString() = "CookieDevTools($nome, $dominio$percorso)"
}

/**
 * Il minimo del protocollo DevTools di Chromium (Edge, Chrome e WebView2) che serve all'accesso: le schede aperte, i
 * cookie (anche gli HttpOnly, che JavaScript non vede), andare a un indirizzo, chiudere il browser. Un WebSocket di
 * OkHttp (già nel pacchetto) verso la porta del browser, sempre su 127.0.0.1. Un client OkHttp suo, non quello di
 * `Rete`: queste non sono richieste a YouTube e il Vigile non le deve contare. Nei messaggi di errore mai il testo
 * delle risposte, dove ci sono i cookie.
 */
class ClientDevTools private constructor(private val client: OkHttpClient, indirizzo: String) : AutoCloseable {
    private val prossimo = AtomicInteger(1)
    private val attese = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()
    private val pronto = CompletableDeferred<Unit>()

    /** Falso quando il browser ha chiuso il collegamento (finestra chiusa, browser uscito). */
    @Volatile var aperto = false
        private set

    private val presa: WebSocket = client.newWebSocket(Request.Builder().url(indirizzo).build(), object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { aperto = true; pronto.complete(Unit) }
        override fun onMessage(webSocket: WebSocket, text: String) {
            val messaggio = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
            val id = messaggio["id"]?.jsonPrimitive?.intOrNull ?: return
            attese.remove(id)?.complete(messaggio)
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); chiuso() }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = chiuso()
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = chiuso()
    })

    private fun chiuso() {
        aperto = false
        pronto.completeExceptionally(IOException("il browser non accetta il collegamento DevTools"))
        attese.keys.toList().forEach { attese.remove(it)?.completeExceptionally(IOException("collegamento DevTools chiuso")) }
    }

    /** Un comando; il risultato o un'eccezione con il solo nome del metodo e il codice di errore. */
    suspend fun chiama(metodo: String, parametri: JsonObject = VUOTO, sessione: String? = null, attesaMs: Long = ATTESA_MS): JsonObject {
        val id = prossimo.getAndIncrement()
        val risposta = CompletableDeferred<JsonObject>()
        attese[id] = risposta
        val messaggio = buildJsonObject {
            put("id", id); put("method", metodo); put("params", parametri)
            sessione?.let { put("sessionId", it) }
        }
        if (!aperto || !presa.send(messaggio.toString())) {
            attese.remove(id)
            throw IOException("$metodo: collegamento DevTools chiuso")
        }
        val r = withTimeoutOrNull(attesaMs) { risposta.await() }
            ?: run { attese.remove(id); throw IOException("$metodo: il browser non risponde") }
        r["error"]?.let { e -> throw IOException("$metodo: errore ${runCatching { e.jsonObject["code"]?.jsonPrimitive?.intOrNull }.getOrNull()}") }
        return r["result"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: VUOTO
    }

    /** Le schede aperte (le pagine, non i lavoratori in sottofondo); vuota se l'utente ha chiuso la finestra. */
    suspend fun pagine(): List<PaginaAperta> = chiama("Target.getTargets")["targetInfos"]?.jsonArray.orEmpty().mapNotNull { e ->
        val o = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
        if (o.testo("type") !in TIPI_PAGINA) return@mapNotNull null
        PaginaAperta(o.testo("targetId") ?: return@mapNotNull null, o.testo("url").orEmpty())
    }

    /** Tutti i cookie del browser, anche gli HttpOnly. */
    suspend fun cookie(): List<CookieDevTools> = chiama("Storage.getCookies")["cookies"]?.jsonArray.orEmpty().mapNotNull { e ->
        val o = runCatching { e.jsonObject }.getOrNull() ?: return@mapNotNull null
        CookieDevTools(
            nome = o.testo("name") ?: return@mapNotNull null,
            valore = o.testo("value").orEmpty(),
            dominio = o.testo("domain").orEmpty(),
            percorso = o.testo("path").orEmpty(),
            scadenza = o["expires"]?.jsonPrimitive?.doubleOrNull ?: -1.0,
            partizionato = o["partitionKey"] != null || o["partitioned"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }

    /** Porta la scheda [pagina] a [indirizzo]: una sessione sulla scheda solo per il tempo del comando. */
    suspend fun vaiA(pagina: String, indirizzo: String) {
        val sessione = chiama("Target.attachToTarget", buildJsonObject { put("targetId", pagina); put("flatten", true) })
            .testo("sessionId") ?: throw IOException("Target.attachToTarget: nessuna sessione")
        try {
            chiama("Page.navigate", buildJsonObject { put("url", indirizzo) }, sessione)
        } finally {
            runCatching { chiama("Target.detachFromTarget", buildJsonObject { put("sessionId", sessione) }) }
        }
    }

    /** Chiede al browser di chiudersi; la risposta può non arrivare (il browser si chiude prima). */
    suspend fun chiudiBrowser() {
        runCatching { chiama("Browser.close", attesaMs = 3_000) }
    }

    override fun close() {
        presa.close(1000, null)
        chiuso()
        // I thread del client non sono daemon: senza questo la JVM resta viva circa un minuto dopo l'uso.
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    companion object {
        private val VUOTO = JsonObject(emptyMap())
        private const val ATTESA_MS = 10_000L
        /** WebView2 può presentare le sue schede come "webview". */
        private val TIPI_PAGINA = setOf("page", "webview")

        private fun JsonObject.testo(chiave: String) = runCatching { this[chiave]?.jsonPrimitive?.content }.getOrNull()

        /**
         * Collegamento al browser sulla porta [porta] di 127.0.0.1 (mai un altro indirizzo: il percorso viene dal file
         * DevToolsActivePort del profilo, la macchina la mettiamo noi).
         */
        suspend fun collega(porta: Int, percorso: String, client: OkHttpClient = OkHttpClient(), attesaMs: Long = ATTESA_MS): ClientDevTools {
            require(porta in 1..65535) { "porta DevTools non valida" }
            require(percorso.startsWith("/devtools/browser/") && percorso.none { it.isWhitespace() }) { "percorso DevTools non valido" }
            val c = ClientDevTools(client, "ws://127.0.0.1:$porta$percorso")
            val ok = runCatching { withTimeoutOrNull(attesaMs) { c.pronto.await() } }.getOrNull()
            if (ok == null) {
                c.close()
                throw IOException("il browser non accetta il collegamento DevTools")
            }
            return c
        }
    }
}
