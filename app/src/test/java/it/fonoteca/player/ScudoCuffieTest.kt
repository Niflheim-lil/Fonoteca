package it.fonoteca.player

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScudoCuffieTest {
    @Test fun pausaDalleCuffieAppenaPartitoSiIgnora() {
        // Come sul Redmi: PAUSE dalle JBL 60-100 ms dopo PLAYING.
        assertTrue(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PAUSE, daBrotify = false, msDallAvvio = 80))
        assertTrue(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PAUSE, daBrotify = false, msDallAvvio = 0))
        assertTrue(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PAUSE, daBrotify = false, msDallAvvio = ScudoCuffie.FINESTRA_MS - 1))
    }

    @Test fun pausaDalleCuffieDopoLaFinestraVale() {
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PAUSE, daBrotify = false, msDallAvvio = ScudoCuffie.FINESTRA_MS))
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PAUSE, daBrotify = false, msDallAvvio = 60_000))
    }

    @Test fun nonStaPartendoVale() {
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PAUSE, daBrotify = false, msDallAvvio = -1))
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PAUSE, daBrotify = false, msDallAvvio = Long.MAX_VALUE))
    }

    @Test fun pausaDaBrotifyValeSempre() {
        // Notifica, mini player, blocco schermo.
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PAUSE, daBrotify = true, msDallAvvio = 80))
    }

    @Test fun altriTastiNonSiToccano() {
        // PLAY_PAUSE e HEADSETHOOK servono anche al doppio tocco (brano successivo): li gestisce Media3.
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, daBrotify = false, msDallAvvio = 80))
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_HEADSETHOOK, daBrotify = false, msDallAvvio = 80))
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_NEXT, daBrotify = false, msDallAvvio = 80))
        assertFalse(ScudoCuffie.ignora(KeyEvent.KEYCODE_MEDIA_STOP, daBrotify = false, msDallAvvio = 80))
    }
}
