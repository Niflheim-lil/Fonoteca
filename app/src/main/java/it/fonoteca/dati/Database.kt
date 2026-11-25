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
    entities = [BranoEntita::class, VoceCatalogo::class, PlaylistEntita::class, VocePlaylist::class, VoceCoda::class],
    version = 2,
    exportSchema = true,
    // 1 → 2 (25/11/2026): solo indici su titolo e data di aggiunta, per le viste con migliaia di brani.
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class FonotecaDb : RoomDatabase() {
    abstract fun brani(): BraniDao
    abstract fun catalogo(): CatalogoDao
    abstract fun playlist(): PlaylistDao
    abstract fun coda(): CodaDao

    companion object {
        @Volatile private var istanza: FonotecaDb? = null
        fun di(context: Context): FonotecaDb = istanza ?: synchronized(this) {
            istanza ?: Room.databaseBuilder(context.applicationContext, FonotecaDb::class.java, "fonoteca.db")
                .build().also { istanza = it }
        }
    }
}
