package it.fonoteca.pc

import it.fonoteca.pc.ui.MisureFinestra
import kotlin.math.roundToInt

/**
 * La misura minima della finestra sullo schermo dove sta (decisione di Claudio del 06/12, "scelta B"), in dp esterni
 * (con barra del titolo e bordi). [larghezza]: un quinto della larghezza dell'area utile (Full HD: 384), mai sotto
 * [LARGHEZZA_MINIMA], la misura sotto cui colonna e striscia non stanno più in una riga, e mai così larga da togliere la
 * colonna ([LARGHEZZA_MINIMA_MASSIMA]). [altezza]: metà dell'altezza
 * dell'area utile (Full HD con la barra delle applicazioni: 516), mai così bassa da essere ancora la striscia.
 *
 * La striscia resta: Windows lascia scendere fino a [ALTEZZA_MINIMA] (il minimo del sistema), così sotto la soglia
 * della striscia si ha la barretta. Fra la striscia e [altezza] la finestra non si ferma: finito il ridimensionamento
 * scatta alla più vicina fra [striscia] (la striscia piena) e [altezza] ([altezzaDopoIlRidimensionamento]). [daScattare]
 * è la prima altezza che scatta: sotto, la finestra è sempre la striscia, qualunque fosse prima (isteresi compresa).
 */
data class MinimiFinestra(val larghezza: Int, val altezza: Int, val striscia: Int, val daScattare: Int) {
    /**
     * Dove deve stare una finestra alta [altezza] dp quando il ridimensionamento è finito: sotto [daScattare] e da
     * [MinimiFinestra.altezza] in su resta com'è; in mezzo va alla striscia o a metà schermo, la più vicina (a pari
     * distanza metà schermo, la finestra normale).
     */
    fun altezzaDopoIlRidimensionamento(altezza: Int): Int = when {
        altezza < daScattare || altezza >= this.altezza -> altezza
        altezza - striscia < this.altezza - altezza -> striscia
        else -> this.altezza
    }
}

/**
 * I minimi per un'[areaUtile] (lo schermo senza la barra delle applicazioni, in dp: segue lo zoom di Windows) e una
 * finestra le cui [decorazioni] (barra del titolo e bordo sotto) sono alte tanti dp: le soglie della striscia valgono
 * sul contenuto, la misura della finestra comprende le decorazioni.
 */
fun minimiFinestra(areaUtile: Riquadro, decorazioni: Int): MinimiFinestra {
    val m = MisureFinestra
    // Sempre striscia sotto la soglia meno l'isteresi; mai striscia dalla soglia più l'isteresi (layout del 26/11).
    val sempreStriscia = (m.ALTEZZA_STRISCIA - m.ISTERESI_PER_LATO).roundToInt() + decorazioni
    val maiStriscia = (m.ALTEZZA_STRISCIA + m.ISTERESI_PER_LATO).roundToInt() + decorazioni
    val altezza = maxOf(areaUtile.altezza / 2, maiStriscia)
    return MinimiFinestra(
        larghezza = larghezzaMinima(areaUtile),
        altezza = altezza,
        striscia = ALTEZZA_STRISCIA_PIENA + decorazioni,
        daScattare = sempreStriscia,
    )
}

/** L'altezza del contenuto della striscia a cui si scatta: la striscia con copertina, comandi, volume, Coda e Testo. */
const val ALTEZZA_STRISCIA_PIENA = 300

/**
 * Quanto aspettare dopo l'ultimo cambio di misura prima dello scatto: Windows non dice quando si lascia il bordo, e
 * mentre si trascina le misure arrivano di continuo (300-400 ms, decisione di Claudio).
 */
const val FINE_RIDIMENSIONAMENTO_MS = 350L
