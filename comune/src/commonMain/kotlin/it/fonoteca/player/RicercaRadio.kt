package it.fonoteca.player

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/**
 * I brani della radio che si stanno rifacendo dopo un cambio di modo nella Coda (compito 59): la Coda mostra [testo]
 * al posto dei brani in arrivo. [inCorso] false = cercati e non trovati.
 */
data class RicercaRadio(val modo: ModoRadio, val artista: String?, val inCorso: Boolean = true) {
    val testo: String get() = if (!inCorso) "Nessun brano trovato per questa scelta" else when (modo) {
        ModoRadio.ARTISTA -> artista?.let { "Cerco altri brani di $it…" } ?: "Cerco altri brani dello stesso artista…"
        ModoRadio.SCOPERTE -> "Cerco artisti da scoprire…"
        ModoRadio.PREFERITI -> "Scelgo fra i tuoi preferiti…"
        else -> "Cerco brani simili…"
    }
}

/**
 * Chi tiene il conto delle ricostruzioni della radio (compito 59). Ogni cambio di modo apre un turno nuovo e chiude
 * quello di prima: i brani che arrivano per un turno chiuso (cambio di linguetta nel frattempo, radio spenta, coda
 * nuova) non si aggiungono, così in coda non finiscono mai brani di due modi o brani dopo lo spegnimento.
 * Si usa solo dal thread principale, come il lettore.
 */
class GuidaRadio {
    private var turno = 0
    private val _stato = MutableStateFlow<RicercaRadio?>(null)
    val stato: StateFlow<RicercaRadio?> = _stato.asStateFlow()

    /** Comincia a rifare la radio nel modo [modo] da [seme]: il turno da passare ad [arrivati]. */
    fun inizia(modo: ModoRadio, seme: Brano): Int {
        _stato.value = RicercaRadio(modo, seme.artisti.firstOrNull())
        return ++turno
    }

    /** Radio spenta, coda nuova o svuotata: quello che è in corso non conta più e la riga sparisce. */
    fun ferma() {
        turno++
        _stato.value = null
    }

    /**
     * Sono arrivati [quanti] brani per il turno [t]: true se vanno aggiunti (il turno è ancora quello buono). Se non ne
     * è arrivato nessuno la Coda lo dice; altrimenti la riga resta finché i brani non sono davvero nella coda
     * ([radioArrivata]): toglierla prima lasciava un fotogramma senza né riga né brani.
     */
    fun arrivati(t: Int, quanti: Int): Boolean {
        if (t != turno) return false
        if (quanti == 0) _stato.value = _stato.value?.copy(inCorso = false) else inArrivo = t
        return quanti > 0
    }
    private var inArrivo = -1

    /**
     * Nella coda ci sono brani della radio dopo quello in ascolto: se sono quelli attesi la riga sparisce nello stesso
     * aggiornamento, e così il "nessun brano trovato" di prima. Una ricerca ancora in corso invece resta.
     */
    fun radioArrivata() {
        if (_stato.value?.inCorso == false || inArrivo == turno) { _stato.value = null; inArrivo = -1 }
    }
}

/** Le scelte sulla coda della radio, senza il lettore: si provano senza telefono. */
object CodaRadio {
    /** Gli indici delle voci della radio dopo quella in ascolto, dall'ultima alla prima (così si tolgono senza spostare gli altri). */
    fun daTogliere(corrente: Int, daRadio: List<Boolean>): List<Int> =
        (daRadio.size - 1 downTo corrente + 1).filter { daRadio[it] }

    /**
     * Mescola: il nuovo ordine delle voci dopo quella in ascolto ([daRadio] per ognuna, in ordine), come indici di
     * quelle voci. Si mescolano fra loro quelle scelte dall'utente e fra loro quelle della radio, e le prime restano
     * sopra (come nella Coda: "Prossimi", poi "Dalla radio"). L'ordine cambia sempre quando si può, così si vede.
     */
    fun mescola(daRadio: List<Boolean>, caso: Random = Random.Default): List<Int> {
        val tue = daRadio.indices.filter { !daRadio[it] }
        val radio = daRadio.indices.filter { daRadio[it] }
        if (tue.size < 2 && radio.size < 2) return daRadio.indices.toList()
        val prima = daRadio.indices.toList()
        repeat(10) {
            val ordine = tue.shuffled(caso) + radio.shuffled(caso)
            if (ordine != prima) return ordine
        }
        // Dieci volte l'ordine di prima (poche voci): si scambiano le prime due di un gruppo che ne ha almeno due.
        return if (tue.size >= 2) listOf(tue[1], tue[0]) + tue.drop(2) + radio
        else tue + listOf(radio[1], radio[0]) + radio.drop(2)
    }
}
