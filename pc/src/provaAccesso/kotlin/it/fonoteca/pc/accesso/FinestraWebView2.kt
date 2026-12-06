package it.fonoteca.pc.accesso

import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.runBlocking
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

/**
 * La strada B della prova di accesso, lanciata da ProvaAccesso in un processo a parte: una finestra SWT con il browser
 * Edge di Windows (WebView2, `SWT.EDGE`: senza WebView2 si ferma, mai il ripiego su Internet Explorer), dati del
 * browser nel profilo temporaneo (primo argomento). La porta DevTools la accende la variabile
 * WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS messa da ProvaAccesso; la chiave si legge come nella strada A e si consegna
 * sull'uscita del processo ([CanaleB]). Tutto il resto che potrebbe scrivere sull'uscita va sull'uscita degli errori,
 * che ProvaAccesso butta.
 */
fun main(args: Array<String>) {
    val canale = PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8)
    System.setOut(System.err)
    fun manda(righe: List<String>) = synchronized(canale) { righe.forEach(canale::println) }
    val profilo = File(args.first())
    val finoA: ((String) -> Boolean)? = if ("--fino-a-google" in args) ::paginaGoogle else null
    try {
        System.setProperty("org.eclipse.swt.browser.EdgeDataDir", profilo.path)
        val display = Display()
        val shell = Shell(display).apply {
            text = "Accedi a YouTube Music (prova B)"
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
        manda(CanaleB.esito(EsitoAccesso.NonParte("finestra B: ${t.javaClass.simpleName}")))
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
    return devtools.use { attendiChiave(it, aperta, diario, finoA = finoA) }
}
