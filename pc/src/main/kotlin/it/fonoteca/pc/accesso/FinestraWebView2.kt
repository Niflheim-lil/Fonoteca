package it.fonoteca.pc.accesso

import it.fonoteca.Marchio
import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.eclipse.swt.SWT
import org.eclipse.swt.SWTError
import org.eclipse.swt.browser.Browser
import org.eclipse.swt.layout.FillLayout
import org.eclipse.swt.widgets.Display
import org.eclipse.swt.widgets.Shell
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.PrintStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** L'argomento di Brotify (Main.kt) che apre soltanto la finestra di accesso: il processo a parte della strada B. */
const val ARGOMENTO_FINESTRA_ACCESSO = "--finestra-accesso"

/** Solo per le prove degli agenti: la finestra si ferma alla pagina di Google, nessun accesso. */
const val FINO_A_GOOGLE = "--fino-a-google"

private const val CLASSE_MAIN = "it.fonoteca.pc.MainKt"

/**
 * Il comando del processo della finestra B: lo stesso programma che gira adesso ([eseguibile]), con
 * [ARGOMENTO_FINESTRA_ACCESSO]. Nel pacchetto per Windows è Brotify.exe, che passa gli argomenti a Main: il Java ridotto
 * del pacchetto non ha java.exe (jlink toglie i comandi), e Brotify.exe basta. Con java.exe (installDist, le anteprime,
 * ProvaAccesso, le prove) si rilancia Java con lo stesso percorso delle [classi] e la classe di Main.
 */
fun comandoFinestraB(
    profilo: File,
    finoAGoogle: Boolean = false,
    eseguibile: String = ProcessHandle.current().info().command().orElse("java"),
    classi: String = System.getProperty("java.class.path").orEmpty(),
): List<String> {
    val java = File(eseguibile).name.lowercase() in setOf("java", "java.exe", "javaw.exe")
    return listOf(eseguibile) + (if (java) listOf("-cp", classi, CLASSE_MAIN) else emptyList()) +
        listOf(ARGOMENTO_FINESTRA_ACCESSO, profilo.path) + listOfNotNull(FINO_A_GOOGLE.takeIf { finoAGoogle })
}

/**
 * La strada B dell'accesso: la finestra di accesso di Brotify (WebView2 di Windows con SWT) in un processo a parte,
 * perché SWT e la finestra di Brotify hanno due cicli di messaggi di Windows. La porta DevTools si accende solo per quel
 * processo con la variabile WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS; il processo legge la chiave come la strada A e la
 * consegna sul suo canale di uscita ([CanaleB]), mai su disco. [aperta] appena il processo è partito. Alla fine, comunque
 * sia andata (anche se chi aspetta smette prima: "Indietro" della pagina), il processo si chiude e il profilo si
 * cancella. Tetto: quello della strada A più un minuto.
 */
suspend fun accediConFinestraB(
    diario: (String) -> Unit,
    aperta: () -> Unit = {},
    cartella: File = cartellaAccessi(),
    finoAGoogle: Boolean = false,
    comando: (File) -> List<String> = { comandoFinestraB(it, finoAGoogle) },
    tettoMs: Long = TETTO_ACCESSO_MS + 60_000,
): EsitoAccesso {
    pulisciProfili(cartella)
    val profilo = nuovoProfilo(cartella)
    val avvio = ProcessBuilder(comando(profilo)).redirectError(ProcessBuilder.Redirect.DISCARD)
    avvio.environment()["WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS"] = "--remote-debugging-port=0"
    // L'avvio non si interrompe a metà: un processo nato senza padrone resterebbe aperto (il finally sotto lo chiude).
    val processo = try {
        withContext(NonCancellable + Dispatchers.IO) { avvio.start() }
    } catch (e: IOException) {
        cancellaConTentativi(profilo)
        return EsitoAccesso.NonParte("la finestra di accesso non parte").also { diario(it.motivo) }
    }
    val sistema = ProcessoDiSistema(processo)
    try {
        currentCoroutineContext().ensureActive()
        aperta()
        return coroutineScope {
            val scaduto = AtomicBoolean(false)
            val letto = AtomicBoolean(false)
            // La lettura del canale è bloccante e non si interrompe: allo scadere del tetto, o se chi aspetta smette, la
            // guardia chiude il processo e il canale finisce.
            val guardia = launch {
                try {
                    delay(tettoMs)
                    scaduto.set(true)
                } finally {
                    if (!letto.get()) withContext(NonCancellable + Dispatchers.IO) { sistema.chiudi(0) }
                }
            }
            val esito = withContext(Dispatchers.IO) {
                processo.inputStream.bufferedReader(Charsets.UTF_8).useLines { CanaleB.leggi(it, diario) }
            }
            letto.set(true)
            guardia.cancel()
            if (scaduto.get()) EsitoAccesso.TempoScaduto else esito
        }
    } finally {
        withContext(NonCancellable + Dispatchers.IO) {
            sistema.chiudi(10_000)
            if (!cancellaConTentativi(profilo)) diario("profilo temporaneo non cancellato: si riprova al prossimo avvio")
        }
    }
}

/**
 * Il processo della strada B (Main lo apre con [ARGOMENTO_FINESTRA_ACCESSO]): una finestra SWT con il browser Edge di
 * Windows (WebView2, `SWT.EDGE`: senza WebView2 si ferma, mai il ripiego su Internet Explorer), dati del browser nel
 * profilo temporaneo (primo argomento), le librerie di SWT in `%LOCALAPPDATA%\Brotify\swt` invece che nella cartella
 * dell'utente. La porta DevTools la accende la variabile messa da [accediConFinestraB]; la chiave si legge come nella
 * strada A e si consegna sull'uscita del processo ([CanaleB]). Tutto il resto che potrebbe scrivere sull'uscita va
 * sull'uscita degli errori, che Brotify butta.
 */
fun finestraDiAccesso(argomenti: List<String>): Nothing {
    val canale = PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8)
    System.setOut(System.err)
    fun manda(righe: List<String>) = synchronized(canale) { righe.forEach(canale::println) }
    val profilo = File(argomenti.first())
    val finoA: ((String) -> Boolean)? = if (FINO_A_GOOGLE in argomenti) ::paginaGoogle else null
    try {
        System.setProperty("org.eclipse.swt.browser.EdgeDataDir", profilo.path)
        // SWT estrae le sue DLL in swt.library.path solo se la cartella c'è già (non la crea, a differenza di ~/.swt).
        System.setProperty("swt.library.path", File(cartellaAccessi().parentFile, "swt").apply { mkdirs() }.path)
        val display = Display()
        val shell = Shell(display).apply {
            text = "${Marchio.NOME}: accedi a YouTube Music"
            layout = FillLayout()
            setSize(980, 800)
        }
        val browser = try {
            Browser(shell, SWT.EDGE)
        } catch (e: SWTError) {
            manda(CanaleB.esito(EsitoAccesso.NonParte("WebView2 non disponibile")))
            display.dispose()
            exitProcess(0)
        }
        browser.url = AccountYtm.INDIRIZZO_ACCESSO
        shell.open()
        val aperta = AtomicBoolean(true)
        val controllo = thread(name = "controllo-accesso") {
            val esito = runBlocking { controllaFinestra(profilo, { aperta.get() }, { manda(listOf(CanaleB.tappa(it))) }, finoA) }
            manda(CanaleB.esito(esito))
            runCatching { display.asyncExec { if (!shell.isDisposed) shell.dispose() } }
        }
        while (!shell.isDisposed) if (!display.readAndDispatch()) display.sleep()
        aperta.set(false)
        controllo.join(10_000)
        display.dispose()
    } catch (t: Throwable) {
        // Il dettaglio sull'uscita degli errori, per chi lancia il processo a mano (Brotify la butta).
        t.printStackTrace()
        manda(CanaleB.esito(EsitoAccesso.NonParte("finestra di accesso: ${t.javaClass.simpleName}")))
    }
    exitProcess(0)
}

/** Aspetta la porta DevTools di WebView2 (il file sta in EBWebView dentro il profilo) e poi il controllo della strada A. */
private suspend fun controllaFinestra(profilo: File, aperta: () -> Boolean, diario: (String) -> Unit, finoA: ((String) -> Boolean)?): EsitoAccesso {
    diario("apro l'accesso di Google nella finestra WebView2")
    val (porta, percorso) = aspettaPorta(profilo, aperta, 30_000)
        ?: return if (!aperta()) EsitoAccesso.FinestraChiusa else EsitoAccesso.NonParte("WebView2 non ha aperto la porta DevTools")
    val devtools = try {
        ClientDevTools.collega(porta, percorso)
    } catch (e: IOException) {
        return EsitoAccesso.NonParte("WebView2 non accetta il collegamento")
    }
    return devtools.use { attendiChiave(it, aperta, diario, "nella finestra di ${Marchio.NOME}", finoA = finoA) }
}
