package it.fonoteca.ui

import it.fonoteca.dati.Precarica
import it.fonoteca.sorgenti.ModoRadio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * I predefiniti dei testi della piattaforma sono le frasi del telefono di prima della W9, carattere per carattere: il
 * telefono non passa niente e non deve cambiare nemmeno una virgola.
 */
class TestiPiattaformaTest {
    @Test fun ilTelefonoTieneLeSueFrasi() {
        val t = TestiPiattaforma()
        assertEquals("Fondo fermo e passaggi calmi, per risparmiare batteria.", t.riduciAnimazioni)
        assertEquals("Fondo fermo e passaggi calmi, per risparmiare batteria. Vale per tutti i temi.", t.riduciAnimazioniAspetto)
        assertEquals("Avvicina i passaggi piano e forte: utile in auto.", t.compressione)
        assertEquals("Avvicina i passaggi piano e forte: utile in auto e con i brani di SoundCloud", t.compressioneAudio)
        assertEquals("10 bande, vale per lo streaming e per i brani archiviati", t.equalizzatore)
        assertEquals("Tocca per chiudere", t.chiudiDiario)
        assertNull(t.accessoYtmInArrivo)
        assertEquals("Brotify dimentica la chiave di accesso. Libreria e playlist sul telefono restano.", t.scollegaYtm)
        assertEquals("Sul telefono", t.playlistQui)
        assertEquals("Tocca il cuore su un brano: lo ritrovi qui, anche senza account.", t.preferitiVuoti)
        assertEquals("Tocca il cuore nella pagina di un album: resta qui anche se non lo scarichi.", t.albumPreferitiVuoti)
        assertEquals("Creane una, o aggiungi brani dal menu ⋯. Le playlist di Spotify si importano con Importa; quelle di altri (link) compaiono tra le Seguite.", t.playlistVuote)
        assertEquals("La playlist sparisce dalla Libreria. I brani restano dove sono (preferiti, archivio).", t.eliminaPlaylist)
        assertEquals("Tocca un brano per farlo partire: quelli dopo diventano la coda.", t.codaVuota)
        assertEquals("Intanto puoi usare la Libreria. I brani che scarichi si ascoltano anche senza rete.", t.senzaReteSenzaScaricati)
    }

    @Test fun precaricaERadioSpiegateComePrima() {
        val t = TestiPiattaforma()
        val precarica = requireNotNull(t.precarica)
        Precarica.entries.forEach { assertEquals(it.spiegazione, precarica(it)) }
        assertEquals("Su una rete senza limiti di traffico; con i dati del telefono si carica quando parte.", precarica(Precarica.WIFI))
        ModoRadio.entries.forEach { assertEquals(it.spiegazione, t.modoRadio(it)) }
        assertEquals("I tuoi preferiti e i brani scaricati, mescolati. Va anche senza rete.", t.modoRadio(ModoRadio.PREFERITI))
    }
}
