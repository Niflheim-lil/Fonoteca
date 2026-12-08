package it.fonoteca.pc.ui

import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.account.VerificaYtm
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.accesso.BrowserDiAccesso
import it.fonoteca.pc.accesso.BrowserTrovato
import it.fonoteca.pc.accesso.CookieFinto
import it.fonoteca.pc.accesso.FaseAccesso
import it.fonoteca.pc.accesso.FintoDevTools
import it.fonoteca.pc.accesso.GiroAccesso
import it.fonoteca.pc.accesso.Passo
import it.fonoteca.pc.accesso.ProcessoFinto
import it.fonoteca.pc.accesso.StradaAccesso
import it.fonoteca.pc.scatti.AccessoDiScena
import it.fonoteca.pc.scatti.ArchivioInMemoria
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.SchermataScatto
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.tema.IdTema
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * La pagina di accesso del PC nella finestra (X3), con il browser finto della X1 e il guscio vero: "Apri l'accesso"
 * fino a "collegato" e il ritorno indietro alla Libreria, e "Indietro" mentre si aspetta, che chiude il browser e
 * cancella il profilo. Nessuna rete, nessun browser vero.
 */
class AccessoPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private lateinit var servizi: ServiziPc
    private val avvisi = AvvisiFinestra()
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val collegamento = CollegamentoYtm(ArchivioInMemoria(), object : VerificaYtm {
        override fun nomeAccount(): String = "Mario Rossi"
        override fun playlistAccount() {}
    })
    private val processo = ProcessoFinto()

    companion object {
        @BeforeClass @JvmStatic fun bloccaRete() {
            ReteBloccata.installa()
            @OptIn(coil3.annotation.DelicateCoilApi::class)
            coil3.SingletonImageLoader.setUnsafe(copertineFinte())
        }

        @AfterClass @JvmStatic fun nessunaRichiesta() = assertEquals(emptyList<Any>(), ReteBloccata.tentativi.toList())
    }

    @Before fun prepara() {
        servizi = serviziDiProva(cartelle.newFolder("dati"))
        runBlocking { servizi.preparaTema(IdTema.CROMO) }
    }

    @After fun chiudi() {
        AccessoDiScena.chiudi()
        ambito.cancel()
        servizi.close()
    }

    /** Il giro con la strada A sul browser finto [finto], profili in [cartella]. */
    private fun giro(finto: FintoDevTools, cartella: File) = GiroAccesso(collegamento, ambito, StradaAccesso { diario, aperta ->
        BrowserDiAccesso(cartella, trova = { BrowserTrovato("Edge", File("C:\\finto\\msedge.exe")) }, avvia = finto.avvio(processo),
            diario = diario, intervalloMs = 20, tettoMs = 20_000, attesaPortaMs = 2_000, aperto = { aperta(it.nome) }).accedi()
    })

    /** La finestra sulla Libreria con la pagina di accesso aperta sopra, con [giro]. */
    private fun scena(giro: GiroAccesso): ScenaSenzaSchermo {
        AccessoDiScena.giro = giro
        val guscio = StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(Destinazione.AccessoYtm) }
        val contenuto = SchermataScatto.LIBRERIA.contenuto(avvisi, guscio)
        return ScenaSenzaSchermo(1280, 800, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }
    }

    private fun ScenaSenzaSchermo.finché(cosa: String, condizione: () -> Boolean) {
        val fine = System.currentTimeMillis() + 10_000
        while (!condizione() && System.currentTimeMillis() < fine) assesta(tettoMs = 500, quieteMs = 100)
        assertTrue("$cosa: ${testi()}", condizione())
    }

    @Test fun apriLAccessoFinoACollegatoEIndietroAllaLibreria() {
        val cartella = cartelle.newFolder("accesso")
        val chiave = listOf(CookieFinto("SAPISID", "pagina-inventato-1"), CookieFinto("HSID", "pagina-inventato-2", httpOnly = true))
        FintoDevTools(listOf(Passo("https://accounts.google.com/v3/signin/identifier"), Passo("https://music.youtube.com/", chiave))).use { finto ->
            scena(giro(finto, cartella)).use { s ->
                s.assesta()
                assertTrue(s.testi().toString(), TestiAccessoPc.TITOLO in s.testi() && TestiAccessoPc.SPIEGAZIONE in s.testi())
                s.clicSu(TestiAccessoPc.APRI)
                s.finché("collegato e tornata alla Libreria") { collegamento.stato.value.collegato && TestiAccessoPc.TITOLO !in s.testi() }
                assertTrue(s.testi().toString(), "Album preferiti" in s.testi())
                assertEquals("Mario Rossi", collegamento.stato.value.nome)
                assertTrue(processo.chiuso)
                assertEquals(emptyList<File>(), cartella.listFiles()!!.toList())
            }
        }
    }

    @Test fun indietroMentreAspettaChiudeIlBrowser() {
        val cartella = cartelle.newFolder("accesso")
        FintoDevTools(listOf(Passo("https://accounts.google.com/v3/signin/identifier"))).use { finto ->
            val g = giro(finto, cartella)
            scena(g).use { s ->
                s.assesta()
                s.clicSu(TestiAccessoPc.APRI)
                s.finché("in attesa in Edge") { g.fase.value == FaseAccesso.InAttesa("Edge") && TestiAccessoPc.attesa("Edge") in s.testi() }
                assertTrue(TestiAccessoPc.ANNULLA in s.testi())
                s.clicSu("Indietro")
                s.finché("pagina chiusa, browser chiuso, profilo cancellato") {
                    TestiAccessoPc.TITOLO !in s.testi() && processo.chiuso && cartella.listFiles()!!.isEmpty()
                }
                assertFalse(collegamento.stato.value.collegato)
                assertTrue("il diario del tentativo resta", collegamento.diario.value!!.contains("accounts.google.com/v3/signin/identifier"))
            }
        }
    }
}
