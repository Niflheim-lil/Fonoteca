package it.fonoteca.pc.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * I cinque layout della finestra (tasks/layout PC 2026-11-26.md). [nome] è quello che riporta STATO dal socket.
 * L'ordine conta: dalla larghezza più stretta alla più larga, con la striscia (che dipende dall'altezza) per prima.
 */
enum class LayoutFinestra(val nome: String) {
    /** Altezza sotto 320 dp: la sola barra del lettore. */
    STRISCIA("striscia"),
    /** Larghezza sotto 640: Home, Cerca e Libreria in alto, Coda e Testo a tutta pagina. */
    COLONNA("colonna"),
    /** Da 640 a 1159: icone a sinistra (72 dp). */
    ICONE("icone"),
    /** Da 1160 a 1559: barra laterale da 240 dp con le scritte e le playlist, pannello aperto. */
    BARRA("barra"),
    /** Da 1560: come la barra, con le liste fino a 1400 dp. */
    LARGO("largo"),
}

/**
 * Le soglie e le misure del layout, in dp: seguono lo zoom di Windows, una finestra conta per lo spazio vero. Vicino a
 * una soglia la finestra non salta avanti e indietro: si cambia solo [ISTERESI_PER_LATO] dp oltre (24 dp in tutto).
 */
object MisureFinestra {
    const val ALTEZZA_STRISCIA = 320f
    const val LARGHEZZA_ICONE = 640f
    const val LARGHEZZA_PANNELLO = 880f
    const val LARGHEZZA_BARRA = 1160f
    const val LARGHEZZA_LARGO = 1560f
    const val ISTERESI_PER_LATO = 12f

    val BARRA_ICONE: Dp = 72.dp
    val BARRA_LATERALE: Dp = 240.dp
    val PANNELLO: Dp = 340.dp
    val LISTE_MASSIME: Dp = 1400.dp
}

/**
 * Il layout scelto per una misura: [fascia] in larghezza (da COLONNA a LARGO, ricordata anche nella striscia, così
 * uscendone l'isteresi vale ancora), [striscia] per l'altezza e [pannelloAccanto] (da 880 Coda, Testo e In ascolto
 * stanno a destra del contenuto; sotto, a tutta pagina una alla volta).
 */
data class Disposizione(val fascia: LayoutFinestra, val striscia: Boolean, val pannelloAccanto: Boolean) {
    val layout: LayoutFinestra get() = if (striscia) LayoutFinestra.STRISCIA else fascia

    /** La barra del lettore: 64 dp nella colonna, 80 con le icone, 88 da 1160. */
    val altezzaBarraLettore: Dp get() = when (fascia) {
        LayoutFinestra.STRISCIA, LayoutFinestra.COLONNA -> 64.dp
        LayoutFinestra.ICONE -> 80.dp
        LayoutFinestra.BARRA, LayoutFinestra.LARGO -> 88.dp
    }
}

/**
 * Il layout per [larghezza] x [altezza] dp, sapendo quello di [prima] (null = la prima misura, senza isteresi). Per
 * ogni soglia: chi stava sotto passa sopra solo da soglia + 12, chi stava sopra torna sotto solo sotto soglia - 12.
 * Esempio alla soglia 640: 645 resta colonna se veniva dalla colonna e resta icone se veniva dalle icone.
 */
fun disposizione(larghezza: Float, altezza: Float, prima: Disposizione? = null): Disposizione {
    val ordine = prima?.fascia?.ordinal ?: -1
    fun oltre(soglia: Float, livello: LayoutFinestra) = sopra(larghezza, soglia, prima?.let { ordine >= livello.ordinal })
    val fascia = when {
        oltre(MisureFinestra.LARGHEZZA_LARGO, LayoutFinestra.LARGO) -> LayoutFinestra.LARGO
        oltre(MisureFinestra.LARGHEZZA_BARRA, LayoutFinestra.BARRA) -> LayoutFinestra.BARRA
        oltre(MisureFinestra.LARGHEZZA_ICONE, LayoutFinestra.ICONE) -> LayoutFinestra.ICONE
        else -> LayoutFinestra.COLONNA
    }
    val striscia = !sopra(altezza, MisureFinestra.ALTEZZA_STRISCIA, prima?.let { !it.striscia })
    val pannelloAccanto = sopra(larghezza, MisureFinestra.LARGHEZZA_PANNELLO, prima?.pannelloAccanto)
    return Disposizione(fascia, striscia, pannelloAccanto)
}

/** [valore] è sopra [soglia]? Con [primaSopra] noto la soglia si sposta di 12 dp dalla parte opposta. */
private fun sopra(valore: Float, soglia: Float, primaSopra: Boolean?): Boolean = when (primaSopra) {
    null -> valore >= soglia
    true -> valore >= soglia - MisureFinestra.ISTERESI_PER_LATO
    false -> valore >= soglia + MisureFinestra.ISTERESI_PER_LATO
}
