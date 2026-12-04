package it.fonoteca.pc.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Selezione, doppio clic, trascinamento verso la Coda e frecce delle file: le regole senza finestra. */
class SelezionePcTest {
    private val brano = Brano(Fonte.YOUTUBE_MUSIC, "b1", "Statico", listOf("I Segnali Lontani"), null, 200, null)

    @Test fun unaSolaRigaSelezionataConLeSueAzioniDiAdesso() {
        val s = SelezionePc()
        val fatto = mutableListOf<String>()
        val a = SelezionePc.nuovaRiga()
        val b = SelezionePc.nuovaRiga()
        assertTrue(a != b)
        assertFalse("niente selezionato: Invio resta a chi ha il fuoco", s.suona())
        s.seleziona(a, AzioniRiga({ fatto += "suona a" }, { fatto += "menu a" }, null))
        s.seleziona(b, AzioniRiga({ fatto += "suona b" }, { fatto += "menu b" }, { fatto += "sposta b $it" }))
        assertEquals(b, s.riga)
        assertTrue(s.suona())
        assertTrue(s.menu())
        assertTrue(s.sposta(-1))
        assertEquals(listOf("suona b", "menu b", "sposta b -1"), fatto)
        // Una riga ricomposta rinnova le azioni solo se è la selezionata.
        s.rinnova(a, AzioniRiga({ fatto += "suona a2" }, {}, null))
        s.rinnova(b, AzioniRiga({ fatto += "suona b2" }, {}, null))
        s.suona()
        assertEquals("suona b2", fatto.last())
        assertFalse("senza Coda Alt+su/giù non fa niente", s.sposta(1))
        s.pulisci()
        assertNull(s.riga)
        assertFalse(s.suona())
        assertFalse(s.menu())
    }

    @Test fun ilDoppioClicVuoleTempoEPostoVicini() {
        assertTrue(eDoppioClic(prima = 1_000, ora = 1_250, distanza = 2f, attesaMs = 300, tolleranza = 8f))
        assertFalse("troppo tardi", eDoppioClic(1_000, 1_400, 2f, 300, 8f))
        assertFalse("troppo lontano", eDoppioClic(1_000, 1_100, 20f, 300, 8f))
        assertFalse("nessun clic prima", eDoppioClic(0, 100, 0f, 300, 8f))
    }

    @Test fun ilBranoVaInCodaSoloSeCadeSullaCoda() {
        val t = TrascinamentoPc()
        t.bersaglio("pannello", Rect(900f, 0f, 1240f, 700f))
        t.bersaglio("tasto", Rect(10f, 600f, 58f, 648f))
        assertFalse(t.inCorso)
        t.inizia(brano, Offset(300f, 200f))
        assertTrue(t.inCorso)
        assertFalse(t.sopraLaCoda)
        t.muovi(Offset(1000f, 300f))
        assertTrue(t.sopraLaCoda)
        assertSame(brano, t.lascia())
        assertFalse(t.inCorso)
        // Lasciato fuori: niente.
        t.inizia(brano, Offset(300f, 200f))
        t.muovi(Offset(600f, 300f))
        assertNull(t.lascia())
        // Il tasto Coda è un bersaglio finché c'è; sparito, non più.
        t.inizia(brano, Offset(30f, 620f))
        assertTrue(t.sopraLaCoda)
        t.bersaglio("tasto", null)
        assertFalse(t.sopraLaCoda)
        t.annulla()
        assertFalse(t.inCorso)
        assertTrue(cadeSu(Offset(5f, 5f), listOf(Rect(0f, 0f, 10f, 10f))))
        assertFalse(cadeSu(Offset(5f, 5f), emptyList()))
    }

    /** Durante un trascinamento la disposizione non cambia; finito, la misura nuova vale. */
    @Test fun ilLayoutAspettaLaFineDelTrascinamento() {
        val guscio = StatoGuscioPc()
        assertEquals(LayoutFinestra.BARRA, guscio.misura(1280f, 800f).layout)
        guscio.trascinando = true
        assertEquals(LayoutFinestra.BARRA, guscio.misura(700f, 800f).layout)
        assertEquals(LayoutFinestra.BARRA, guscio.misura(500f, 280f).layout)
        guscio.trascinando = false
        assertEquals(LayoutFinestra.ICONE, guscio.misura(700f, 800f).layout)
        // Anche un brano trascinato verso la Coda.
        guscio.trascinamento.inizia(brano, Offset.Zero)
        assertEquals(LayoutFinestra.ICONE, guscio.misura(1600f, 900f).layout)
        guscio.trascinamento.annulla()
        assertEquals(LayoutFinestra.LARGO, guscio.misura(1600f, 900f).layout)
    }

    @Test fun leFrecceScorronoDiUnaPagina() {
        assertEquals(636f, passoFila(700, 64f))
        assertEquals(50f, passoFila(100, 64f))
        assertEquals(0f, passoFila(0, 64f))
    }
}
