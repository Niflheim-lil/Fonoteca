package it.fonoteca.pc.accesso

import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Prova di accesso a YouTube Music sul PC (fase 3, X1), per Claudio: prima la strada A (Edge o Chrome in una finestra
 * a parte), poi la strada B (finestra WebView2 di SWT, in un processo a parte). Dalla X3 le due strade sono quelle del
 * programma ([BrowserDiAccesso], [accediConFinestraB]). Serve a sapere se Google accetta
 * l'accesso così, prima di costruire la pagina vera. Non salva niente: a schermo e in prova-accesso.txt solo se la
 * chiave è arrivata, i nomi dei cookie (mai i valori), i tempi, le tappe (host e percorso, come il diario del
 * telefono) e il nome dell'account letto con una richiesta a YouTube Music.
 *
 * Argomenti: la cartella del resoconto (predefinita quella corrente); `--solo-a`, `--solo-b`; `--fino-a-google` per le
 * prove degli agenti (solo la strada B, che si ferma alla pagina di Google, nessun accesso).
 */
fun main(args: Array<String>) {
    val cartella = File(args.firstOrNull { !it.startsWith("--") } ?: ".").absoluteFile.normalize()
    val finoA: ((String) -> Boolean)? = if ("--fino-a-google" in args) ::paginaGoogle else null
    val resoconto = Resoconto(File(cartella, "prova-accesso.txt"))
    resoconto.riga("Prova di accesso a YouTube Music sul PC, ${LocalDateTime.now().format(ORA)}")
    resoconto.riga("(niente viene salvato: qui solo i nomi dei cookie, mai i valori)")
    runBlocking {
        // Dall'ACC la strada A non guarda la pagina mentre si accede: non si ferma da sola a Google, e le prove degli
        // agenti (--fino-a-google) fanno solo la B.
        if ("--solo-b" !in args && finoA == null) {
            resoconto.riga("")
            resoconto.riga("PROVA A: accedi a Google nella finestra di Edge (o Chrome) che si apre adesso; quando vedi YouTube Music, chiudi la finestra.")
            val tappe = mutableListOf<String>()
            val browser = BrowserDiAccesso(diario = { tappe += it; println("  . $it") })
            val inizio = System.nanoTime()
            val esito = browser.accedi()
            val secondi = (System.nanoTime() - inizio) / 1_000_000_000
            resoconto.righe(resocontoProva("A", browser.browser?.nome ?: "nessuno", esito, secondi, tappe, nomeSeServe(esito, finoA)))
        }
        if ("--solo-a" !in args) {
            if ("--solo-b" !in args && finoA == null) {
                println()
                println("Premi Invio per la PROVA B (finestra WebView2)...")
                readlnOrNull()
            }
            resoconto.riga("")
            resoconto.riga("PROVA B: accedi a Google nella finestra che si apre adesso (motore di Edge dentro Windows).")
            val tappe = mutableListOf<String>()
            val inizio = System.nanoTime()
            val esito = accediConFinestraB(diario = { tappe += it; println("  . $it") }, finoAGoogle = finoA != null)
            val secondi = (System.nanoTime() - inizio) / 1_000_000_000
            resoconto.righe(resocontoProva("B", "WebView2", esito, secondi, tappe, nomeSeServe(esito, finoA)))
        }
    }
    resoconto.riga("")
    resoconto.riga("Richieste a YouTube in questa prova: ${Rete.vigile.passate}")
    resoconto.riga("Fine. Il resoconto è in ${resoconto.file.path}")
}

private val ORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")

/** Scrive a schermo e nel file del resoconto. Solo testo già ripulito: mai cookie, mai intestazioni. */
class Resoconto(val file: File) {
    init { file.parentFile?.mkdirs(); file.writeText("") }
    fun riga(testo: String) { println(testo); file.appendText(testo + System.lineSeparator(), Charsets.UTF_8) }
    fun righe(testi: List<String>) = testi.forEach(::riga)
}

/** Il nome dell'account solo se la chiave è arrivata (e mai nelle prove degli agenti, che non accedono). */
private fun nomeSeServe(esito: EsitoAccesso, finoA: ((String) -> Boolean)?): String? =
    if (esito is EsitoAccesso.ChiaveArrivata && finoA == null) nomeAccount(esito.cookie) else null

/**
 * Il nome dell'account con una sola richiesta a YouTube Music (account/account_menu), con i cookie appena arrivati
 * tenuti solo in memoria per la durata della richiesta.
 */
fun nomeAccount(cookie: String): String = try {
    AccountYtm.cookie = { cookie }
    YouTubeMusic().nomeAccount() ?: "nome non letto (YouTube Music non lo ha dato)"
} catch (e: Exception) {
    "nome non letto: ${e.message}"
} finally {
    AccountYtm.cookie = null
}

/** Le righe del resoconto di una strada: niente valori di cookie, solo nomi, tempi, tappe e nome dell'account. */
fun resocontoProva(strada: String, browser: String, esito: EsitoAccesso, secondi: Long, tappe: List<String>, nome: String?): List<String> {
    val chiave = esito is EsitoAccesso.ChiaveArrivata
    val come = when (esito) {
        is EsitoAccesso.ChiaveArrivata -> "chiave arrivata"
        EsitoAccesso.FinestraChiusa -> "finestra chiusa prima della chiave"
        EsitoAccesso.TempoScaduto -> "dieci minuti senza chiave"
        EsitoAccesso.LetturaFerma -> "browser chiuso, ma la lettura della chiave non finisce"
        EsitoAccesso.FermoSuYouTube -> "YouTube aperto ma senza chiave, anche dopo il ripasso"
        is EsitoAccesso.Rifiutato -> if (esito.pagina) "Google ha rifiutato l'accesso" else "browser chiuso con i cookie di Google ma senza chiave"
        EsitoAccesso.NessunBrowser -> "né Edge né Chrome sul PC"
        is EsitoAccesso.NonParte -> "non parte: ${esito.motivo}"
        is EsitoAccesso.PaginaRaggiunta -> "fermata alla pagina ${esito.tappa} (prova senza accesso)"
    }
    return buildList {
        add("Strada $strada ($browser)")
        add("  chiave arrivata: ${if (chiave) "sì" else "no"} ($come)")
        add("  tempo: $secondi s")
        if (esito is EsitoAccesso.ChiaveArrivata) add("  cookie ricevuti (solo i nomi): ${esito.nomi.joinToString(", ")}")
        nome?.let { add("  account: $it") }
        add("  tappe: ${tappe.joinToString(" | ").ifEmpty { "nessuna" }}")
    }
}
