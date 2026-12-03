package it.fonoteca.ui.pagine

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import it.fonoteca.ui.Pagina
import it.fonoteca.ui.Scheda

/** Che cosa ha fatto un passo indietro (vedi [StatoNavigazione.indietro]). */
enum class PassoIndietro {
    /** Da Coda, Testo, Audio o Timer si torna al player. */
    AL_PLAYER,
    CHIUDE_PLAYER,
    /** Si chiude la pagina in cima alla pila (album, artista, playlist, Impostazioni e le loro sotto-pagine). */
    CHIUDE_PAGINA,
    /** Senza pagine aperte, da Cerca o Libreria si torna a Home. */
    ALLA_HOME,
    /** Niente da chiudere: sul telefono Android chiude l'app. */
    NIENTE,
}

/**
 * La navigazione del guscio del telefono (app/.../ui/Guscio.kt) come stato con le sue regole, senza Android: la scheda,
 * la [pagina] del player sopra le schede e la [pila] delle pagine aperte. La usa il PC dalla W2; il telefono la adotta
 * solo nella W14, se le prove di questo stato restano identiche sul suo codice.
 *
 * La scheda e la [pagina] si salvano con [SALVATAGGIO] (il telefono le tiene in rememberSaveable: la W14 deve creare la
 * classe con rememberSaveable(saver = ...), non con remember). La pila resta in memoria e riparte vuota: [Destinazione]
 * porta album e liste di brani che non entrano in un Bundle (sul telefono l'app si chiuderebbe alla rotazione). Le registrazioni dei gesti indietro restano nel guscio di ogni
 * piattaforma: qui ci sono le condizioni e le azioni.
 */
@Stable
class StatoNavigazione(schedaIniziale: Scheda = Scheda.HOME) {
    var scheda by mutableStateOf(schedaIniziale)
        private set

    /** Il player a tutto schermo e le sue sotto-pagine (solo il telefono la cambia; sul PC resta NESSUNA). */
    var pagina by mutableStateOf(Pagina.NESSUNA)

    private val aperte = mutableStateListOf<Destinazione>()

    /** Le pagine aperte sopra la scheda, dalla prima all'ultima. */
    val pila: List<Destinazione> get() = aperte

    /** La pagina in cima, che si vede al posto della scheda; null = si vede la scheda. */
    val destinazione: Destinazione? get() = aperte.lastOrNull()

    /** Aprire una pagina chiude anche il player, come sul telefono. */
    val navigazione = Navigazione(apri = { aperte.add(it); pagina = Pagina.NESSUNA }, indietro = { togliUltima() })

    /** L'ingranaggio delle testate: le Impostazioni, se non sono già in cima (una pagina sola, decisione del 26/11). */
    val apriImpostazioni: () -> Unit = { if (destinazione != Destinazione.Impostazioni) navigazione.apri(Destinazione.Impostazioni) }

    /** La barra delle schede: scegliere una scheda svuota la pila, anche se è già quella attiva. */
    fun scegliScheda(s: Scheda) {
        scheda = s
        aperte.clear()
    }

    fun togliUltima() {
        if (aperte.isNotEmpty()) aperte.removeAt(aperte.lastIndex)
    }

    /** Il gesto indietro della pila (registrato dopo quello di [indietroAllaHome]: vince lui). */
    val indietroNellaPila: Boolean get() = pagina == Pagina.NESSUNA && aperte.isNotEmpty()

    /** Il gesto indietro verso Home: sul telefono sì, sul PC no (Esc si preme anche per lasciare un campo di testo). */
    val indietroAllaHome: Boolean get() = pagina == Pagina.NESSUNA && scheda != Scheda.HOME

    fun tornaAllaHome() {
        scheda = Scheda.HOME
    }

    /**
     * Un passo indietro del telefono di oggi, con tutte le regole nell'ordine in cui vincono: le sotto-pagine del player
     * tornano al player (i loro gesti stanno nelle schermate, più in basso nell'albero), il player si chiude, poi la
     * pagina in cima alla pila (anche Aspetto e Audio delle Impostazioni, che chiudono con nav.indietro), poi la scheda
     * torna a Home, poi niente.
     */
    fun indietro(): PassoIndietro = when {
        pagina in SOTTO_PAGINE_DEL_PLAYER -> { pagina = Pagina.PLAYER; PassoIndietro.AL_PLAYER }
        pagina == Pagina.PLAYER -> { pagina = Pagina.NESSUNA; PassoIndietro.CHIUDE_PLAYER }
        indietroNellaPila -> { togliUltima(); PassoIndietro.CHIUDE_PAGINA }
        indietroAllaHome -> { tornaAllaHome(); PassoIndietro.ALLA_HOME }
        else -> PassoIndietro.NIENTE
    }

    companion object {
        /** Salva scheda e pagina per nome; la pila no. */
        val SALVATAGGIO: Saver<StatoNavigazione, Any> = listSaver(
            save = { listOf(it.scheda.name, it.pagina.name) },
            restore = { StatoNavigazione(Scheda.valueOf(it[0])).apply { pagina = Pagina.valueOf(it[1]) } },
        )

        private val SOTTO_PAGINE_DEL_PLAYER = setOf(Pagina.CODA, Pagina.TESTO, Pagina.AUDIO, Pagina.TIMER)
    }
}
