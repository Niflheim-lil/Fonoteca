package it.fonoteca.dati

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BraniDao {
    @Upsert suspend fun salva(brano: BranoEntita)
    @Upsert suspend fun salvaTutti(brani: List<BranoEntita>)
    @Query("SELECT * FROM brani WHERE chiave = :chiave") suspend fun trova(chiave: String): BranoEntita?
}

@Dao
interface CatalogoDao {
    @Query("SELECT MAX(fnt) FROM catalogo") suspend fun ultimoFnt(): Int?
    @Query("SELECT * FROM catalogo WHERE chiaveBrano = :chiave") suspend fun voceDi(chiave: String): VoceCatalogo?
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun inserisci(voce: VoceCatalogo)
    @Query("UPDATE catalogo SET file = :file, byte = :byte, formato = :formato WHERE fnt = :fnt")
    suspend fun registraFile(fnt: Int, file: String, byte: Long, formato: String)
    @Query("UPDATE catalogo SET rimossoIl = :quando, file = NULL, byte = 0 WHERE fnt = :fnt")
    suspend fun segnaRimosso(fnt: Int, quando: Long)

    /**
     * Archivia un brano e restituisce il suo numero FNT. Se era già archiviato restituisce il numero di allora
     * (anche se era stato rimosso: lo riattiva). In transazione: due archiviazioni contemporanee non prendono
     * mai lo stesso numero.
     */
    @Transaction
    suspend fun archivia(chiaveBrano: String, adesso: Long): Int {
        voceDi(chiaveBrano)?.let { esistente ->
            if (esistente.rimossoIl != null) riattiva(esistente.fnt)
            return esistente.fnt
        }
        val fnt = (ultimoFnt() ?: 0) + 1
        inserisci(VoceCatalogo(fnt = fnt, chiaveBrano = chiaveBrano, archiviatoIl = adesso))
        return fnt
    }
    @Query("UPDATE catalogo SET rimossoIl = NULL WHERE fnt = :fnt") suspend fun riattiva(fnt: Int)

    @Query("SELECT * FROM catalogo WHERE chiaveBrano IN (:chiavi)") suspend fun vociDi(chiavi: List<String>): List<VoceCatalogo>
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun inserisciTutte(voci: List<VoceCatalogo>)
    @Query("UPDATE catalogo SET rimossoIl = NULL WHERE fnt IN (:numeri)") suspend fun riattivaTutti(numeri: List<Int>)

    /**
     * Archivia molti brani in una sola transazione (album, playlist, import): stesse regole di [archivia],
     * ma con poche istruzioni in tutto (le liste si spezzano a 900 per il limite di SQLite sui parametri).
     */
    @Transaction
    suspend fun archiviaTutti(chiavi: List<String>, adesso: Long): List<Int> {
        val esistenti = chiavi.distinct().chunked(900).flatMap { vociDi(it) }.associateBy { it.chiaveBrano }
        esistenti.values.filter { it.rimossoIl != null }.map { it.fnt }.chunked(900).forEach { riattivaTutti(it) }
        var prossimo = (ultimoFnt() ?: 0) + 1
        val assegnati = HashMap<String, Int>()
        val nuove = ArrayList<VoceCatalogo>()
        for (k in chiavi) {
            if (k in esistenti || k in assegnati) continue
            assegnati[k] = prossimo
            nuove += VoceCatalogo(fnt = prossimo++, chiaveBrano = k, archiviatoIl = adesso)
        }
        inserisciTutte(nuove)
        return chiavi.map { esistenti[it]?.fnt ?: assegnati.getValue(it) }
    }

    @Query("""
        SELECT c.fnt, c.archiviatoIl, c.file, c.byte, b.chiave, b.titolo, b.artisti, b.album, b.genere, b.durataSecondi, b.copertina
        FROM catalogo c JOIN brani b ON b.chiave = c.chiaveBrano
        WHERE c.rimossoIl IS NULL ORDER BY c.fnt DESC
    """)
    fun archiviati(): Flow<List<BranoArchiviato>>

    @Query("SELECT COALESCE(SUM(byte), 0) FROM catalogo WHERE rimossoIl IS NULL") fun byteOccupati(): Flow<Long>

    // ---- Viste della Fonoteca (provate con 2000 brani nel test di carico) ----

    @Query("""
        SELECT c.fnt, c.archiviatoIl, c.file, c.byte, b.chiave, b.titolo, b.artisti, b.album, b.genere, b.durataSecondi, b.copertina
        FROM catalogo c JOIN brani b ON b.chiave = c.chiaveBrano
        WHERE c.rimossoIl IS NULL ORDER BY b.titolo COLLATE NOCASE, c.fnt
    """)
    suspend fun perTitolo(): List<BranoArchiviato>

    @Query("""
        SELECT c.fnt, c.archiviatoIl, c.file, c.byte, b.chiave, b.titolo, b.artisti, b.album, b.genere, b.durataSecondi, b.copertina
        FROM catalogo c JOIN brani b ON b.chiave = c.chiaveBrano
        WHERE c.rimossoIl IS NULL ORDER BY b.artistaPrincipale COLLATE NOCASE, b.album COLLATE NOCASE, c.fnt
    """)
    suspend fun perArtista(): List<BranoArchiviato>

    @Query("""
        SELECT c.fnt, c.archiviatoIl, c.file, c.byte, b.chiave, b.titolo, b.artisti, b.album, b.genere, b.durataSecondi, b.copertina
        FROM catalogo c JOIN brani b ON b.chiave = c.chiaveBrano
        WHERE c.rimossoIl IS NULL ORDER BY b.aggiuntoIl DESC
    """)
    suspend fun perDataAggiunta(): List<BranoArchiviato>

    /** Ricerca nella libreria locale: titolo, artisti o album che contengono il testo (senza badare alle maiuscole). */
    @Query("""
        SELECT c.fnt, c.archiviatoIl, c.file, c.byte, b.chiave, b.titolo, b.artisti, b.album, b.genere, b.durataSecondi, b.copertina
        FROM catalogo c JOIN brani b ON b.chiave = c.chiaveBrano
        WHERE c.rimossoIl IS NULL AND (b.titolo LIKE '%' || :testo || '%' OR b.artisti LIKE '%' || :testo || '%' OR b.album LIKE '%' || :testo || '%')
        ORDER BY b.titolo COLLATE NOCASE LIMIT 200
    """)
    suspend fun cercaInLibreria(testo: String): List<BranoArchiviato>

    @Query("""
        SELECT b.artistaPrincipale AS nome, NULL AS sottotitolo, COUNT(*) AS brani, COALESCE(SUM(b.durataSecondi), 0) AS secondi
        FROM catalogo c JOIN brani b ON b.chiave = c.chiaveBrano WHERE c.rimossoIl IS NULL
        GROUP BY b.artistaPrincipale ORDER BY b.artistaPrincipale COLLATE NOCASE
    """)
    suspend fun artisti(): List<Gruppo>

    @Query("""
        SELECT COALESCE(b.album, 'Senza album') AS nome, b.artistaPrincipale AS sottotitolo, COUNT(*) AS brani, COALESCE(SUM(b.durataSecondi), 0) AS secondi
        FROM catalogo c JOIN brani b ON b.chiave = c.chiaveBrano WHERE c.rimossoIl IS NULL
        GROUP BY b.album, b.artistaPrincipale ORDER BY b.album COLLATE NOCASE
    """)
    suspend fun album(): List<Gruppo>
}

@Dao
interface PlaylistDao {
    @Insert suspend fun crea(playlist: PlaylistEntita): Long
    @Query("SELECT * FROM playlist ORDER BY modificataIl DESC") fun tutte(): Flow<List<PlaylistEntita>>
    @Query("UPDATE playlist SET nome = :nome, modificataIl = :adesso WHERE id = :id") suspend fun rinomina(id: Long, nome: String, adesso: Long)
    @Query("DELETE FROM playlist WHERE id = :id") suspend fun elimina(id: Long)
    @Query("SELECT * FROM voci_playlist WHERE playlistId = :id ORDER BY posizione") suspend fun voci(id: Long): List<VocePlaylist>
    @Query("DELETE FROM voci_playlist WHERE playlistId = :id") suspend fun svuota(id: Long)
    @Insert suspend fun inserisciVoci(voci: List<VocePlaylist>)

    /** Sostituisce i brani della playlist con [chiavi], nell'ordine dato (serve anche per riordinare). */
    @Transaction
    suspend fun impostaBrani(id: Long, chiavi: List<String>, adesso: Long) {
        svuota(id)
        inserisciVoci(chiavi.mapIndexed { i, k -> VocePlaylist(id, i, k) })
        tocca(id, adesso)
    }
    @Query("UPDATE playlist SET modificataIl = :adesso WHERE id = :id") suspend fun tocca(id: Long, adesso: Long)
}

@Dao
interface CodaDao {
    @Query("SELECT * FROM coda ORDER BY posizione") suspend fun voci(): List<VoceCoda>
    @Query("DELETE FROM coda") suspend fun svuota()
    @Insert suspend fun inserisci(voci: List<VoceCoda>)

    @Transaction
    suspend fun sostituisci(chiavi: List<String>) {
        svuota()
        inserisci(chiavi.mapIndexed { i, k -> VoceCoda(i, k) })
    }
}
