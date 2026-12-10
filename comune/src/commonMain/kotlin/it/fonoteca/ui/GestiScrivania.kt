package it.fonoteca.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import it.fonoteca.sorgenti.Brano

/** Dove una riga di brano mostra il suo play sul PC. */
enum class PlayRiga {
    /** Non si vede: il mouse non è sulla riga. */
    NASCOSTO,
    /** Sopra la copertina (o al posto del numero), finché il mouse è sulla riga. */
    SOPRA,
    /** Un tasto prima del menu ⋯, sempre: nella colonna stretta basta un clic per suonare. */
    IN_FONDO,
}

/** Quello che una riga riceve dai gesti del PC: il modificatore (clic, selezione, trascinamento) e dove sta il play. */
class GestiRiga(val modificatore: Modifier, val play: PlayRiga)

/**
 * Mouse e tastiera sul PC. Il telefono non ne fornisce ([LocalGestiScrivania] è null) e le schermate comuni restano
 * quelle di oggi: il tocco suona, il trascinamento a destra accoda, il menu sta nei tre puntini e la Coda si riordina
 * con la maniglia. Il PC li fornisce dal guscio della finestra.
 */
@Stable
interface GestiScrivania {
    /**
     * I gesti di una riga di brano al posto del tocco e del trascinamento del telefono: [suona] al doppio clic, a Invio
     * e sul play; [menu] al tasto destro e a Maiusc+F10; [sposta] (le righe della Coda) ad Alt+su e giù con -1 e +1;
     * con [accodabile] la riga si trascina sulla Coda (non le righe della Coda stessa).
     */
    @Composable
    fun riga(brano: Brano, suona: (() -> Unit)?, menu: () -> Unit, sposta: ((Int) -> Unit)?, accodabile: Boolean): GestiRiga

    /** Il modificatore degli elementi cliccabili: il puntatore a mano. */
    val cliccabile: Modifier

    /** Il modificatore del menu di un brano (il foglio che sale dal basso): il PC lo stacca dal bordo della finestra. */
    val foglio: Modifier get() = Modifier

    /** Il modificatore delle carte (copertine con il titolo sotto): il PC le mette in evidenza al passaggio del mouse. */
    val carta: Modifier get() = Modifier

    /** Una fila orizzontale (Home, risultati): [contenuto] è la LazyRow con [stato]; il PC ci mette sopra le frecce. */
    @Composable
    fun Fila(stato: LazyListState, contenuto: @Composable () -> Unit)
}

/** I gesti del PC; null sul telefono. */
val LocalGestiScrivania = staticCompositionLocalOf<GestiScrivania?> { null }

/** Il puntatore a mano sugli elementi cliccabili del PC; sul telefono il modificatore resta quello di prima. */
@Composable
fun Modifier.manoDelPc(): Modifier = LocalGestiScrivania.current?.cliccabile?.let { then(it) } ?: this

/** L'evidenza delle carte al passaggio del mouse sul PC (nessun tasto in più); sul telefono il modificatore resta quello di prima. */
@Composable
fun Modifier.cartaDelPc(): Modifier = LocalGestiScrivania.current?.carta?.let { then(it) } ?: this

/** Una fila che scorre in orizzontale: sul telefono la sola LazyRow con [contenuto], sul PC con le frecce ‹ ›. */
@Composable
fun FilaOrizzontale(contenuto: @Composable (LazyListState) -> Unit) {
    val stato = rememberLazyListState()
    val gesti = LocalGestiScrivania.current
    if (gesti == null) contenuto(stato) else gesti.Fila(stato) { contenuto(stato) }
}
