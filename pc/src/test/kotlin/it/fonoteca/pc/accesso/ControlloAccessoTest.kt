package it.fonoteca.pc.accesso

import it.fonoteca.pc.accesso.RegolaControllo.Mossa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Le parti pure dell'accesso: la regola del telefono, la riga dei cookie, le tappe, la ricerca del browser. */
class ControlloAccessoTest {
    @get:Rule val cartelle = TemporaryFolder()

    @Test
    fun `la regola del telefono - tre controlli, il ripasso, quattro controlli, fermo`() {
        val r = RegolaControllo()
        assertEquals(Mossa.ASPETTA, r.passo("https://accounts.google.com/signin", false))
        assertEquals(Mossa.ASPETTA, r.passo("https://www.youtube.com/", false))
        assertEquals(Mossa.ASPETTA, r.passo("https://www.youtube.com/", false))
        assertEquals(Mossa.RIPASSA, r.passo("https://www.youtube.com/", false))
        // Di nuovo su Google: il conto riparte.
        assertEquals(Mossa.ASPETTA, r.passo("https://accounts.google.com/ServiceLogin", false))
        assertEquals(Mossa.ASPETTA, r.passo("https://music.youtube.com/", false))
        assertEquals(Mossa.ASPETTA, r.passo("https://music.youtube.com/", false))
        assertEquals(Mossa.ASPETTA, r.passo("https://music.youtube.com/", false))
        assertEquals(Mossa.FERMO, r.passo("https://music.youtube.com/", false))
    }

    @Test
    fun `la regola del telefono - la chiave su YouTube collega, fuori da YouTube no`() {
        val r = RegolaControllo()
        assertEquals(Mossa.ASPETTA, r.passo("https://accounts.google.com/", true))
        assertEquals(Mossa.ASPETTA, r.passo("http://music.youtube.com/", true))
        assertEquals(Mossa.COLLEGA, r.passo("https://m.youtube.com/", true))
    }

    @Test
    fun `la riga dei cookie per music youtube com`() {
        val ora = 2_000_000_000.0
        val c = listOf(
            CookieDevTools("A", "1", ".youtube.com", "/", -1.0),
            CookieDevTools("B", "2", "music.youtube.com", "/", ora + 10),
            CookieDevTools("C", "3", ".music.youtube.com", "", -1.0),
            CookieDevTools("D", "4", "youtube.com", "/", -1.0),
            CookieDevTools("E", "5", ".google.com", "/", -1.0),
            CookieDevTools("F", "6", ".youtube.com", "/watch", -1.0),
            CookieDevTools("G", "7", ".youtube.com", "/", ora - 10),
            CookieDevTools("H", "8", ".youtube.com", "/", -1.0, partizionato = true),
            CookieDevTools("I", "9", ".notyoutube.com", "/", -1.0),
        )
        assertEquals("A=1; B=2; C=3", rigaCookie(c, oraSecondi = ora))
        assertNull(rigaCookie(c.drop(3), oraSecondi = ora))
        assertEquals("music.youtube.com", HOST_MUSIC)
    }

    @Test
    fun `nel testo di un cookie mai il valore`() {
        assertEquals("CookieDevTools(SAPISID, .youtube.com/)", CookieDevTools("SAPISID", "segreto", ".youtube.com", "/", -1.0).toString())
        assertEquals(listOf("SAPISID", "HSID"), nomiCookie("SAPISID=a=b; HSID=c"))
        assertEquals("ChiaveArrivata(nomi=[SAPISID, HSID])", EsitoAccesso.ChiaveArrivata("SAPISID=segreto; HSID=c").toString())
    }

    @Test
    fun `le tappe - host e percorso, mai i parametri`() {
        assertEquals("accounts.google.com/v3/signin/challenge/pwd", tappaDi("https://accounts.google.com/v3/signin/challenge/pwd?TL=abc&cid=2"))
        assertEquals("music.youtube.com/ (chiave: no)", tappaDi("https://music.youtube.com/?x=1#y", false))
        assertEquals("www.youtube.com (chiave: sì)", tappaDi("https://www.youtube.com", true))
        assertEquals("pagina sconosciuta", tappaDi("about:blank"))
        assertEquals("pagina sconosciuta", tappaDi(null))
    }

    @Test
    fun `il file DevToolsActivePort`() {
        val f = cartelle.newFile("DevToolsActivePort")
        f.writeText("53217\n/devtools/browser/0d4c-11\n")
        assertEquals(53217 to "/devtools/browser/0d4c-11", leggiPorta(f))
        f.writeText("0\n/devtools/browser/x\n"); assertNull(leggiPorta(f))
        f.writeText("53217\n/altro\n"); assertNull(leggiPorta(f))
        f.writeText("53217\n"); assertNull(leggiPorta(f))
        assertNull(leggiPorta(File(cartelle.root, "manca")))
    }

    @Test
    fun `il valore del registro App Paths`() {
        val uscita = """

            HKEY_LOCAL_MACHINE\SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths\msedge.exe
                (Default)    REG_SZ    C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe

        """.trimIndent()
        assertEquals("C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe", valoreReg(uscita))
        val espandi = "    (Predefinito)    REG_EXPAND_SZ    \"%LOCALAPPDATA%\\Google\\Chrome\\Application\\chrome.exe\""
        assertEquals("C:\\Utenti\\c\\AppData\\Local\\Google\\Chrome\\Application\\chrome.exe",
            valoreReg(espandi) { if (it == "LOCALAPPDATA") "C:\\Utenti\\c\\AppData\\Local" else null })
        assertNull(valoreReg("ERRORE: impossibile trovare la chiave o il valore del Registro di sistema specificato."))
    }

    @Test
    fun `prima Edge, poi Chrome - registro e cartelle note`() {
        val amb = mapOf("ProgramFiles(x86)" to "C:\\PF86", "ProgramFiles" to "C:\\PF", "LOCALAPPDATA" to "C:\\LAD")
        fun trova(registro: Map<String, String>, file: Set<String>) = trovaBrowser({ registro[it] }, { amb[it] }, { it.path in file })

        val edgeReg = "D:\\Edge\\msedge.exe"
        assertEquals(BrowserTrovato("Edge", File(edgeReg)), trova(mapOf("msedge.exe" to edgeReg), setOf(edgeReg, "C:\\PF\\Google\\Chrome\\Application\\chrome.exe")))
        assertEquals(BrowserTrovato("Edge", File("C:\\PF86\\Microsoft\\Edge\\Application\\msedge.exe")),
            trova(emptyMap(), setOf("C:\\PF86\\Microsoft\\Edge\\Application\\msedge.exe")))
        // Edge tolto: il registro punta a un file che non c'è più; c'è Chrome nella cartella dell'utente.
        assertEquals(BrowserTrovato("Chrome", File("C:\\LAD\\Google\\Chrome\\Application\\chrome.exe")),
            trova(mapOf("msedge.exe" to edgeReg), setOf("C:\\LAD\\Google\\Chrome\\Application\\chrome.exe")))
        assertNull(trova(emptyMap(), emptySet()))
    }
}
