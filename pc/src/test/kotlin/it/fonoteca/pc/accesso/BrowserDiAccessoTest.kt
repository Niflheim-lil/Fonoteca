package it.fonoteca.pc.accesso

import it.fonoteca.account.ControlloAccessoYtm
import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

private const val GOOGLE = "https://accounts.google.com/v3/signin/identifier?continue=https%3A%2F%2Fwww.youtube.com&flowName=GlifWebSignIn"
private const val YOUTUBE = "https://www.youtube.com/?themeRefresh=1"
private const val MUSIC = "https://music.youtube.com/"
private const val SEGRETO = "VALORE-SEGRETO-42"

/**
 * La strada A dell'accesso con un finto browser DevTools: la chiave che arriva, YouTube senza chiave e il ripasso, la
 * finestra chiusa a mano, il browser che non parte, il tetto di tempo. Sempre: il browser si chiude, il profilo
 * temporaneo sparisce, nessun valore di cookie nel diario o nei testi.
 */
class BrowserDiAccessoTest {
    @get:Rule val cartelle = TemporaryFolder()

    private val edge = BrowserTrovato("Edge", File("C:\\finto\\msedge.exe"))
    private val diario = mutableListOf<String>()

    /** I cookie del browser dopo l'accesso: quelli di music.youtube.com e altri che non vanno nella riga. */
    private val chiave = listOf(
        CookieFinto("SAPISID", "$SEGRETO-sapisid"),
        CookieFinto("__Secure-3PSID", "$SEGRETO-3psid", httpOnly = true),
        CookieFinto("HSID", "$SEGRETO-hsid", httpOnly = true),
        CookieFinto("PREF", "$SEGRETO-pref", dominio = "music.youtube.com"),
        CookieFinto("NID", "$SEGRETO-nid", dominio = ".google.com"),
        CookieFinto("YSC", "$SEGRETO-ysc", dominio = "www.youtube.com"),
        CookieFinto("ST-xyz", "$SEGRETO-st", percorso = "/watch"),
        CookieFinto("VECCHIO", "$SEGRETO-vecchio", scadenza = 1_000.0),
    )
    private val senzaChiave = listOf(CookieFinto("YSC", "$SEGRETO-ysc"), CookieFinto("VISITOR_INFO1_LIVE", "$SEGRETO-v"))

    private fun browser(
        finto: FintoDevTools,
        processo: ProcessoFinto,
        cartella: File,
        tettoMs: Long = 20_000,
        finoA: ((String) -> Boolean)? = null,
    ) = BrowserDiAccesso(cartella, trova = { edge }, avvia = finto.avvio(processo), diario = { synchronized(diario) { diario += it } },
        intervalloMs = 20, tettoMs = tettoMs, attesaPortaMs = 2_000, finoA = finoA)

    private fun nessunSegreto(testi: List<String>) = testi.forEach { assertFalse("valore di un cookie in: $it", SEGRETO in it) }

    @Test
    fun `la chiave arriva, il browser si chiude e il profilo sparisce con quelli rimasti`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        File(cartella, "7").mkdirs(); File(cartella, "7\\Cookies").writeText("rimasto da un accesso interrotto")
        val processo = ProcessoFinto()
        FintoDevTools(listOf(Passo(GOOGLE), Passo(GOOGLE), Passo(MUSIC, chiave))).use { finto ->
            val aperti = mutableListOf<String>()
            val esito = BrowserDiAccesso(cartella, trova = { edge }, avvia = finto.avvio(processo), diario = { synchronized(diario) { diario += it } },
                intervalloMs = 20, tettoMs = 20_000, attesaPortaMs = 2_000, aperto = { aperti += it.nome }).accedi()
            assertEquals("il nome del browser per la pagina, appena partito", listOf("Edge"), aperti)
            assertTrue("$esito", esito is EsitoAccesso.ChiaveArrivata)
            esito as EsitoAccesso.ChiaveArrivata
            assertEquals(listOf("SAPISID", "__Secure-3PSID", "HSID", "PREF"), esito.nomi)
            assertEquals("SAPISID=$SEGRETO-sapisid; __Secure-3PSID=$SEGRETO-3psid; HSID=$SEGRETO-hsid; PREF=$SEGRETO-pref", esito.cookie)
            assertTrue(AccountYtm.valido(esito.cookie))
            assertTrue("Browser.close" in finto.metodi)
            assertTrue(processo.chiuso)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
            assertEquals(listOf("apro l'accesso di Google con Edge", "accounts.google.com/v3/signin/identifier",
                "music.youtube.com/ (chiave: sì)", ControlloAccessoYtm.Mossa.COLLEGA.tappa), diario)
            nessunSegreto(diario + esito.toString())
        }
    }

    @Test
    fun `il comando del browser - profilo a parte, porta scelta dal sistema, pagina di Google`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val processo = ProcessoFinto()
        FintoDevTools(listOf(Passo(MUSIC, chiave))).use { finto -> browser(finto, processo, cartella).accedi() }
        val c = processo.comando
        assertEquals(edge.eseguibile.path, c.first())
        assertEquals("--user-data-dir=${File(cartella, "1").path}", c[1])
        assertTrue("--remote-debugging-port=0" in c)
        assertTrue("--no-first-run" in c && "--no-default-browser-check" in c)
        assertFalse(c.any { it.startsWith("--remote-debugging-address") && !it.endsWith("127.0.0.1") })
        assertFalse("mai il profilo normale", c.any { it.startsWith("--profile-directory") })
        assertEquals(AccountYtm.INDIRIZZO_ACCESSO, c.last())
    }

    @Test
    fun `su YouTube senza chiave ripassa una volta dall'accesso di YouTube Music, poi la chiave arriva`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val passi = listOf(Passo(GOOGLE), Passo(YOUTUBE, senzaChiave), Passo(YOUTUBE, senzaChiave), Passo(YOUTUBE, senzaChiave), Passo(MUSIC, chiave))
        FintoDevTools(passi).use { finto ->
            val esito = browser(finto, ProcessoFinto(), cartella).accedi()
            assertTrue("$esito", esito is EsitoAccesso.ChiaveArrivata)
            assertEquals(listOf(AccountYtm.INDIRIZZO_ACCESSO), finto.navigazioni)
            assertTrue("ripasso dall'accesso di YouTube Music" in diario)
            assertTrue("www.youtube.com/ (chiave: no)" in diario)
            assertEquals("una sola riga per controllo, senza doppioni", 1, diario.count { it == "www.youtube.com/ (chiave: no)" })
            nessunSegreto(diario)
        }
    }

    @Test
    fun `fermo su YouTube senza chiave anche dopo il ripasso`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        FintoDevTools(listOf(Passo(YOUTUBE, senzaChiave))).use { finto ->
            val esito = browser(finto, ProcessoFinto(), cartella).accedi()
            assertEquals(EsitoAccesso.FermoSuYouTube, esito)
            assertEquals(1, finto.navigazioni.size)
            // tre controlli, il ripasso, poi quattro controlli
            assertEquals(7, finto.metodi.count { it == "Target.getTargets" })
            assertEquals("fermo su YouTube senza chiave", diario.last())
            assertTrue("Browser.close" in finto.metodi)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `finestra chiusa a mano - nessuna scheda`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val processo = ProcessoFinto()
        FintoDevTools(listOf(Passo(GOOGLE), Passo(GOOGLE), Passo(null))).use { finto ->
            assertEquals(EsitoAccesso.FinestraChiusa, browser(finto, processo, cartella).accedi())
            assertTrue(processo.chiuso)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `finestra chiusa a mano - il browser esce`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val processo = ProcessoFinto()
        FintoDevTools(listOf(Passo(GOOGLE))).use { finto ->
            thread { Thread.sleep(150); processo.vivoFinto = false }
            assertEquals(EsitoAccesso.FinestraChiusa, browser(finto, processo, cartella).accedi())
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `il browser non parte`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val rotto = BrowserDiAccesso(cartella, trova = { edge }, avvia = { throw IOException("CreateProcess error=2") }, diario = { diario += it })
        assertEquals(EsitoAccesso.NonParte("Edge non parte"), rotto.accedi())
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())

        // Parte ma esce subito, senza aprire la porta.
        val morto = BrowserDiAccesso(cartella, trova = { edge }, avvia = { ProcessoFinto(vivoFinto = false) }, diario = { diario += it }, attesaPortaMs = 5_000)
        assertEquals(EsitoAccesso.NonParte("Edge non ha aperto la porta DevTools"), morto.accedi())
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())

        assertEquals(EsitoAccesso.NessunBrowser, BrowserDiAccesso(cartella, trova = { null }).accedi())
    }

    @Test
    fun `tetto di tempo - il browser si chiude da solo`() = runBlocking {
        assertEquals(10 * 60_000L, TETTO_ACCESSO_MS)
        assertEquals(1_500L, INTERVALLO_CONTROLLO_MS)
        val cartella = cartelle.newFolder("accesso")
        val processo = ProcessoFinto()
        FintoDevTools(listOf(Passo(GOOGLE))).use { finto ->
            assertEquals(EsitoAccesso.TempoScaduto, browser(finto, processo, cartella, tettoMs = 300).accedi())
            assertTrue("Browser.close" in finto.metodi)
            assertTrue(processo.chiuso)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `fino alla pagina di Google per le prove senza accesso`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        FintoDevTools(listOf(Passo("about:blank"), Passo(GOOGLE))).use { finto ->
            assertEquals(EsitoAccesso.PaginaRaggiunta("accounts.google.com/v3/signin/identifier"),
                browser(finto, ProcessoFinto(), cartella, finoA = ::paginaGoogle).accedi())
            assertFalse("nessun cookie letto", "Storage.getCookies" in finto.metodi)
        }
    }

    /**
     * Nessun cookie né intestazione nei registri: diario, testo degli esiti, resoconto della prova (strada A e B) e
     * canale della finestra B letto da Brotify.
     */
    @Test
    fun `nessun cookie nei registri`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val esito = FintoDevTools(listOf(Passo(GOOGLE), Passo(MUSIC, chiave))).use { finto -> browser(finto, ProcessoFinto(), cartella).accedi() }
        val tappeB = mutableListOf<String>()
        val esitoB = CanaleB.leggi((listOf(CanaleB.tappa("accounts.google.com/v3/signin")) + CanaleB.esito(esito)).asSequence()) { tappeB += it }
        val testi = diario + tappeB + esito.toString() + esitoB.toString() +
            resocontoProva("A", "Edge", esito, 42, diario, "Claudio") + resocontoProva("B", "WebView2", esitoB, 40, tappeB, "Claudio")
        nessunSegreto(testi)
        for (parola in listOf("Cookie:", "Authorization", "SAPISIDHASH", "SAPISID=", "__Secure-3PSID=")) {
            assertFalse(parola, testi.any { parola in it })
        }
        assertTrue(testi.any { "cookie ricevuti (solo i nomi): SAPISID, __Secure-3PSID, HSID, PREF" in it })
    }
}
