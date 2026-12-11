package it.fonoteca.dati

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Database di Fonoteca. Regola: a ogni cambio di schema si alza [version] e si scrive una migrazione;
 * mai cancellare e ricreare, perché dentro ci sono la libreria e le playlist di chi usa l'app.
 *
 * Dalla 5 le tabelle allineate fra telefono e PC hanno gli inneschi `allinea_*` (InneschiAllineamento.kt): dalla 6
 * in poi niente migrazioni automatiche che ricostruiscono quelle tabelle, e ogni migrazione scritta a mano comincia
 * togliendo gli inneschi (la regola completa è nel commento di [Migrazione4a5]). Le migrazioni scritte a mano stanno
 * in [MIGRAZIONI] e si registrano solo con [regoleFonoteca].
 */
@Database(
    entities = [BranoEntita::class, VoceCatalogo::class, PlaylistEntita::class, VocePlaylist::class, VoceCoda::class,
        Ascolto::class, PreferitoBrano::class, AlbumEntita::class, PreferitoAlbum::class, AbbinamentoSpotify::class,
        ArtistaSeguito::class, Fissata::class, OrdinePersonale::class,
        RigaAllineamento::class, StatoAllineamento::class, DispositivoAllineato::class, ImpostazioniAllineate::class],
    version = 7,
    exportSchema = true,
    // 1 → 2 (25/11/2026): solo indici su titolo e data di aggiunta, per le viste con migliaia di brani.
    // 2 → 3 (26/11/2026): cronologia, preferiti di brani e album, album, playlist seguite (colonne con valore predefinito).
    // 3 → 4 (26/11/2026): abbinamenti dell'importazione da Spotify (tabella nuova).
    // 4 → 5 (08/12/2026): allineamento fra telefono e PC, scritta a mano (Migrazione4a5).
    // 5 → 6 (11/12/2026): artisti seguiti (tabella nuova, allineata), scritta a mano (Migrazione5a6).
    // 6 → 7 (11/12/2026): fissate in cima e ordini personalizzati (due tabelle nuove, allineate), a mano (Migrazione6a7).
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
    abstract fun copia(): CopiaDao
    abstract fun allineamento(): AllineamentoDao

    /** Vuoto: le aperture stanno nelle piattaforme, `FonotecaDb.di(context)` su Android e `apriDatabasePc(file)` sul PC. */
    companion object
}

/**
 * Esegue [blocco] in una transazione di scrittura: o passa tutto o non cambia niente (copia di sicurezza). Su Android
 * è withTransaction come prima del modulo comune; sul PC una transazione immediata sulla connessione di scrittura.
 */
internal expect suspend fun <R> FonotecaDb.inTransazione(blocco: suspend () -> R): R
