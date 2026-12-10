package it.fonoteca.pc.accesso

import it.fonoteca.account.ControlloAccessoYtm
import it.fonoteca.account.tappaAccesso
import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    /** Il processo o almeno uno dei suoi processi figli (schede, grafica) è ancora acceso. */
    val conFigli: Boolean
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

    override val conFigli: Boolean
        get() = vivo || synchronized(figli) { figli.any { it.isAlive } }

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
 * Il profilo [profilo] è ancora in uso da un browser: Edge e Chrome tengono aperto il file `lockfile` del profilo, senza
 * condivisione, finché il browser con quel profilo è acceso, anche se fosse un altro processo (il browser che passa la
 * mano o che resta in sottofondo), e Windows lo cancella quando lo chiudono. Un file rimasto da un browser chiuso a
 * forza si cancella qui e non conta.
 */
fun profiloInUso(profilo: File): Boolean {
    val blocco = File(profilo, "lockfile")
    return blocco.exists() && !blocco.delete()
}

/** Nella cronologia e nelle sessioni salvate gli indirizzi stanno in chiaro: qui la parte che serve del rifiuto. */
private val RIFIUTO_SALVATO = Regex("""accounts\.google\.com((?:/[A-Za-z0-9_.-]+)*?/signin/rejected)""")

/**
 * La pagina di rifiuto di Google ([paginaRifiuto]) vista nel [profilo] dopo la chiusura del browser: si cerca nella
 * cronologia (`Default\History`) e nelle sessioni salvate (`Default\Sessions`), dove Edge e Chrome scrivono gli
 * indirizzi in chiaro. La tappa del diario ("accounts.google.com/v3/signin/rejected") o null. Si legge solo il testo
 * degli indirizzi, mai i cookie (stanno in un altro file, cifrati).
 */
fun rifiutoNelProfilo(profilo: File): String? {
    val predefinito = File(profilo, "Default")
    val file = listOf(File(predefinito, "History")) + File(predefinito, "Sessions").listFiles().orEmpty().sortedBy { it.name }
    return file.filter { it.isFile }.firstNotNullOfOrNull { f ->
        val testo = runCatching { String(f.readBytes(), Charsets.ISO_8859_1) }.getOrNull() ?: return@firstNotNullOfOrNull null
        RIFIUTO_SALVATO.find(testo)?.let { "accounts.google.com${it.groupValues[1]}" }
    }
}

/** I cookie che Google mette solo ad accesso fatto (la pagina di accesso da sola mette NID e altri, non questi). */
private val COOKIE_ACCESSO_GOOGLE = setOf("SID", "SAPISID", "__Secure-1PSID", "__Secure-3PSID", "__Secure-1PAPISID", "__Secure-3PAPISID")

/** Un cookie di accesso fatto a Google (google.com o un suo sottodominio): l'utente è entrato nel suo account. */
private fun cookieDiGoogle(c: CookieDevTools): Boolean = c.nome in COOKIE_ACCESSO_GOOGLE &&
    c.dominio.lowercase().trimStart('.').let { it == "google.com" || it.endsWith(".google.com") }

/**
 * Chiude a forza ogni msedge.exe o chrome.exe che usa [profilo] (nella riga di comando): il browser rimasto acceso in
 * sottofondo dopo la chiusura della finestra, che non discende dal processo avviato da Brotify. Solo quel profilo.
 */
fun chiudiProcessiDelProfilo(profilo: File) {
    val percorso = profilo.path.replace("'", "''")
    val comando = "Get-CimInstance Win32_Process | Where-Object { \$_.Name -in 'msedge.exe','chrome.exe' -and " +
        "\$_.CommandLine -and \$_.CommandLine.Contains('$percorso') } | ForEach-Object { Stop-Process -Id \$_.ProcessId -Force -ErrorAction SilentlyContinue }"
    runCatching {
        val p = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", comando)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        if (!p.waitFor(20, TimeUnit.SECONDS)) p.destroyForcibly()
    }
}

/**
 * Com'è finito l'accesso a browser chiuso, dai [cookie] e dalle [pagine] riletti nel profilo: la chiave con la regola
 * di sempre ([rigaCookie] per [host], come `CookieManager.getCookie` del telefono, e [valida], cioè SAPISID come vuole
 * [AccountYtm.valido]); senza chiave, il rifiuto di Google ([rifiuto] dalla cronologia o una scheda sulla sua pagina);
 * nessun cookie di Google vuol dire che l'utente ha chiuso prima di accedere; altrimenti Google non ha dato la chiave
 * a questo browser, e si prova la finestra di Brotify.
 */
fun esitoDopoLaChiusura(
    cookie: List<CookieDevTools>,
    pagine: List<PaginaAperta>,
    rifiuto: Boolean,
    host: String = HOST_MUSIC,
    valida: (String?) -> Boolean = AccountYtm::valido,
): EsitoAccesso {
    val riga = rigaCookie(cookie, host)
    return when {
        valida(riga) -> EsitoAccesso.ChiaveArrivata(riga!!)
        rifiuto || pagine.any { paginaRifiuto(it.url) } -> EsitoAccesso.Rifiutato(pagina = true)
        cookie.none(::cookieDiGoogle) -> EsitoAccesso.FinestraChiusa
        else -> EsitoAccesso.Rifiutato(pagina = false)
    }
}

/**
 * La strada A dell'accesso, a due tempi (ACC, dalle prove di Claudio del 10/12: con la porta DevTools accesa durante
 * l'accesso Google ha rifiutato Edge come "non sicuro"). Primo tempo: Edge (o Chrome) parte come un browser normale,
 * SENZA porta DevTools né altri argomenti di automazione, con un profilo nuovo e vuoto in
 * `%LOCALAPPDATA%\Brotify\accesso\<n>` (mai il profilo normale di chi usa il PC) e la pagina di accesso di Google;
 * l'utente accede e chiude la finestra quando vede YouTube Music. Brotify aspetta che il browser, i suoi processi figli
 * e chiunque tenga ancora il profilo ([profiloInUso]) siano usciti; tetto di [tettoMs]. Secondo tempo, invisibile: lo
 * stesso profilo riaperto senza finestra (`--headless=new`) con la porta DevTools su 127.0.0.1 e una pagina vuota, la
 * lettura di schede e cookie e [esitoDopoLaChiusura]. Alla fine il browser si chiude e il profilo si cancella, comunque
 * sia andata (anche se chi aspetta smette prima, come "Annulla" o "Indietro" della pagina di accesso). [aperto] dice
 * quale browser è partito, [chiuso] che la finestra si è chiusa e si legge la chiave. Nel diario le tappe, mai cookie.
 * [comandoAccesso], [host] e [valida] cambiano solo nella prova vera del meccanismo, che non va da Google.
 */
class BrowserDiAccesso(
    private val cartella: File = cartellaAccessi(),
    private val trova: () -> BrowserTrovato? = { trovaBrowser() },
    private val avvia: (List<String>) -> ProcessoBrowser = ::avviaProcesso,
    private val diario: (String) -> Unit = {},
    private val intervalloMs: Long = INTERVALLO_CONTROLLO_MS,
    private val tettoMs: Long = TETTO_ACCESSO_MS,
    private val attesaPortaMs: Long = 30_000,
    private val aperto: (BrowserTrovato) -> Unit = {},
    private val chiuso: (BrowserTrovato) -> Unit = {},
    private val comandoAccesso: (File, File) -> List<String> = { eseguibile, profilo -> Companion.comandoAccesso(eseguibile, profilo) },
    private val host: String = HOST_MUSIC,
    private val valida: (String?) -> Boolean = AccountYtm::valido,
    private val graziaMs: Long = GRAZIA_PROFILO_MS,
    private val chiudiChiUsa: (File) -> Unit = ::chiudiProcessiDelProfilo,
    private val tettoLetturaMs: Long = TETTO_LETTURA_MS,
) {
    /** Il browser usato dall'ultimo [accedi] (per il resoconto). */
    @Volatile var browser: BrowserTrovato? = null
        private set

    suspend fun accedi(): EsitoAccesso {
        pulisciProfili(cartella)
        val trovato = withContext(Dispatchers.IO) { trova() } ?: return EsitoAccesso.NessunBrowser.also { diario("né Edge né Chrome sul PC") }
        browser = trovato
        val profilo = nuovoProfilo(cartella)
        try {
            val primo = primoTempo(trovato, profilo)
            if (primo != null && primo != EsitoAccesso.TempoScaduto) return primo
            chiuso(trovato)
            val esito = withTimeoutOrNull(tettoLetturaMs) { secondoTempo(trovato, profilo) }
                ?: EsitoAccesso.LetturaFerma.also {
                    diario("${trovato.nome} non dà la chiave entro ${tettoLetturaMs / 1000} secondi")
                    // Il browser senza finestra della lettura non deve restare acceso con il profilo.
                    withContext(NonCancellable + Dispatchers.IO) { chiudiChiUsa(profilo) }
                }
            // Tempo scaduto: la chiave poteva essere già sul disco (Edge scrive i cookie ogni 30 s circa); se non c'è,
            // resta il tempo scaduto di sempre.
            return if (primo == EsitoAccesso.TempoScaduto && esito !is EsitoAccesso.ChiaveArrivata) primo else esito
        } finally {
            withContext(NonCancellable) {
                if (!cancellaConTentativi(profilo)) diario("profilo temporaneo non cancellato: si riprova al prossimo avvio")
            }
        }
    }

    /**
     * Il browser normale per l'accesso, fino a quando l'utente lo chiude: null se chiuso, [EsitoAccesso.TempoScaduto]
     * al tetto (il browser si chiude e si prova lo stesso a leggere la chiave), un altro esito se finisce qui.
     */
    private suspend fun primoTempo(trovato: BrowserTrovato, profilo: File): EsitoAccesso? {
        diario("apro l'accesso di Google con ${trovato.nome}")
        val processo = try {
            withContext(NonCancellable + Dispatchers.IO) { avvia(comandoAccesso(trovato.eseguibile, profilo)) }
        } catch (e: IOException) {
            return EsitoAccesso.NonParte("${trovato.nome} non parte").also { diario(it.motivo) }
        }
        var chiusoAMano = false
        try {
            currentCoroutineContext().ensureActive()
            aperto(trovato)
            val uscito = withTimeoutOrNull(tettoMs) {
                while (withContext(Dispatchers.IO) { processo.conFigli }) delay(intervalloMs)
                // Il browser avviato è uscito. Se un altro processo tiene ancora il profilo (Edge rimasto acceso in
                // sottofondo) ha [graziaMs] per uscire, poi si chiude a forza: mai dieci minuti di attesa per niente.
                val libero = withTimeoutOrNull(graziaMs) {
                    while (withContext(Dispatchers.IO) { profiloInUso(profilo) }) delay(intervalloMs)
                }
                if (libero == null) {
                    diario("${trovato.nome} è rimasto acceso in sottofondo: lo chiudo")
                    withContext(NonCancellable + Dispatchers.IO) { chiudiChiUsa(profilo) }
                }
            }
            if (uscito == null) return EsitoAccesso.TempoScaduto.also { diario("tempo scaduto: chiudo ${trovato.nome} e provo a leggere la chiave") }
            chiusoAMano = true
            diario("finestra di ${trovato.nome} chiusa")
            return null
        } finally {
            // Annulla, Indietro o il tetto: la finestra si chiude a forza, con chi tiene ancora il profilo (dopo la
            // chiusura a mano non c'è più niente).
            withContext(NonCancellable + Dispatchers.IO) {
                processo.chiudi(0)
                if (!chiusoAMano) {
                    chiudiChiUsa(profilo)
                    // Il lockfile si libera qualche istante dopo la chiusura a forza: il secondo tempo deve trovarlo libero.
                    repeat(25) { if (profiloInUso(profilo)) Thread.sleep(200) }
                }
            }
        }
    }

    /** Lo stesso profilo riaperto senza finestra, con la porta DevTools, solo per leggere schede e cookie. */
    private suspend fun secondoTempo(trovato: BrowserTrovato, profilo: File): EsitoAccesso {
        diario("leggo la chiave")
        val rifiuto = withContext(Dispatchers.IO) { rifiutoNelProfilo(profilo) }
        val processo = try {
            withContext(NonCancellable + Dispatchers.IO) { avvia(comandoLettura(trovato.eseguibile, profilo)) }
        } catch (e: IOException) {
            return EsitoAccesso.NonParte("${trovato.nome} non riparte per leggere la chiave").also { diario(it.motivo) }
        }
        var devtools: ClientDevTools? = null
        try {
            val (porta, percorso) = aspettaPorta(profilo, { processo.vivo }, attesaPortaMs)
                ?: return EsitoAccesso.NonParte("${trovato.nome} non ha aperto la porta DevTools").also { diario(it.motivo) }
            val collegato = try {
                ClientDevTools.collega(porta, percorso)
            } catch (e: IOException) {
                return EsitoAccesso.NonParte("${trovato.nome} non accetta il collegamento").also { diario(it.motivo) }
            }
            devtools = collegato
            val (cookie, pagine) = try {
                collegato.cookie() to collegato.pagine()
            } catch (e: IOException) {
                return EsitoAccesso.NonParte("${trovato.nome} non dà la chiave (${e.message})").also { diario(it.motivo) }
            }
            val esito = esitoDopoLaChiusura(cookie, pagine, rifiuto != null, host, valida)
            when (esito) {
                is EsitoAccesso.ChiaveArrivata -> ControlloAccessoYtm.Mossa.COLLEGA.tappa?.let(diario)
                is EsitoAccesso.Rifiutato -> if (esito.pagina) {
                    (rifiuto ?: pagine.firstOrNull { paginaRifiuto(it.url) }?.let { tappaAccesso(it.url) })?.let(diario)
                    diario("Google ha rifiutato l'accesso in ${trovato.nome}")
                } else {
                    diario("nessuna chiave di YouTube Music in ${trovato.nome}")
                }
                else -> {}
            }
            return esito
        } finally {
            withContext(NonCancellable) {
                devtools?.chiudiBrowser()
                devtools?.close()
                withContext(Dispatchers.IO) { processo.chiudi(10_000) }
            }
        }
    }

    companion object {
        /**
         * Il primo tempo: il browser come lo aprirebbe l'utente, con il profilo a parte, niente benvenuti e la pagina
         * di accesso di Google ([pagina]). Nessuna porta DevTools e nessun altro argomento di automazione.
         */
        fun comandoAccesso(eseguibile: File, profilo: File, pagina: String = AccountYtm.INDIRIZZO_ACCESSO): List<String> = listOf(
            eseguibile.path,
            "--user-data-dir=${profilo.path}",
            "--no-first-run",
            "--no-default-browser-check",
            pagina,
        )

        /** Il secondo tempo: lo stesso profilo senza finestra, porta DevTools scelta dal sistema (su 127.0.0.1), pagina vuota. */
        fun comandoLettura(eseguibile: File, profilo: File): List<String> = listOf(
            eseguibile.path,
            "--user-data-dir=${profilo.path}",
            "--headless=new",
            "--remote-debugging-port=0",
            "--no-first-run",
            "--no-default-browser-check",
            "about:blank",
        )
    }
}
