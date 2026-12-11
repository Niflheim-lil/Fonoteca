package it.fonoteca.pc.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.fonoteca.ui.MisureElenco
import it.fonoteca.ui.numeroColonne

/** Larghezza minima di una colonna degli elenchi che si affiancano (risultati, album, playlist, consigliati). */
private val COLONNA_MINIMA: Dp = 440.dp

/** Sotto questa larghezza del contenuto la tabella dei brani perde la colonna Album (decisione del 08/12: titolo e artista respirano). */
internal val LARGHEZZA_MINIMA_ALBUM: Dp = 520.dp

/** Da questa larghezza del contenuto album, artista e playlist hanno l'intestazione grande (copertina da 208 dp). */
internal val LARGHEZZA_INTESTAZIONE_GRANDE: Dp = 560.dp

/** Il massimo di colonne affiancate: oltre, le righe diventano troppo corte. */
private const val COLONNE_MASSIME = 3

/**
 * La larghezza che il contenuto (scheda o pagina) ha davvero in una finestra larga [finestra] dp con la [disposizione]:
 * meno la navigazione a sinistra (con il suo divisore da 1 dp), meno il pannello accanto se è in vista (340 dp più il
 * suo divisore), al massimo [MisureFinestra.LISTE_MASSIME]. [pannelloInVista] vale solo con il pannello accanto;
 * [testoAccanto] (il Testo staccato nello schermo largo) toglie un'altra colonna della stessa larghezza.
 */
fun larghezzaContenuto(finestra: Dp, disposizione: Disposizione, pannelloInVista: Boolean, testoAccanto: Boolean = false): Dp {
    // Con le isole ogni parte ha 8 dp di spazio accanto, più gli 8 del bordo destro; senza, la linea da 1 dp.
    val isole = disposizione.layout.conIsole
    val spazio = if (isole) MisureFinestra.SPAZIO_ISOLE else 1.dp
    val navigazione = when (disposizione.layout) {
        LayoutFinestra.ICONE -> MisureFinestra.BARRA_ICONE + spazio * 2
        LayoutFinestra.BARRA, LayoutFinestra.LARGO -> MisureFinestra.barraLaterale(disposizione.layout) + spazio * 2
        LayoutFinestra.STRISCIA, LayoutFinestra.COLONNA -> 0.dp
    }
    val bordoDestro = if (isole) MisureFinestra.SPAZIO_ISOLE else 0.dp
    val accanto = pannelloInVista && disposizione.pannelloAccanto
    val pannello = if (accanto) MisureFinestra.PANNELLO + spazio else 0.dp
    val testo = if (accanto && testoAccanto) MisureFinestra.PANNELLO + spazio else 0.dp
    return minOf((finestra - navigazione - bordoDestro - pannello - testo).coerceAtLeast(0.dp), MisureFinestra.LISTE_MASSIME)
}

/**
 * Le misure delle schermate comuni sul PC (layout del 26/11), per un contenuto largo [larghezza] dp: righe dei brani da
 * 56 dp con la copertina da 40, colonne affiancate dove c'è posto, carte della Home e degli
 * album più grandi dallo schermo largo. La [tabella] la decide la larghezza della finestra ([Disposizione.tabella]), non
 * quella del contenuto, che decide solo se la tabella ha la colonna Album ([LARGHEZZA_MINIMA_ALBUM]). Il pannello ha la
 * sua larghezza (340 dp): righe da 56, mai tabella né colonne.
 */
fun misureElencoPc(fascia: LayoutFinestra, larghezza: Dp, tabella: Boolean = false): MisureElenco {
    val largo = fascia == LayoutFinestra.LARGO
    return MisureElenco(
        altezzaRiga = 56.dp,
        copertinaRiga = 40.dp,
        copertinaTabella = 36.dp,
        copertinaCoda = 40.dp,
        tabella = tabella,
        colonnaAlbum = larghezza >= LARGHEZZA_MINIMA_ALBUM,
        colonne = numeroColonne(larghezza, COLONNA_MINIMA, COLONNE_MASSIME),
        cartaBrano = if (largo) 152.dp else 128.dp,
        cartaAlbum = if (largo) 156.dp else 132.dp,
        cartaRaccolta = if (largo) 196.dp else 164.dp,
        intestazioneGrande = larghezza >= LARGHEZZA_INTESTAZIONE_GRANDE,
    )
}
