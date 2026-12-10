package it.fonoteca.pc.accesso

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

/** Un cookie del finto browser. */
class CookieFinto(
    val nome: String,
    val valore: String,
    val dominio: String = ".youtube.com",
    val percorso: String = "/",
    val scadenza: Double = -1.0,
    val httpOnly: Boolean = false,
)

/** Un momento del finto browser: la scheda aperta (null = finestra chiusa, nessuna scheda) e i cookie che ha. */
class Passo(val url: String?, val cookie: List<CookieFinto> = emptyList())

/**
 * Un finto browser con il protocollo DevTools su 127.0.0.1 (il WebSocket di MockWebServer): a ogni Target.getTargets
 * passa al passo dopo (l'ultimo resta), Storage.getCookies dà i cookie del passo, Page.navigate si annota, Browser.close
 * chiude il collegamento. Registra i comandi ricevuti.
 */
class FintoDevTools(private val passi: List<Passo>) : AutoCloseable {
    private val server = MockWebServer()
    val metodi = CopyOnWriteArrayList<String>()
    val navigazioni = CopyOnWriteArrayList<String>()
    @Volatile private var indice = -1
    val porta: Int

    init {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) = rispondi(webSocket, Json.parseToJsonElement(text).jsonObject)
        }).build())
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        porta = server.port
    }

    private fun rispondi(ws: WebSocket, m: JsonObject) {
        val metodo = m["method"]!!.jsonPrimitive.content
        metodi += metodo
        val risultato = when (metodo) {
            "Target.getTargets" -> {
                indice = minOf(indice + 1, passi.lastIndex)
                buildJsonObject {
                    putJsonArray("targetInfos") {
                        // Un lavoratore in sottofondo: non è una scheda e non conta.
                        addJsonObject { put("targetId", "SW"); put("type", "service_worker"); put("url", "https://www.youtube.com/sw.js") }
                        passi[indice].url?.let { u -> addJsonObject { put("targetId", "T1"); put("type", "page"); put("url", u) } }
                    }
                }
            }
            "Storage.getCookies" -> buildJsonObject {
                putJsonArray("cookies") {
                    passi[maxOf(indice, 0)].cookie.forEach { c ->
                        addJsonObject {
                            put("name", c.nome); put("value", c.valore); put("domain", c.dominio); put("path", c.percorso)
                            put("expires", c.scadenza); put("httpOnly", c.httpOnly); put("secure", true); put("session", c.scadenza <= 0)
                        }
                    }
                }
            }
            "Target.attachToTarget" -> buildJsonObject { put("sessionId", "S1") }
            "Page.navigate" -> {
                navigazioni += m["params"]!!.jsonObject["url"]!!.jsonPrimitive.content
                buildJsonObject { put("frameId", "F1") }
            }
            else -> JsonObject(emptyMap())
        }
        ws.send(buildJsonObject { put("id", m["id"]!!.jsonPrimitive.int); put("result", risultato) }.toString())
        if (metodo == "Browser.close") ws.close(1000, null)
    }

    /**
     * Un avvio finto della strada A a due tempi: senza porta DevTools (il primo tempo, l'accesso) dà [processo], che
     * l'utente finto chiude da sé, e se c'è scrive [cronologia] nella cronologia del profilo; con la porta (il secondo
     * tempo, la lettura) scrive DevToolsActivePort nel profilo come fa il browser e dà [lettura].
     */
    fun avvio(processo: ProcessoFinto, lettura: ProcessoFinto = ProcessoFinto(), cronologia: String? = null): (List<String>) -> ProcessoBrowser = { comando ->
        val profilo = File(comando.first { it.startsWith("--user-data-dir=") }.substringAfter('='))
        if (comando.any { it.startsWith("--remote-debugging-port") }) {
            File(profilo, "DevToolsActivePort").writeText("$porta\n/devtools/browser/finto-1\n")
            lettura.comando = comando
            lettura
        } else {
            cronologia?.let { File(profilo, "Default").apply { mkdirs() }.resolve("History").writeText(it, Charsets.ISO_8859_1) }
            processo.comando = comando
            processo
        }
    }

    override fun close() = server.close()
}

/**
 * Il processo finto del browser: vivo finché non lo si chiude (o finché la prova non lo fa morire). Con [chiusoDopo]
 * l'utente finto chiude la finestra da sé dopo tanti controlli di Brotify.
 */
class ProcessoFinto(@Volatile var vivoFinto: Boolean = true, private val chiusoDopo: Int? = null) : ProcessoBrowser {
    @Volatile var comando: List<String> = emptyList()
    @Volatile var chiuso = false
    private var controlli = 0
    override val vivo: Boolean get() = vivoFinto && !chiuso
    override val conFigli: Boolean
        get() {
            if (chiusoDopo != null && ++controlli > chiusoDopo) vivoFinto = false
            return vivo
        }
    override fun chiudi(attesaMs: Long) { chiuso = true }
}
