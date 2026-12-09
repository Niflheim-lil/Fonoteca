package it.fonoteca.dati

import androidx.sqlite.SQLiteConnection
import it.fonoteca.Registro
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * La rete di sicurezza della migrazione da 4 a 5 (fase 5, fetta Z10): prima di toccare la libreria, una copia del
 * database com'era, accanto all'originale (sul telefono in databases/, sul PC nella cartella dei dati), che resta lì.
 *
 * La chiama [Migrazione4a5] per prima cosa, dentro la transazione esclusiva della migrazione e prima di ogni
 * scrittura: nessun altro può scrivere, quindi il file .db e il suo -wal sono una fotografia coerente dell'ultima
 * versione salvata. Per questo la copia sono due file, `fonoteca-prima-della-5.db` e (se c'era il -wal)
 * `fonoteca-prima-della-5.db-wal`, da tenere insieme. Niente VACUUM INTO (non c'è nello SQLite di Android 8) e niente
 * checkpoint (non si può dentro una transazione). Il -shm non si copia: è un indice che SQLite rifà da solo alla prima
 * apertura, e su Windows i suoi byte di blocco non si possono leggere.
 *
 * Se la copia non riesce, l'eccezione ferma la migrazione: la transazione torna indietro, il database resta alla 4 e
 * l'apertura fallisce come gli altri errori di apertura. Se la copia c'è già non si tocca. Solo per la libreria vera
 * ([DATABASE]) e solo quando il database sul disco è alla 4: i database delle prove (migrazione5.db...) e quelli che
 * arrivano da versioni più vecchie (le automatiche 1 → 4 hanno già scritto nella stessa transazione) non la fanno.
 */
internal object CopiaPrimaDellaCinque {
    /** Il database della libreria, lo stesso nome sul telefono e sul PC. */
    const val DATABASE = "fonoteca.db"
    const val NOME = "fonoteca-prima-della-5.db"

    fun fai(connection: SQLiteConnection) {
        if (connection.prepare("PRAGMA user_version").use { it.step(); it.getLong(0) } != 4L) return
        val sorgente = percorso(connection)?.let(::File)?.takeIf { it.name == DATABASE } ?: return
        val cartella = sorgente.absoluteFile.parentFile ?: return
        val copia = File(cartella, NOME)
        if (copia.exists()) {
            Registro.i("Database", "$NOME c'è già: resta com'è")
            return
        }
        val copiaWal = File(cartella, "$NOME-wal")
        val provvisoria = File(cartella, "$NOME.parziale")
        // Resti di un tentativo interrotto: senza il .db non valgono, e un -wal estraneo rovinerebbe la copia.
        for (resto in listOf(copiaWal, File(cartella, "$NOME-shm"), provvisoria)) {
            if (resto.exists() && !resto.delete()) throw IOException("Non riesco a togliere ${resto.name}: copia prima della 5 non fatta")
        }
        try {
            val wal = File(cartella, "${sorgente.name}-wal")
            if (wal.isFile && wal.length() > 0) copiaFile(wal, copiaWal)
            copiaFile(sorgente, provvisoria)
            if (!provvisoria.renameTo(copia)) throw IOException("Non riesco a rinominare ${provvisoria.name} in $NOME")
        } catch (e: Throwable) {
            copiaWal.delete()
            provvisoria.delete()
            throw e
        }
        Registro.i("Database", "Copia prima della migrazione alla 5: $NOME (${copia.length()} byte, -wal ${copiaWal.length()} byte)")
    }

    /** Il file del database principale della connessione; null per un database in memoria. */
    private fun percorso(connection: SQLiteConnection): String? = connection.prepare("PRAGMA database_list").use { st ->
        var file: String? = null
        while (st.step()) if (st.getText(1) == "main") file = st.getText(2)
        file?.takeIf { it.isNotEmpty() }
    }

    /** Copia e scrive sul disco prima di tornare: la migrazione parte solo con la copia al sicuro. */
    private fun copiaFile(da: File, a: File) {
        da.inputStream().use { dentro ->
            FileOutputStream(a).use { fuori ->
                dentro.copyTo(fuori)
                fuori.fd.sync()
            }
        }
    }
}
