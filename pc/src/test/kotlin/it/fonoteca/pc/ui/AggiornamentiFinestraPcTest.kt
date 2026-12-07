package it.fonoteca.pc.ui

import it.fonoteca.Marchio
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.aggiornamenti.AggiornatorePc
import it.fonoteca.pc.aggiornamenti.FlussoInstallatore
import it.fonoteca.pc.aggiornamenti.RegoleAggiornamenti
import it.fonoteca.pc.aggiornamenti.SorgenteAggiornamenti
import it.fonoteca.pc.aggiornamenti.TestiAggiornamentiPc
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.tema.IdTema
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
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest

/**
 * La sezione Aggiornamenti e l'avviso all'apertura nella finestra (fase 4), con un GitHub finto in memoria: nessuna
 * rete, nessun installatore vero (il lancio si annota).
 */
class AggiornamentiFinestraPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private lateinit var servizi: ServiziPc
    private val avvisi = AvvisiFinestra()
    private val lanciati = mutableListOf<List<String>>()
    private var chiusure = 0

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
        // Senza un tema pronto la radice non mostra ancora niente.
        runBlocking { servizi.preparaTema(IdTema.FREQUENZA) }
    }

    @After fun chiudi() = servizi.close()

    private val installatore = "MZ".toByteArray() + ByteArray(5000) { it.toByte() }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** GitHub in memoria: l'ultimo rilascio è [versione], con l'installatore e l'impronta [impronta]. */
    private inner class GitHubInMemoria(private val versione: String, private val impronta: String = sha(installatore)) : SorgenteAggiornamenti {
        var richieste = 0
        override fun ultimo(): String {
            richieste++
            return """{"tag_name":"v$versione","body":"Novità di prova","assets":[{"name":"Brotify-Setup-$versione.exe",
                "browser_download_url":"memoria://Brotify-Setup-$versione.exe","size":${installatore.size},"digest":"sha256:$impronta"}]}"""
        }
        override fun apri(url: String) = FlussoInstallatore(ByteArrayInputStream(installatore), installatore.size.toLong())
    }

    private fun aggiornatore(sorgente: SorgenteAggiornamenti?) = AggiornatorePc(
        "0.10.0", sorgente, File(cartelle.root, "aggiornamenti"), { 0L }, {}, lancia = { lanciati += it }, chiudi = { chiusure++ },
    )

    private fun scena(aggiornatore: AggiornatorePc, impostazioni: Boolean = false) = ScenaSenzaSchermo(1000, 4000, 1f) {
        RadicePc(servizi, avvisi, aggiornatore = aggiornatore) {
            GuscioPc(StatoGuscioPc(Scheda.HOME).apply { if (impostazioni) nav.apriImpostazioni() }, avvisi)
        }
    }

    @Test fun laSezioneDiceCheIlControlloESpento() {
        scena(aggiornatore(null), impostazioni = true).use { s ->
            s.assesta()
            val t = s.testi()
            val sezione = t.indexOf(TestiAggiornamentiPc.SEZIONE)
            // Dopo SoundCloud, prima della sezione Finestra del PC, come sul telefono prima di "Musica a schermo spento".
            assertTrue("$t", sezione > 0 && sezione < t.indexOf(TestiFinestraPc.SEZIONE))
            assertTrue(t.containsAll(listOf(TestiAggiornamentiPc.installata("0.10.0"), TestiAggiornamentiPc.SPIEGAZIONE)))
            s.clicSu(TestiAggiornamentiPc.CONTROLLA)
            s.assesta()
            assertTrue(TestiAggiornamentiPc.SPENTO in s.testi())
            assertFalse(TestiAggiornamentiPc.TITOLO in s.testi())
        }
    }

    @Test fun controllaAdessoTrovaLaVersioneEApreLAvviso() {
        val gitHub = GitHubInMemoria("0.10.0")
        val a = aggiornatore(gitHub)
        scena(a, impostazioni = true).use { s ->
            s.assesta()
            // Il controllo dell'apertura c'è già stato: niente di nuovo, nessun avviso.
            assertEquals(1, gitHub.richieste)
            s.clicSu(TestiAggiornamentiPc.CONTROLLA)
            s.assesta()
            assertTrue(TestiAggiornamentiPc.ULTIMA in s.testi())
        }
        val nuovo = aggiornatore(GitHubInMemoria("0.11.0"))
        scena(nuovo, impostazioni = true).use { s ->
            s.assesta()
            // All'apertura l'avviso; chiuso con "Più tardi", "Controlla adesso" lo riapre.
            assertTrue(TestiAggiornamentiPc.TITOLO in s.testi())
            s.clicSu(TestiAggiornamentiPc.PIU_TARDI)
            s.assesta()
            assertFalse(TestiAggiornamentiPc.TITOLO in s.testi())
            s.clicSu(TestiAggiornamentiPc.CONTROLLA)
            s.assesta()
            assertTrue(s.testi().containsAll(listOf(TestiAggiornamentiPc.disponibile("0.11.0"), TestiAggiornamentiPc.TITOLO)))
        }
    }

    @Test fun aggiornaERiavviaLanciaLInstallatoreEChiude() {
        val a = aggiornatore(GitHubInMemoria("0.11.0"))
        scena(a).use { s ->
            s.assesta()
            val t = s.testi()
            assertTrue("$t", t.containsAll(listOf(TestiAggiornamentiPc.TITOLO, "${Marchio.NOME} 0.11.0", "Novità di prova", TestiAggiornamentiPc.SOPRA)))
            s.clicSu(TestiAggiornamentiPc.AGGIORNA)
            s.assesta()
        }
        val f = File(cartelle.root, "aggiornamenti/Brotify-Setup-0.11.0.exe")
        assertEquals(listOf(RegoleAggiornamenti.comando(f)), lanciati)
        assertEquals(1, chiusure)
    }

    @Test fun unFileSbagliatoNonSiLancia() {
        val a = aggiornatore(GitHubInMemoria("0.11.0", impronta = "0".repeat(64)))
        scena(a).use { s ->
            s.assesta()
            s.clicSu(TestiAggiornamentiPc.AGGIORNA)
            s.assesta()
            assertTrue(s.testi().containsAll(listOf(TestiAggiornamentiPc.IMPRONTA_DIVERSA, TestiAggiornamentiPc.AGGIORNA)))
        }
        assertTrue(lanciati.isEmpty())
        assertEquals(0, chiusure)
    }
}
