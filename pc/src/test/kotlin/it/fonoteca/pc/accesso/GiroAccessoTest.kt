package it.fonoteca.pc.accesso

import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.account.StatoAccount
import it.fonoteca.account.VerificaYtm
import it.fonoteca.pc.scatti.ArchivioInMemoria
import it.fonoteca.pc.ui.TestiAccessoPc
import it.fonoteca.sorgenti.SorgenteException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val SEGRETO = "GIRO-SEGRETO-7"
private const val COOKIE = "SAPISID=$SEGRETO-sapisid; HSID=$SEGRETO-hsid"

/**
 * Il giro della pagina di accesso del PC (X3): strada A con il browser finto della X1 fino a "collegato", la finestra di
 * Brotify da sola quando A non parte o dal riquadro di errore, la verifica che non riesce, la chiave incollata a mano,
 * Annulla e l'uscita dalla pagina. Collegamento con un archivio in memoria e YouTube Music finto: nessuna rete.
 */
class GiroAccessoTest {
    @get:Rule val cartelle = TemporaryFolder()
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val archivio = ArchivioInMemoria()
    private var nome: () -> String? = { "Mario Rossi" }
    private val collegamento = CollegamentoYtm(archivio, object : VerificaYtm {
        override fun nomeAccount(): String? = nome()
        override fun playlistAccount() { nome() }
    })

    @After fun chiudi() = ambito.cancel()

    private fun giro(a: StradaAccesso, b: StradaAccesso = StradaAccesso { _, _ -> error("la finestra di Brotify non serve") }) =
        GiroAccesso(collegamento, ambito, a, b)

    private fun GiroAccesso.aspetta(cosa: String, condizione: (FaseAccesso) -> Boolean): FaseAccesso {
        val fine = System.currentTimeMillis() + 10_000
        while (!condizione(fase.value) && System.currentTimeMillis() < fine) Thread.sleep(10)
        assertTrue("$cosa: ${fase.value}", condizione(fase.value))
        return fase.value
    }

    private fun nessunSegreto() {
        val testi = giroTesti + listOfNotNull(collegamento.diario.value)
        testi.forEach { assertFalse("valore di un cookie in: $it", SEGRETO in it) }
    }
    private val giroTesti = mutableListOf<String>()

    private fun strada(esito: EsitoAccesso, dove: String = "Edge", tappe: List<String> = emptyList(), volte: AtomicInteger = AtomicInteger()) =
        StradaAccesso { diario, aperta -> volte.incrementAndGet(); aperta(dove); tappe.forEach(diario); esito }

    @Test
    fun `dal riquadro di errore si torna alla pagina per incollare la chiave`() {
        val g = giro(strada(EsitoAccesso.FinestraChiusa))
        g.apri()
        g.aspetta("errore") { it is FaseAccesso.Errore }
        g.torna()
        assertEquals(FaseAccesso.Pronta, g.fase.value)
        g.torna()
        assertEquals(FaseAccesso.Pronta, g.fase.value)
    }

    @Test
    fun `l'intero giro con il browser finto della X1 fino a collegato`() {
        val cartella = cartelle.newFolder("accesso")
        val processo = ProcessoFinto()
        val chiave = listOf(CookieFinto("SAPISID", "$SEGRETO-sapisid"), CookieFinto("HSID", "$SEGRETO-hsid", httpOnly = true))
        FintoDevTools(listOf(Passo("https://accounts.google.com/v3/signin/identifier?x=1"), Passo("https://music.youtube.com/", chiave))).use { finto ->
            val a = StradaAccesso { diario, aperta ->
                BrowserDiAccesso(cartella, trova = { BrowserTrovato("Edge", File("C:\\finto\\msedge.exe")) }, avvia = finto.avvio(processo),
                    diario = diario, intervalloMs = 20, tettoMs = 20_000, attesaPortaMs = 2_000, aperto = { aperta(it.nome) }).accedi()
            }
            val g = giro(a)
            assertEquals(FaseAccesso.Pronta, g.fase.value)
            g.apri()
            g.aspetta("collegato") { it == FaseAccesso.Collegato }
            assertEquals(StatoAccount(true, "Mario Rossi", false), collegamento.stato.value)
            assertEquals(COOKIE, collegamento.cookie())
            assertEquals(COOKIE, archivio.cookie())
            assertTrue(processo.chiuso)
            assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
            assertEquals(listOf("apro l'accesso di Google con Edge", "accounts.google.com/v3/signin/identifier", "music.youtube.com/ (chiave: sì)",
                "chiave trovata, verifico con YouTube Music", "collegato"), g.tappe.value)
            assertTrue("il diario salvato finisce con collegato", collegamento.diario.value!!.endsWith("collegato"))
            giroTesti += g.tappe.value
            nessunSegreto()
        }
    }

    @Test
    fun `senza Edge né Chrome la finestra di Brotify parte da sola`() {
        val b = AtomicInteger()
        val g = giro(strada(EsitoAccesso.NessunBrowser, tappe = listOf("né Edge né Chrome sul PC")),
            strada(EsitoAccesso.ChiaveArrivata(COOKIE), "Brotify", volte = b))
        g.apri()
        g.aspetta("collegato") { it == FaseAccesso.Collegato }
        assertEquals(1, b.get())
        assertTrue(g.tappe.value.toString(), "provo la finestra di accesso di Brotify" in g.tappe.value)
        // Anche un browser che non si avvia.
        val g2 = giro(strada(EsitoAccesso.NonParte("Edge non parte")), strada(EsitoAccesso.ChiaveArrivata(COOKIE), "Brotify", volte = b))
        g2.apri()
        g2.aspetta("collegato") { it == FaseAccesso.Collegato }
        assertEquals(2, b.get())
    }

    @Test
    fun `errore dopo la strada A - il riquadro offre la finestra di Brotify, che collega`() {
        val a = AtomicInteger()
        val g = giro(strada(EsitoAccesso.FermoSuYouTube, tappe = listOf("fermo su YouTube senza chiave"), volte = a),
            strada(EsitoAccesso.ChiaveArrivata(COOKIE), "Brotify"))
        g.apri()
        assertEquals(FaseAccesso.Errore(TestiAccessoPc.FERMO_SU_YOUTUBE, finestraB = true), g.aspetta("errore") { it is FaseAccesso.Errore })
        assertFalse(collegamento.stato.value.collegato)
        assertTrue("diario salvato a ogni tentativo", collegamento.diario.value!!.endsWith("fermo su YouTube senza chiave"))
        g.riprova()
        g.aspetta("di nuovo l'errore della strada A") { it is FaseAccesso.Errore && a.get() == 2 }
        g.apriFinestraB()
        g.aspetta("collegato") { it == FaseAccesso.Collegato }
        assertEquals(2, a.get())
    }

    @Test
    fun `errore della finestra di Brotify - niente finestra da offrire, Riprova la riapre`() {
        val b = AtomicInteger()
        val g = giro(strada(EsitoAccesso.NessunBrowser), strada(EsitoAccesso.NonParte("WebView2 non disponibile"), "Brotify", volte = b))
        g.apri()
        assertEquals(FaseAccesso.Errore(TestiAccessoPc.nonParte("WebView2 non disponibile"), finestraB = false), g.aspetta("errore") { it is FaseAccesso.Errore })
        g.riprova()
        g.aspetta("di nuovo la finestra di Brotify") { b.get() == 2 && it is FaseAccesso.Errore }
    }

    @Test
    fun `verifica non riuscita - l'account resta com'era e il motivo va nel riquadro`() {
        nome = { throw SorgenteException("YouTube Music ha risposto 401") }
        val g = giro(strada(EsitoAccesso.ChiaveArrivata(COOKIE)))
        g.apri()
        val e = g.aspetta("errore") { it is FaseAccesso.Errore } as FaseAccesso.Errore
        assertEquals("YouTube Music non accetta l'accesso (401).", e.motivo)
        assertTrue(e.finestraB)
        assertEquals(StatoAccount(), collegamento.stato.value)
        assertNull(archivio.cookie())
        assertTrue(g.tappe.value.last().startsWith("non collegato: "))
        giroTesti += g.tappe.value + e.motivo
        nessunSegreto()
    }

    @Test
    fun `la chiave incollata a mano, con Cookie davanti e su due righe`() {
        val g = giro(StradaAccesso { _, _ -> error("nessuna finestra per la chiave incollata") })
        g.incolla("   ")
        assertEquals(FaseAccesso.Pronta, g.fase.value)
        g.incolla("YSC=senzaChiave; VISITOR_INFO1_LIVE=x")
        assertEquals(FaseAccesso.Errore(TestiAccessoPc.SENZA_CHIAVE, finestraB = false), g.aspetta("errore") { it is FaseAccesso.Errore })
        g.riprova()
        assertEquals("Riprova torna al campo", FaseAccesso.Pronta, g.fase.value)
        g.incolla("Cookie: SAPISID=$SEGRETO-sapisid;\r\n HSID=$SEGRETO-hsid")
        g.aspetta("collegato") { it == FaseAccesso.Collegato }
        assertEquals(COOKIE, archivio.cookie())
        assertEquals(listOf("chiave incollata a mano", "collegato"), g.tappe.value)
        giroTesti += g.tappe.value
        nessunSegreto()
    }

    @Test
    fun `Annulla e l'uscita dalla pagina chiudono la finestra, il diario resta`() {
        val chiuse = AtomicInteger()
        val aperta = AtomicBoolean()
        val a = StradaAccesso { diario, dove ->
            try {
                diario("apro l'accesso di Google con Edge"); dove("Edge"); aperta.set(true)
                awaitCancellation()
            } finally {
                chiuse.incrementAndGet()
            }
        }
        val g = giro(a)
        g.apri()
        g.aspetta("in attesa in Edge") { it == FaseAccesso.InAttesa("Edge") }
        g.annulla()
        assertEquals(FaseAccesso.Pronta, g.fase.value)
        val fine = System.currentTimeMillis() + 5_000
        while (chiuse.get() < 1 && System.currentTimeMillis() < fine) Thread.sleep(10)
        assertEquals(1, chiuse.get())
        assertTrue(collegamento.diario.value!!.endsWith("annullato"))

        g.apri()
        g.aspetta("di nuovo in attesa") { it == FaseAccesso.InAttesa("Edge") }
        g.chiudi()
        while (chiuse.get() < 2 && System.currentTimeMillis() < fine + 5_000) Thread.sleep(10)
        assertEquals(2, chiuse.get())
        assertFalse(collegamento.stato.value.collegato)
    }
}
