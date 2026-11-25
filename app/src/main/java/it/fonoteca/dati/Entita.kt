package it.fonoteca.dati

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Un brano conosciuto dall'app (cercato, in coda, in playlist o archiviato).
 * [chiave] è "yt:<videoId>" per YouTube Music e "sc:<url>" per SoundCloud: stabile e unica.
 */
@Entity(tableName = "brani", indices = [Index("artistaPrincipale"), Index("album"), Index("titolo"), Index("aggiuntoIl")])
data class BranoEntita(
    @PrimaryKey val chiave: String,
    val fonte: String,
    val idFonte: String,
    val titolo: String,
    /** Artisti separati da [SEPARATORE_ARTISTI]. */
    val artisti: String,
    val artistaPrincipale: String,
    val album: String?,
    val albumId: String?,
    val anno: String?,
    val genere: String?,
    val durataSecondi: Int?,
    val copertina: String?,
    /** Volume percepito (dB) dato da YouTube: serve al volume uniforme. */
    val loudnessDb: Double?,
    val aggiuntoIl: Long,
) {
    companion object { const val SEPARATORE_ARTISTI = "\u001F" }
}

/**
 * La fonoteca vera: ogni brano archiviato ha il suo numero di catalogo FNT, progressivo, senza buchi né doppioni.
 * Il numero non si riusa mai, nemmeno se il brano viene tolto (resta in [rimossoIl]).
 */
@Entity(
    tableName = "catalogo",
    indices = [Index(value = ["chiaveBrano"], unique = true)],
    foreignKeys = [ForeignKey(entity = BranoEntita::class, parentColumns = ["chiave"], childColumns = ["chiaveBrano"])],
)
data class VoceCatalogo(
    @PrimaryKey val fnt: Int,
    val chiaveBrano: String,
    val archiviatoIl: Long,
    /** Percorso del file nella memoria privata dell'app; null finché il download non è finito. */
    val file: String? = null,
    val byte: Long = 0,
    val formato: String? = null,
    val rimossoIl: Long? = null,
)

@Entity(tableName = "playlist")
data class PlaylistEntita(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nome: String,
    /** "fonoteca", "spotify" o "youtube". */
    val origine: String,
    val creataIl: Long,
    val modificataIl: Long,
)

@Entity(
    tableName = "voci_playlist",
    primaryKeys = ["playlistId", "posizione"],
    indices = [Index("chiaveBrano")],
    foreignKeys = [
        ForeignKey(entity = PlaylistEntita::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = BranoEntita::class, parentColumns = ["chiave"], childColumns = ["chiaveBrano"]),
    ],
)
data class VocePlaylist(val playlistId: Long, val posizione: Int, val chiaveBrano: String)

/** La coda di riproduzione, salvata per ritrovarla alla riapertura dell'app. */
@Entity(
    tableName = "coda",
    foreignKeys = [ForeignKey(entity = BranoEntita::class, parentColumns = ["chiave"], childColumns = ["chiaveBrano"])],
    indices = [Index("chiaveBrano")],
)
data class VoceCoda(@PrimaryKey val posizione: Int, val chiaveBrano: String)

/** Una riga delle viste Artisti e Album: nome, quanti brani, durata totale. */
data class Gruppo(val nome: String, val sottotitolo: String?, val brani: Int, val secondi: Long)

/** Un brano archiviato insieme ai suoi dati, per le viste della Fonoteca. */
data class BranoArchiviato(
    val fnt: Int,
    val archiviatoIl: Long,
    val file: String?,
    val byte: Long,
    val chiave: String,
    val titolo: String,
    val artisti: String,
    val album: String?,
    val genere: String?,
    val durataSecondi: Int?,
    val copertina: String?,
)
