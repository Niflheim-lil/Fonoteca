package it.fonoteca.dati

import androidx.room.Room
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Il database del PC, da aprire una sola volta: lo SQLite incluso (lo stesso su ogni Windows) e le query sui thread
 * di Dispatchers.IO, con le stesse regole del telefono (migrazioni e inneschi, [regoleFonoteca]). Nessun fallback
 * distruttivo: un database che non si apre si lascia com'è.
 */
fun apriDatabasePc(file: File): FonotecaDb = Room.databaseBuilder<FonotecaDb>(name = file.absolutePath)
    .setDriver(BundledSQLiteDriver())
    .setQueryCoroutineContext(Dispatchers.IO)
    .regoleFonoteca()
    .build()

internal actual suspend fun <R> FonotecaDb.inTransazione(blocco: suspend () -> R): R =
    useWriterConnection { it.immediateTransaction { blocco() } }
