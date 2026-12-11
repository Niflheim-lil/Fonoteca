package it.fonoteca.ui.pagine

import androidx.compose.runtime.staticCompositionLocalOf
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Brano

/** Una pagina aperta sopra la scheda: album, artista o playlist (compito 8). */
sealed interface Destinazione {
    data class DiAlbum(val id: String, val anteprima: Album? = null) : Destinazione
    data class DiArtista(val id: String, val nome: String? = null) : Destinazione
    /**
     * [copertina]: la miniatura della playlist su YouTube Music, se la si conosce già (compito 62); [autore]: chi l'ha
     * fatta, se l'elenco lo dice, per salvarla nella Libreria con il suo nome. [dellAccount]: aperta dalle playlist
     * dell'account di YouTube Music (Libreria), che sono già di chi usa l'app: niente Salva.
     */
    data class DiPlaylist(val id: String, val titolo: String? = null, val copertina: String? = null, val autore: String? = null,
                          val dellAccount: Boolean = false) : Destinazione
    data class DiPlaylistLocale(val id: Long) : Destinazione
    data class DiAlbumScaricato(val titolo: String, val artista: String?) : Destinazione
    data class DiRaccolta(val titolo: String, val sottotitolo: String, val brani: List<Brano>) : Destinazione
    /** I brani preferiti come una playlist in cui si entra (11/12). */
    data object Preferiti : Destinazione
    data object ImportaSpotify : Destinazione
    data object AccessoYtm : Destinazione
    /** Impostazioni (pagina sola a sezioni) e le due pagine che si aprono da lì. */
    data object Impostazioni : Destinazione
    data object Aspetto : Destinazione
    data object Audio : Destinazione
}

class Navigazione(val apri: (Destinazione) -> Unit, val indietro: () -> Unit)

/** La fornisce il guscio intorno a tutte le schermate: un guscio che se ne dimentica si ferma subito, non in silenzio. */
val LocalNavigazione = staticCompositionLocalOf<Navigazione> { error("LocalNavigazione non fornito") }
