package it.fonoteca.pc.accesso

import it.fonoteca.account.ControlloAccessoYtm
import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

private const val RIFIUTO = "https://accounts.google.com/v3/signin/rejected?continue=https%3A%2F%2Fwww.youtube.com"
private const val SEGRETO = "VALORE-SEGRETO-42"

/**
 * La strada A dell'accesso a due tempi (ACC) con un finto browser: primo tempo senza porta DevTools fino a quando
 * l'utente finto chiude la finestra, secondo tempo senza finestra con la porta, che legge schede e cookie. La chiave
 * che arriva, il rifiuto di Google visto nella cronologia o sulla scheda, la finestra chiusa prima di accedere, i
 * cookie di Google senza chiave, il browser che non parte, il profilo tenuto da un altro processo, il tetto, chi smette
 * di aspettare nei due tempi. Sempre: il browser si chiude, il profilo temporaneo sparisce, nessun valore di cookie nel
 * diario o nei testi.
 */
class BrowserDiAccessoTest {
    @get:Rule val cartelle = TemporaryFolder()

    private val edge = BrowserTrovato("Edge", File("C:\\finto\\msedge.exe"))
    private val diario = CopyOnWriteArrayList<String>()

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
    /** Arrivati alla pagina di Google, ma senza accesso: i cookie di Google della pagina, niente chiave. */
    private val soloGoogle = listOf(CookieFinto("NID", "$SEGRETO-nid", dominio = ".google.com"), CookieFinto("__Host-GAPS", "$SEGRETO-g", dominio = "accounts.google.com"))
    private val soloYouTube = listOf(CookieFinto("YSC", "$SEGRETO-ysc"), CookieFinto("VISITOR_INFO1_LIVE", "$SEGRETO-v"))
    /** Entrati nell'account Google (SID), ma senza la chiave di YouTube Music. */
    private val accessoGoogle = soloGoogle + CookieFinto("SID", "$SEGRETO-sid", dominio = ".google.com")

    private fun browser(
        cartella: File,
        avvia: (List<String>) -> ProcessoBrowser,
        tettoMs: Long = 20_000,
        aperti: MutableList<String> = mutableListOf(),
        chiusi: MutableList<String> = mutableListOf(),
        graziaMs: Long = 2_000,
        chiudiChiUsa: (File) -> Unit = {},
        tettoLetturaMs: Long = 20_000,
    ) = BrowserDiAccesso(cartella, trova = { edge }, avvia = avvia, diario = { diario += it }, intervalloMs = 20, tettoMs = tettoMs,
        attesaPortaMs = 2_000, aperto = { aperti += it.nome }, chiuso = { chiusi += it.nome }, graziaMs = graziaMs, chiudiChiUsa = chiudiChiUsa,
        tettoLetturaMs = tettoLetturaMs)

    private fun nessunSegreto(testi: List<String>) = testi.forEach { assertFalse("valore di un cookie in: $it", SEGRETO in it) }

    @Test
    fun `la chiave arriva dopo la chiusura, il browser si chiude e il profilo sparisce con quelli rimasti`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        File(cartella, "7").mkdirs(); File(cartella, "7\\Cookies").writeText("rimasto da un accesso interrotto")
        val accesso = ProcessoFinto(chiusoDopo = 3)
        val lettura = ProcessoFinto()
        FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto ->
            val aperti = mutableListOf<String>()
            val chiusi = mutableListOf<String>()
            val esito = browser(cartella, finto.avvio(accesso, lettura), aperti = aperti, chiusi = chiusi).accedi()
            assertEquals("il nome del browser per la pagina, appena partito", listOf("Edge"), aperti)
            assertEquals("la pagina sa che si legge la chiave", listOf("Edge"), chiusi)
            assertTrue("$esito", esito is EsitoAccesso.ChiaveArrivata)
            esito as EsitoAccesso.ChiaveArrivata
            assertEquals(listOf("SAPISID", "__Secure-3PSID", "HSID", "PREF"), esito.nomi)
            assertEquals("SAPISID=$SEGRETO-sapisid; __Secure-3PSID=$SEGRETO-3psid; HSID=$SEGRETO-hsid; PREF=$SEGRETO-pref", esito.cookie)
            assertTrue(AccountYtm.valido(esito.cookie))
            assertTrue("Browser.close" in finto.metodi)
            assertTrue(accesso.chiuso && lettura.chiuso)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
            assertEquals(listOf("apro l'accesso di Google con Edge", "finestra di Edge chiusa", "leggo la chiave",
                ControlloAccessoYtm.Mossa.COLLEGA.tappa), diario)
            nessunSegreto(diario + esito.toString())
        }
    }

    @Test
    fun `i due comandi - accesso senza porta DevTools, lettura senza finestra con la porta`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val accesso = ProcessoFinto(chiusoDopo = 1)
        val lettura = ProcessoFinto()
        FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto -> browser(cartella, finto.avvio(accesso, lettura)).accedi() }
        val profilo = "--user-data-dir=${File(cartella, "1").path}"
        // Primo tempo: il browser come lo aprirebbe l'utente, e nient'altro.
        assertEquals(listOf(edge.eseguibile.path, profilo, "--no-first-run", "--no-default-browser-check", AccountYtm.INDIRIZZO_ACCESSO), accesso.comando)
        for (automazione in listOf("--remote-debugging", "--headless", "--enable-automation", "--remote-allow-origins", "--profile-directory")) {
            assertFalse(automazione, accesso.comando.any { it.startsWith(automazione) })
        }
        // Secondo tempo: lo stesso profilo, invisibile, porta scelta dal sistema, pagina vuota.
        val l = lettura.comando
        assertEquals(edge.eseguibile.path, l.first())
        assertEquals(profilo, l[1])
        assertTrue("--headless=new" in l && "--remote-debugging-port=0" in l && "--no-first-run" in l)
        assertFalse("la porta resta su 127.0.0.1", l.any { it.startsWith("--remote-debugging-address") })
        assertFalse("mai il profilo normale", l.any { it.startsWith("--profile-directory") })
        assertEquals("about:blank", l.last())
    }

    @Test
    fun `Google ha rifiutato - la pagina di rifiuto nella cronologia del profilo`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val cronologia = "SQLite format 3\u0000...${RIFIUTO}Accedi - Account Google\u0000https://accounts.google.com/v3/signin/identifier?x=1"
        FintoDevTools(listOf(Passo("about:blank", soloGoogle))).use { finto ->
            val lettura = ProcessoFinto()
            val esito = browser(cartella, finto.avvio(ProcessoFinto(chiusoDopo = 2), lettura, cronologia)).accedi()
            assertEquals(EsitoAccesso.Rifiutato(pagina = true), esito)
            assertEquals(listOf("apro l'accesso di Google con Edge", "finestra di Edge chiusa", "leggo la chiave",
                "accounts.google.com/v3/signin/rejected", "Google ha rifiutato l'accesso in Edge"), diario)
            assertTrue(lettura.chiuso)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
            nessunSegreto(diario)
        }
    }

    @Test
    fun `Google ha rifiutato - alla rilettura la scheda è sulla pagina di rifiuto`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        FintoDevTools(listOf(Passo(RIFIUTO, soloGoogle))).use { finto ->
            assertEquals(EsitoAccesso.Rifiutato(pagina = true), browser(cartella, finto.avvio(ProcessoFinto(chiusoDopo = 1))).accedi())
            assertEquals(listOf("accounts.google.com/v3/signin/rejected", "Google ha rifiutato l'accesso in Edge"), diario.takeLast(2))
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `chiusa prima di accedere - nessun cookie di accesso a Google`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        // soloGoogle: la pagina di accesso mette NID e altri già al primo caricamento, prima di qualunque accesso.
        for (cookie in listOf(emptyList(), soloYouTube, soloGoogle + soloYouTube)) {
            FintoDevTools(listOf(Passo("about:blank", cookie))).use { finto ->
                assertEquals(EsitoAccesso.FinestraChiusa, browser(cartella, finto.avvio(ProcessoFinto(chiusoDopo = 1))).accedi())
                assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
            }
        }
    }

    @Test
    fun `cookie di Google ma senza chiave - si passa alla finestra di Brotify`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        FintoDevTools(listOf(Passo("about:blank", accessoGoogle + soloYouTube))).use { finto ->
            assertEquals(EsitoAccesso.Rifiutato(pagina = false), browser(cartella, finto.avvio(ProcessoFinto(chiusoDopo = 1))).accedi())
            assertEquals("nessuna chiave di YouTube Music in Edge", diario.last())
            nessunSegreto(diario)
        }
    }

    @Test
    fun `il browser non parte, o non riparte per leggere`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val rotto = browser(cartella, { throw IOException("CreateProcess error=2") })
        assertEquals(EsitoAccesso.NonParte("Edge non parte"), rotto.accedi())
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())

        // Il secondo tempo esce subito, senza aprire la porta.
        val accesso = ProcessoFinto(chiusoDopo = 1)
        val morto = browser(cartella, { c -> if (c.any { it.startsWith("--remote-debugging-port") }) ProcessoFinto(vivoFinto = false) else accesso })
        assertEquals(EsitoAccesso.NonParte("Edge non ha aperto la porta DevTools"), morto.accedi())
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())

        assertEquals(EsitoAccesso.NessunBrowser, BrowserDiAccesso(cartella, trova = { null }).accedi())
    }

    /**
     * Il browser che passa la mano a un altro processo, o che resta in sottofondo: il processo avviato e i suoi figli
     * sono usciti, ma il profilo è ancora aperto (il file lockfile tenuto senza condivisione). Si aspetta che lo lasci.
     */
    @Test
    fun `profilo tenuto da un altro processo - si aspetta che lo lasci`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val accesso = ProcessoFinto(chiusoDopo = 0)
        val rilasciato = AtomicLong()
        val letto = AtomicLong()
        FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto ->
            val avvio = finto.avvio(accesso)
            val esito = browser(cartella, { c ->
                if (c.none { it.startsWith("--remote-debugging-port") }) {
                    val blocco = RandomAccessFile(File(c[1].substringAfter('='), "lockfile"), "rw")
                    thread { Thread.sleep(400); rilasciato.set(System.nanoTime()); blocco.close() }
                } else letto.set(System.nanoTime())
                avvio(c)
            }).accedi()
            assertTrue("$esito", esito is EsitoAccesso.ChiaveArrivata)
            assertTrue("la lettura dopo il rilascio del profilo", rilasciato.get() in 1L until letto.get())
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `il file lockfile - in uso solo se qualcuno lo tiene aperto, quello rimasto si cancella`() {
        val profilo = cartelle.newFolder("profilo")
        assertFalse(profiloInUso(profilo))
        val blocco = File(profilo, "lockfile")
        RandomAccessFile(blocco, "rw").use { assertTrue(profiloInUso(profilo)) }
        assertTrue(blocco.exists())
        assertFalse("rimasto da un browser chiuso a forza", profiloInUso(profilo))
        assertFalse(blocco.exists())
    }

    @Test
    fun `tetto di tempo nel primo tempo - il browser si chiude e si prova lo stesso a leggere`() = runBlocking {
        assertEquals(10 * 60_000L, TETTO_ACCESSO_MS)
        val cartella = cartelle.newFolder("accesso")
        // Senza chiave sul disco: resta il tempo scaduto.
        val accesso = ProcessoFinto()
        val forzati = mutableListOf<File>()
        FintoDevTools(listOf(Passo("about:blank", soloGoogle))).use { finto ->
            assertEquals(EsitoAccesso.TempoScaduto, browser(cartella, finto.avvio(accesso), tettoMs = 300, chiudiChiUsa = { forzati += it }).accedi())
            assertTrue(accesso.chiuso)
            assertEquals("chiude anche chi tiene il profilo", 1, forzati.size)
            assertTrue(diario.contains("tempo scaduto: chiudo Edge e provo a leggere la chiave"))
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
        // Con la chiave già sul disco (Edge scrive i cookie ogni 30 s circa): la chiave vale.
        diario.clear()
        FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto ->
            assertTrue(browser(cartella, finto.avvio(ProcessoFinto()), tettoMs = 300).accedi() is EsitoAccesso.ChiaveArrivata)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
            nessunSegreto(diario)
        }
    }

    @Test
    fun `la lettura della chiave non finisce - LetturaFerma, il browser si chiude e il profilo sparisce`() = runBlocking {
        assertEquals(60_000L, TETTO_LETTURA_MS)
        val cartella = cartelle.newFolder("accesso")
        val forzati = mutableListOf<File>()
        FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto ->
            // Il browser della lettura parte ma non apre mai la porta DevTools: la lettura resta ferma.
            val base = finto.avvio(ProcessoFinto(chiusoDopo = 1))
            val avvia: (List<String>) -> ProcessoBrowser = { comando ->
                val p = base(comando)
                if (comando.any { it.startsWith("--remote-debugging-port") }) {
                    File(comando.first { it.startsWith("--user-data-dir=") }.substringAfter('='), "DevToolsActivePort").delete()
                }
                p
            }
            val esito = browser(cartella, avvia, tettoLetturaMs = 1_000, chiudiChiUsa = { forzati += it }).accedi()
            assertEquals(EsitoAccesso.LetturaFerma, esito)
            assertEquals("Edge non dà la chiave entro 1 secondi", diario.last())
            assertEquals(1, forzati.size)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `Edge rimasto acceso in sottofondo - dopo la grazia si chiude a forza e si legge la chiave`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val forzati = mutableListOf<File>()
        var blocco: RandomAccessFile? = null
        // Il browser avviato esce subito, ma "un altro processo" tiene il lockfile del profilo finché non lo si chiude.
        val avvioFinto: (FintoDevTools) -> (List<String>) -> ProcessoBrowser = { finto ->
            val base = finto.avvio(ProcessoFinto(chiusoDopo = 1))
            val avvia: (List<String>) -> ProcessoBrowser = { comando ->
                val p = base(comando)
                if (comando.none { it.startsWith("--remote-debugging-port") }) {
                    val profilo = File(comando.first { it.startsWith("--user-data-dir=") }.substringAfter('='))
                    blocco = RandomAccessFile(File(profilo, "lockfile"), "rw")
                }
                p
            }
            avvia
        }
        FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto ->
            val esito = browser(cartella, avvioFinto(finto), graziaMs = 300, chiudiChiUsa = { forzati += it; blocco?.close(); blocco = null }).accedi()
            assertTrue(esito is EsitoAccesso.ChiaveArrivata)
            assertEquals(1, forzati.size)
            assertTrue(diario.contains("Edge è rimasto acceso in sottofondo: lo chiudo"))
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `Annulla o Indietro nel primo tempo - il browser si chiude e il profilo sparisce`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val accesso = ProcessoFinto()
        val lettura = ProcessoFinto()
        FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto ->
            val aperti = CopyOnWriteArrayList<String>()
            val lavoro = launch(Dispatchers.Default) { browser(cartella, finto.avvio(accesso, lettura), aperti = aperti).accedi() }
            while (aperti.isEmpty()) Thread.sleep(10)
            lavoro.cancelAndJoin()
            assertTrue(accesso.chiuso)
            assertTrue("nessuna lettura", lettura.comando.isEmpty())
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
        }
    }

    @Test
    fun `Annulla o Indietro nel secondo tempo - il browser invisibile si chiude e il profilo sparisce`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val accesso = ProcessoFinto(chiusoDopo = 1)
        // La lettura parte ma non apre la porta: si resta ad aspettarla.
        val lettura = ProcessoFinto()
        val chiusi = CopyOnWriteArrayList<String>()
        val lavoro = launch(Dispatchers.Default) {
            BrowserDiAccesso(cartella, trova = { edge }, avvia = { c -> if (c.any { it.startsWith("--remote-debugging-port") }) lettura.also { it.comando = c } else accesso },
                intervalloMs = 20, attesaPortaMs = 60_000, chiuso = { chiusi += it.nome }).accedi()
        }
        while (lettura.comando.isEmpty()) Thread.sleep(10)
        assertEquals(listOf("Edge"), chiusi)
        lavoro.cancelAndJoin()
        assertTrue(lettura.chiuso)
        assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
    }

    @Test
    fun `la pagina di rifiuto di Google`() {
        assertTrue(paginaRifiuto("https://accounts.google.com/v3/signin/rejected?continue=x"))
        assertTrue(paginaRifiuto("https://accounts.google.com/signin/rejected"))
        assertTrue(paginaRifiuto("https://ACCOUNTS.google.com/v3/signin/rejected"))
        assertFalse(paginaRifiuto("https://accounts.google.com/v3/signin/identifier?x=/signin/rejected"))
        assertFalse(paginaRifiuto("https://www.youtube.com/signin/rejected"))
        assertFalse(paginaRifiuto("https://accounts.google.com.esempio.it/v3/signin/rejected"))
        assertFalse(paginaRifiuto(null))
        assertFalse(paginaRifiuto("non è un indirizzo"))
    }

    @Test
    fun `il rifiuto salvato nel profilo - cronologia e sessioni`() {
        val profilo = cartelle.newFolder("profilo")
        assertNull(rifiutoNelProfilo(profilo))
        val sessioni = File(profilo, "Default\\Sessions").apply { mkdirs() }
        File(sessioni, "Session_1").writeBytes(byteArrayOf(1, 0, 2) + "https://accounts.google.com/v3/signin/identifier?a=1".toByteArray())
        assertNull(rifiutoNelProfilo(profilo))
        File(sessioni, "Tabs_2").writeBytes(byteArrayOf(0, 7) + "https://accounts.google.com/signin/rejected?b=2".toByteArray() + byteArrayOf(0))
        assertEquals("accounts.google.com/signin/rejected", rifiutoNelProfilo(profilo))
        File(profilo, "Default\\History").writeText("x${RIFIUTO}y", Charsets.ISO_8859_1)
        assertEquals("accounts.google.com/v3/signin/rejected", rifiutoNelProfilo(profilo))
    }

    @Test
    fun `l'esito a browser chiuso - prima la chiave, poi il rifiuto, poi i cookie di Google`() {
        fun c(nome: String, dominio: String) = CookieDevTools(nome, "v", dominio, "/", -1.0)
        val sapisid = c("SAPISID", ".youtube.com")
        val nid = c("NID", ".google.com")
        val vuota = listOf(PaginaAperta("T", "about:blank"))
        assertTrue(esitoDopoLaChiusura(listOf(sapisid, nid), vuota, rifiuto = true) is EsitoAccesso.ChiaveArrivata)
        assertEquals(EsitoAccesso.Rifiutato(true), esitoDopoLaChiusura(listOf(nid), vuota, rifiuto = true))
        assertEquals(EsitoAccesso.Rifiutato(true), esitoDopoLaChiusura(emptyList(), listOf(PaginaAperta("T", RIFIUTO)), rifiuto = false))
        assertEquals(EsitoAccesso.FinestraChiusa, esitoDopoLaChiusura(listOf(c("YSC", ".youtube.com")), vuota, rifiuto = false))
        assertEquals(EsitoAccesso.FinestraChiusa, esitoDopoLaChiusura(listOf(c("__Host-GAPS", "accounts.google.com"), nid), vuota, rifiuto = false))
        assertEquals(EsitoAccesso.Rifiutato(false), esitoDopoLaChiusura(listOf(c("SID", ".google.com")), vuota, rifiuto = false))
        assertEquals(EsitoAccesso.FinestraChiusa, esitoDopoLaChiusura(listOf(c("X", ".notgoogle.com")), vuota, rifiuto = false))
        // La prova vera del meccanismo: un altro host e un'altra regola della chiave.
        assertTrue(esitoDopoLaChiusura(listOf(c("PROVA", "127.0.0.1")), vuota, false, "127.0.0.1") { it == "PROVA=v" } is EsitoAccesso.ChiaveArrivata)
    }

    /**
     * Nessun cookie né intestazione nei registri: diario, testo degli esiti, resoconto della prova (strada A e B) e
     * canale della finestra B letto da Brotify.
     */
    @Test
    fun `nessun cookie nei registri`() = runBlocking {
        val cartella = cartelle.newFolder("accesso")
        val esito = FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto -> browser(cartella, finto.avvio(ProcessoFinto(chiusoDopo = 1))).accedi() }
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
