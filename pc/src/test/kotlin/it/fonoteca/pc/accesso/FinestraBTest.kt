package it.fonoteca.pc.accesso

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * La strada B nel programma (X3): il comando del processo a parte (Brotify.exe nel pacchetto, Java con la classe di
 * Main altrove) e il giro con un processo vero ([FinestraBFinta]): la chiave dal canale, la variabile della porta
 * DevTools, il tetto, chi smette di aspettare, il processo che non parte o esce muto. Sempre: processo chiuso e
 * profilo cancellato.
 */
class FinestraBTest {
    @get:Rule val cartelle = TemporaryFolder()

    private val java = ProcessHandle.current().info().command().get()
    private fun finta(modo: String): (File) -> List<String> =
        { profilo -> listOf(java, "-cp", System.getProperty("java.class.path"), "it.fonoteca.pc.accesso.FinestraBFintaKt", profilo.path, modo) }
    private val diario = mutableListOf<String>()
    private fun annota(t: String) { synchronized(diario) { diario += t } }

    @Test
    fun `il comando - Brotify exe nel pacchetto, Java con la classe di Main altrove`() {
        val profilo = File("C:\\accesso\\1")
        assertEquals(listOf("C:\\Programmi\\Brotify\\Brotify.exe", ARGOMENTO_FINESTRA_ACCESSO, profilo.path),
            comandoFinestraB(profilo, eseguibile = "C:\\Programmi\\Brotify\\Brotify.exe", classi = "non usato"))
        assertEquals(listOf("C:\\jdk\\bin\\java.exe", "-cp", "lib\\pc.jar", "it.fonoteca.pc.MainKt", ARGOMENTO_FINESTRA_ACCESSO, profilo.path, FINO_A_GOOGLE),
            comandoFinestraB(profilo, true, "C:\\jdk\\bin\\java.exe", "lib\\pc.jar"))
        assertEquals("C:\\jdk\\bin\\javaw.exe", comandoFinestraB(profilo, eseguibile = "C:\\jdk\\bin\\javaw.exe", classi = "x")[0])
        assertEquals("it.fonoteca.pc.MainKt", comandoFinestraB(profilo, eseguibile = "C:\\jdk\\bin\\JAVAW.EXE", classi = "x")[3])
    }

    @Test
    fun `la chiave arriva dal processo, con la porta DevTools accesa solo per lui, e il profilo sparisce`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        var aperta = false
        val esito = accediConFinestraB(::annota, { aperta = true }, cartella, comando = finta("chiave"))
        assertTrue("$esito", esito is EsitoAccesso.ChiaveArrivata)
        assertEquals("SAPISID=finestraInventata1; HSID=finestraInventata2", (esito as EsitoAccesso.ChiaveArrivata).cookie)
        assertTrue(aperta)
        assertEquals(listOf("variabile: --remote-debugging-port=0"), diario)
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
    }

    @Test
    fun `tetto di tempo - il processo si chiude da solo`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        assertEquals(EsitoAccesso.TempoScaduto, accediConFinestraB(::annota, cartella = cartella, comando = finta("appesa"), tettoMs = 3_000))
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
    }

    @Test
    fun `chi aspetta smette (Indietro) - il processo si chiude subito e il profilo sparisce`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val lavoro = launch(Dispatchers.Default) { accediConFinestraB(::annota, cartella = cartella, comando = finta("appesa")) }
        val fine = System.currentTimeMillis() + 20_000
        while (synchronized(diario) { diario.isEmpty() } && System.currentTimeMillis() < fine) Thread.sleep(50)
        assertEquals("il processo è partito e ha scritto", 1, diario.size)
        val inizio = System.nanoTime()
        lavoro.cancelAndJoin()
        val secondi = (System.nanoTime() - inizio) / 1e9
        assertTrue("chiuso in $secondi s", secondi < 8)
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
    }

    @Test
    fun `il processo non parte, o esce senza dire com'è andata`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        assertEquals(EsitoAccesso.NonParte("la finestra di accesso non parte"),
            accediConFinestraB(::annota, cartella = cartella, comando = { listOf(File(cartelle.root, "manca.exe").path) }))
        assertEquals(EsitoAccesso.NonParte("la finestra di accesso si è chiusa senza dire com'è andata"),
            accediConFinestraB(::annota, cartella = cartella, comando = finta("muta")))
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
    }
}
