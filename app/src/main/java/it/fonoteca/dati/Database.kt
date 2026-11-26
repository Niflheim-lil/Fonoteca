package it.fonoteca.dati

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Database di Fonoteca. Regola: a ogni cambio di schema si alza [version] e si scrive una migrazione;
 * mai cancellare e ricreare, perché dentro ci sono la libreria e le playlist di chi usa l'app.
 */
@Database(
    entities = [BranoEntita::class, VoceCatalogo::class, PlaylistEntita::class, VocePlaylist::class, VoceCoda::class,
        Ascolto::class, PreferitoBrano::class, AlbumEntita::class, PreferitoAlbum::class, AbbinamentoSpotify::class],
    version = 4,
    exportSchema = true,
    // 1 → 2 (25/11/2026): solo indici su titolo e data di aggiunta, per le viste con migliaia di brani.
    // 2 → 3 (26/11/2026): cronologia, preferiti di brani e album, album, playlist seguite (colonne con valore predefinito).
    // 3 → 4 (26/11/2026): abbinamenti dell'importazione da Spotify (tabella nuova).
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
abstract class FonotecaDb : RoomDatabase() {
    abstract fun brani(): BraniDao
    abstract fun catalogo(): CatalogoDao
    abstract fun playlist(): PlaylistDao
    abstract fun coda(): CodaDao
    abstract fun ascolti(): AscoltiDao
    abstract fun preferiti(): PreferitiDao
    abstract fun playlistViste(): PlaylistVisteDao
    abstract fun abbinamenti(): AbbinamentiDao

    companion object {
        @Volatile private var istanza: FonotecaDb? = null
        fun di(context: Context): FonotecaDb = istanza ?: synchronized(this) {
            istanza ?: Room.databaseBuilder(context.applicationContext, FonotecaDb::class.java, "fonoteca.db")
                .build().also { istanza = it }
        }
    }
}
