package it.fonoteca.pc.ui

import androidx.compose.ui.input.key.Key
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.SoundCloudInArrivo
import it.fonoteca.pc.scatti.RICERCA_FINTA
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.SchermataScatto
import it.fonoteca.pc.scatti.cercaViewModel
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.pc.scatti.statoDi
import it.fonoteca.pc.scatti.suSwing
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.schermate.StatoCerca
import it.fonoteca.ui.tema.IdTema
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * La finestra senza schermo: la stessa radice e lo stesso guscio di Main, con i servizi sui dati di prova e la rete
 * bloccata. Esc arriva come nella finestra: prima a chi sta sopra (menu, finestre), poi al gesto indietro.
 */
class FinestraTest {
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
        runBlocking { servizi.preparaTema(IdTema.FREQUENZA) }
    }

    @After fun chiudi() = servizi.close()

    private fun scena(nav: NavigazionePc) = ScenaSenzaSchermo(1000, 750, 1f) { RadicePc(servizi, avvisi) { GuscioProvvisorio(nav, avvisi) } }

    @Test fun cercaConservaTestoERisultatiCambiandoScheda() {
        val nav = NavigazionePc(Scheda.CERCA)
        scena(nav).use { s ->
            val vm = cercaViewModel(s.proprietari)
            statoDi(vm).value = RICERCA_FINTA
            s.assesta()
            assertTrue(s.testi().containsAll(listOf("segnali lontani", "I Segnali Lontani")))

            s.clicSu("HOME")
            s.assesta()
            assertEquals(Scheda.HOME, nav.scheda)
            assertFalse("segnali lontani" in s.testi())

            s.clicSu("CERCA")
            s.assesta()
            assertTrue(s.testi().containsAll(listOf("segnali lontani", "I Segnali Lontani", "Onde corte")))
            // Il ViewModel è quello della finestra, non della scheda: lo stesso di prima.
            assertSame(vm, cercaViewModel(s.proprietari))
        }
    }

    @Test fun invioNellaRicercaCercaSubito() {
        val nav = NavigazionePc(Scheda.CERCA)
        scena(nav).use { s ->
            statoDi(cercaViewModel(s.proprietari)).value = StatoCerca(testo = "prova invio")
            s.assesta()
            s.clicSu("prova invio")
            s.premi(Key.Enter)
            // La ricerca parte subito; la rete bloccata la fa fallire qui, senza uscire dal PC.
            val tetto = System.currentTimeMillis() + 10_000
            while (ReteBloccata.tentativi.isEmpty() && System.currentTimeMillis() < tetto) Thread.sleep(50)
            s.assesta()
            assertTrue(ReteBloccata.tentativi.all { it.host == "music.youtube.com" })
            assertTrue(ReteBloccata.tentativi.isNotEmpty())
            assertTrue("Ricerca non riuscita. Controlla la connessione e riprova." in s.testi())
            ReteBloccata.tentativi.clear()
        }
    }

    @Test fun escChiudeIlMenuPoiLaFinestraPoiLaPagina() {
        val contenuto = SchermataScatto.ALBUM.contenuto(avvisi)
        ScenaSenzaSchermo(1000, 750, 1f) { RadicePc(servizi, avvisi, contenuto) }.use { s ->
            s.assesta()
            assertTrue("Ultima trasmissione" in s.testi())

            // Il menu ⋯ di OspiteAzioniBrano si apre sopra la pagina.
            s.clicSu("Altre azioni su Statico")
            s.assesta()
            assertTrue("Radio da questo brano" in s.testi())

            // Esc chiude il menu e lascia la pagina dell'album.
            s.premi(Key.Escape)
            s.assesta()
            assertFalse("Radio da questo brano" in s.testi())
            assertTrue("Ultima trasmissione" in s.testi())

            // La finestra "Aggiungi a playlist" (un Dialog, non un menu): Esc chiude lei sola, la pagina resta.
            s.clicSu("Altre azioni su Statico")
            s.assesta()
            s.clicSu("Aggiungi a playlist")
            s.assesta()
            assertTrue("Nuova playlist" in s.testi())
            s.premi(Key.Escape)
            s.assesta()
            assertFalse("Nuova playlist" in s.testi())
            assertTrue("Ultima trasmissione" in s.testi())

            // Esc di nuovo: la pagina si chiude e resta la scheda.
            s.premi(Key.Escape)
            s.assesta()
            assertFalse("Ultima trasmissione" in s.testi())
            assertTrue("Ascoltati di recente" in s.testi())
        }
    }

    @Test fun escSenzaPagineNonCambiaScheda() {
        val nav = NavigazionePc(Scheda.CERCA)
        scena(nav).use { s ->
            statoDi(cercaViewModel(s.proprietari)).value = StatoCerca(testo = "onde corte")
            s.assesta()
            // Esc dal campo della ricerca: la ricerca resta sotto gli occhi.
            s.clicSu("onde corte")
            s.premi(Key.Escape)
            s.assesta()
            assertEquals(Scheda.CERCA, nav.scheda)
            assertTrue("onde corte" in s.testi())
        }
    }

    @Test fun pagineDiArtistaEPlaylistSenzaRete() {
        val artista = SchermataScatto.ARTISTA.contenuto(avvisi)
        ScenaSenzaSchermo(1000, 3000, 1f) { RadicePc(servizi, avvisi, artista) }.use { s ->
            s.assesta()
            assertTrue(s.testi().containsAll(listOf("I Segnali Lontani", "Brani più ascoltati", "Singoli ed EP", "Ai fan potrebbe anche piacere", "Biografia")))
        }
        val playlist = SchermataScatto.PLAYLIST.contenuto(avvisi)
        ScenaSenzaSchermo(1000, 750, 1f) { RadicePc(servizi, avvisi, playlist) }.use { s ->
            s.assesta()
            assertTrue("Prova riordinata" in s.testi())
        }
    }

    @Test fun ilMenuAvvisaDentroLaFinestra() {
        val contenuto = SchermataScatto.ALBUM.contenuto(avvisi)
        ScenaSenzaSchermo(1000, 750, 1f) { RadicePc(servizi, avvisi, contenuto) }.use { s ->
            s.assesta()
            s.clicSu("Altre azioni su Statico")
            s.assesta()
            s.clicSu("Aggiungi in coda")
            s.assesta()
            assertTrue("Aggiunto in coda" in s.testi())
            Thread.sleep(AvvisiFinestra.DURATA_MS + 500)
            s.assesta()
            assertFalse("Aggiunto in coda" in s.testi())
        }
    }

    @Test fun soundCloudSenzaCollegaNeImpostazioniNeLibreria() {
        val nav = NavigazionePc(Scheda.HOME).apply { apriImpostazioni() }
        ScenaSenzaSchermo(1000, 3000, 1f) { RadicePc(servizi, avvisi) { GuscioProvvisorio(nav, avvisi) } }.use { s ->
            s.assesta()
            val testi = s.testi()
            assertTrue(SoundCloudInArrivo.SPIEGAZIONE in testi)
            assertFalse("Collega" in testi)
            assertFalse(testi.any { it.startsWith("Scrivi il nome del tuo profilo") })
            assertFalse("nome o link del profilo" in testi)
            assertEquals(Destinazione.Impostazioni, nav.pila.last())
            suSwing { nav.apriImpostazioni() }
            assertEquals(1, nav.pila.size)
        }
        scena(NavigazionePc(Scheda.LIBRERIA)).use { s ->
            s.assesta()
            val testi = s.testi()
            assertTrue("SoundCloud" in testi)
            assertTrue(SoundCloudInArrivo.SPIEGAZIONE in testi)
            assertFalse("Collega" in testi)
        }
    }
}
