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

    /** La pagina di accesso del PC (X3): nessuna parola del telefono, niente trattini lunghi, la chiave "su questo PC". */
    @Test fun iTestiDellaPaginaDiAccesso() {
        val t = TestiAccessoPc
        val frasi = listOf(t.ETICHETTA, t.TITOLO, t.SPIEGAZIONE, t.APRI, t.ANNULLA, t.attesa(null), t.attesa("Edge"), t.IN_ATTESA, t.COLLEGO,
            t.TAPPE, t.NON_COMPLETATO, t.RIPROVA, t.INDIETRO, t.FINESTRA_B, t.FINESTRA_CHIUSA, t.TEMPO_SCADUTO, t.FERMO_SU_YOUTUBE,
            t.nonParte("WebView2 non disponibile"), t.INCOLLA, t.COME_INCOLLARE, t.CAMPO, t.COLLEGA, t.SENZA_CHIAVE)
        for (f in frasi) {
            assertFalse(f, PAROLE_DEL_TELEFONO.containsMatchIn(f))
            assertFalse("niente trattini lunghi: $f", f.contains('—') || f.contains('–') || f.contains(" - "))
        }
        assertTrue("su questo PC resta una chiave cifrata" in t.SPIEGAZIONE)
        assertEquals("Aspetto l'accesso nella finestra di Edge…", t.attesa("Edge"))
    }

    @Test fun ilPcCambiaSoloLeFrasiDelTelefono() {
        val coppie = frasi(TestiPiattaforma()).zip(frasi(TESTI_PC))
        for ((telefono, pc) in coppie) {
            if (telefono == null) continue
            // Ogni frase del telefono che parla di tocchi, batteria, dati o scaricamenti ha la sua variante, le altre no.
            assertEquals(telefono, PAROLE_DEL_TELEFONO.containsMatchIn(telefono), telefono != pc)
        }
    }

    @Test fun precaricaNascostaEAccessoAYouTubeMusic() {
        assertNull("la scelta della precarica sul PC resta nascosta (voci di Wi-Fi e dati)", TESTI_PC.precarica)
        assertNull("dalla X3 l'accesso a YouTube Music c'è: niente riga \"arriva più avanti\"", TESTI_PC.accessoYtmInArrivo)
        // I modi della radio che non parlano del telefono restano quelli di sempre.
        for (m in ModoRadio.entries - ModoRadio.PREFERITI) assertEquals(m.spiegazione, TESTI_PC.modoRadio(m))
        assertNotEquals(ModoRadio.PREFERITI.spiegazione, TESTI_PC.modoRadio(ModoRadio.PREFERITI))
        assertTrue(TESTI_PC.modoRadio(ModoRadio.PREFERITI).startsWith("I tuoi preferiti"))
    }
}
