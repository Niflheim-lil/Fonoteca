package it.fonoteca.sorgenti

import kotlinx.serialization.Serializable

enum class Fonte { YOUTUBE_MUSIC, SOUNDCLOUD }

@Serializable
data class Brano(
    val fonte: Fonte,
    /** videoId di YouTube oppure URL del brano SoundCloud. */
    val id: String,
    val titolo: String,
    val artisti: List<String>,
    val album: String?,
    val durataSecondi: Int?,
    val copertina: String?,
    /** id YouTube Music degli artisti (UC...), nello stesso ordine di [artisti] quando noti. */
    val idArtisti: List<String> = emptyList(),
    val albumId: String? = null,
)

@Serializable
data class Album(
    val id: String,
    val titolo: String,
    val artista: String?,
    val anno: String?,
    val copertina: String?,
    /** "Album", "Singolo", "EP"... come lo scrive YouTube Music. */
    val tipo: String? = null,
    val idArtista: String? = null,
)

@Serializable
data class Artista(val id: String, val nome: String, val copertina: String?, val ascoltatori: String? = null)

@Serializable
data class PlaylistTrovata(val id: String, val titolo: String, val autore: String?, val copertina: String?, val visualizzazioni: String?)

/** Un risultato di qualunque tipo, per la sezione Generale della ricerca. */
sealed interface Elemento {
    /** Identità stabile, per togliere i doppioni tra le varie ricerche. */
    val chiave: String
    val nome: String

    data class DiArtista(val artista: Artista) : Elemento {
        override val chiave get() = "artista:${artista.id}"; override val nome get() = artista.nome
    }
    data class DiAlbum(val album: Album) : Elemento {
        override val chiave get() = "album:${album.id}"; override val nome get() = album.titolo
    }
    /** [video] = video musicale o caricamento, non il brano "ufficiale" dell'album. */
    data class DiBrano(val brano: Brano, val video: Boolean = false) : Elemento {
        override val chiave get() = "brano:${brano.id}"; override val nome get() = brano.titolo
    }
    data class DiPlaylist(val playlist: PlaylistTrovata) : Elemento {
        override val chiave get() = "playlist:${playlist.id}"; override val nome get() = playlist.titolo
    }
}

data class RisultatiRicerca(
    val brani: List<Brano>,
    val album: List<Album>,
    val artisti: List<Artista>,
    val playlist: List<PlaylistTrovata> = emptyList(),
    val soundcloud: List<Brano> = emptyList(),
    /** Il risultato principale secondo YouTube Music (ricerca senza filtri), se c'è. */
    val principaleYtm: Elemento? = null,
    /** I brani che YouTube Music mostra sotto il risultato principale (per un artista: i più ascoltati). */
    val correlatiPrincipale: List<Brano> = emptyList(),
    /** Tutti i risultati della ricerca senza filtri, nell'ordine di YouTube Music. */
    val misti: List<Elemento> = emptyList(),
    /** Se YouTube Music ha corretto un refuso ("salmmo" → "salmo"), la ricerca corretta. */
    val correzione: String? = null,
    /** Tutti i brani dell'artista cercato su YouTube Music: servono solo a riconoscere i doppioni di SoundCloud (P1c). */
    val braniArtista: List<Brano> = emptyList(),
)

/** Un flusso audio pronto da suonare. */
data class FlussoAudio(
    val url: String,
    val formato: String,
    val bitrateKbps: Int?,
    /** Volume percepito del brano in dB (YouTube): serve al volume uniforme. Null se non noto. */
    val loudnessDb: Double?,
    val progressivo: Boolean,
)

/** [definitivo] = il brano non esiste o non è disponibile: riprovare non serve (indirizzo non valido, rimosso, privato). */
class SorgenteException(messaggio: String, causa: Throwable? = null, val definitivo: Boolean = false) : Exception(messaggio, causa)

/** Errori di NewPipe che non si risolvono riprovando. */
internal fun eDefinitivo(e: Throwable) = e is org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException ||
    (e is org.schabi.newpipe.extractor.exceptions.ParsingException && e.message?.contains("not accepted") == true)
