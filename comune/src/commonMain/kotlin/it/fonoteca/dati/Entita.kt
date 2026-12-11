package it.fonoteca.dati

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Un brano conosciuto dall'app (cercato, in coda, in playlist o archiviato).
 * [chiave] è "yt:<videoId>" per YouTube Music e "sc:<url>" per SoundCloud: stabile e unica.
 */
@kotlinx.serialization.Serializable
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
@kotlinx.serialization.Serializable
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

@kotlinx.serialization.Serializable
@Entity(tableName = "playlist", indices = [Index(value = ["uid"], unique = true)])
data class PlaylistEntita(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nome: String,
    /** "fonoteca", "spotify" o "youtube". */
    val origine: String,
    val creataIl: Long,
    val modificataIl: Long,
    /** v3: playlist di altri che si seguono (YouTube Music, importate); false = creata da chi usa l'app. */
    @ColumnInfo(defaultValue = "0") val seguita: Boolean = false,
    @ColumnInfo(defaultValue = "NULL") val autore: String? = null,
    /** v3: id della playlist sulla fonte (es. VL... di YouTube Music), per aggiornarla. */
    @ColumnInfo(defaultValue = "NULL") val idEsterno: String? = null,
    @ColumnInfo(defaultValue = "NULL") val copertina: String? = null,
    /**
     * v5: il codice della playlist uguale su tutti i dispositivi (allineamento, piano della fase 5, 2.2). Chi crea
     * una playlist lo lascia null: lo scrive il database (innesco allinea_pl_ins), con la stessa regola della
     * migrazione. Le copie di sicurezza lo portano; quelle di prima, senza, lo ricevono uguale al ripristino.
     */
    val uid: String? = null,
)

/** v3: un ascolto (compito 8b). [saltato] = meno di 30 secondi e meno di metà brano. */
@kotlinx.serialization.Serializable
@Entity(
    tableName = "ascolti",
    indices = [Index("chiaveBrano"), Index("inizio")],
    foreignKeys = [ForeignKey(entity = BranoEntita::class, parentColumns = ["chiave"], childColumns = ["chiaveBrano"])],
)
data class Ascolto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chiaveBrano: String,
    val inizio: Long,
    val secondi: Int,
    val saltato: Boolean,
)

/** v3: brani col cuore (Preferiti), anche senza account. */
@kotlinx.serialization.Serializable
@Entity(tableName = "preferiti_brani", foreignKeys = [ForeignKey(entity = BranoEntita::class, parentColumns = ["chiave"], childColumns = ["chiaveBrano"])])
data class PreferitoBrano(@PrimaryKey val chiaveBrano: String, val quando: Long)

/** v3: album conosciuti (per gli album preferiti anche se non scaricati). */
@kotlinx.serialization.Serializable
@Entity(tableName = "album")
data class AlbumEntita(
    @PrimaryKey val id: String,
    val titolo: String,
    val artista: String?,
    val idArtista: String?,
    val anno: String?,
    val tipo: String?,
    val copertina: String?,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "preferiti_album", foreignKeys = [ForeignKey(entity = AlbumEntita::class, parentColumns = ["id"], childColumns = ["albumId"])])
data class PreferitoAlbum(@PrimaryKey val albumId: String, val quando: Long)

/**
 * v6 (11/12/2026): artisti seguiti, per il filtro Artisti della Libreria. [id] è l'id YouTube Music dell'artista
 * ("UC..."); nome e foto stanno qui, così l'elenco si mostra senza rete e viaggia intero fra telefono e PC.
 */
@kotlinx.serialization.Serializable
@Entity(tableName = "artisti_seguiti")
data class ArtistaSeguito(@PrimaryKey val id: String, val nome: String, val copertina: String?, val quando: Long)

/**
 * v7 (11/12/2026, "Fissa in cima" come su Spotify): una playlist o un album preferito fissato in cima alla Libreria.
 * [chiave] è quella di `chiaveFissata` (VocabolarioAllineamento.kt): "pl:" più l'uid della playlist, "pa:" più l'id
 * dell'album, uguale su tutti i dispositivi. [quando] è l'ora in cui è stato fissato: le fissate stanno in
 * quell'ordine. Al massimo [RegoleLibreria.MASSIMO_FISSATE] (lo controlla Libreria.fissa, non il database).
 */
@kotlinx.serialization.Serializable
@Entity(tableName = "fissate")
data class Fissata(@PrimaryKey val chiave: String, val quando: Long)

/**
 * v7 (11/12/2026): l'ordine personalizzato di un elenco della Libreria, scritto quando lo si riordina trascinando. Per
 * ora un solo [elenco], i brani preferiti (`ELENCO_PREFERITI`). [chiavi]: le chiavi dei brani nell'ordine voluto,
 * scritte con `testoOrdine`; [quando]: l'ora del riordino. I preferiti aggiunti dopo (o che l'elenco non ha) vanno in
 * cima: vedi [RegoleLibreria.ordinePersonale].
 */
@kotlinx.serialization.Serializable
@Entity(tableName = "ordini_personali")
data class OrdinePersonale(@PrimaryKey val elenco: String, val chiavi: String, val quando: Long)

/** Classifica degli ascolti: brano e quante volte. */
data class BranoAscoltato(
    val chiave: String, val titolo: String, val artisti: String, val album: String?, val albumId: String?,
    val durataSecondi: Int?, val copertina: String?, val fonte: String, val idFonte: String,
    val volte: Int, val ultimo: Long,
)

data class ArtistaAscoltato(val nome: String, val volte: Int, val secondi: Long)

@kotlinx.serialization.Serializable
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

/**
 * v4: abbinamenti Spotify → YouTube Music (compito 20). Uno per brano (o album) di Spotify: così un'importazione
 * interrotta riprende da dove era e non cerca due volte lo stesso brano.
 * [esito]: CERTO, INCERTO, NESSUNO, SCARTATO (tolto a mano dall'elenco da controllare).
 */
@kotlinx.serialization.Serializable
@Entity(tableName = "abbinamenti_spotify")
data class AbbinamentoSpotify(
    @PrimaryKey val chiaveSpotify: String,
    val titolo: String,
    val artisti: String,
    /** Brano ("yt:...") o, per gli album, id dell'album di YouTube Music. Null se non trovato. */
    val chiaveBrano: String?,
    val esito: String,
    val punteggio: Double,
    val quando: Long,
)
