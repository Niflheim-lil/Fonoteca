package it.fonoteca.pc.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import it.fonoteca.player.Lettore

/**
 * Le scorciatoie della finestra (tabella del layout del 26/11). [delCampo]: mentre si scrive in un campo di testo il
 * tasto resta al campo (Spazio, frecce, Invio, Maiusc+F10); le altre valgono anche lì.
 */
enum class AzioneTasto(val delCampo: Boolean) {
    PLAY_PAUSA(true), PRECEDENTE(true), SUCCESSIVO(true), INDIETRO_10(true), AVANTI_10(true), VOLUME_SU(true), VOLUME_GIU(true),
    SUONA_SELEZIONATO(true), MENU_SELEZIONATO(true), SPOSTA_SU(true), SPOSTA_GIU(true),
    CERCA(false), CODA(false), TESTO(false), IN_ASCOLTO(false),
}

/** Un tasto con i suoi modificatori, separato dall'evento di Compose (le prove lo costruiscono a mano). */
data class Tasto(val tasto: Key, val ctrl: Boolean = false, val maiusc: Boolean = false, val alt: Boolean = false)

/**
 * L'azione di un tasto, con i modificatori esatti (Ctrl+Alt, cioè AltGr sulle tastiere italiane, non è Ctrl):
 * Spazio play/pausa, Ctrl+frecce brano e volume, Maiusc+frecce 10 s, Ctrl+K, Ctrl+L e Ctrl+F la ricerca, Ctrl+Q e
 * Ctrl+T coda e testo, F11 In ascolto, Invio e Maiusc+F10 sulla riga selezionata, Alt+su e giù nella Coda.
 */
fun azioneDel(t: Tasto): AzioneTasto? {
    val solo = !t.ctrl && !t.maiusc && !t.alt
    val ctrl = t.ctrl && !t.maiusc && !t.alt
    val maiusc = t.maiusc && !t.ctrl && !t.alt
    val alt = t.alt && !t.ctrl && !t.maiusc
    return when {
        solo && t.tasto == Key.Spacebar -> AzioneTasto.PLAY_PAUSA
        solo && (t.tasto == Key.Enter || t.tasto == Key.NumPadEnter) -> AzioneTasto.SUONA_SELEZIONATO
        solo && t.tasto == Key.F11 -> AzioneTasto.IN_ASCOLTO
        ctrl -> when (t.tasto) {
            Key.DirectionLeft -> AzioneTasto.PRECEDENTE
            Key.DirectionRight -> AzioneTasto.SUCCESSIVO
            Key.DirectionUp -> AzioneTasto.VOLUME_SU
            Key.DirectionDown -> AzioneTasto.VOLUME_GIU
            Key.K, Key.L, Key.F -> AzioneTasto.CERCA
            Key.Q -> AzioneTasto.CODA
            Key.T -> AzioneTasto.TESTO
            else -> null
        }
        maiusc -> when (t.tasto) {
            Key.DirectionLeft -> AzioneTasto.INDIETRO_10
            Key.DirectionRight -> AzioneTasto.AVANTI_10
            Key.F10 -> AzioneTasto.MENU_SELEZIONATO
            else -> null
        }
        alt -> when (t.tasto) {
            Key.DirectionUp -> AzioneTasto.SPOSTA_SU
            Key.DirectionDown -> AzioneTasto.SPOSTA_GIU
            else -> null
        }
        else -> null
    }
}

/** L'azione della finestra per [t]: null se non c'è o se, mentre si [scrive], il tasto è del campo di testo. */
fun azionePerLaFinestra(t: Tasto, scrive: Boolean): AzioneTasto? = azioneDel(t)?.takeUnless { scrive && it.delCampo }

/** Il punto (ms) dopo un salto di [passoMs] da [posizioneMs], dentro il brano lungo [durataMs] (0 = durata ignota). */
fun posizioneDopoSalto(posizioneMs: Long, durataMs: Long, passoMs: Long): Long {
    val dopo = (posizioneMs + passoMs).coerceAtLeast(0)
    return if (durataMs > 0) dopo.coerceAtMost(durataMs) else dopo
}

/**
 * I tasti della finestra, letti in onPreviewKeyEvent prima di chiunque: true se il tasto era una scorciatoia e ha
 * fatto qualcosa, altrimenti passa a chi ha il fuoco (Esc compreso, che resta il gesto indietro). Il lettore e il
 * volume si chiedono a ogni tasto (null nelle prove senza suono); [allarga] riporta grande la striscia quando Coda,
 * Testo o la ricerca devono vedersi.
 */
class TastieraPc(
    private val guscio: StatoGuscioPc,
    private val lettore: () -> Lettore?,
    private val volume: () -> VolumePc?,
    private val allarga: () -> Unit = {},
) {
    fun premuto(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || e.isMetaPressed) return false
        val azione = azionePerLaFinestra(Tasto(e.key, e.isCtrlPressed, e.isShiftPressed, e.isAltPressed), guscio.scrive) ?: return false
        return esegui(azione)
    }

    fun esegui(a: AzioneTasto): Boolean {
        val r = lettore()
        return when (a) {
            AzioneTasto.PLAY_PAUSA -> r?.playPausa() != null
            AzioneTasto.PRECEDENTE -> r?.precedente() != null
            AzioneTasto.SUCCESSIVO -> r?.successivo() != null
            AzioneTasto.INDIETRO_10 -> salta(r, -PASSO_SALTO_MS)
            AzioneTasto.AVANTI_10 -> salta(r, PASSO_SALTO_MS)
            AzioneTasto.VOLUME_SU -> volume()?.alza() != null
            AzioneTasto.VOLUME_GIU -> volume()?.abbassa() != null
            AzioneTasto.SUONA_SELEZIONATO -> guscio.selezione.suona()
            AzioneTasto.MENU_SELEZIONATO -> guscio.selezione.menu()
            AzioneTasto.SPOSTA_SU -> guscio.selezione.sposta(-1)
            AzioneTasto.SPOSTA_GIU -> guscio.selezione.sposta(1)
            AzioneTasto.CERCA -> { if (guscio.vaiAllaRicerca()) allarga(); true }
            AzioneTasto.CODA -> { if (guscio.mostraLinguetta(Linguetta.CODA)) allarga(); true }
            AzioneTasto.TESTO -> { if (guscio.mostraLinguetta(Linguetta.TESTO)) allarga(); true }
            AzioneTasto.IN_ASCOLTO -> guscio.premuto(Key.F11)
        }
    }

    private fun salta(r: Lettore?, passo: Long): Boolean {
        val s = r?.stato?.value ?: return false
        if (s.brano == null) return false
        r.vaiA(posizioneDopoSalto(s.posizioneMs, s.durataMs, passo))
        return true
    }

    companion object { const val PASSO_SALTO_MS = 10_000L }
}
