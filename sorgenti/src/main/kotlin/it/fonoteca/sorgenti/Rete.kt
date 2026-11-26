package it.fonoteca.sorgenti

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object Rete {
    const val USER_AGENT_BROWSER =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    /** Il vigile di tutte le richieste a YouTube (ritmo comune, precedenza, pausa se YouTube la chiede). */
    val vigile = Vigile()

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(vigile)
        .build()

    @Volatile private var inizializzato = false

    /** Da chiamare una volta all'avvio: prepara NewPipe Extractor con il nostro client HTTP. */
    @Synchronized
    fun inizializza(lingua: String = "it", paese: String = "IT") {
        if (inizializzato) return
        NewPipe.init(ScaricatoreNewPipe(client), Localization(lingua, paese), ContentCountry(paese))
        inizializzato = true
    }
}

/** Ponte tra NewPipe Extractor e OkHttp. */
internal class ScaricatoreNewPipe(private val client: OkHttpClient) : Downloader() {
    override fun execute(request: org.schabi.newpipe.extractor.downloader.Request): Response {
        val dati = request.dataToSend()
        val corpo = dati?.toRequestBody()
            ?: if (request.httpMethod() == "POST") ByteArray(0).toRequestBody() else null
        val builder = Request.Builder()
            .url(request.url())
            .method(request.httpMethod(), corpo)
            .header("User-Agent", Rete.USER_AGENT_BROWSER)
            .tag(Priorita::class.java, Vigile.prioritaCorrente())
        request.headers().forEach { (nome, valori) ->
            builder.removeHeader(nome)
            valori.forEach { builder.addHeader(nome, it) }
        }
        client.newCall(builder.build()).execute().use { risposta ->
            if (risposta.code == 429) throw ReCaptchaException("Troppe richieste", request.url())
            return Response(
                risposta.code,
                risposta.message,
                risposta.headers.toMultimap(),
                risposta.body.string(),
                risposta.request.url.toString(),
            )
        }
    }
}

/**
 * Una chiamata che si annulla davvero: se la coroutine viene annullata (es. si è scritto altro nella ricerca), la
 * richiesta HTTP si interrompe, anche se sta ancora aspettando il suo turno dal vigile.
 */
suspend fun Call.attendi(): okhttp3.Response = suspendCancellableCoroutine { c ->
    c.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (c.isActive) c.resumeWithException(e) }
        override fun onResponse(call: Call, response: okhttp3.Response) {
            if (c.isActive) c.resume(response) else response.close()
        }
    })
}
