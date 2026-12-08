package it.fonoteca.pc.accesso

import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Un browser installato sul PC per l'accesso. */
data class BrowserTrovato(val nome: String, val eseguibile: File)

/**
 * Edge, poi Chrome (Edge si può togliere nei paesi dell'Unione Europea): prima il registro "App Paths" (dell'utente,
 * poi della macchina), poi le cartelle dove si installano di solito. Null se non c'è nessuno dei due.
 */
fun trovaBrowser(
    registro: (String) -> String? = ::leggiAppPaths,
    ambiente: (String) -> String? = System::getenv,
    esiste: (File) -> Boolean = File::isFile,
): BrowserTrovato? {
    fun cerca(nome: String, exe: String, cartella: String): BrowserTrovato? {
        val note = listOf("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA").mapNotNull { v -> ambiente(v)?.let { File(it, "$cartella\\Application\\$exe") } }
        return (listOfNotNull(registro(exe)?.let(::File)) + note).firstOrNull(esiste)?.let { BrowserTrovato(nome, it) }
    }
    return cerca("Edge", "msedge.exe", "Microsoft\\Edge") ?: cerca("Chrome", "chrome.exe", "Google\\Chrome")
}

/** Il percorso di [exe] nella chiave "App Paths" del registro (prima dell'utente, poi della macchina), con `reg query`. */
fun leggiAppPaths(exe: String): String? = listOf("HKCU", "HKLM").firstNotNullOfOrNull { radice ->
    runCatching {
        val p = ProcessBuilder("reg", "query", "$radice\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths\\$exe", "/ve")
            .redirectErrorStream(true).start()
        val testo = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(5, TimeUnit.SECONDS) || p.exitValue() != 0) null else valoreReg(testo)
    }.getOrNull()
}

/** Il valore predefinito dall'uscita di `reg query ... /ve`, senza virgolette e con le variabili d'ambiente risolte. */
fun valoreReg(uscita: String, ambiente: (String) -> String? = System::getenv): String? {
    val riga = uscita.lines().firstOrNull { "REG_SZ" in it || "REG_EXPAND_SZ" in it } ?: return null
    val valore = riga.substringAfter("REG_EXPAND_SZ", riga.substringAfter("REG_SZ")).trim().trim('"')
    return Regex("%([^%]+)%").replace(valore) { m -> ambiente(m.groupValues[1]) ?: m.value }.takeIf { it.isNotEmpty() }
}

/** Il browser avviato, visto da chi lo controlla. */
interface ProcessoBrowser {
    val vivo: Boolean
    /** Aspetta al massimo [attesaMs] che esca da solo (dopo Browser.close), poi chiude a forza lui e i suoi processi. */
    fun chiudi(attesaMs: Long)
}

/** Un processo vero: ricorda i processi figli (schede, grafica) per chiuderli anche se il padre esce prima. */
class ProcessoDiSistema(private val processo: Process) : ProcessoBrowser {
    private val figli = mutableSetOf<ProcessHandle>()

    override val vivo: Boolean
        get() {
            if (processo.isAlive) synchronized(figli) { figli += processo.descendants().toList() }
            return processo.isAlive
        }

    override fun chiudi(attesaMs: Long) {
        synchronized(figli) { if (processo.isAlive) figli += processo.descendants().toList() }
        if (!processo.waitFor(attesaMs, TimeUnit.MILLISECONDS)) processo.destroyForcibly()
        synchronized(figli) { figli.filter { it.isAlive }.forEach { it.destroyForcibly() } }
        processo.waitFor(5, TimeUnit.SECONDS)
    }
}

/** L'avvio vero: l'uscita del browser non serve e si butta (così non riempie nessun canale). */
fun avviaProcesso(comando: List<String>): ProcessoBrowser =
    ProcessoDiSistema(ProcessBuilder(comando).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start())

/** `%LOCALAPPDATA%\Brotify\accesso`: i profili temporanei, fuori dalla cartella dei dati e mai nella copia. */
fun cartellaAccessi(): File =
    File(System.getenv("LOCALAPPDATA") ?: File(System.getProperty("user.home"), "AppData\\Local").path, "Brotify\\accesso")

/** Una cartella nuova e vuota `<cartella>\<n>` per il profilo di un accesso. */
fun nuovoProfilo(cartella: File): File {
    cartella.mkdirs()
    var n = 1
    while (true) {
        val f = File(cartella, n.toString())
        if (!f.exists() && f.mkdir()) return f
        n++
    }
}

/**
 * Cancella [cartella] con nuovi tentativi: i processi del browser chiudono i loro file qualche secondo dopo. Vero se
 * alla fine non c'è più.
 */
suspend fun cancellaConTentativi(cartella: File, tentativi: Int = 20, pausaMs: Long = 500): Boolean {
    repeat(tentativi) { i ->
        if (withContext(Dispatchers.IO) { cartella.deleteRecursively() } || !cartella.exists()) return true
        if (i < tentativi - 1) delay(pausaMs)
    }
    return !cartella.exists()
}

/** I profili rimasti da un accesso interrotto (Brotify chiuso a forza, PC spento): si cancellano all'avvio. */
suspend fun pulisciProfili(cartella: File) {
    cartella.listFiles()?.filter { it.isDirectory }?.forEach { cancellaConTentativi(it, tentativi = 2, pausaMs = 200) }
}

/**
 * La strada A dell'accesso: Edge (o Chrome) in una finestra a parte, con un profilo nuovo e vuoto in
 * `%LOCALAPPDATA%\Brotify\accesso\<n>` (mai il profilo normale di chi usa il PC) e la porta DevTools su 127.0.0.1
 * con numero scelto dal sistema (`--remote-debugging-port=0`, il numero vero nel file DevToolsActivePort). L'utente
 * accede a Google nella pagina vera, con la barra degli indirizzi; [attendiChiave] legge indirizzo e cookie con la
 * regola del telefono; alla fine il browser si chiude e il profilo si cancella, comunque sia andata (anche se chi
 * aspetta smette prima, come "Indietro" della pagina di accesso). [aperto] dice quale browser è partito.
 */
class BrowserDiAccesso(
    private val cartella: File = cartellaAccessi(),
    private val trova: () -> BrowserTrovato? = { trovaBrowser() },
    private val avvia: (List<String>) -> ProcessoBrowser = ::avviaProcesso,
    private val diario: (String) -> Unit = {},
    private val intervalloMs: Long = INTERVALLO_CONTROLLO_MS,
    private val tettoMs: Long = TETTO_ACCESSO_MS,
    private val attesaPortaMs: Long = 30_000,
    private val finoA: ((String) -> Boolean)? = null,
    private val aperto: (BrowserTrovato) -> Unit = {},
) {
    /** Il browser usato dall'ultimo [accedi] (per il resoconto). */
    @Volatile var browser: BrowserTrovato? = null
        private set

    suspend fun accedi(): EsitoAccesso {
        pulisciProfili(cartella)
        val trovato = withContext(Dispatchers.IO) { trova() } ?: return EsitoAccesso.NessunBrowser.also { diario("né Edge né Chrome sul PC") }
        browser = trovato
        val profilo = nuovoProfilo(cartella)
        var processo: ProcessoBrowser? = null
        var devtools: ClientDevTools? = null
        try {
            diario("apro l'accesso di Google con ${trovato.nome}")
            val avviato = try {
                withContext(NonCancellable + Dispatchers.IO) { avvia(comandoBrowser(trovato.eseguibile, profilo)) }
            } catch (e: IOException) {
                return EsitoAccesso.NonParte("${trovato.nome} non parte").also { diario(it.motivo) }
            }
            processo = avviato
            currentCoroutineContext().ensureActive()
            aperto(trovato)
            val vivo = { avviato.vivo }
            val (porta, percorso) = aspettaPorta(profilo, vivo, attesaPortaMs)
                ?: return EsitoAccesso.NonParte("${trovato.nome} non ha aperto la porta DevTools").also { diario(it.motivo) }
            devtools = try {
                ClientDevTools.collega(porta, percorso)
            } catch (e: IOException) {
                return EsitoAccesso.NonParte("${trovato.nome} non accetta il collegamento").also { diario(it.motivo) }
            }
            return attendiChiave(devtools, vivo, diario, intervalloMs, tettoMs, finoA)
        } finally {
            withContext(NonCancellable) {
                devtools?.chiudiBrowser()
                devtools?.close()
                processo?.let { p -> withContext(Dispatchers.IO) { p.chiudi(10_000) } }
                if (!cancellaConTentativi(profilo)) diario("profilo temporaneo non cancellato: si riprova al prossimo avvio")
            }
        }
    }

    companion object {
        /** Gli argomenti del browser: profilo a parte, porta DevTools scelta dal sistema, niente benvenuti, la pagina di Google. */
        fun comandoBrowser(eseguibile: File, profilo: File): List<String> = listOf(
            eseguibile.path,
            "--user-data-dir=${profilo.path}",
            "--remote-debugging-port=0",
            "--no-first-run",
            "--no-default-browser-check",
            AccountYtm.INDIRIZZO_ACCESSO,
        )
    }
}
