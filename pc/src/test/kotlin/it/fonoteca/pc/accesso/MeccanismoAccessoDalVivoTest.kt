package it.fonoteca.pc.accesso

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Dal vivo, solo a richiesta (`-Pdalvivo`): la strada A a due tempi con l'Edge (o il Chrome) vero del PC, SENZA Google.
 * Un piccolo server su 127.0.0.1 mette un cookie persistente; il primo tempo è il comando del programma con la pagina
 * del server e `--headless=new` in più (così non compaiono finestre), e lo chiude come farebbe chi accede (WM_CLOSE con
 * taskkill, senza /F); il secondo tempo è quello del programma e deve leggere il cookie. Si controllano le righe di
 * comando dei due browser (primo senza porta DevTools), la porta solo su 127.0.0.1, il profilo cancellato e nessun
 * processo rimasto con quel profilo. Profili nella cartella della variabile BROTIFY_PROVA_ACCESSO, se c'è, o in una
 * cartella temporanea; mai il profilo normale del browser.
 */
class MeccanismoAccessoDalVivoTest {
    private fun powershell(comando: String): String {
        val p = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", comando).redirectErrorStream(true).start()
        val uscita = p.inputStream.bufferedReader().readText()
        p.waitFor(60, TimeUnit.SECONDS)
        return uscita.trim()
    }

    private fun rigaDiComando(pid: Long) = powershell("(Get-CimInstance Win32_Process -Filter \"ProcessId=$pid\").CommandLine")
    private fun processiConProfilo(profilo: File) =
        powershell("@(Get-CimInstance Win32_Process | Where-Object { \$_.Name -in 'msedge.exe','chrome.exe' -and \$_.CommandLine -like '*${profilo.path}*' }).Count")

    @Test fun dueTempiConUnServerLocale() {
        val radice = System.getenv("BROTIFY_PROVA_ACCESSO")?.let { File(it).apply { mkdirs() } } ?: Files.createTempDirectory("brotify-meccanismo").toFile()
        val cartella = File(radice, "accesso-${System.currentTimeMillis()}")
        println("profili in $cartella")
        val richieste = CopyOnWriteArrayList<String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                richieste += request.url.encodedPath
                val r = MockResponse.Builder().addHeader("Content-Type", "text/html; charset=utf-8").body("<html><body>prova</body></html>")
                if (request.url.encodedPath == "/metti") r.addHeader("Set-Cookie", "PROVA_BROTIFY=valore-di-prova; Max-Age=86400; Path=/")
                return r.build()
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val pagina = "http://127.0.0.1:${server.port}/metti"
        val righe = CopyOnWriteArrayList<String>()
        val ascolto = CopyOnWriteArrayList<String>()
        val diario = CopyOnWriteArrayList<String>()
        try {
            val browser = BrowserDiAccesso(
                cartella,
                avvia = { comando ->
                    val processo = ProcessBuilder(comando).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    val profilo = File(comando[1].substringAfter('='))
                    if (comando.none { it.startsWith("--remote-debugging-port") }) {
                        // Chi accede: la pagina si carica, il cookie arriva, poi chiude la finestra.
                        thread {
                            val fine = System.currentTimeMillis() + 30_000
                            while ("/metti" !in richieste && System.currentTimeMillis() < fine) Thread.sleep(100)
                            Thread.sleep(2_000)
                            righe += rigaDiComando(processo.pid())
                            powershell("taskkill /PID ${processo.pid()}")
                        }
                    } else {
                        // La lettura: si guarda su quali indirizzi ascolta il browser appena apre la porta.
                        val fine = System.currentTimeMillis() + 20_000
                        while (!File(profilo, "DevToolsActivePort").isFile && System.currentTimeMillis() < fine) Thread.sleep(100)
                        righe += rigaDiComando(processo.pid())
                        ascolto += powershell("Get-NetTCPConnection -OwningProcess ${processo.pid()} -State Listen | ForEach-Object { \$_.LocalAddress }").lines()
                    }
                    ProcessoDiSistema(processo)
                },
                diario = { diario += it; println("  . $it") },
                tettoMs = 90_000,
                comandoAccesso = { eseguibile, profilo ->
                    BrowserDiAccesso.comandoAccesso(eseguibile, profilo, pagina).let { it.dropLast(1) + "--headless=new" + it.last() }
                },
                host = "127.0.0.1",
                valida = { riga -> riga?.split("; ")?.contains("PROVA_BROTIFY=valore-di-prova") == true },
            )
            val esito = runBlocking { browser.accedi() }
            println("esito: $esito, righe di comando: $righe, ascolto: $ascolto")
            assertNotNull("nessun browser sul PC", browser.browser)
            assertTrue("$esito", esito is EsitoAccesso.ChiaveArrivata)
            assertEquals(listOf("PROVA_BROTIFY"), (esito as EsitoAccesso.ChiaveArrivata).nomi)
            assertEquals(2, righe.size)
            assertFalse("primo tempo senza porta DevTools: ${righe[0]}", "remote-debugging" in righe[0])
            assertTrue("secondo tempo con la porta: ${righe[1]}", "--remote-debugging-port=0" in righe[1] && "--headless=new" in righe[1])
            assertTrue("porta solo su 127.0.0.1: $ascolto", ascolto.isNotEmpty() && ascolto.all { it.trim() == "127.0.0.1" })
            assertEquals(listOf("apro l'accesso di Google con ${browser.browser!!.nome}", "finestra di ${browser.browser!!.nome} chiusa", "leggo la chiave",
                "chiave trovata, verifico con YouTube Music"), diario)
            assertEquals("profilo cancellato", emptyList<File>(), cartella.listFiles().orEmpty().toList())
            assertEquals("nessun processo rimasto con il profilo", "0", processiConProfilo(cartella))
        } finally {
            server.close()
            cartella.delete()
        }
    }
}
