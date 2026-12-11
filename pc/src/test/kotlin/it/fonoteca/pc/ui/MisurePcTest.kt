package it.fonoteca.pc.ui

import androidx.compose.ui.unit.dp
import it.fonoteca.pc.ui.LayoutFinestra.BARRA
import it.fonoteca.pc.ui.LayoutFinestra.COLONNA
import it.fonoteca.pc.ui.LayoutFinestra.ICONE
import it.fonoteca.pc.ui.LayoutFinestra.LARGO
import it.fonoteca.pc.ui.LayoutFinestra.STRISCIA
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le misure del PC per le schermate comuni: righe, tabella, colonne, carte e la larghezza che il contenuto ha davvero. */
class MisurePcTest {
    @Test fun righeDa56ECopertinaDa40InOgniDisposizione() {
        for (f in listOf(ICONE, BARRA, LARGO, COLONNA, STRISCIA)) {
            val m = misureElencoPc(f, 700.dp)
            assertEquals("$f", 56.dp, m.altezzaRiga)
            assertEquals(40.dp, m.copertinaRiga)
        }
    }

    @Test fun laColonnaAlbumSparisceSottoLaSogliaDi520() {
        assertFalse(misureElencoPc(ICONE, 519.dp, tabella = true).colonnaAlbum)
        assertTrue(misureElencoPc(ICONE, 520.dp, tabella = true).colonnaAlbum)
        assertEquals(520.dp, LARGHEZZA_MINIMA_ALBUM)
        // Finestra da 880 con il pannello aperto: il contenuto è di circa 436 dp, niente Album; a pannello chiuso sì.
        val d = disposizione(880f, 800f)
        assertFalse(misureElencoPc(d.fascia, larghezzaContenuto(880.dp, d, true), d.tabella).colonnaAlbum)
        assertTrue(misureElencoPc(d.fascia, larghezzaContenuto(880.dp, d, false), d.tabella).colonnaAlbum)
    }

    @Test fun colonneSecondoLaLarghezzaDelContenutoETabellaDaChiLaDecide() {
        assertFalse("la larghezza del contenuto da sola non fa la tabella", misureElencoPc(BARRA, 1400.dp).tabella)
        assertTrue(misureElencoPc(BARRA, 500.dp, tabella = true).tabella)
        assertEquals(1, misureElencoPc(BARRA, 700.dp).colonne)
        assertEquals(2, misureElencoPc(BARRA, 1000.dp).colonne)
        assertEquals(3, misureElencoPc(LARGO, 1400.dp).colonne)
    }

    @Test fun ilPannelloNonHaTabellaNeColonne() {
        val m = misureElencoPc(LARGO, MisureFinestra.PANNELLO)
        assertFalse(m.tabella)
        assertEquals(1, m.colonne)
        assertEquals(56.dp, m.altezzaRiga)
        assertEquals(40.dp, m.copertinaCoda)
    }

    @Test fun cartePiuGrandiSoloNelloSchermoLargo() {
        assertEquals(128.dp, misureElencoPc(BARRA, 800.dp).cartaBrano)
        assertEquals(152.dp, misureElencoPc(LARGO, 1200.dp).cartaBrano)
        assertEquals(98.dp, misureElencoPc(LARGO, 1200.dp).cartaRaccolta / 2)
    }

    @Test fun larghezzaDelContenutoTogliNavigazioneEPannello() {
        // Colonna: tutta la finestra, senza isole. Dalle icone le isole: 8 dp a sinistra, la barra (72, 300 o 340), 8 fra le
        // isole e 8 a destra.
        assertEquals(500.dp, larghezzaContenuto(500.dp, disposizione(500f, 800f), pannelloInVista = false))
        assertEquals(904.dp, larghezzaContenuto(1000.dp, disposizione(1000f, 800f), pannelloInVista = false))
        // Con il pannello accanto: meno 340 e gli 8 dp fra le isole.
        assertEquals(556.dp, larghezzaContenuto(1000.dp, disposizione(1000f, 800f), pannelloInVista = true))
        assertEquals(608.dp, larghezzaContenuto(1280.dp, disposizione(1280f, 800f), pannelloInVista = true))
        // Se il pannello è a tutta pagina (sotto 880 dp) non toglie spazio al contenuto.
        assertEquals(704.dp, larghezzaContenuto(800.dp, disposizione(800f, 800f), pannelloInVista = true))
        // Mai oltre le liste da 1400 dp.
        assertEquals(1400.dp, larghezzaContenuto(1920.dp, disposizione(1920f, 1080f), pannelloInVista = false))
        assertEquals(1208.dp, larghezzaContenuto(1920.dp, disposizione(1920f, 1080f), pannelloInVista = true))
    }

    @Test fun laTabellaArrivaConLaFinestraDa880AncheConIlPannelloAperto() {
        // Decisione di Claudio del 06/12: "poco meno della metà dello schermo", misurata sulla finestra (46 % di Full HD).
        assertFalse(disposizione(879f, 800f).tabella)
        assertTrue(disposizione(880f, 800f).tabella)
        // A 880 con le icone e il pannello accanto il contenuto è largo 880 - 96 - 348 = 436 dp: tabella lo stesso.
        val d = disposizione(880f, 800f)
        assertEquals(ICONE, d.layout)
        assertEquals(436.dp, larghezzaContenuto(880.dp, d, pannelloInVista = true))
        assertTrue(misureElencoPc(d.fascia, larghezzaContenuto(880.dp, d, true), d.tabella).tabella)
        // A 1400 con il pannello (788 dp di contenuto) prima erano righe; ora è tabella, con o senza pannello.
        val e = disposizione(1400f, 800f)
        assertTrue(misureElencoPc(e.fascia, larghezzaContenuto(1400.dp, e, true), e.tabella).tabella)
        // Sotto: righe, anche a pannello chiuso.
        val f = disposizione(860f, 800f)
        assertFalse(misureElencoPc(f.fascia, larghezzaContenuto(860.dp, f, false), f.tabella).tabella)
        // La colonna non ha tabella.
        assertFalse(disposizione(560f, 800f).tabella)
    }

    @Test fun laTabellaSiDecideSullaFinestraDa880SenzaIsteresi() {
        // Decisione di Claudio: la finestra da 880 ha la tabella, quella da 860 no, scendendo da una finestra larga e
        // salendo da una stretta. Il contenuto è più stretto della finestra (i bordi di Windows, circa 14 dp): non conta.
        fun d(finestra: Float, prima: Disposizione?) = disposizione(finestra - 14f, 800f, prima, larghezzaFinestra = finestra)
        var x = d(1280f, null)
        x = d(880f, x)
        assertTrue("880 scendendo", x.tabella)
        x = d(860f, x)
        assertFalse("860 scendendo", x.tabella)
        x = d(500f, x)
        x = d(860f, x)
        assertFalse("860 salendo", x.tabella)
        x = d(880f, x)
        assertTrue("880 salendo", x.tabella)
        assertFalse(d(879f, d(1280f, null)).tabella)
        assertTrue(d(880f, d(500f, null)).tabella)
    }
}
