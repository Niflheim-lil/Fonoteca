package it.fonoteca.player

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.ModoRadio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * La Coda che si aggiorna cambiando modo della radio (compito 59), senza telefono: quali voci si tolgono, l'annullamento
 * delle ricostruzioni superate, i testi dell'attesa e Mescola. Brani inventati.
 */
class RicercaRadioTest {
    private val seme = Brano(Fonte.YOUTUBE_MUSIC, "id1", "Brano finto", listOf("Artista Finto"), null, 200, null)

    @Test fun siTolgonoSoloLeVociDellaRadioDopoQuellaInAscolto() {
        // Già ascoltato della radio (0), in ascolto (1), tuoi (2, 4), radio (3, 5, 6).
        val daRadio = listOf(true, false, false, true, false, true, true)
        assertEquals(listOf(6, 5, 3), CodaRadio.daTogliere(1, daRadio))
        assertEquals(emptyList<Int>(), CodaRadio.daTogliere(6, daRadio))
        assertEquals(emptyList<Int>(), CodaRadio.daTogliere(0, listOf(false, false, false)))
    }

    @Test fun unCambioNuovoAnnullaQuelloDiPrima() {
        val g = GuidaRadio()
        val genere = g.inizia(ModoRadio.GENERE, seme)
        assertEquals("Cerco brani simili…", g.stato.value?.testo)
        val artista = g.inizia(ModoRadio.ARTISTA, seme)
        assertEquals("Cerco altri brani di Artista Finto…", g.stato.value?.testo)
        // I brani di Stesso genere arrivano dopo il cambio: non si aggiungono, e l'attesa resta quella di Stesso artista.
        assertFalse(g.arrivati(genere, 25))
        assertEquals(ModoRadio.ARTISTA, g.stato.value?.modo)
        assertTrue(g.stato.value!!.inCorso)
        assertTrue(g.arrivati(artista, 25))
        // L'attesa resta finché i brani non sono nella coda, così non c'è un attimo senza niente.
        assertTrue(g.stato.value!!.inCorso)
        g.radioArrivata()
        assertNull(g.stato.value)
    }

    @Test fun dopoLoSpegnimentoNonSiAggiungeNiente() {
        val g = GuidaRadio()
        val t = g.inizia(ModoRadio.SCOPERTE, seme)
        g.ferma()
        assertNull(g.stato.value)
        assertFalse(g.arrivati(t, 25))
        assertNull(g.stato.value)
    }

    @Test fun nessunBranoTrovatoSiDiceFinoAllaRadioSuccessiva() {
        val g = GuidaRadio()
        val t = g.inizia(ModoRadio.PREFERITI, seme)
        assertEquals("Scelgo fra i tuoi preferiti…", g.stato.value?.testo)
        assertFalse(g.arrivati(t, 0))
        assertEquals("Nessun brano trovato per questa scelta", g.stato.value?.testo)
        // La radio a fine coda aggiunge brani: il messaggio sparisce. Una ricerca in corso invece resta.
        g.radioArrivata()
        assertNull(g.stato.value)
        g.inizia(ModoRadio.GENERE, seme.copy(artisti = emptyList()))
        g.radioArrivata()
        assertTrue(g.stato.value!!.inCorso)
        assertEquals("Cerco brani simili…", g.stato.value?.testo)
        assertEquals("Cerco altri brani dello stesso artista…", RicercaRadio(ModoRadio.ARTISTA, null).testo)
    }

    @Test fun mescolaTieneITuoiSopraLaRadioECambiaSempreOrdine() {
        val daRadio = listOf(false, false, false, true, true, true, true)
        repeat(50) { n ->
            val ordine = CodaRadio.mescola(daRadio, Random(n))
            assertEquals(daRadio.indices.toSet(), ordine.toSet())
            assertTrue(ordine.take(3).all { !daRadio[it] })
            assertNotEquals(daRadio.indices.toList(), ordine)
        }
        // Mescolati fra loro: le voci della radio finite in mezzo alle tue tornano sotto.
        assertEquals(listOf(false, false, true, true), CodaRadio.mescola(listOf(true, false, true, false), Random(1)).map { listOf(true, false, true, false)[it] })
        // Due voci sole dello stesso gruppo: si scambiano sempre.
        repeat(20) { n -> assertEquals(listOf(1, 0), CodaRadio.mescola(listOf(true, true), Random(n))) }
        // Una tua e una della radio: niente da mescolare.
        assertEquals(listOf(0, 1), CodaRadio.mescola(listOf(false, true)))
    }
}
