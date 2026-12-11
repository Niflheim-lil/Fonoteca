package it.fonoteca.pc.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.SchermataScatto
import it.fonoteca.pc.scatti.SuonoDiScena
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.pc.scatti.suSwing
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.tema.IdTema
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Mouse e tastiera nella finestra senza schermo (W10): eventi del mouse e tasti simulati sulla stessa radice e sullo
 * stesso guscio di Main, con il lettore sopra il Motore che non suona (i comandi arrivati si leggono in motore.comandi).
 * I tasti passano prima da [TastieraPc], come in onPreviewKeyEvent della finestra.
 */
class MouseTastieraTest {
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

    // Alta 860: dalla fase 7 la barra in alto (56 dp) toglie spazio alla Coda, e a 800 "Statico" scendeva sotto il bordo.
    private fun conFinestra(guscio: StatoGuscioPc, conBrano: Boolean, larghezza: Int = 1280, altezza: Int = 860, prova: (ScenaSenzaSchermo, SuonoDiScena, TastieraPc) -> Unit) {
        SuonoDiScena(servizi.cartellaDati, conBrano).use { suono ->
            val tastiera = TastieraPc(guscio, { suono.lettore }, { suono.finestra.volume })
            // Il contenuto delle foto: il guscio con le pagine finte di album e artista, senza rete.
            val contenuto = SchermataScatto.HOME.contenuto(avvisi, guscio)
            ScenaSenzaSchermo(larghezza, altezza, 1f) { RadicePc(servizi, avvisi, suono = suono.finestra, contenuto = contenuto) }.use { s ->
                s.assesta()
                prova(s, suono, tastiera)
            }
        }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun spazio() = KeyEvent(Key.Spacebar, KeyEventType.KeyDown)

    /** L'album finto aperto sopra la Home: righe numerate senza copertina, la Coda vuota accanto. */
    private fun album() = SchermataScatto.ALBUM.guscio()

    @Test fun unClicSelezionaIlDoppioClicEInvioSuonano() {
        val guscio = album()
        conFinestra(guscio, conBrano = false) { s, suono, tastiera ->
            s.clicIn(s.centroDi("Statico"))
            s.assesta()
            assertNotNull("la riga è selezionata", guscio.selezione.riga)
            assertEquals("un clic non suona", emptyList<String>(), suono.motore.comandi)

            s.doppioClicSu("Statico")
            s.assesta()
            assertEquals("apri finto5", suono.motore.comandi.firstOrNull())

            // Clic su un'altra riga: la selezione passa a lei e Invio la suona.
            val prima = guscio.selezione.riga
            s.clicIn(s.centroDi("Accensione"))
            s.assesta()
            assertTrue("una sola riga selezionata", guscio.selezione.riga != prima)
            assertTrue(s.premi(Key.Enter, finestra = tastiera::premuto))
            s.assesta()
            assertTrue(suono.motore.comandi.toString(), "apri finto1" in suono.motore.comandi)
            assertEquals("Accensione", suono.lettore.stato.value.brano?.titolo)
        }
    }

    @Test fun ilTastoDestroEMaiuscF10AprinoIlMenuDellaRiga() {
        val guscio = album()
        conFinestra(guscio, conBrano = false) { s, _, tastiera ->
            s.clicDestroSu("Statico")
            s.assesta()
            assertTrue(s.testi().toString(), s.testi().containsAll(listOf("Suona dopo", "Aggiungi in coda", "Aggiungi a playlist")))
            assertNotNull("il tasto destro seleziona anche la riga", guscio.selezione.riga)
            s.premi(Key.Escape)
            s.assesta()
            assertFalse("Suona dopo" in s.testi())
            assertTrue(s.premi(Key.F10, maiusc = true, finestra = tastiera::premuto))
            s.assesta()
            assertTrue("Maiusc+F10 riapre il menu della riga selezionata", "Suona dopo" in s.testi())
        }
    }

    @Test fun ilPlayCompareAlPassaggioDelMouseESempreNellaColonna() {
        conFinestra(album(), conBrano = false) { s, suono, _ ->
            assertFalse("Riproduci Statico" in s.descrizioni())
            s.passaSopra("Statico")
            s.assesta()
            assertTrue("al passaggio del mouse il play", "Riproduci Statico" in s.descrizioni())
            s.clicIn(s.centroDi("Riproduci Statico"))
            s.assesta()
            assertEquals("un clic sul play suona", "apri finto5", suono.motore.comandi.firstOrNull())
        }
        conFinestra(album(), conBrano = false, larghezza = 560, altezza = 800) { s, _, _ ->
            val d = s.descrizioni()
            assertTrue("nella colonna il play c'è sempre: $d", d.containsAll(listOf("Riproduci Statico", "Riproduci Accensione")))
        }
    }

    @Test fun spazioNonSuonaMentreSiScrive() {
        val guscio = StatoGuscioPc(Scheda.HOME)
        conFinestra(guscio, conBrano = true) { s, suono, tastiera ->
            val comandi = suono.motore.comandi.size
            assertTrue(s.premi(Key.K, ctrl = true, finestra = tastiera::premuto))
            s.assesta()
            assertEquals(Scheda.CERCA, guscio.nav.scheda)
            assertTrue("Ctrl+K mette il cursore nella barra di ricerca", guscio.scrive)
            assertFalse("Spazio resta al campo", tastiera.premuto(spazio()))
            s.premi(Key.Spacebar, finestra = tastiera::premuto)
            s.assesta()
            assertEquals("niente pausa mentre si scrive", comandi, suono.motore.comandi.size)
            // Un clic su una riga della Coda toglie il cursore dal campo: Spazio torna play/pausa.
            s.clicIn(s.centroDi("Statico"))
            s.assesta()
            assertFalse(guscio.scrive)
            assertTrue(s.premi(Key.Spacebar, finestra = tastiera::premuto))
            s.assesta()
            assertEquals("pausa", suono.motore.comandi.last())
            // Ctrl+freccia destra: il brano dopo.
            assertTrue(s.premi(Key.DirectionRight, ctrl = true, finestra = tastiera::premuto))
            s.assesta()
            assertEquals("Cromo e ruggine", suono.lettore.stato.value.brano?.titolo)
        }
    }

    @Test fun trascinareUnaRigaSullaCodaLaAccoda() {
        val guscio = album()
        conFinestra(guscio, conBrano = false) { s, suono, _ ->
            val da = s.centroDi("Statico")
            val a = s.centroDi("Coda vuota")
            s.trascina(da, a, lascia = false)
            s.assesta()
            assertTrue(guscio.trascinamento.inCorso)
            assertTrue("il puntatore è sulla Coda", guscio.trascinamento.sopraLaCoda)
            assertTrue("il brano segue il puntatore", s.testi().count { it == "Statico" } >= 2)
            s.rilascia(a)
            s.assesta()
            assertFalse(guscio.trascinamento.inCorso)
            assertEquals(listOf("Statico"), suono.lettore.coda.value.brani.map { it.titolo })
            assertEquals("In coda: Statico", avvisi.attuale?.testo)
            assertEquals("accodare non suona", emptyList<String>(), suono.motore.comandi)
        }
    }

    /** Se la riga sparisce a metà trascinamento (la scheda cambia) il trascinamento finisce: niente etichetta appesa né disposizione bloccata. */
    @Test fun unTrascinamentoInterrottoNonResta() {
        val guscio = album()
        conFinestra(guscio, conBrano = false) { s, suono, _ ->
            s.trascina(s.centroDi("Statico"), s.centroDi("Coda vuota"), lascia = false)
            s.assesta()
            assertTrue(guscio.trascinamento.inCorso)
            suSwing { guscio.scegliScheda(Scheda.CERCA) }
            s.assesta()
            assertFalse("la riga non è più composta", "Statico" in s.testi())
            assertFalse("la riga è uscita: il trascinamento è chiuso", guscio.trascinamento.inCorso)
            assertTrue("e non accoda niente", suono.lettore.coda.value.brani.isEmpty())
        }
    }

    /** La riga selezionata che esce dalla vista (Coda chiusa) non sposta un brano a caso quando la coda cambia. */
    @Test fun altGiuUsaLaCodaVivaNonQuellaDellUltimaComposizione() {
        val guscio = StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.CODA) }
        conFinestra(guscio, conBrano = true) { s, suono, tastiera ->
            fun ordine() = suono.lettore.coda.value.brani.map { it.titolo }
            s.clicIn(s.centroDi("Statico"))
            s.assesta()
            assertEquals(4, ordine().indexOf("Statico"))
            // Il pannello si chiude: la riga non è più composta ma resta selezionata; un brano esce dalla coda.
            assertTrue(s.premi(Key.Q, ctrl = true, finestra = tastiera::premuto))
            s.assesta()
            suSwing { suono.lettore.togli(1) }
            s.assesta()
            assertEquals(3, ordine().indexOf("Statico"))
            assertTrue(s.premi(Key.DirectionDown, alt = true, finestra = tastiera::premuto))
            s.assesta()
            assertEquals("si sposta il brano selezionato, non quello che ha preso il suo posto", 4, ordine().indexOf("Statico"))
        }
    }

    /** Con il menu ⋯ aperto Spazio e Invio non toccano la musica né la riga selezionata. */
    @OptIn(InternalComposeUiApi::class)
    @Test fun conIlMenuApertoSpazioEInvioRestanoAlMenu() {
        val guscio = album()
        conFinestra(guscio, conBrano = true) { s, suono, tastiera ->
            s.clicDestroSu("Statico")
            s.assesta()
            assertTrue("Suona dopo" in s.testi())
            assertTrue(guscio.livelloAperto)
            val comandi = suono.motore.comandi.size
            assertFalse(tastiera.premuto(spazio()))
            assertFalse(tastiera.premuto(KeyEvent(Key.Enter, KeyEventType.KeyDown)))
            assertEquals(comandi, suono.motore.comandi.size)
            s.clicSu("Aggiungi a playlist")
            s.assesta()
            assertTrue("Nuova playlist" in s.testi())
            assertTrue("anche la finestra delle playlist", guscio.livelloAperto)
            assertFalse(tastiera.premuto(spazio()))
            s.premi(Key.Escape)
            s.assesta()
            assertFalse(guscio.livelloAperto)
        }
    }

    @Test fun trascinareFuoriDallaCodaNonAccoda() {
        val guscio = album()
        conFinestra(guscio, conBrano = false) { s, suono, _ ->
            s.trascina(s.centroDi("Statico"), s.centroDi("Statico") + Offset(0f, 120f))
            s.assesta()
            assertFalse(guscio.trascinamento.inCorso)
            assertTrue(suono.lettore.coda.value.brani.isEmpty())
        }
    }

    @Test fun altSuEGiuSpostanoIlBranoSelezionatoNellaCoda() {
        val guscio = StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.CODA) }
        conFinestra(guscio, conBrano = true) { s, suono, tastiera ->
            fun ordine() = suono.lettore.coda.value.brani.map { it.titolo }
            assertEquals(4, ordine().indexOf("Statico"))
            s.clicIn(s.centroDi("Statico"))
            s.assesta()
            assertTrue(s.premi(Key.DirectionUp, alt = true, finestra = tastiera::premuto))
            s.assesta()
            assertEquals(3, ordine().indexOf("Statico"))
            assertTrue(s.premi(Key.DirectionUp, alt = true, finestra = tastiera::premuto))
            s.assesta()
            assertEquals("la selezione segue il brano spostato", 2, ordine().indexOf("Statico"))
            assertTrue(s.premi(Key.DirectionDown, alt = true, finestra = tastiera::premuto))
            s.assesta()
            assertEquals(3, ordine().indexOf("Statico"))
            // Un doppio clic nella Coda salta al brano.
            s.doppioClicSu("Accensione")
            s.assesta()
            assertEquals("Accensione", suono.lettore.stato.value.brano?.titolo)
        }
    }

    @Test fun leFileOrizzontaliHannoLeFrecceEScorronoConMaiuscERotella() {
        conFinestra(StatoGuscioPc(Scheda.HOME), conBrano = false) { s, _, _ ->
            assertTrue("Ascoltati di recente" in s.testi())
            val primaCarta = s.testi().let { t -> t[t.indexOf("Ascoltati di recente") + 1] }
            assertFalse("Scorri avanti" in s.descrizioni())
            s.passaSopra(primaCarta)
            s.assesta()
            assertTrue("al passaggio del mouse la freccia avanti", "Scorri avanti" in s.descrizioni())
            assertFalse("all'inizio niente freccia indietro", "Scorri indietro" in s.descrizioni())
            val sopraLaFila = s.centroDi(primaCarta)
            s.clicIn(s.centroDi("Scorri avanti"))
            s.assesta()
            assertTrue("la fila è scorsa: ora si torna indietro", "Scorri indietro" in s.descrizioni())
            s.clicIn(s.centroDi("Scorri indietro"))
            s.assesta()
            assertFalse("di nuovo all'inizio", "Scorri indietro" in s.descrizioni())
            // Maiusc+rotella: Compose la passa come spostamento orizzontale (ComposeSceneMediator), la fila lo prende.
            s.rotella(sopraLaFila, Offset(3f, 0f))
            s.assesta()
            assertTrue("Maiusc+rotella scorre la fila", "Scorri indietro" in s.descrizioni())
        }
    }

    /** Il telefono non ha gesti del PC: senza guscio del PC le righe non ricevono niente (nessun LocalGestiScrivania). */
    @Test fun senzaGuscioNessunGestoDelPc() {
        SuonoDiScena(servizi.cartellaDati, conBrano = false).use { suono ->
            ScenaSenzaSchermo(800, 600, 1f) {
                RadicePc(servizi, avvisi, suono = suono.finestra) { assertNull(it.fonoteca.ui.LocalGestiScrivania.current) }
            }.use { it.assesta() }
        }
    }
}
