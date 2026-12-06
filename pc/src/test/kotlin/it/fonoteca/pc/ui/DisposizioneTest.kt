package it.fonoteca.pc.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import it.fonoteca.pc.ui.LayoutFinestra.BARRA
import it.fonoteca.pc.ui.LayoutFinestra.COLONNA
import it.fonoteca.pc.ui.LayoutFinestra.ICONE
import it.fonoteca.pc.ui.LayoutFinestra.LARGO
import it.fonoteca.pc.ui.LayoutFinestra.STRISCIA
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.pagine.Destinazione
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le soglie del layout del 26/11 con l'isteresi di 12 dp per lato, e le regole del pannello a destra. */
class DisposizioneTest {
    /** Il layout dopo una serie di larghezze (altezza 800), partendo senza misura di prima. */
    private fun dopo(vararg larghezze: Float): Disposizione =
        larghezze.fold(null as Disposizione?) { prima, l -> disposizione(l, 800f, prima) }!!

    @Test fun primaMisuraSenzaIsteresi() {
        val casi = listOf(400f to COLONNA, 639f to COLONNA, 640f to ICONE, 1159f to ICONE, 1160f to BARRA, 1559f to BARRA, 1560f to LARGO, 2560f to LARGO)
        for ((l, atteso) in casi) assertEquals("$l", atteso, disposizione(l, 800f).layout)
        assertFalse(disposizione(879f, 800f).pannelloAccanto)
        assertTrue(disposizione(880f, 800f).pannelloAccanto)
        assertEquals(STRISCIA, disposizione(1280f, 319f).layout)
        assertEquals(BARRA, disposizione(1280f, 320f).layout)
    }

    /** L'esempio del piano: 645 resta colonna se veniva dalla colonna e resta icone se veniva dalle icone. */
    @Test fun soglia640ConDodiciDpPerLato() {
        assertEquals(COLONNA, dopo(600f, 645f).layout)
        assertEquals(ICONE, dopo(700f, 645f).layout)
        // Da colonna si passa alle icone solo da 652; dalle icone si torna alla colonna solo sotto 628.
        assertEquals(COLONNA, dopo(600f, 651f).layout)
        assertEquals(ICONE, dopo(600f, 652f).layout)
        assertEquals(ICONE, dopo(700f, 628f).layout)
        assertEquals(COLONNA, dopo(700f, 627f).layout)
        // Avanti e indietro vicino alla soglia: nessun salto.
        assertEquals(ICONE, dopo(700f, 635f, 645f, 630f, 650f).layout)
        assertEquals(COLONNA, dopo(600f, 645f, 635f, 650f, 630f).layout)
    }

    @Test fun leAltreSoglieInLarghezza() {
        assertEquals(ICONE, dopo(1000f, 1170f).layout)
        assertEquals(BARRA, dopo(1000f, 1172f).layout)
        assertEquals(BARRA, dopo(1300f, 1150f).layout)
        assertEquals(ICONE, dopo(1300f, 1147f).layout)
        assertEquals(BARRA, dopo(1300f, 1570f).layout)
        assertEquals(LARGO, dopo(1300f, 1572f).layout)
        assertEquals(LARGO, dopo(1600f, 1548f).layout)
        assertEquals(BARRA, dopo(1600f, 1547f).layout)
        // Un salto lungo attraversa più soglie in un colpo.
        assertEquals(COLONNA, dopo(1920f, 500f).layout)
        assertEquals(LARGO, dopo(500f, 1920f).layout)
    }

    /**
     * W15b, "pannello sulla finestra anche lui" (Claudio, 07/12): come la tabella, il pannello accanto lo decide la
     * finestra da 880, scendendo e salendo, senza isteresi. Il contenuto (circa 14 dp in meno per i bordi) non conta.
     */
    @Test fun pannelloAccantoDallaFinestraDa880SenzaIsteresi() {
        fun d(finestra: Float, prima: Disposizione?) = disposizione(finestra - 14f, 800f, prima, larghezzaFinestra = finestra)
        var x = d(1280f, null)
        x = d(880f, x)
        assertTrue("880 scendendo", x.pannelloAccanto)
        x = d(860f, x)
        assertFalse("860 scendendo", x.pannelloAccanto)
        x = d(500f, x)
        x = d(860f, x)
        assertFalse("860 salendo", x.pannelloAccanto)
        x = d(880f, x)
        assertTrue("880 salendo", x.pannelloAccanto)
        assertFalse(d(879f, d(1280f, null)).pannelloAccanto)
        assertTrue(d(880f, d(500f, null)).pannelloAccanto)
        // Senza la finestra di Windows (foto e prove) decide il contenuto, ora anche lui senza isteresi.
        assertTrue(dopo(800f, 880f).pannelloAccanto)
        assertFalse(dopo(1000f, 879f).pannelloAccanto)
    }

    @Test fun strisciaSotto320DiAltezzaConIsteresi() {
        var d = disposizione(1000f, 800f)
        d = disposizione(1000f, 315f, d)
        assertEquals(ICONE, d.layout)
        d = disposizione(1000f, 307f, d)
        assertEquals(STRISCIA, d.layout)
        d = disposizione(1000f, 331f, d)
        assertEquals(STRISCIA, d.layout)
        d = disposizione(1000f, 332f, d)
        assertEquals(ICONE, d.layout)
    }

    /** Nella striscia la fascia in larghezza resta ricordata: uscendone vale ancora la sua isteresi. */
    @Test fun laStrisciaRicordaLaFascia() {
        var d = disposizione(700f, 800f)
        d = disposizione(700f, 200f, d)
        assertEquals(STRISCIA, d.layout)
        assertEquals(ICONE, d.fascia)
        d = disposizione(630f, 200f, d)
        d = disposizione(630f, 800f, d)
        assertEquals(ICONE, d.layout)
    }

    @Test fun altezzaDellaBarraDelLettore() {
        assertEquals(64.dp, disposizione(500f, 800f).altezzaBarraLettore)
        assertEquals(80.dp, disposizione(1000f, 800f).altezzaBarraLettore)
        assertEquals(88.dp, disposizione(1200f, 800f).altezzaBarraLettore)
        assertEquals(88.dp, disposizione(1920f, 800f).altezzaBarraLettore)
    }
}

class StatoPannelloTest {
    private val colonna = disposizione(560f, 800f)
    private val icone = disposizione(760f, 700f)
    private val iconeConPannello = disposizione(1000f, 750f)
    private val barra = disposizione(1280f, 800f)
    private val largo = disposizione(1920f, 1080f)
    private val striscia = disposizione(1280f, 300f)

    @Test fun apertoDaSeDa1160ChiusoSotto() {
        val p = StatoPannello()
        assertNull(p.visibile(colonna))
        assertNull(p.visibile(icone))
        assertNull(p.visibile(iconeConPannello))
        assertEquals(Linguetta.CODA, p.visibile(barra))
        assertEquals(Linguetta.CODA, p.visibile(largo))
        assertNull(p.visibile(striscia))
    }

    @Test fun apribileDa880AccantoAlContenuto() {
        val p = StatoPannello()
        p.apriOChiudi(Linguetta.TESTO, iconeConPannello)
        assertEquals(Linguetta.TESTO, p.visibile(iconeConPannello))
        assertFalse(p.aPaginaIntera(iconeConPannello))
        // Lo stesso tasto lo richiude; quello dell'altra linguetta cambia linguetta.
        p.apriOChiudi(Linguetta.CODA, iconeConPannello)
        assertEquals(Linguetta.CODA, p.visibile(iconeConPannello))
        p.apriOChiudi(Linguetta.CODA, iconeConPannello)
        assertNull(p.visibile(iconeConPannello))
    }

    @Test fun chiusoAManoRestaChiusoAncheDoveSarebbeAperto() {
        val p = StatoPannello()
        p.chiudi()
        assertNull(p.visibile(barra))
        assertNull(p.visibile(largo))
    }

    @Test fun sotto880APaginaInteraUnaAllaVolta() {
        val p = StatoPannello()
        p.apriOChiudi(Linguetta.CODA, colonna)
        assertEquals(Linguetta.CODA, p.visibile(colonna))
        assertTrue(p.aPaginaIntera(colonna))
        p.scegli(Linguetta.TESTO)
        assertEquals(Linguetta.TESTO, p.visibile(colonna))
        p.chiudi()
        assertNull(p.visibile(colonna))
        assertFalse(p.aPaginaIntera(colonna))
    }

    /** Da due parti a una resta in vista l'ultima usata; allargando di nuovo tornano tutte e due. */
    @Test fun quandoDueDiventanoUnaRestaLUltimaUsata() {
        val p = StatoPannello()
        p.usato(Parte.PANNELLO)
        assertEquals(Linguetta.CODA, p.visibile(icone))
        p.usato(Parte.CONTENUTO)
        assertNull(p.visibile(icone))
        assertEquals(Linguetta.CODA, p.visibile(barra))
        // Il pannello usato in una finestra larga resta aperto anche dove il layout lo terrebbe chiuso.
        p.usato(Parte.PANNELLO)
        assertEquals(Linguetta.CODA, p.visibile(iconeConPannello))
    }

    @Test fun scegliereUnaSchedaPortaInVistaIlContenuto() {
        val g = StatoGuscioPc(Scheda.HOME)
        g.pannello.apriOChiudi(Linguetta.CODA, colonna)
        assertTrue(g.pannello.aPaginaIntera(colonna))
        g.scegliScheda(Scheda.CERCA)
        assertEquals(Scheda.CERCA, g.nav.scheda)
        assertNull(g.pannello.visibile(colonna))
        // Il pannello resta aperto: allargando torna accanto al contenuto.
        assertEquals(Linguetta.CODA, g.pannello.visibile(iconeConPannello))
    }

    @Test fun ilGuscioRicordaLaDisposizionePerLIsteresi() {
        val g = StatoGuscioPc()
        assertNull(g.disposizione)
        assertEquals(ICONE, g.misura(700f, 800f).layout)
        assertEquals(ICONE, g.misura(630f, 800f).layout)
        assertEquals(COLONNA, g.misura(627f, 800f).layout)
        assertEquals(COLONNA, g.disposizione?.layout)
    }

    private val a1280 = disposizione(1280f, 800f)
    private val a700 = disposizione(700f, 800f)

    @Test fun ilPannelloSiApreDaSoloDa1160() {
        val p = StatoPannello()
        assertEquals(Linguetta.CODA, p.visibile(a1280))
        assertNull(p.visibile(a700))
        assertNull(p.visibile(disposizione(1000f, 800f)))
        assertNull(p.visibile(disposizione(1280f, 300f)))
    }

    /** Due parti che diventano una: resta in vista l'ultima usata, e tornando larghi il pannello c'è ancora. */
    @Test fun restaLUltimoUsatoPassandoDaDuePartiAUna() {
        val p = StatoPannello()
        p.scegli(Linguetta.TESTO)
        assertEquals(Linguetta.TESTO, p.visibile(a700))
        assertTrue(p.aPaginaIntera(a700))
        p.usato(Parte.CONTENUTO)
        assertNull(p.visibile(a700))
        assertFalse(p.aPaginaIntera(a700))
        // Una scelta fatta a mano vale a tutte le misure: da larghi il pannello resta aperto accanto al contenuto.
        assertEquals(Linguetta.TESTO, p.visibile(a1280))
        assertFalse(p.aPaginaIntera(a1280))
    }

    @Test fun sceltaAManoBattePredefinitoDiFascia() {
        val chiuso = StatoPannello().apply { chiudi() }
        assertNull(chiuso.visibile(a1280))
        assertEquals(Parte.CONTENUTO, chiuso.ultimoUsato)
        val aperto = StatoPannello().apply { usato(Parte.PANNELLO) }
        assertEquals(Linguetta.CODA, aperto.visibile(a700))
        assertEquals(Linguetta.CODA, aperto.visibile(disposizione(1000f, 800f)))
    }

    @Test fun apriOChiudiAlternaLeLinguette() {
        val p = StatoPannello()
        p.apriOChiudi(Linguetta.TESTO, a700)
        assertEquals(Linguetta.TESTO, p.visibile(a700))
        p.apriOChiudi(Linguetta.CODA, a700)
        assertEquals(Linguetta.CODA, p.visibile(a700))
        p.apriOChiudi(Linguetta.CODA, a700)
        assertNull(p.visibile(a700))
        assertNull(p.visibile(a1280))
    }

    /** Coda o Testo aperti dalla barra del lettore restano aperti dalla barra laterale alle icone e ritorno. */
    @Test fun apertoDallaBarraDelLettoreRestaCambiandoMisura() {
        val p = StatoPannello()
        p.apriOChiudi(Linguetta.TESTO, a1280)
        assertEquals(Linguetta.TESTO, p.visibile(a1280))
        assertEquals("1000 dp: accanto al contenuto", Linguetta.TESTO, p.visibile(iconeConPannello))
        assertEquals("700 dp: a pagina intera", Linguetta.TESTO, p.visibile(a700))
        assertTrue(p.aPaginaIntera(a700))
        assertEquals(Linguetta.TESTO, p.visibile(a1280))
    }

    /** Le soglie di altezza della vista In ascolto: grande sopra 680, ridotta fra 520 e 680, sotto accanto o senza (28 dp in meno per il margine sotto). */
    @Test fun laCopertinaDellaVistaInAscoltoSegueLAltezza() {
        val grande = formaInAscolto(1280f, 800f)
        assertEquals(FormaInAscolto(bassa = false, affiancata = false, copertina = 412.dp, larghezzaPlayer = 452.dp), grande)
        assertEquals("1000 x 750", 362.dp, formaInAscolto(1000f, 750f).copertina)
        assertEquals("a 680 comincia la copertina grande", 292.dp, formaInAscolto(1000f, 680f).copertina)
        assertEquals("non oltre 480", 480.dp, formaInAscolto(1920f, 1080f).copertina)
        assertEquals("fra 520 e 680 ridotta", 212.dp, formaInAscolto(1000f, 600f).copertina)
        val stretta1000 = formaInAscolto(400f, 1000f)
        assertEquals("la copertina non è più larga della finestra", 360.dp, stretta1000.copertina)
        assertEquals(400.dp, stretta1000.larghezzaPlayer)
        val bassa = formaInAscolto(1000f, 460f)
        assertTrue(bassa.bassa && bassa.affiancata)
        assertEquals("accanto: al massimo come la più piccola della ridotta, così scendendo non cresce", 160.dp, bassa.copertina)
        assertEquals("il player prende il resto, al massimo 520", 520.dp, bassa.larghezzaPlayer)
        assertEquals("a 532 la ridotta è di 144", 144.dp, formaInAscolto(1000f, 532f).copertina)
        assertEquals("sotto la soglia la copertina non è più grande", 160.dp, formaInAscolto(1000f, 507f, formaInAscolto(1000f, 532f)).copertina)
        val stretta = formaInAscolto(560f, 460f)
        assertTrue(stretta.bassa && !stretta.affiancata)
        assertEquals("stretta e bassa: senza copertina", 0.dp, stretta.copertina)
    }

    @Test fun laSogliaDellaVistaInAscoltoHaLIsteresi() {
        val alta = formaInAscolto(1000f, 600f)
        assertFalse("da sopra si resta sopra fino a 508", formaInAscolto(1000f, 510f, alta).bassa)
        assertTrue(formaInAscolto(1000f, 507f, alta).bassa)
        val bassa = formaInAscolto(1000f, 460f)
        assertTrue("da sotto si resta sotto fino a 532", formaInAscolto(1000f, 530f, bassa).bassa)
        assertFalse(formaInAscolto(1000f, 532f, bassa).bassa)
        val guscio = StatoGuscioPc()
        guscio.formaInAscolto(1000f, 600f)
        assertFalse("il guscio ricorda la forma di prima", guscio.formaInAscolto(1000f, 510f).bassa)
    }

    @Test fun laLarghezzaDellaVistaBassaHaLIsteresiAi640() {
        val stretta = formaInAscolto(630f, 460f)
        assertFalse(stretta.affiancata)
        assertFalse("da stretta si resta stretta fino a 652", formaInAscolto(645f, 460f, stretta).affiancata)
        assertTrue(formaInAscolto(652f, 460f, stretta).affiancata)
        val larga = formaInAscolto(660f, 460f)
        assertTrue(larga.affiancata)
        assertTrue("da larga si resta larga fino a 628", formaInAscolto(635f, 460f, larga).affiancata)
        assertFalse(formaInAscolto(627f, 460f, larga).affiancata)
    }

    @Test fun f11ApreEChiudeLaVistaInAscoltoEUnaPaginaAncheLaChiude() {
        val g = StatoGuscioPc(Scheda.CERCA)
        assertFalse(g.premuto(Key.Spacebar))
        assertTrue(g.premuto(Key.F11))
        assertTrue(g.inAscolto)
        g.navigazione.apri(Destinazione.Audio)
        assertFalse("aprire una pagina chiude la vista", g.inAscolto)
        assertEquals(Destinazione.Audio, g.nav.destinazione)
        g.premuto(Key.F11)
        g.premuto(Key.F11)
        assertFalse(g.inAscolto)
        g.apriInAscolto()
        g.scegliScheda(Scheda.HOME)
        assertFalse("scegliere una scheda la chiude", g.inAscolto)
    }

    @Test fun nellaStrisciaF11NonCambiaNiente() {
        val g = StatoGuscioPc(Scheda.HOME)
        g.misura(400f, 300f)
        assertEquals(STRISCIA, g.disposizione!!.layout)
        assertFalse("nella striscia il tasto non è suo", g.premuto(Key.F11))
        assertFalse("e non lascia lo stato cambiato di nascosto", g.inAscolto)
    }
}
