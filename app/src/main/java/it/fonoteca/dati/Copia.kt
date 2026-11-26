package it.fonoteca.dati

import it.fonoteca.Marchio
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.withTransaction
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * La copia di sicurezza della libreria in un file (piano del 26/11, punto 8; decisione di Claudio: solo ripristino).
 * Dentro: brani conosciuti, catalogo FNT (numeri compresi, anche quelli dei brani tolti, che restano riservati),
 * playlist nel loro ordine, preferiti, album preferiti, cronologia degli ascolti e abbinamenti con Spotify (così una
 * nuova importazione non rifà migliaia di ricerche). Niente musica (si riscarica) e niente chiavi dell'account.
 */
@Serializable
data class CopiaLibreria(
    val formato: String = FORMATO,
    val versione: Int = VERSIONE,
    val creataIl: Long,
    val app: String,
    val brani: List<BranoEntita>,
    val album: List<AlbumEntita>,
    val catalogo: List<VoceCatalogo>,
    val playlist: List<PlaylistEntita>,
    val vociPlaylist: List<VocePlaylist>,
    val preferitiBrani: List<PreferitoBrano>,
    val preferitiAlbum: List<PreferitoAlbum>,
    val ascolti: List<Ascolto>,
    val abbinamenti: List<AbbinamentoSpotify>,
) {
    companion object {
        const val FORMATO = "fonoteca-copia"
        const val VERSIONE = 1
    }
}

/** Com'è andato un ripristino. */
sealed interface EsitoRipristino {
    data class Fatto(val brani: Int, val playlist: Int, val preferiti: Int, val daRiscaricare: Int, val mbDaRiscaricare: Long) : EsitoRipristino
    /** Sul telefono c'è già una libreria: il ripristino serve per un telefono nuovo (unione di due librerie: no). */
    data object LibreriaNonVuota : EsitoRipristino
    data class FileNonValido(val motivo: String) : EsitoRipristino
}

@Dao
interface CopiaDao {
    @Query("SELECT * FROM brani") suspend fun brani(): List<BranoEntita>
    @Query("SELECT * FROM album") suspend fun album(): List<AlbumEntita>
    @Query("SELECT * FROM catalogo ORDER BY fnt") suspend fun catalogo(): List<VoceCatalogo>
    @Query("SELECT * FROM playlist ORDER BY id") suspend fun playlist(): List<PlaylistEntita>
    @Query("SELECT * FROM voci_playlist ORDER BY playlistId, posizione") suspend fun vociPlaylist(): List<VocePlaylist>
    @Query("SELECT * FROM preferiti_brani") suspend fun preferitiBrani(): List<PreferitoBrano>
    @Query("SELECT * FROM preferiti_album") suspend fun preferitiAlbum(): List<PreferitoAlbum>
    @Query("SELECT * FROM ascolti ORDER BY inizio") suspend fun ascolti(): List<Ascolto>
    @Query("SELECT * FROM abbinamenti_spotify") suspend fun abbinamenti(): List<AbbinamentoSpotify>

    /** Quanto c'è di "personale": catalogo, playlist, preferiti. Gli ascolti e i brani conosciuti non contano. */
    @Query("SELECT (SELECT COUNT(*) FROM catalogo) + (SELECT COUNT(*) FROM playlist) + (SELECT COUNT(*) FROM preferiti_brani) + (SELECT COUNT(*) FROM preferiti_album)")
    suspend fun contenutiPersonali(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun metti(brani: List<BranoEntita>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mettiAlbum(album: List<AlbumEntita>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiCatalogo(voci: List<VoceCatalogo>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiPlaylist(playlist: List<PlaylistEntita>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiVociPlaylist(voci: List<VocePlaylist>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiPreferitiBrani(p: List<PreferitoBrano>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiPreferitiAlbum(p: List<PreferitoAlbum>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiAscolti(a: List<Ascolto>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun mettiAbbinamenti(a: List<AbbinamentoSpotify>)
}

object Copia {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Il nome proposto per il file: fonoteca-copia-2026-11-26.json. */
    fun nomeFile(oggi: java.time.LocalDate = java.time.LocalDate.now()) = "brotify-copia-$oggi.json"

    suspend fun esporta(db: FonotecaDb, versioneApp: String): String = db.withTransaction {
        val d = db.copia()
        json.encodeToString(CopiaLibreria.serializer(), CopiaLibreria(
            creataIl = System.currentTimeMillis(), app = versioneApp,
            brani = d.brani(), album = d.album(), catalogo = d.catalogo(), playlist = d.playlist(), vociPlaylist = d.vociPlaylist(),
            preferitiBrani = d.preferitiBrani(), preferitiAlbum = d.preferitiAlbum(), ascolti = d.ascolti(), abbinamenti = d.abbinamenti(),
        ))
    }

    /** Legge il file senza toccare nulla: null + motivo se non è una copia della Fonoteca leggibile. */
    fun leggi(testo: String): Pair<CopiaLibreria?, String?> {
        val c = try { json.decodeFromString(CopiaLibreria.serializer(), testo) }
            catch (e: Exception) { return null to "Il file non è una copia di ${Marchio.NOME}, oppure è rovinato." }
        if (c.formato != CopiaLibreria.FORMATO) return null to "Il file non è una copia di ${Marchio.NOME}."
        if (c.versione > CopiaLibreria.VERSIONE) return null to "La copia viene da una versione più nuova di ${Marchio.NOME}: aggiorna l'app e riprova."
        return c to null
    }

    /**
     * Ripristino su un telefono nuovo: tutto in una transazione, quindi o entra tutta la copia o non cambia niente.
     * I brani scaricati tornano nel catalogo con il loro numero FNT, senza file: si riscaricano con lo stesso numero.
     */
    suspend fun ripristina(db: FonotecaDb, testo: String): EsitoRipristino {
        val (c, motivo) = leggi(testo)
        if (c == null) return EsitoRipristino.FileNonValido(motivo!!)
        return try {
            db.withTransaction<EsitoRipristino> {
                val d = db.copia()
                if (d.contenutiPersonali() > 0) return@withTransaction EsitoRipristino.LibreriaNonVuota
                d.metti(c.brani)
                d.mettiAlbum(c.album)
                d.mettiCatalogo(c.catalogo.map { it.copy(file = null, byte = 0, formato = null) })
                d.mettiPlaylist(c.playlist)
                d.mettiVociPlaylist(c.vociPlaylist)
                d.mettiPreferitiBrani(c.preferitiBrani)
                d.mettiPreferitiAlbum(c.preferitiAlbum)
                d.mettiAscolti(c.ascolti.map { it.copy(id = 0) })
                d.mettiAbbinamenti(c.abbinamenti)
                val attive = c.catalogo.filter { it.rimossoIl == null }
                EsitoRipristino.Fatto(c.brani.size, c.playlist.size, c.preferitiBrani.size, attive.size, attive.sumOf { it.byte } / 1_000_000)
            }
        } catch (e: Exception) {
            android.util.Log.w("Copia", "Ripristino non riuscito, libreria intatta", e)
            EsitoRipristino.FileNonValido("La copia non si può ripristinare (dati incoerenti): sul telefono non è cambiato niente.")
        }
    }
}
