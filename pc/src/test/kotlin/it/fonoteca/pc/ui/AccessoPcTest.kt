package it.fonoteca.pc.ui

import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.account.VerificaYtm
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.accesso.BrowserDiAccesso
import it.fonoteca.pc.accesso.BrowserTrovato
import it.fonoteca.pc.accesso.CookieFinto
import it.fonoteca.pc.accesso.EsitoAccesso
import it.fonoteca.pc.accesso.FaseAccesso
import it.fonoteca.pc.accesso.FintoDevTools
import it.fonoteca.pc.accesso.GiroAccesso
import it.fonoteca.pc.accesso.MomentoAccesso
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
import kotlinx.coroutines.runInterruptible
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
import java.util.concurrent.CountDownLatch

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

    /** Il giro con la strada A sul browser finto [finto] e il processo dell'accesso [processo], profili in [cartella]. */
    private fun giro(finto: FintoDevTools, cartella: File, processo: ProcessoFinto) = GiroAccesso(collegamento, ambito, StradaAccesso { diario, momento ->
        BrowserDiAccesso(cartella, trova = { BrowserTrovato("Edge", File("C:\\finto\\msedge.exe")) }, avvia = finto.avvio(processo),
            diario = diario, intervalloMs = 20, tettoMs = 20_000, attesaPortaMs = 2_000, aperto = { momento(MomentoAccesso.Aperta(it.nome)) },
            chiuso = { momento(MomentoAccesso.Chiusa(it.nome)) }).accedi()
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
        // L'utente finto chiude Edge da sé poco dopo; la chiave si legge dopo, nel profilo.
        val processo = ProcessoFinto(chiusoDopo = 5)
        FintoDevTools(listOf(Passo("about:blank", chiave))).use { finto ->
            scena(giro(finto, cartella, processo)).use { s ->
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
        val processo = ProcessoFinto()
        FintoDevTools(listOf(Passo("about:blank"))).use { finto ->
            val g = giro(finto, cartella, processo)
            scena(g).use { s ->
                s.assesta()
                s.clicSu(TestiAccessoPc.APRI)
                s.finché("in attesa in Edge") {
                    g.fase.value == FaseAccesso.InAttesa("Edge", chiudiTu = true) && TestiAccessoPc.attesa("Edge") in s.testi() &&
                        TestiAccessoPc.chiudiTu("Edge") in s.testi()
                }
                assertTrue(TestiAccessoPc.ANNULLA in s.testi())
                s.clicSu("Indietro")
                s.finché("pagina chiusa, browser chiuso, profilo cancellato") {
                    TestiAccessoPc.TITOLO !in s.testi() && processo.chiuso && cartella.listFiles()!!.isEmpty()
                }
                assertFalse(collegamento.stato.value.collegato)
                assertTrue("nessuna lettura", processo.comando.none { it.startsWith("--remote-debugging") } && finto.metodi.isEmpty())
                assertTrue("il diario del tentativo resta", collegamento.diario.value!!.contains("apro l'accesso di Google con Edge"))
            }
        }
    }

    /**
     * ACC: Google rifiuta Edge, la finestra di Brotify si apre da sola con la riga che lo dice; Google rifiuta anche lei:
     * il riquadro dice il motivo e "Incolla la chiave" apre il campo.
     */
    @Test fun rifiutoDiGoogleFinestraDiBrotifyPoiLaChiaveIncollata() {
        val via = CountDownLatch(1)
        val a = StradaAccesso { diario, momento ->
            momento(MomentoAccesso.Aperta("Edge")); diario("Google ha rifiutato l'accesso in Edge")
            EsitoAccesso.Rifiutato(pagina = true)
        }
        val b = StradaAccesso { diario, momento ->
            momento(MomentoAccesso.Aperta("Brotify"))
            runInterruptible { via.await() }
            diario("Google ha rifiutato l'accesso nella finestra di Brotify")
            EsitoAccesso.Rifiutato(pagina = true)
        }
        val g = GiroAccesso(collegamento, ambito, a, b)
        scena(g).use { s ->
            s.assesta()
            s.clicSu(TestiAccessoPc.APRI)
            s.finché("la finestra di Brotify, aperta da sola") {
                TestiAccessoPc.rifiutatoA("Edge") in s.testi() && TestiAccessoPc.attesa("Brotify") in s.testi() && TestiAccessoPc.IN_ATTESA in s.testi()
            }
            via.countDown()
            s.finché("il riquadro con il motivo") { TestiAccessoPc.RIFIUTATO_B in s.testi() && TestiAccessoPc.INCOLLA_ORA in s.testi() }
            assertFalse("niente finestra di Brotify da offrire di nuovo", TestiAccessoPc.FINESTRA_B in s.testi())
            s.clicSu(TestiAccessoPc.INCOLLA_ORA)
            s.finché("il campo della chiave") { TestiAccessoPc.COME_INCOLLARE in s.testi() && TestiAccessoPc.RIFIUTATO_B !in s.testi() }
        }
    }
}
