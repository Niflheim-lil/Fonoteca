package it.fonoteca.pc.ui

import androidx.compose.ui.geometry.Offset
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.scatti.PLAYLIST_DI_PROVA
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.SchermataScatto
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.pc.scatti.suSwing
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.libreria.OrdineLibreria
import it.fonoteca.ui.tema.IdTema
import kotlinx.coroutines.flow.first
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

/**
 * La Libreria ricorda ordine e punto di scorrimento (R1, prove di Claudio del 10/12): l'ordine scelto resta nelle
 * preferenze, e la lista dei preferiti torna dov'era dopo una pagina aperta sopra.
 */
class LibreriaRicordaTest {
    @get:Rule val cartelle = TemporaryFolder()
    private lateinit var servizi: ServiziPc
    private val avvisi = AvvisiFinestra()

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
        runBlocking {
            servizi.preparaTema(IdTema.FREQUENZA)
            // Sessanta preferiti in più, così la lista scorre ben oltre la finestra.
            val brani = (1..60).map { n -> Brano(Fonte.YOUTUBE_MUSIC, "scorri$n", "Scorri %02d".format(n), listOf("Prova"), null, 200, null) }
            servizi.db.brani().inserisciSeMancano(brani.map { it.entita() })
            servizi.db.preferiti().aggiungiBrani(brani.mapIndexed { i, b -> PreferitoBrano(b.chiave(), 1_000L + i) })
        }
    }

    @After fun chiudi() = servizi.close()

    private fun conLibreria(guscio: StatoGuscioPc, prova: (ScenaSenzaSchermo) -> Unit) {
        val contenuto = SchermataScatto.HOME.contenuto(avvisi, guscio)
        ScenaSenzaSchermo(1280, 800, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }.use { s ->
            s.assesta()
            prova(s)
        }
    }

    @Test fun ilPuntoDiScorrimentoRestaDopoUnaPaginaApertaSopra() {
        val guscio = StatoGuscioPc(Scheda.LIBRERIA)
        conLibreria(guscio) { s ->
            val centro = s.centroDi("Brani preferiti")
            repeat(6) { s.rotella(centro, Offset(0f, 4f)); s.assesta() }
            val primo = s.testi().first { it.startsWith("Scorri ") }
            assertFalse("la lista è scesa", "Brani preferiti" in s.testi())

            suSwing { guscio.navigazione.apri(PLAYLIST_DI_PROVA) }
            s.assesta()
            assertTrue("Prova riordinata" in s.testi())
            suSwing { guscio.nav.togliUltima() }
            s.assesta()
            assertEquals("si torna dove si era", primo, s.testi().first { it.startsWith("Scorri ") })
            assertFalse("Brani preferiti" in s.testi())
        }
    }

    /** Dall'11/12 l'ordine si sceglie da un menu con cinque voci (prima un tocco passava al successivo). */
    @Test fun lOrdineSceltoResta() {
        conLibreria(StatoGuscioPc(Scheda.LIBRERIA)) { s ->
            assertTrue("Recenti" in s.testi())
            s.clicSu("Recenti")
            s.assesta()
            assertTrue("il menu degli ordini è aperto", "Personalizzato" in s.testi())
            s.clicSu("Aggiunti per primi")
            s.assesta()
            assertTrue("Meno recenti" in s.testi())
            assertFalse("il menu si è chiuso", "Personalizzato" in s.testi())
        }
        assertEquals(OrdineLibreria.MENO_RECENTI, runBlocking { servizi.preferenze.ordineLibreria.first() })
        // Una finestra nuova (come alla riapertura del programma) parte dall'ordine salvato.
        conLibreria(StatoGuscioPc(Scheda.LIBRERIA)) { s ->
            assertTrue(s.testi().toString(), "Meno recenti" in s.testi())
            assertFalse("Recenti" in s.testi())
        }
    }
}
