package it.fonoteca.pc.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le scorciatoie della tabella del layout e la regola "mentre si scrive il tasto è del campo". */
class TastieraPcTest {
    @Test fun laTabellaDelLayout() {
        val attese = mapOf(
            Tasto(Key.Spacebar) to AzioneTasto.PLAY_PAUSA,
            Tasto(Key.DirectionLeft, ctrl = true) to AzioneTasto.PRECEDENTE,
            Tasto(Key.DirectionRight, ctrl = true) to AzioneTasto.SUCCESSIVO,
            Tasto(Key.DirectionLeft, maiusc = true) to AzioneTasto.INDIETRO_10,
            Tasto(Key.DirectionRight, maiusc = true) to AzioneTasto.AVANTI_10,
            Tasto(Key.DirectionUp, ctrl = true) to AzioneTasto.VOLUME_SU,
            Tasto(Key.DirectionDown, ctrl = true) to AzioneTasto.VOLUME_GIU,
            Tasto(Key.K, ctrl = true) to AzioneTasto.CERCA,
            Tasto(Key.L, ctrl = true) to AzioneTasto.CERCA,
            Tasto(Key.F, ctrl = true) to AzioneTasto.CERCA,
            Tasto(Key.Q, ctrl = true) to AzioneTasto.CODA,
            Tasto(Key.T, ctrl = true) to AzioneTasto.TESTO,
            Tasto(Key.F11) to AzioneTasto.IN_ASCOLTO,
            Tasto(Key.Enter) to AzioneTasto.SUONA_SELEZIONATO,
            Tasto(Key.NumPadEnter) to AzioneTasto.SUONA_SELEZIONATO,
            Tasto(Key.F10, maiusc = true) to AzioneTasto.MENU_SELEZIONATO,
            Tasto(Key.DirectionUp, alt = true) to AzioneTasto.SPOSTA_SU,
            Tasto(Key.DirectionDown, alt = true) to AzioneTasto.SPOSTA_GIU,
        )
        for ((tasto, azione) in attese) assertEquals("$tasto", azione, azioneDel(tasto))
    }

    /** I modificatori devono essere esatti: Ctrl+Alt (AltGr) non è Ctrl, frecce e lettere da sole non fanno niente. */
    @Test fun soloIModificatoriEsatti() {
        val nessuna = listOf(
            Tasto(Key.K), Tasto(Key.Q), Tasto(Key.DirectionLeft), Tasto(Key.DirectionUp), Tasto(Key.F10),
            Tasto(Key.K, ctrl = true, alt = true), Tasto(Key.DirectionLeft, ctrl = true, maiusc = true),
            Tasto(Key.Spacebar, ctrl = true), Tasto(Key.Enter, maiusc = true), Tasto(Key.F11, alt = true),
            Tasto(Key.DirectionLeft, alt = true), Tasto(Key.Escape),
        )
        for (t in nessuna) assertNull("$t", azioneDel(t))
    }

    /** Mentre si scrive Spazio, frecce, Invio e Maiusc+F10 restano al campo; cerca, coda, testo e F11 valgono. */
    @Test fun mentreSiScriveITastiDelCampoRestanoAlCampo() {
        assertNull(azionePerLaFinestra(Tasto(Key.Spacebar), scrive = true))
        assertNull(azionePerLaFinestra(Tasto(Key.DirectionLeft, ctrl = true), scrive = true))
        assertNull(azionePerLaFinestra(Tasto(Key.DirectionRight, maiusc = true), scrive = true))
        assertNull(azionePerLaFinestra(Tasto(Key.DirectionUp, ctrl = true), scrive = true))
        assertNull(azionePerLaFinestra(Tasto(Key.Enter), scrive = true))
        assertNull(azionePerLaFinestra(Tasto(Key.F10, maiusc = true), scrive = true))
        assertNull(azionePerLaFinestra(Tasto(Key.DirectionDown, alt = true), scrive = true))
        assertEquals(AzioneTasto.CERCA, azionePerLaFinestra(Tasto(Key.K, ctrl = true), scrive = true))
        assertEquals(AzioneTasto.CODA, azionePerLaFinestra(Tasto(Key.Q, ctrl = true), scrive = true))
        assertEquals(AzioneTasto.TESTO, azionePerLaFinestra(Tasto(Key.T, ctrl = true), scrive = true))
        assertEquals(AzioneTasto.IN_ASCOLTO, azionePerLaFinestra(Tasto(Key.F11), scrive = true))
        assertEquals(AzioneTasto.PLAY_PAUSA, azionePerLaFinestra(Tasto(Key.Spacebar), scrive = false))
        val delCampo = AzioneTasto.entries.filter { it.delCampo }.toSet()
        assertEquals(AzioneTasto.entries.toSet() - setOf(AzioneTasto.CERCA, AzioneTasto.CODA, AzioneTasto.TESTO, AzioneTasto.IN_ASCOLTO), delCampo)
    }

    /**
     * Tenere premuto un tasto manda un KeyDown dopo l'altro senza KeyUp: le azioni che aprono brani (successivo,
     * precedente, play, ricerca...) scattano una volta sola; volume e salti si ripetono. Dopo il rilascio il tasto vale di nuovo.
     */
    @OptIn(InternalComposeUiApi::class)
    @Test fun tenendoPremutoUnTastoLeAzioniPesantiNonSiRipetono() {
        val guscio = StatoGuscioPc(it.fonoteca.ui.Scheda.HOME)
        val volume = VolumePc(40)
        var ora = 0L
        val tastiera = TastieraPc(guscio, { null }, { volume }, oraNs = { ora })
        fun giu(k: Key, ctrl: Boolean = true) = KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = ctrl)
        fun su(k: Key, ctrl: Boolean = true) = KeyEvent(k, KeyEventType.KeyUp, isCtrlPressed = ctrl)
        assertTrue(tastiera.premuto(giu(Key.K)))
        ora += 33_000_000
        assertTrue("la ripetizione è presa ma non fa niente", tastiera.premuto(giu(Key.K)))
        assertTrue(tastiera.premuto(giu(Key.K)))
        assertEquals(1, guscio.richiesteRicerca)
        assertFalse(tastiera.premuto(su(Key.K)))
        assertTrue(tastiera.premuto(giu(Key.K)))
        assertEquals("dopo il rilascio vale di nuovo", 2, guscio.richiesteRicerca)
        // Un rilascio andato perso (finestra uscita dal fuoco col tasto giù) non blocca il tasto per sempre.
        ora += 5_000_000_000
        assertTrue(tastiera.premuto(giu(Key.K)))
        assertEquals(3, guscio.richiesteRicerca)
        // Il volume si ripete.
        assertTrue(tastiera.premuto(giu(Key.DirectionUp)))
        assertTrue(tastiera.premuto(giu(Key.DirectionUp)))
        assertEquals(50, volume.percento)
        // Senza riga selezionata Invio non è preso, né la prima volta né ripetuto: resta a chi ha il fuoco.
        assertFalse(tastiera.premuto(giu(Key.Enter, ctrl = false)))
        assertFalse(tastiera.premuto(giu(Key.Enter, ctrl = false)))
    }

    /** Con il menu ⋯ aperto o un tasto raggiunto con Tab, Spazio e Invio sono di chi sta sopra. */
    @OptIn(InternalComposeUiApi::class)
    @Test fun conUnLivelloApertoOUnElementoColFuocoInvioESpazioRestanoLoro() {
        val guscio = StatoGuscioPc(it.fonoteca.ui.Scheda.HOME)
        var suonata = 0
        guscio.selezione.seleziona(1, AzioniRiga({ suonata++ }, {}, null))
        val tastiera = TastieraPc(guscio, { null }, { null })
        fun invio() = KeyEvent(Key.Enter, KeyEventType.KeyDown)
        guscio.livelloAperto = true
        assertFalse(tastiera.premuto(invio()))
        assertEquals(0, suonata)
        guscio.livelloAperto = false
        guscio.fuocoSuElemento = true
        assertFalse(tastiera.premuto(invio()))
        assertEquals(0, suonata)
        guscio.fuocoSuElemento = false
        assertTrue(tastiera.premuto(invio()))
        assertEquals(1, suonata)
    }

    @Test fun ilSaltoDiDieciSecondiRestaNelBrano() {
        assertEquals(72_000L, posizioneDopoSalto(62_000, 201_000, 10_000))
        assertEquals(52_000L, posizioneDopoSalto(62_000, 201_000, -10_000))
        assertEquals(0L, posizioneDopoSalto(4_000, 201_000, -10_000))
        assertEquals(201_000L, posizioneDopoSalto(198_000, 201_000, 10_000))
        // Durata ancora ignota: avanti senza tetto.
        assertEquals(15_000L, posizioneDopoSalto(5_000, 0, 10_000))
    }

    /** Il volume da tastiera va a passi del 5 % come la rotella. */
    @Test fun ilVolumeDaTastieraAPassiDelCinque() {
        val volume = VolumePc(47)
        val guscio = StatoGuscioPc()
        val tastiera = TastieraPc(guscio, { null }, { volume })
        assertTrue(tastiera.esegui(AzioneTasto.VOLUME_SU))
        assertEquals(50, volume.percento)
        assertTrue(tastiera.esegui(AzioneTasto.VOLUME_SU))
        assertEquals(55, volume.percento)
        assertTrue(tastiera.esegui(AzioneTasto.VOLUME_GIU))
        assertEquals(50, volume.percento)
        // Senza lettore Spazio non è preso: resta a chi ha il fuoco.
        assertFalse(tastiera.esegui(AzioneTasto.PLAY_PAUSA))
        // Senza riga selezionata Invio non è preso.
        assertFalse(tastiera.esegui(AzioneTasto.SUONA_SELEZIONATO))
    }

    /** Ctrl+K sceglie la scheda Cerca e chiede il fuoco; Ctrl+Q apre e chiude la Coda; nella striscia chiedono di allargare. */
    @Test fun cercaCodaETestoDaTastiera() {
        val guscio = StatoGuscioPc(it.fonoteca.ui.Scheda.HOME)
        var allargata = 0
        val tastiera = TastieraPc(guscio, { null }, { null }, allarga = { allargata++ })
        guscio.misura(1000f, 750f)
        assertTrue(tastiera.esegui(AzioneTasto.CERCA))
        assertEquals(it.fonoteca.ui.Scheda.CERCA, guscio.nav.scheda)
        assertEquals(1, guscio.richiesteRicerca)
        val d = guscio.disposizione!!
        assertTrue(tastiera.esegui(AzioneTasto.CODA))
        assertEquals(Linguetta.CODA, guscio.pannello.visibile(d))
        assertTrue(tastiera.esegui(AzioneTasto.CODA))
        assertNull(guscio.pannello.visibile(d))
        assertTrue(tastiera.esegui(AzioneTasto.TESTO))
        assertEquals(Linguetta.TESTO, guscio.pannello.visibile(d))
        assertEquals(0, allargata)
        // Sopra la vista In ascolto Ctrl+Q la chiude e mostra la Coda.
        guscio.apriInAscolto()
        assertTrue(tastiera.esegui(AzioneTasto.CODA))
        assertFalse(guscio.inAscolto)
        assertEquals(Linguetta.CODA, guscio.pannello.visibile(d))
        // Nella striscia: la linguetta scelta e la finestra da allargare.
        guscio.misura(400f, 300f)
        assertTrue(tastiera.esegui(AzioneTasto.TESTO))
        assertEquals(Linguetta.TESTO, guscio.pannello.linguetta)
        assertTrue(tastiera.esegui(AzioneTasto.CERCA))
        assertEquals(2, allargata)
    }
}
