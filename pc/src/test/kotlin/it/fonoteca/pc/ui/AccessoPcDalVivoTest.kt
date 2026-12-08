package it.fonoteca.pc.ui

import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.account.VerificaYtm
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.accesso.BrowserDiAccesso
import it.fonoteca.pc.accesso.GiroAccesso
import it.fonoteca.pc.accesso.StradaAccesso
import it.fonoteca.pc.accesso.accediConFinestraB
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
 * Dal vivo, solo a richiesta (`-Pdalvivo`): la pagina di accesso apre davvero Edge (strada A) e la finestra di Brotify
 * (strada B, processo a parte con WebView2), si aspetta la pagina di accesso di Google e si preme "Indietro": nessuna
 * password, nessun account, nessuna richiesta di Brotify a YouTube (la rete del programma resta bloccata; il browser
 * apre solo la pagina di Google). Profili in una cartella temporanea, che alla fine deve essere vuota.
 */
class AccessoPcDalVivoTest {
    @get:Rule val cartelle = TemporaryFolder()
    private lateinit var servizi: ServiziPc
    private val avvisi = AvvisiFinestra()
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val collegamento = CollegamentoYtm(ArchivioInMemoria(), object : VerificaYtm {
        override fun nomeAccount(): String = error("dal vivo non si collega niente")
        override fun playlistAccount() = error("dal vivo non si collega niente")
    })

    companion object {
        @BeforeClass @JvmStatic fun bloccaRete() {
            ReteBloccata.installa()
            @OptIn(coil3.annotation.DelicateCoilApi::class)
            coil3.SingletonImageLoader.setUnsafe(copertineFinte())
        }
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

    private fun finoAGoogleEIndietro(strada: (File) -> StradaAccesso, dove: String) {
        val cartella = cartelle.newFolder("accesso-$dove")
        val giro = GiroAccesso(collegamento, ambito, strada(cartella), strada(cartella))
        AccessoDiScena.giro = giro
        val guscio = StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(Destinazione.AccessoYtm) }
        val contenuto = SchermataScatto.LIBRERIA.contenuto(avvisi, guscio)
        ScenaSenzaSchermo(1280, 800, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }.use { s ->
            s.assesta()
            s.clicSu(TestiAccessoPc.APRI)
            val fine = System.currentTimeMillis() + 90_000
            while (giro.tappe.value.none { it.startsWith("accounts.google.com") } && System.currentTimeMillis() < fine) s.assesta(tettoMs = 500, quieteMs = 100)
            println("$dove, tappe: ${giro.tappe.value}")
            assertTrue("$dove: la pagina di Google non arriva: ${giro.tappe.value} ${giro.fase.value}", giro.tappe.value.any { it.startsWith("accounts.google.com") })
            s.assesta()
            assertTrue(s.testi().toString(), TestiAccessoPc.attesa(dove) in s.testi())
            s.clicSu("Indietro")
            val chiusura = System.currentTimeMillis() + 30_000
            while ((TestiAccessoPc.TITOLO in s.testi() || cartella.listFiles()!!.isNotEmpty()) && System.currentTimeMillis() < chiusura) s.assesta(tettoMs = 500, quieteMs = 100)
            assertFalse(TestiAccessoPc.TITOLO in s.testi())
            assertEquals("$dove: profilo cancellato", emptyList<File>(), cartella.listFiles()!!.toList())
        }
        assertFalse(collegamento.stato.value.collegato)
    }

    @Test fun stradaAEdgeFinoAGoogleEIndietro() = finoAGoogleEIndietro({ c ->
        StradaAccesso { diario, aperta -> BrowserDiAccesso(c, diario = diario, aperto = { aperta(it.nome) }).accedi() }
    }, "Edge")

    @Test fun stradaBFinestraDiBrotifyFinoAGoogleEIndietro() = finoAGoogleEIndietro({ c ->
        StradaAccesso { diario, aperta -> accediConFinestraB(diario, aperta = { aperta("Brotify") }, cartella = c) }
    }, "Brotify")
}
