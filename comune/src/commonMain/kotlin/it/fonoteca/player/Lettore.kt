package it.fonoteca.player

import androidx.compose.runtime.staticCompositionLocalOf
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class Ripeti { NO, TUTTO, UNO }

data class StatoPlayer(
    val brano: Brano? = null,
    val inRiproduzione: Boolean = false,
    val inCaricamento: Boolean = false,
    val posizioneMs: Long = 0,
    val durataMs: Long = 0,
    val haSuccessivo: Boolean = false,
    val haPrecedente: Boolean = false,
    val casuale: Boolean = false,
    val ripeti: Ripeti = Ripeti.NO,
)

/**
 * La coda vista dall'interfaccia: i brani nell'ordine della lista, quale suona ([indice]) e, voce per voce, se l'ha
 * aggiunta la radio ([daRadio]).
 */
data class StatoCoda(val brani: List<Brano> = emptyList(), val indice: Int = -1, val daRadio: List<Boolean> = emptyList())

/**
 * Il lettore come lo vedono le schermate, uguale sul telefono (Riproduzione, sopra Media3) e sul PC. I comandi si danno
 * dal thread principale: sul telefono il MediaController si usa solo da lì. Gli indici (vaiAlBrano, togli, sposta) si
 * riferiscono a [StatoCoda.brani].
 */
interface Lettore {
    val stato: StateFlow<StatoPlayer>
    val coda: StateFlow<StatoCoda>

    /** La chiave ("yt:…", "sc:…") del brano in ascolto, per evidenziarlo nelle liste; cambia solo quando cambia brano. */
    val inAscolto: StateFlow<String?>

    /** Come continua la musica a fine coda: stesso genere, stesso artista o spenta (scelta nella Coda). */
    val modoRadio: Flow<ModoRadio>

    /** La radio che si sta rifacendo dopo un cambio di modo (compito 59), o null: la Coda la mostra al posto dei brani in arrivo. */
    val ricercaRadio: StateFlow<RicercaRadio?>

    /** Chiamata a ogni cambio di brano (rotazione dei temi "a ogni brano", cronologia degli ascolti). */
    val alCambioBrano: MutableList<(Brano?) -> Unit>

    /** Suona [brani] partendo da [indice]: i brani dopo diventano la coda. */
    fun suona(brani: List<Brano>, indice: Int = 0)
    fun playPausa()
    fun successivo()
    fun precedente()
    fun vaiA(ms: Long)
    fun vaiAlBrano(indice: Int)
    fun suonaDopo(b: Brano)
    fun aggiungiInCoda(b: Brano)

    /** "In coda": subito dopo il brano in ascolto e dopo quelli già messi in coda a mano, prima della radio. */
    fun aggiungiInCoda(brani: List<Brano>)

    /** "Radio da questo brano": parte [b] e la radio continua nel modo [m], che diventa anche la scelta della Coda. */
    fun avviaRadio(b: Brano, m: ModoRadio)

    /** Toglie dalla coda i brani aggiunti dalla radio dopo quello in ascolto; restano quelli messi a mano. */
    fun togliSuggerimenti()

    /**
     * Cambia la scelta e rifà subito i brani della radio dopo quello in ascolto (anche se prima non ce n'erano), sotto
     * quelli scelti dall'utente; spenta li toglie e basta. Un cambio nuovo annulla la ricostruzione di prima.
     */
    fun cambiaModoRadio(m: ModoRadio)
    fun togli(indice: Int)
    fun sposta(da: Int, a: Int)
    fun casuale()
    fun cambiaRipeti()

    /** Mescola i brani dopo quello in ascolto (quelli già sentiti restano dove sono; i tuoi restano sopra quelli della radio). */
    fun mescolaIlResto()

    /** Svuota la coda tranne il brano in ascolto. */
    fun svuota()
}

/**
 * Il lettore dell'app. Resta nullabile come prima: le schermate che lo leggono funzionano anche senza (i comandi non
 * fanno nulla), così il guscio del PC può mostrarle finché non avrà il suo lettore.
 */
val LocalRiproduzione = staticCompositionLocalOf<Lettore?> { null }
