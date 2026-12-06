package it.fonoteca.pc.ui

import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.TestiPiattaforma
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le parole del telefono che sul PC non devono comparire: tocchi, batteria, auto, dati del telefono o mobili,
 * scaricamenti e archivio, notifiche del telefono, le app con cui il telefono condivide (W15: WhatsApp, Drive).
 */
val PAROLE_DEL_TELEFONO = Regex("(?i)telefono|\\btocc|batteria|in auto|\\bauto\\b|scaric|dati del|dati mobili|archivi|si importano|notifica del|whatsapp|\\bdrive\\b")

/** I testi del PC: nessuna parola del telefono, niente trattini lunghi, la precarica nascosta. */
class TestiPcTest {
    /** Le frasi, nello stesso ordine per il telefono e per il PC (null dove la piattaforma non ne ha). */
    private fun frasi(t: TestiPiattaforma): List<String?> = listOf(
        t.riduciAnimazioni, t.riduciAnimazioniAspetto, t.compressione, t.compressioneAudio, t.equalizzatore, t.chiudiDiario,
        t.accessoYtmInArrivo, t.scollegaYtm, t.playlistQui, t.preferitiVuoti, t.albumPreferitiVuoti, t.playlistVuote,
        t.eliminaPlaylist, t.codaVuota, t.senzaReteSenzaScaricati,
    ) + ModoRadio.entries.map(t.modoRadio)

    @Test fun nessunaParolaDelTelefono() {
        for (f in frasi(TESTI_PC).filterNotNull()) {
            assertFalse(f, PAROLE_DEL_TELEFONO.containsMatchIn(f))
            assertFalse("niente trattini lunghi: $f", f.contains('—') || f.contains('–') || f.contains(" - "))
        }
    }

    @Test fun ilPcCambiaSoloLeFrasiDelTelefono() {
        val coppie = frasi(TestiPiattaforma()).zip(frasi(TESTI_PC))
        for ((telefono, pc) in coppie) {
            if (telefono == null) continue
            // Ogni frase del telefono che parla di tocchi, batteria, dati o scaricamenti ha la sua variante, le altre no.
            assertEquals(telefono, PAROLE_DEL_TELEFONO.containsMatchIn(telefono), telefono != pc)
        }
    }

    @Test fun precaricaNascostaEYouTubeMusicInArrivo() {
        assertNull("la scelta della precarica sul PC resta nascosta (voci di Wi-Fi e dati)", TESTI_PC.precarica)
        assertEquals("L'accesso a YouTube Music arriva sul PC più avanti.", TESTI_PC.accessoYtmInArrivo)
        // I modi della radio che non parlano del telefono restano quelli di sempre.
        for (m in ModoRadio.entries - ModoRadio.PREFERITI) assertEquals(m.spiegazione, TESTI_PC.modoRadio(m))
        assertNotEquals(ModoRadio.PREFERITI.spiegazione, TESTI_PC.modoRadio(ModoRadio.PREFERITI))
        assertTrue(TESTI_PC.modoRadio(ModoRadio.PREFERITI).startsWith("I tuoi preferiti"))
    }
}
