package it.fonoteca.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import it.fonoteca.Marchio
import it.fonoteca.dati.Precarica
import it.fonoteca.sorgenti.ModoRadio

/**
 * Le frasi delle schermate comuni che dipendono dalla piattaforma: sul telefono parlano di tocchi, batteria, auto, dati
 * del telefono e brani scaricati, che sul PC non ci sono o non valgono. I predefiniti sono le frasi del telefono
 * carattere per carattere: il telefono non passa niente e resta com'è. Il PC dà le sue ([LocalTestiPiattaforma]) dalla
 * radice della finestra. Le frasi solo del telefono che stanno in sezioni già nascoste sul PC (scaricamenti, Importa
 * da Spotify) restano dove sono.
 */
@Immutable
data class TestiPiattaforma(
    /** Impostazioni, Aspetto: la spiegazione di "Riduci animazioni". */
    val riduciAnimazioni: String = "Fondo fermo e passaggi calmi, per risparmiare batteria.",
    /** Pagina Aspetto: la stessa spiegazione, più lunga. */
    val riduciAnimazioniAspetto: String = "Fondo fermo e passaggi calmi, per risparmiare batteria. Vale per tutti i temi.",
    /** Impostazioni, Audio: la spiegazione di "Compressione leggera". */
    val compressione: String = "Avvicina i passaggi piano e forte: utile in auto.",
    /** Pagina Audio: la spiegazione di "Compressione leggera". */
    val compressioneAudio: String = "Avvicina i passaggi piano e forte: utile in auto e con i brani di SoundCloud",
    /** Pagina Audio: la spiegazione dell'equalizzatore. */
    val equalizzatore: String = "10 bande, vale per lo streaming e per i brani archiviati",
    /**
     * Impostazioni, Audio: la spiegazione di ogni scelta di "Brano dopo pronto in anticipo". null dove la precarica non
     * c'è: la voce non compare.
     */
    val precarica: ((Precarica) -> String)? = Precarica::spiegazione,
    /** La spiegazione di un modo della radio (Impostazioni, Coda, menu di un brano). */
    val modoRadio: (ModoRadio) -> String = ModoRadio::spiegazione,
    /** Impostazioni, Account: il diario dell'ultimo accesso aperto. */
    val chiudiDiario: String = "Tocca per chiudere",
    /**
     * Impostazioni, Account, senza account e senza la pagina di accesso: una riga che dice quando arriva, al posto del
     * pannello di YouTube Music. null: il pannello come sempre.
     */
    val accessoYtmInArrivo: String? = null,
    /** La conferma di Scollega dell'account di YouTube Music. */
    val scollegaYtm: String = "${Marchio.NOME} dimentica la chiave di accesso. Libreria e playlist sul telefono restano.",
    /** Libreria, Playlist con l'account: l'intestazione delle playlist salvate qui, sotto quelle dell'account. */
    val playlistQui: String = "Sul telefono",
    /** Libreria senza brani preferiti. */
    val preferitiVuoti: String = "Tocca il cuore su un brano: lo ritrovi qui, anche senza account.",
    /** Libreria senza album preferiti. */
    val albumPreferitiVuoti: String = "Tocca il cuore nella pagina di un album: resta qui anche se non lo scarichi.",
    /** Libreria senza playlist. */
    val playlistVuote: String = "Creane una, o aggiungi brani dal menu ⋯. Le playlist di Spotify si importano con Importa; quelle di altri (link) compaiono tra le Seguite.",
    /** La conferma di Elimina di una playlist. */
    val eliminaPlaylist: String = "La playlist sparisce dalla Libreria. I brani restano dove sono (preferiti, archivio).",
    /** Coda vuota. */
    val codaVuota: String = "Tocca un brano per farlo partire: quelli dopo diventano la coda.",
    /** Home senza rete e senza brani scaricati da ascoltare. */
    val senzaReteSenzaScaricati: String = "Intanto puoi usare la Libreria. I brani che scarichi si ascoltano anche senza rete.",
)

val LocalTestiPiattaforma = staticCompositionLocalOf { TestiPiattaforma() }
