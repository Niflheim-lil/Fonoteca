package it.fonoteca.sorgenti

import kotlinx.coroutines.asContextElement
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.CoroutineContext

/** Chi ha la precedenza quando le richieste a YouTube sono tante: quello che chiedi tu, poi il lavoro in sottofondo. */
enum class Priorita { ALTA, BASSA }

/** YouTube ha chiesto di rallentare: fino a [finoA] non parte nessuna nuova richiesta (si fallisce subito). */
class YouTubeInPausa(val finoA: Long) : IOException("YouTube chiede una pausa: riprovo tra ${((finoA - System.currentTimeMillis()) / 1000).coerceAtLeast(1)} s")

/**
 * Il vigile di tutte le richieste a YouTube (piano del 26/11/2026, punto 1). Il 26/11 circa 2200 ricerche in 4 minuti
 * hanno fatto bloccare a YouTube tutta la rete di casa per più di 4 ore: da allora ogni richiesta dell'app a YouTube
 * (ricerca, Home, radio, importazione, apertura dei brani, scaricamenti) passa da qui.
 *
 * - **Ritmo comune:** un secchio di [capienza] gettoni che si riempie di uno ogni [intervalloMs]; ogni richiesta ne
 *   usa uno e, se il secchio è vuoto, aspetta il suo turno.
 * - **Precedenza:** il lavoro in sottofondo ([Priorita.BASSA]: Home, radio, importazione, scaricamenti) parte solo se
 *   restano più di [riservaAlta] gettoni, che sono tenuti per quello che chiedi tu (ricerca, brano da suonare).
 * - **Pausa comune** solo quando YouTube lo chiede davvero: risposta 429 o pagina "Sorry" di Google. Durante la pausa
 *   le nuove richieste falliscono subito con [YouTubeInPausa]; la pausa raddoppia se YouTube insiste (da 2 a 30 minuti)
 *   e si azzera alla prima risposta buona. Un 403 isolato (un brano non disponibile) non ferma gli altri.
 * - I flussi audio (googlevideo.com) e le copertine non passano dal vigile: non sono richieste "all'API".
 */
class Vigile(
    // Misurato il 26/11: aprire un brano costa 6-7 richieste (NewPipe + volume), una ricerca 1. Con 24 gettoni, uno
    // ogni 0,4 s (al massimo 150 al minuto, contro le 550 al minuto del blocco), un brano e il successivo partono
    // senza attese anche mentre la Home si aggiorna, perché 12 gettoni restano sempre a quello che chiedi tu.
    private val capienza: Int = 24,
    private val intervalloMs: Long = 400,
    private val riservaAlta: Int = 12,
    private val pausaInizialeMs: Long = 2 * 60_000L,
    private val pausaMassimaMs: Long = 30 * 60_000L,
    private val orologio: () -> Long = System::currentTimeMillis,
    private val dormi: (Long) -> Unit = { Thread.sleep(it) },
) : Interceptor {
    private val blocco = Object()
    private var gettoni = capienza.toDouble()
    private var ultimoRiempimento = orologio()
    private var pauseDiFila = 0

    /** Fino a quando YouTube è in pausa (0 = nessuna pausa). */
    @Volatile var pausaFinoA = 0L
        private set

    /** Richieste lasciate passare dall'avvio (per le prove e la diagnostica). */
    @Volatile var passate = 0
        private set

    val inPausa: Boolean get() = orologio() < pausaFinoA

    /** Solo nelle build di prova: una riga per ogni richiesta lasciata passare (per contarle sull'emulatore). */
    @Volatile var traccia: ((String) -> Unit)? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val richiesta = chain.request()
        if (!controllata(richiesta.url)) return chain.proceed(richiesta)
        val p = richiesta.tag(Priorita::class.java) ?: correnti.get() ?: Priorita.ALTA
        attendiTurno(p) { chain.call().isCanceled() }
        traccia?.invoke("${p.name} ${richiesta.url.host}${richiesta.url.encodedPath}")
        val risposta = chain.proceed(richiesta)
        when {
            risposta.code == 429 || eSorry(risposta) -> mettiInPausa()
            risposta.isSuccessful -> synchronized(blocco) { pauseDiFila = 0 }
        }
        return risposta
    }

    /** Aspetta un gettone (o fallisce subito se YouTube è in pausa). [annullata] interrompe l'attesa. */
    fun attendiTurno(p: Priorita, annullata: () -> Boolean = { false }) {
        while (true) {
            val attesa = synchronized(blocco) {
                val adesso = orologio()
                if (adesso < pausaFinoA) throw YouTubeInPausa(pausaFinoA)
                riempi(adesso)
                val minimo = if (p == Priorita.ALTA) 1.0 else riservaAlta + 1.0
                if (gettoni >= minimo) { gettoni -= 1; passate++; return }
                // Tempo per arrivare al minimo richiesto.
                ((minimo - gettoni) * intervalloMs).toLong().coerceAtLeast(1)
            }
            if (annullata()) throw IOException("Canceled")
            dormi(attesa.coerceAtMost(intervalloMs))
            if (annullata()) throw IOException("Canceled")
        }
    }

    /** YouTube ha chiesto di rallentare: pausa comune, più lunga se insiste. */
    fun mettiInPausa() = synchronized(blocco) {
        val durata = (pausaInizialeMs shl pauseDiFila.coerceAtMost(8)).coerceAtMost(pausaMassimaMs)
        pausaFinoA = maxOf(pausaFinoA, orologio() + durata)
        pauseDiFila++
    }

    private fun riempi(adesso: Long) {
        val trascorso = adesso - ultimoRiempimento
        if (trascorso <= 0) return
        gettoni = minOf(capienza.toDouble(), gettoni + trascorso.toDouble() / intervalloMs)
        ultimoRiempimento = adesso
    }

    companion object {
        /** La precedenza del lavoro in corso su questo filo (quella delle coroutine con [sottofondo]). */
        internal val correnti = ThreadLocal<Priorita?>()

        /** La precedenza da scrivere nelle richieste costruite qui (serve quando la richiesta parte su un altro filo). */
        fun prioritaCorrente(): Priorita = correnti.get() ?: Priorita.ALTA

        /** Contesto delle coroutine per il lavoro in sottofondo: `withContext(Vigile.sottofondo()) { ... }`. */
        fun sottofondo(): CoroutineContext = correnti.asContextElement(Priorita.BASSA)

        /** Le richieste "all'API" di YouTube: pagine e youtubei; non i flussi audio né le immagini. */
        fun controllata(url: HttpUrl): Boolean {
            val h = url.host
            return h == "youtube.com" || h.endsWith(".youtube.com") || h == "youtubei.googleapis.com" ||
                (h.endsWith("google.com") && url.encodedPath.startsWith("/sorry"))
        }

        /** La pagina "Sorry..." di Google (traffico insolito): così YouTube ha bloccato la rete di casa il 26/11. */
        fun eSorry(r: Response): Boolean {
            if (r.request.url.encodedPath.startsWith("/sorry")) return true
            if (r.isSuccessful) return false
            val tipo = r.header("Content-Type").orEmpty()
            if (!tipo.contains("html", ignoreCase = true)) return false
            val inizio = runCatching { r.peekBody(16_384).string() }.getOrDefault("")
            return eTestoSorry(inizio)
        }

        fun eTestoSorry(html: String): Boolean =
            html.contains("<title>Sorry", ignoreCase = true) || html.contains("unusual traffic", ignoreCase = true) ||
                html.contains("/sorry/index", ignoreCase = true)

        /** Vero se l'errore viene da un rifiuto di YouTube (pausa, 429, pagina Sorry), cercando anche nelle cause. */
        fun eRifiuto(e: Throwable): Boolean = generateSequence(e) { it.cause }.any { c ->
            c is YouTubeInPausa || c.message?.let { m -> "risposto 429" in m || "Troppe richieste" in m } == true
        }
    }
}
