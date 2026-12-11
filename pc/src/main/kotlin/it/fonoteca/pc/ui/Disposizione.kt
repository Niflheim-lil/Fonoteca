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
    /** Da 1160 a 1559: libreria a sinistra da 300 dp con le scritte e le playlist, pannello aperto. */
    BARRA("barra"),
    /** Da 1560: come la barra, con la libreria da 340 dp e le liste fino a 1400 dp. */
    LARGO("largo");

    /**
     * Da 640 dp (icone, barra laterale, schermo largo) navigazione, contenuto e pannello sono isole staccate di
     * [MisureFinestra.SPAZIO_ISOLE] (grafica del PC per la 0.10.0); colonna e striscia restano piatte, lo spazio serve.
     */
    val conIsole: Boolean get() = this == ICONE || this == BARRA || this == LARGO
}

/**
 * Le soglie e le misure del layout, in dp: seguono lo zoom di Windows, una finestra conta per lo spazio vero. Vicino a
 * una soglia la finestra non salta avanti e indietro: si cambia solo [ISTERESI_PER_LATO] dp oltre (24 dp in tutto).
 * Pannello accanto e tabella no: li decide la misura esterna della finestra (vedi [LARGHEZZA_TABELLA]).
 */
object MisureFinestra {
    const val ALTEZZA_STRISCIA = 320f
    const val LARGHEZZA_ICONE = 640f
    /**
     * Coda, Testo e In ascolto accanto al contenuto dalla finestra larga 880 dp, come la tabella ("pannello sulla
     * finestra anche lui", Claudio, 07/12): la finestra da 880 ha il pannello accanto, quella da 860 a tutta pagina.
     * Senza isteresi per la stessa ragione della tabella: aprire o chiudere il pannello non cambia la finestra.
     */
    const val LARGHEZZA_PANNELLO = 880f
    /**
     * I brani in tabella (numero, titolo e artista, album, durata) dalla finestra larga 880 dp, qualunque sia lo spazio
     * che navigazione e pannello lasciano al contenuto: "poco meno della metà dello schermo" (Claudio, 06/12), il 46 %
     * di uno schermo Full HD, come il layout del 26/11. Senza isteresi: la decide la misura esterna della finestra, che
     * né la tabella né il pannello cambiano, quindi non c'è un avanti e indietro da evitare, e 880 resta tabella anche
     * salendo da una finestra stretta.
     */
    const val LARGHEZZA_TABELLA = 880f
    const val LARGHEZZA_BARRA = 1160f
    const val LARGHEZZA_LARGO = 1560f
    const val ISTERESI_PER_LATO = 12f

    val BARRA_ICONE: Dp = 72.dp
    /** La libreria a sinistra: 300 dp da 1160, 340 dallo schermo largo (prima 240; "allargala", Claudio, 11/12). */
    val BARRA_LATERALE: Dp = 300.dp
    val BARRA_LATERALE_LARGA: Dp = 340.dp
    fun barraLaterale(layout: LayoutFinestra): Dp = if (layout == LayoutFinestra.LARGO) BARRA_LATERALE_LARGA else BARRA_LATERALE
    val PANNELLO: Dp = 340.dp
    val LISTE_MASSIME: Dp = 1400.dp
    /** Lo spazio intorno e fra le isole (navigazione, contenuto, pannello), al posto delle linee di prima. */
    val SPAZIO_ISOLE: Dp = 8.dp

    /** In ascolto: sotto questa altezza niente copertina grande (copertina e comandi affiancati, se c'è larghezza). */
    const val ALTEZZA_IN_ASCOLTO_BASSA = 520f
    /**
     * Il player del comune senza copertina: testata, titoli, avanzamento, comandi e riga in basso. La copertina prende il
     * resto dell'altezza: 160-320 dp fra 520 e 680 di altezza (ridotta), 320-480 sopra (grande), come nel layout.
     */
    val PLAYER_SENZA_COPERTINA: Dp = 360.dp
    val COPERTINA_MASSIMA: Dp = 480.dp
    /** La copertina accanto ai comandi, nella vista bassa: come la più piccola della ridotta, così scendendo non cresce. */
    val COPERTINA_ACCANTO_MASSIMA: Dp = 160.dp
    /** Margine laterale intorno alla copertina del player in colonna (la larghezza del player è copertina più questo). */
    val MARGINE_COPERTINA_COLONNA: Dp = 40.dp
    /** Margini della vista bassa: intorno e fra copertina e player. */
    val MARGINE_IN_ASCOLTO: Dp = 32.dp
    val SPAZIO_COPERTINA_PLAYER: Dp = 40.dp
    /** Aria sotto la riga Testo, Audio, Coda, Timer della vista In ascolto (24-32 dp, decisione di Claudio del 03/12). */
    val MARGINE_SOTTO_IN_ASCOLTO: Dp = 28.dp
    /** Il player della vista non si allarga oltre (i comandi del telefono non vanno sparpagliati su 1280 dp). */
    val PLAYER_MASSIMO: Dp = 520.dp
}

/**
 * Il layout scelto per una misura: [fascia] in larghezza (da COLONNA a LARGO, ricordata anche nella striscia, così
 * uscendone l'isteresi vale ancora), [striscia] per l'altezza, [pannelloAccanto] (dalla finestra di 880 Coda, Testo e
 * In ascolto stanno a destra del contenuto; sotto, a tutta pagina una alla volta) e [tabella] (i brani in tabella,
 * dalla finestra di [MisureFinestra.LARGHEZZA_TABELLA]).
 */
data class Disposizione(val fascia: LayoutFinestra, val striscia: Boolean, val pannelloAccanto: Boolean, val tabella: Boolean) {
    val layout: LayoutFinestra get() = if (striscia) LayoutFinestra.STRISCIA else fascia

    /** La barra del lettore: 64 dp nella colonna, 80 con le icone, 88 da 1160. */
    val altezzaBarraLettore: Dp get() = when (fascia) {
        LayoutFinestra.STRISCIA, LayoutFinestra.COLONNA -> 64.dp
        LayoutFinestra.ICONE -> 80.dp
        LayoutFinestra.BARRA, LayoutFinestra.LARGO -> 88.dp
    }
}

/**
 * Il layout per [larghezza] x [altezza] dp del contenuto, sapendo quello di [prima] (null = la prima misura, senza
 * isteresi). Per ogni soglia: chi stava sotto passa sopra solo da soglia + 12, chi stava sopra torna sotto solo sotto
 * soglia - 12. Esempio alla soglia 640: 645 resta colonna se veniva dalla colonna e resta icone se veniva dalle icone.
 * Pannello accanto e tabella invece guardano la [larghezzaFinestra] esterna, bordi compresi (decisioni di Claudio del
 * 06/12 e del 07/12: la finestra da 880 ha la tabella e il pannello accanto, quella da 860 no); senza la finestra di
 * Windows (foto e prove) è quella del contenuto.
 */
fun disposizione(larghezza: Float, altezza: Float, prima: Disposizione? = null, larghezzaFinestra: Float = larghezza): Disposizione {
    val ordine = prima?.fascia?.ordinal ?: -1
    fun oltre(soglia: Float, livello: LayoutFinestra) = sopra(larghezza, soglia, prima?.let { ordine >= livello.ordinal })
    val fascia = when {
        oltre(MisureFinestra.LARGHEZZA_LARGO, LayoutFinestra.LARGO) -> LayoutFinestra.LARGO
        oltre(MisureFinestra.LARGHEZZA_BARRA, LayoutFinestra.BARRA) -> LayoutFinestra.BARRA
        oltre(MisureFinestra.LARGHEZZA_ICONE, LayoutFinestra.ICONE) -> LayoutFinestra.ICONE
        else -> LayoutFinestra.COLONNA
    }
    val striscia = !sopra(altezza, MisureFinestra.ALTEZZA_STRISCIA, prima?.let { !it.striscia })
    val pannelloAccanto = larghezzaFinestra >= MisureFinestra.LARGHEZZA_PANNELLO
    val tabella = larghezzaFinestra >= MisureFinestra.LARGHEZZA_TABELLA
    return Disposizione(fascia, striscia, pannelloAccanto, tabella)
}

/**
 * Come si dispone la vista In ascolto: [bassa] sotto 520 dp di altezza (con l'isteresi); [affiancata] se allora c'è
 * larghezza per mettere la [copertina] accanto al player, altrimenti il player in colonna con la copertina sopra (0 =
 * senza). [larghezzaPlayer] è la larghezza della colonna del player.
 */
data class FormaInAscolto(val bassa: Boolean, val affiancata: Boolean, val copertina: Dp, val larghezzaPlayer: Dp)

/**
 * La forma della vista In ascolto per [larghezza] x [altezza] dp (tutta la finestra), sapendo quella di [prima] per
 * l'isteresi a 520 dp. In colonna la copertina prende l'altezza che il player le lascia (tolto il margine sotto), fino a 480 dp, e non più della
 * larghezza; bassa e da 640 dp di larghezza (con l'isteresi) va accanto ai comandi, più stretta, sotto 640 sparisce.
 */
fun formaInAscolto(larghezza: Float, altezza: Float, prima: FormaInAscolto? = null): FormaInAscolto {
    val m = MisureFinestra
    val bassa = !sopra(altezza, m.ALTEZZA_IN_ASCOLTO_BASSA, prima?.let { !it.bassa })
    val l = larghezza.dp
    if (!bassa) {
        val copertina = minOf(altezza.dp - m.MARGINE_SOTTO_IN_ASCOLTO - m.PLAYER_SENZA_COPERTINA, m.COPERTINA_MASSIMA, l - m.MARGINE_COPERTINA_COLONNA).coerceAtLeast(0.dp)
        return FormaInAscolto(false, false, copertina, minOf(maxOf(copertina + m.MARGINE_COPERTINA_COLONNA, 440.dp), m.PLAYER_MASSIMO, l))
    }
    if (!sopra(larghezza, m.LARGHEZZA_ICONE, prima?.takeIf { it.bassa }?.affiancata)) return FormaInAscolto(true, false, 0.dp, minOf(m.PLAYER_MASSIMO, l))
    val libera = l - m.MARGINE_IN_ASCOLTO * 2 - m.SPAZIO_COPERTINA_PLAYER
    val copertina = minOf(altezza.dp - m.MARGINE_IN_ASCOLTO * 2, libera * 0.45f, m.COPERTINA_ACCANTO_MASSIMA).coerceAtLeast(0.dp)
    return FormaInAscolto(true, true, copertina, minOf(m.PLAYER_MASSIMO, libera - copertina))
}

/** [valore] è sopra [soglia]? Con [primaSopra] noto la soglia si sposta di 12 dp dalla parte opposta. */
private fun sopra(valore: Float, soglia: Float, primaSopra: Boolean?): Boolean = when (primaSopra) {
    null -> valore >= soglia
    true -> valore >= soglia - MisureFinestra.ISTERESI_PER_LATO
    false -> valore >= soglia + MisureFinestra.ISTERESI_PER_LATO
}
