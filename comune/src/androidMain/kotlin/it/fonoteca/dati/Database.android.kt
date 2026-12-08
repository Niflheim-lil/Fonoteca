package it.fonoteca.dati

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction

@Volatile private var istanza: FonotecaDb? = null

/**
 * Il database del telefono, uno solo per processo: lo stesso builder di prima del modulo comune (fonoteca.db,
 * applicationContext), con le sole regole comuni a telefono e PC (migrazioni e inneschi, [regoleFonoteca]). Niente
 * driver incluso né contesto delle query: resta lo SQLite di sistema.
 */
fun FonotecaDb.Companion.di(context: Context): FonotecaDb = istanza ?: synchronized(FonotecaDb) {
    istanza ?: Room.databaseBuilder(context.applicationContext, FonotecaDb::class.java, "fonoteca.db")
        .regoleFonoteca()
        .build().also { istanza = it }
}

internal actual suspend fun <R> FonotecaDb.inTransazione(blocco: suspend () -> R): R = withTransaction(blocco)
