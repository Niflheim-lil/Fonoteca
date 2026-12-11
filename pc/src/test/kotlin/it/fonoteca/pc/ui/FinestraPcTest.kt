package it.fonoteca.pc.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import it.fonoteca.pc.FinestraSalvata
import it.fonoteca.pc.MotoreGrafico
import it.fonoteca.pc.Riquadro
import it.fonoteca.player.StatoPlayer
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.ui.Scheda
import java.awt.Canvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lo schermo intero e la puntina finti, per le prove dei tasti e del guscio senza una finestra di Windows. */
class FinestraFinta : ComandiFinestra {
    override var sempreInPrimoPiano by mutableStateOf(false)
    override var schermoIntero by mutableStateOf(false)
    var cambiPuntina = 0
    override fun cambiaSempreInPrimoPiano() { sempreInPrimoPiano = !sempreInPrimoPiano; cambiPuntina++ }
    override fun impostaSchermoIntero(attivo: Boolean) { schermoIntero = attivo }
}

/** La finestra completa della W11 senza Windows: memoria, schermo intero, Testo staccato, F11, menu dell'area di notifica. */
class FinestraPcTest {
    private val largo = disposizione(1600f, 900f)
    private val barra = disposizione(1280f, 800f)

    @Test fun laMisuraLiberaSoloDaFinestraLibera() {
        val s = WindowState(WindowPlacement.Floating, false, WindowPosition(-1700.dp, 80.dp), DpSize(1280.dp, 800.dp))
        assertEquals(Riquadro(-1700, 80, 1280, 800), riquadroDaStato(s))
        s.placement = WindowPlacement.Maximized
        assertNull("ingrandita: si ricorda la misura di prima", riquadroDaStato(s))
        s.placement = WindowPlacement.Floating
        s.isMinimized = true
        assertNull("ridotta a icona Windows la porta a -32000", riquadroDaStato(s))
        assertNull(riquadroDaStato(WindowState(position = WindowPosition.PlatformDefault)))
    }

    @Test fun statoRiportaLaMisuraVeraAncheSottoIlMinimo() {
        // MISURA 250x700 con la finestra già al minimo: Windows la lascia a 360 dp e lo stato di Compose, senza nessun
        // cambio di misura da ricevere, resta a 250. STATO deve dire 360.
        val chiesta = WindowState(WindowPlacement.Floating, false, WindowPosition(100.dp, 50.dp), DpSize(250.dp, 700.dp))
        val vera = Canvas().apply { setSize(360, 700) }
        assertEquals(360 to 700, AzioniFinestraPc.misuraVera(vera, chiesta))
        assertEquals("senza la finestra di AWT, quella dello stato", 250 to 700, AzioniFinestraPc.misuraVera(null, chiesta))
        assertEquals(0 to 0, AzioniFinestraPc.misuraVera(null, null))
    }

    @Test fun tabellaEPannelloLiDecideLaLarghezzaDellaFinestra() {
        // Lo stato della finestra dà la misura esterna; senza stato (foto e prove) decide il contenuto.
        val f = FinestraPc()
        assertNull(f.larghezzaFinestra)
        f.stato = WindowState(WindowPlacement.Floating, false, WindowPosition(0.dp, 0.dp), DpSize(880.dp, 800.dp))
        assertEquals(880f, f.larghezzaFinestra)
        // Il guscio con la finestra da 880 (contenuto di circa 866 dp, bordi di Windows tolti): tabella e pannello
        // accanto; da 860 né l'una né l'altro (W15b).
        val guscio = StatoGuscioPc()
        val a880 = guscio.misura(866f, 761f, f.larghezzaFinestra!!)
        assertTrue(a880.tabella)
        assertTrue(a880.pannelloAccanto)
        f.stato!!.size = DpSize(860.dp, 800.dp)
        val a860 = guscio.misura(846f, 761f, f.larghezzaFinestra!!)
        assertFalse(a860.tabella)
        assertFalse(a860.pannelloAccanto)
    }

    @Test fun segueLaMisuraLiberaETieneQuellaDiPrimaDaIngrandita() {
        val f = FinestraPc(FinestraSalvata(Riquadro(10, 20, 900, 700)))
        val s = WindowState(WindowPlacement.Floating, false, WindowPosition(100.dp, 50.dp), DpSize(1000.dp, 750.dp))
        f.stato = s
        f.segui(s)
        assertEquals(Riquadro(100, 50, 1000, 750), f.riquadroLibero)
        s.placement = WindowPlacement.Maximized
        s.size = DpSize(1920.dp, 1032.dp)
        f.segui(s)
        assertEquals(Riquadro(100, 50, 1000, 750), f.riquadroLibero)
        assertTrue(f.massimizzata)
    }

    @Test fun loSchermoInteroTornaComEraEDaIngranditaSiRicordaIngrandita() {
        val f = FinestraPc()
        val s = WindowState(placement = WindowPlacement.Maximized)
        f.stato = s
        f.impostaSchermoIntero(true)
        assertTrue(f.schermoIntero)
        assertTrue("sotto lo schermo intero resta ingrandita", f.massimizzata)
        f.impostaSchermoIntero(true)
        f.impostaSchermoIntero(false)
        assertEquals(WindowPlacement.Maximized, s.placement)
        s.placement = WindowPlacement.Floating
        f.impostaSchermoIntero(true)
        assertFalse(f.massimizzata)
        f.impostaSchermoIntero(false)
        assertEquals(WindowPlacement.Floating, s.placement)
    }

    @Test fun leScelteSiScrivonoSubitoESiRicordanoConIlGuscio() {
        var scritte = 0
        val f = FinestraPc(FinestraSalvata(chiudiNelVassoio = false)) { scritte++ }
        f.cambiaSempreInPrimoPiano()
        f.cambiaChiudiNelVassoio(true)
        f.cambiaMotoreGrafico(MotoreGrafico.SOFTWARE)
        assertEquals(3, scritte)
        f.nascondi()
        assertFalse(f.visibile)
        f.mostra()
        assertTrue(f.visibile)

        val g = StatoGuscioPc(Scheda.HOME)
        g.scegliScheda(Scheda.LIBRERIA)
        g.pannello.scegli(Linguetta.TESTO)
        g.pannello.staccaTesto()
        g.pannello.chiudi()
        f.riquadroLibero = Riquadro(1, 2, 800, 600)
        val salvata = f.salvata(g)
        assertEquals(FinestraSalvata(Riquadro(1, 2, 800, 600), false, "LIBRERIA", false, "TESTO", true, true, true, MotoreGrafico.SOFTWARE), salvata)

        val dopo = StatoGuscioPc().apply { ripristina(salvata) }
        assertEquals(Scheda.LIBRERIA, dopo.nav.scheda)
        assertEquals(Linguetta.TESTO, dopo.pannello.linguetta)
        assertEquals(false, dopo.pannello.sceltaFatta)
        assertTrue(dopo.pannello.testoStaccato)
        assertNull("chiuso a mano resta chiuso", dopo.pannello.visibile(largo))
        val ripresa = FinestraPc(salvata)
        assertTrue(ripresa.sempreInPrimoPiano)
        assertTrue(ripresa.chiudiNelVassoio)
        assertEquals(MotoreGrafico.SOFTWARE, ripresa.motoreGrafico)
    }

    @Test fun unaMemoriaVuotaOStranaLasciaIlGuscioDiPartenza() {
        val g = StatoGuscioPc().apply { ripristina(FinestraSalvata(scheda = "ALTROVE", linguetta = "NIENTE")) }
        assertEquals(Scheda.HOME, g.nav.scheda)
        assertEquals(Linguetta.CODA, g.pannello.linguetta)
        assertNull(g.pannello.sceltaFatta)
        assertEquals("da 1160 decide il layout: aperto", Linguetta.CODA, g.pannello.visibile(barra))
    }

    @Test fun ilTestoStaccatoStaAccantoSoloNelloSchermoLargo() {
        val p = StatoPannello()
        p.scegli(Linguetta.IN_ASCOLTO)
        p.scegli(Linguetta.TESTO)
        p.staccaTesto()
        assertTrue(p.testoAccanto(largo))
        assertEquals("nel pannello resta l'ultima delle altre", Linguetta.IN_ASCOLTO, p.visibile(largo))
        assertEquals(setOf(Linguetta.IN_ASCOLTO, Linguetta.TESTO), p.inVista(largo))
        // Sotto 1560 il Testo torna una linguetta, quella scelta.
        assertFalse(p.testoAccanto(barra))
        assertEquals(Linguetta.TESTO, p.visibile(barra))
        assertEquals(setOf(Linguetta.TESTO), p.inVista(barra))
        // L'isteresi dello schermo largo: da largo si resta largo fino a 1548.
        assertTrue(p.testoAccanto(disposizione(1550f, 900f, largo)))
        assertFalse(p.testoAccanto(disposizione(1550f, 900f, barra)))
        // Mai nella striscia, mai a pannello chiuso.
        assertFalse(p.testoAccanto(disposizione(1600f, 300f)))
        p.chiudi()
        assertFalse(p.testoAccanto(largo))
        assertTrue(p.inVista(largo).isEmpty())
    }

    @Test fun iTastiCodaETestoConIlTestoAccanto() {
        val p = StatoPannello()
        p.scegli(Linguetta.TESTO)
        p.staccaTesto()
        assertEquals(Linguetta.CODA, p.visibile(largo))
        // Coda e Testo sono in vista: il loro tasto chiude il pannello, tutte e due le colonne.
        p.apriOChiudi(Linguetta.TESTO, largo)
        assertNull(p.visibile(largo))
        assertTrue(p.testoStaccato)
        // Riaperto dal Testo (Ctrl+T), il Testo torna accanto e la Coda nel pannello.
        p.apriOChiudi(Linguetta.TESTO, largo)
        assertEquals(setOf(Linguetta.CODA, Linguetta.TESTO), p.inVista(largo))
        p.apriOChiudi(Linguetta.IN_ASCOLTO, largo)
        assertEquals(Linguetta.IN_ASCOLTO, p.visibile(largo))
        p.apriOChiudi(Linguetta.CODA, largo)
        assertEquals(Linguetta.CODA, p.visibile(largo))
        p.apriOChiudi(Linguetta.CODA, largo)
        assertNull(p.visibile(largo))
        // Rimesso nel pannello, il Testo è la linguetta in vista.
        p.riattaccaTesto()
        assertFalse(p.testoStaccato)
        assertEquals(Linguetta.TESTO, p.visibile(largo))
        assertEquals(setOf(Linguetta.TESTO), p.inVista(largo))
    }

    @Test fun ilTestoAccantoTogliePostoAlContenuto() {
        // Con le isole: 8 dp a sinistra, la libreria da 340 (schermo largo), 8 fra le isole, 8 a destra; pannello e Testo 340 più 8 ciascuno.
        assertEquals(1600.dp - 364.dp - 348.dp, larghezzaContenuto(1600.dp, largo, pannelloInVista = true))
        assertEquals(1600.dp - 364.dp - 348.dp - 348.dp, larghezzaContenuto(1600.dp, largo, pannelloInVista = true, testoAccanto = true))
        assertEquals("senza pannello niente colonne", 1236.dp, larghezzaContenuto(1600.dp, largo, pannelloInVista = false, testoAccanto = true))
    }

    @Test fun f11ApreInAscoltoASchermoInteroELoChiude() {
        val g = StatoGuscioPc(Scheda.HOME).apply { misura(1280f, 800f) }
        val f = FinestraFinta()
        val t = TastieraPc(g, { null }, { null }, finestra = f)
        assertTrue(t.esegui(AzioneTasto.IN_ASCOLTO))
        assertTrue(g.inAscolto)
        assertTrue(f.schermoIntero)
        assertTrue(t.esegui(AzioneTasto.IN_ASCOLTO))
        assertFalse(g.inAscolto)
        assertFalse(f.schermoIntero)
        // Vista aperta col clic sulla copertina: F11 la porta a schermo intero, senza chiuderla.
        g.apriInAscolto()
        t.esegui(AzioneTasto.IN_ASCOLTO)
        assertTrue(g.inAscolto)
        assertTrue(f.schermoIntero)
        // Vista chiusa con la sua freccia, ancora a schermo intero: F11 la riapre.
        g.chiudiInAscolto()
        t.esegui(AzioneTasto.IN_ASCOLTO)
        assertTrue(g.inAscolto)
        assertTrue(f.schermoIntero)
    }

    @Test fun nellaStrisciaF11NonFaNienteNeancheConLaFinestra() {
        val g = StatoGuscioPc(Scheda.HOME).apply { misura(400f, 300f) }
        val f = FinestraFinta()
        assertFalse(TastieraPc(g, { null }, { null }, finestra = f).esegui(AzioneTasto.IN_ASCOLTO))
        assertFalse(g.inAscolto)
        assertFalse(f.schermoIntero)
    }

    @Test fun ilMenuDellAreaDiNotifica() {
        val brano = Brano(Fonte.YOUTUBE_MUSIC, "x", "Onde corte", listOf("I Segnali Lontani"), "Onde corte", 200, null)
        assertEquals(listOf("Apri", "Play", "Successivo", "Esci"), vociVassoio(StatoPlayer()).map { it.testo })
        assertEquals("senza brano Play e Successivo spenti", listOf(true, false, false, true), vociVassoio(StatoPlayer()).map { it.attiva })
        val suona = vociVassoio(StatoPlayer(brano, inRiproduzione = true, haSuccessivo = true))
        assertEquals(listOf("Apri", "Pausa", "Successivo", "Esci"), suona.map { it.testo })
        assertTrue(suona.all { it.attiva })
        assertEquals("Brotify", suggerimentoVassoio(StatoPlayer()))
        assertEquals("Brotify: Onde corte", suggerimentoVassoio(StatoPlayer(brano)))
        assertTrue(suggerimentoVassoio(StatoPlayer(brano.copy(titolo = "x".repeat(300)))).length <= 127)
        // Fase 3: sotto, l'importazione da Spotify in corso; con un titolo lunghissimo la sua riga resta intera.
        assertEquals("Brotify\nSpotify: 10 di 20", suggerimentoVassoio(StatoPlayer(), "Spotify: 10 di 20"))
        assertEquals("Brotify: Onde corte\nSpotify: 10 di 20", suggerimentoVassoio(StatoPlayer(brano), "Spotify: 10 di 20"))
        val lungo = suggerimentoVassoio(StatoPlayer(brano.copy(titolo = "x".repeat(300))), "Spotify: 1500 di 2000")
        assertTrue(lungo.length <= 127 && lungo.endsWith("\nSpotify: 1500 di 2000"))
        // Z8: con un telefono abbinato anche la riga dell'allineamento; un nome lunghissimo non toglie il posto al titolo.
        assertEquals("Brotify\nAllineato con Redmi 12", suggerimentoVassoio(StatoPlayer(), allineamento = "Allineato con Redmi 12"))
        val tutto = suggerimentoVassoio(StatoPlayer(brano.copy(titolo = "x".repeat(300))), "Spotify: 1.500 di 2.000", "Allineato con " + "R".repeat(64))
        assertTrue(tutto, tutto.length <= 127 && tutto.startsWith("Brotify: x") && "\nSpotify: 1.500 di 2.000\nAllineato con R" in tutto)
    }

    @Test fun leAzioniDelMenu() {
        val fatte = mutableListOf<String>()
        val a = AzioniVassoio({ null }, apri = { fatte += "apri" }, esci = { fatte += "esci" })
        VoceVassoio.entries.forEach(a::esegui)
        assertEquals("senza lettore Play e Successivo non fanno niente", listOf("apri", "esci"), fatte)
    }
}
