package it.fonoteca.importa

import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.BranoEntita
import it.fonoteca.sorgenti.spotify.BranoSpotify
import java.io.File

/** Cosa fa l'importazione: lo zip "Dati dell'account", un link di Spotify o il ricontrollo dei non trovati. */
sealed interface LavoroSpotify {
    data class Zip(val file: File) : LavoroSpotify

    /** [tipo] e [id] come nel link di Spotify (playlist o album): diventa una playlist seguita. */
    data class Link(val tipo: String, val id: String) : LavoroSpotify

    /**
     * Ricontrollo dei non trovati. [dal] è l'ora di partenza e resta nel lavoro: i brani cercati da quell'ora in poi
     * sono già fatti, e se il lavoro riparte non si cercano di nuovo.
     */
    data class Ricontrollo(val dal: Long) : LavoroSpotify
}

/**
 * Avanzamento ed esito dell'importazione, con i numeri che il telefono scrive nei Data di WorkManager sotto le chiavi
 * di ImportaSpotify (fase, fatti, totale, certi, incerti, nessuno, playlist, album, ascolti, nome, suYtm, suSc e
 * "preferiti"). [fase] ha gli stessi valori: "leggo", "abbino", "album", "ricontrollo", "salvo", "pausa" mentre
 * lavora; "fatto" o "ricontrollato" alla fine. Un numero che il telefono non scrive qui vale 0, come lo legge la sua
 * pagina; [nome] (la playlist da un link o, nella pausa, il sito che rifiuta) resta null se non c'è.
 */
data class StatoImportazione(
    val fase: String,
    val fatti: Int = 0,
    val totale: Int = 0,
    val certi: Int = 0,
    val incerti: Int = 0,
    val nessuno: Int = 0,
    val playlist: Int = 0,
    val album: Int = 0,
    val ascolti: Int = 0,
    val preferiti: Int = 0,
    val nome: String? = null,
    val suYtm: Int = 0,
    val suSc: Int = 0,
)

/**
 * Come è finita un'esecuzione del motore. Chi lo chiama decide come ripartire, come WorkManager sul telefono:
 * [Riprova] e [Rallenta] più tardi (le ricerche fatte restano salvate), [Fallito] mai più da solo.
 */
sealed interface EsitoImportazione {
    data class Fatto(val stato: StatoImportazione) : EsitoImportazione

    /** Ricerche non riuscite (rete) da rifare, un errore, oppure il lavoro fermato a metà. */
    data object Riprova : EsitoImportazione

    /** [sito] ha rifiutato 4 ricerche di fila: si sospende e si riprende più tardi. */
    data class Rallenta(val sito: String) : EsitoImportazione

    /** Il motivo è il testo che il telefono mostra dopo "Importazione non riuscita: ". */
    data class Fallito(val motivo: String) : EsitoImportazione
}

/** Esito di un ricontrollo, contato dalle righe ricontrollate: vale anche se il lavoro è ripartito a metà. */
data class EsitoRicontrollo(val totale: Int, val suYtm: Int, val suSc: Int) {
    val trovati get() = suYtm + suSc
}

fun esitoRicontrollo(righe: List<AbbinamentoSpotify>): EsitoRicontrollo {
    val trovati = righe.filter { it.chiaveBrano != null && (it.esito == "CERTO" || it.esito == "INCERTO") }
    return EsitoRicontrollo(righe.size, trovati.count { it.chiaveBrano!!.startsWith("yt:") }, trovati.count { it.chiaveBrano!!.startsWith("sc:") })
}

/**
 * Il brano di Spotify di una riga non trovata: dallo zip, se c'è, che ha anche album e a volte la durata
 * (utile al punteggio); altrimenti da titolo e artisti salvati nella riga.
 */
fun branoDi(riga: AbbinamentoSpotify, dalloZip: Map<String, BranoSpotify>): BranoSpotify =
    dalloZip[riga.chiaveSpotify] ?: BranoSpotify(riga.titolo, riga.artisti.split(BranoEntita.SEPARATORE_ARTISTI).filter { it.isNotBlank() })

/** L'esito del ricontrollo: "Trovati 37 su 120: 21 su YouTube Music, 16 su SoundCloud." */
fun testoRicontrollo(totale: Int, trovati: Int, suYtm: Int, suSc: Int): String = when {
    totale == 0 -> "Nessun brano da ricontrollare."
    trovati == 0 -> if (totale == 1) "Ricontrollato 1 brano: non trovato." else "Ricontrollati $totale brani: nessuno trovato."
    else -> "${if (trovati == 1) "Trovato" else "Trovati"} $trovati su $totale: $suYtm su YouTube Music, $suSc su SoundCloud."
}
