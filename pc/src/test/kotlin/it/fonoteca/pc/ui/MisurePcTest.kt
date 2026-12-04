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
    @Test fun righeDa52ECopertinaDa40ENellaColonna56() {
        for (f in listOf(ICONE, BARRA, LARGO)) {
            val m = misureElencoPc(f, 700.dp)
            assertEquals("$f", 52.dp, m.altezzaRiga)
            assertEquals(40.dp, m.copertinaRiga)
        }
        for (f in listOf(COLONNA, STRISCIA)) assertEquals("$f", 56.dp, misureElencoPc(f, 500.dp).altezzaRiga)
    }

    @Test fun tabellaEColoneSecondoLaLarghezzaDelContenuto() {
        assertFalse(misureElencoPc(BARRA, 879.dp).tabella)
        assertTrue(misureElencoPc(BARRA, 880.dp).tabella)
        assertEquals(1, misureElencoPc(BARRA, 700.dp).colonne)
        assertEquals(2, misureElencoPc(BARRA, 1000.dp).colonne)
        assertEquals(3, misureElencoPc(LARGO, 1400.dp).colonne)
    }

    @Test fun ilPannelloNonHaTabellaNeColonne() {
        val m = misureElencoPc(LARGO, MisureFinestra.PANNELLO)
        assertFalse(m.tabella)
        assertEquals(1, m.colonne)
        assertEquals(52.dp, m.altezzaRiga)
        assertEquals(40.dp, m.copertinaCoda)
    }

    @Test fun cartePiuGrandiSoloNelloSchermoLargo() {
        assertEquals(128.dp, misureElencoPc(BARRA, 800.dp).cartaBrano)
        assertEquals(152.dp, misureElencoPc(LARGO, 1200.dp).cartaBrano)
        assertEquals(98.dp, misureElencoPc(LARGO, 1200.dp).cartaRaccolta / 2)
    }

    @Test fun larghezzaDelContenutoTogliNavigazioneEPannello() {
        // Colonna: tutta la finestra. Icone: meno la barra da 72 dp e il suo divisore. Barra laterale: meno 240 e 1.
        assertEquals(500.dp, larghezzaContenuto(500.dp, disposizione(500f, 800f), pannelloInVista = false))
        assertEquals(927.dp, larghezzaContenuto(1000.dp, disposizione(1000f, 800f), pannelloInVista = false))
        // Con il pannello accanto: meno 340 e il suo divisore.
        assertEquals(586.dp, larghezzaContenuto(1000.dp, disposizione(1000f, 800f), pannelloInVista = true))
        assertEquals(698.dp, larghezzaContenuto(1280.dp, disposizione(1280f, 800f), pannelloInVista = true))
        // Se il pannello è a tutta pagina (sotto 880 dp) non toglie spazio al contenuto.
        assertEquals(727.dp, larghezzaContenuto(800.dp, disposizione(800f, 800f), pannelloInVista = true))
        // Mai oltre le liste da 1400 dp.
        assertEquals(1400.dp, larghezzaContenuto(1920.dp, disposizione(1920f, 1080f), pannelloInVista = false))
        assertEquals(1338.dp, larghezzaContenuto(1920.dp, disposizione(1920f, 1080f), pannelloInVista = true))
    }

    @Test fun laTabellaArrivaConIlPannelloChiusoOLaFinestraMoltoLarga() {
        val d = disposizione(1500f, 800f)
        assertEquals(BARRA, d.layout)
        // 1500 con il pannello: 1500 - 241 - 341 = 918, già in tabella; a 1400 con il pannello sono 818, ancora righe.
        assertTrue(misureElencoPc(d.fascia, larghezzaContenuto(1500.dp, d, true)).tabella)
        val e = disposizione(1400f, 800f)
        assertFalse(misureElencoPc(e.fascia, larghezzaContenuto(1400.dp, e, true)).tabella)
        assertTrue(misureElencoPc(e.fascia, larghezzaContenuto(1400.dp, e, false)).tabella)
    }
}
