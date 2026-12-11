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
    /** Aggiunge solo i brani che non ci sono ancora: chi c'era mantiene data di aggiunta e volume misurato. */
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun inserisciSeMancano(brani: List<BranoEntita>)
    @Query("UPDATE brani SET loudnessDb = :db WHERE chiave = :chiave") suspend fun impostaLoudness(chiave: String, db: Double)
}

@Dao
interface CatalogoDao {
    @Query("SELECT MAX(fnt) FROM catalogo") suspend fun ultimoFnt(): Int?
    @Query("SELECT * FROM catalogo WHERE chiaveBrano = :chiave") suspend fun voceDi(chiave: String): VoceCatalogo?
    @Query("SELECT * FROM catalogo WHERE chiaveBrano = :chiave") fun voceFlusso(chiave: String): Flow<VoceCatalogo?>
    /** Brani archiviati ma non ancora scaricati (il lavoro di archiviazione li prende in ordine di numero). */
    @Query("SELECT * FROM catalogo WHERE file IS NULL AND rimossoIl IS NULL ORDER BY fnt") suspend fun daScaricare(): List<VoceCatalogo>
    @Query("SELECT COUNT(*) FROM catalogo WHERE file IS NULL AND rimossoIl IS NULL") fun quantiInAttesa(): Flow<Int>
    @Query("SELECT COUNT(*) FROM catalogo WHERE file IS NOT NULL AND rimossoIl IS NULL") fun quantiScaricati(): Flow<Int>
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
    /** Le voci attive di un album o di una playlist (al massimo qualche centinaio di brani), per l'avanzamento. */
    @Query("SELECT * FROM catalogo WHERE chiaveBrano IN (:chiavi) AND rimossoIl IS NULL") fun vociAttive(chiavi: List<String>): Flow<List<VoceCatalogo>>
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
    @Query("SELECT copertina FROM playlist WHERE id = :id") suspend fun copertina(id: Long): String?
    /** L'immagine scelta a mano (indirizzo file:) o, con null, di nuovo la copertina del primo brano. */
    @Query("UPDATE playlist SET copertina = :copertina, modificataIl = :adesso WHERE id = :id") suspend fun cambiaCopertina(id: Long, copertina: String?, adesso: Long)
    /**
     * L'immagine originale di una playlist importata (Spotify, SoundCloud), a ogni importazione o aggiornamento: mai
     * sopra un'immagine scelta a mano, e senza toccare modificataIl (la playlist non salta in cima alla Libreria).
     */
    @Query("UPDATE playlist SET copertina = :url WHERE id = :id AND (copertina IS NULL OR copertina NOT LIKE 'file:%')")
    suspend fun immagineOriginale(id: Long, url: String)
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

    @Query("DELETE FROM voci_playlist WHERE playlistId = :id AND posizione = :posizione") suspend fun togliVoce(id: Long, posizione: Int)
    @Query("UPDATE voci_playlist SET posizione = :a WHERE playlistId = :id AND posizione = :da") suspend fun spostaVoce(id: Long, da: Int, a: Int)

    /**
     * Riordina e Togli dalla playlist (fase 5, 2.2): lo stesso risultato di [impostaBrani], ma le voci che restano
     * si spostano invece di essere tolte e rimesse. Così il database segna solo i brani davvero tolti e l'ordine
     * nuovo: un riordino fatto qui non fa tornare un brano tolto nel frattempo sull'altro dispositivo.
     */
    @Transaction
    suspend fun riordina(id: Long, chiavi: List<String>, adesso: Long) {
        val libere = HashMap<String, ArrayDeque<Int>>()
        for (v in voci(id)) libere.getOrPut(v.chiaveBrano) { ArrayDeque() }.addLast(v.posizione)
        val spostate = ArrayList<Pair<Int, Int>>()
        val nuove = ArrayList<VocePlaylist>()
        chiavi.forEachIndexed { i, k ->
            val da = libere[k]?.removeFirstOrNull()
            if (da == null) nuove += VocePlaylist(id, i, k) else if (da != i) spostate += da to i
        }
        libere.values.flatten().forEach { togliVoce(id, it) }
        // Prima tutte su posizioni negative, poi al posto giusto: due voci non hanno mai la stessa posizione.
        spostate.forEach { (da, _) -> spostaVoce(id, da, -1 - da) }
        spostate.forEach { (da, a) -> spostaVoce(id, -1 - da, a) }
        inserisciVoci(nuove)
        tocca(id, adesso)
    }
    @Query("SELECT id FROM playlist WHERE idEsterno = :idEsterno LIMIT 1") suspend fun perIdEsterno(idEsterno: String): Long?
    /** Come [perIdEsterno], ma aggiornato: la pagina di una playlist di altri sa se è già nella Libreria. */
    @Query("SELECT id FROM playlist WHERE idEsterno = :idEsterno LIMIT 1") fun osservaPerIdEsterno(idEsterno: String): Flow<Long?>

    /**
     * Una playlist seguita con i suoi brani in un colpo solo, se non ce n'è già una con lo stesso idEsterno (allora
     * resta quella e se ne restituisce l'id): due salvataggi della stessa playlist non fanno un doppione.
     */
    @Transaction
    suspend fun salvaSeguita(playlist: PlaylistEntita, chiavi: List<String>): Long {
        playlist.idEsterno?.let { perIdEsterno(it) }?.let { return it }
        val id = crea(playlist)
        inserisciVoci(chiavi.mapIndexed { i, k -> VocePlaylist(id, i, k) })
        return id
    }
    /** Scollegando SoundCloud: via le playlist arrivate da lì (le voci si cancellano con loro). */
    @Query("DELETE FROM playlist WHERE idEsterno LIKE 'sc:%'") suspend fun eliminaDaSoundCloud()
    /** Le playlist importate da un link di Spotify ("spotify:playlist:<id>"...), non quelle dello zip ("spotify:zip:<nome>"). */
    @Query("SELECT * FROM playlist WHERE idEsterno LIKE 'spotify:%' AND idEsterno NOT LIKE 'spotify:zip:%'") suspend fun daLinkSpotify(): List<PlaylistEntita>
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

/** v3: cronologia degli ascolti e classifiche (compito 8b, serve alla Home). */
@Dao
interface AscoltiDao {
    @Insert suspend fun registra(a: Ascolto)
    @Insert suspend fun registraTutti(a: List<Ascolto>)
    @Query("SELECT COUNT(*) FROM ascolti") suspend fun quanti(): Int

    /** Brani più ascoltati da [da] in poi (saltati esclusi). */
    @Query("""
        SELECT b.chiave, b.titolo, b.artisti, b.album, b.albumId, b.durataSecondi, b.copertina, b.fonte, b.idFonte,
               COUNT(*) AS volte, MAX(a.inizio) AS ultimo
        FROM ascolti a JOIN brani b ON b.chiave = a.chiaveBrano
        WHERE a.saltato = 0 AND a.inizio >= :da
        GROUP BY a.chiaveBrano ORDER BY volte DESC, ultimo DESC LIMIT :limite
    """)
    suspend fun piuAscoltati(da: Long, limite: Int): List<BranoAscoltato>

    @Query("""
        SELECT b.artistaPrincipale AS nome, COUNT(*) AS volte, SUM(a.secondi) AS secondi
        FROM ascolti a JOIN brani b ON b.chiave = a.chiaveBrano
        WHERE a.saltato = 0 AND a.inizio >= :da AND b.artistaPrincipale != ''
        GROUP BY b.artistaPrincipale ORDER BY volte DESC LIMIT :limite
    """)
    suspend fun artistiPiuAscoltati(da: Long, limite: Int): List<ArtistaAscoltato>

    /** Ascoltati di recente: ogni brano una volta, dal più recente. */
    @Query("""
        SELECT b.chiave, b.titolo, b.artisti, b.album, b.albumId, b.durataSecondi, b.copertina, b.fonte, b.idFonte,
               COUNT(*) AS volte, MAX(a.inizio) AS ultimo
        FROM ascolti a JOIN brani b ON b.chiave = a.chiaveBrano
        GROUP BY a.chiaveBrano ORDER BY ultimo DESC LIMIT :limite
    """)
    fun recenti(limite: Int): Flow<List<BranoAscoltato>>

    /** Chiavi di tutti i brani mai ascoltati (per le "Scoperte": solo brani nuovi). */
    @Query("SELECT DISTINCT chiaveBrano FROM ascolti") suspend fun maiAscoltatiEsclusi(): List<String>

    /** Brani amati tempo fa e non più ascoltati da [da] (per le "Riscoperte"). */
    @Query("""
        SELECT b.chiave, b.titolo, b.artisti, b.album, b.albumId, b.durataSecondi, b.copertina, b.fonte, b.idFonte,
               COUNT(*) AS volte, MAX(a.inizio) AS ultimo
        FROM ascolti a JOIN brani b ON b.chiave = a.chiaveBrano WHERE a.saltato = 0
        GROUP BY a.chiaveBrano HAVING ultimo < :da AND volte >= :minimo ORDER BY volte DESC LIMIT :limite
    """)
    suspend fun riscoperte(da: Long, minimo: Int, limite: Int): List<BranoAscoltato>
}

/** v3: preferiti di brani e album (cuore), album conosciuti. */
@Dao
interface PreferitiDao {
    @Upsert suspend fun salvaAlbum(a: AlbumEntita)
    @Query("SELECT * FROM album WHERE id = :id") suspend fun album(id: String): AlbumEntita?

    @Upsert suspend fun aggiungiBrano(p: PreferitoBrano)
    @Upsert suspend fun aggiungiBrani(p: List<PreferitoBrano>)
    @Upsert suspend fun aggiungiAlbumTutti(p: List<PreferitoAlbum>)
    @Query("DELETE FROM preferiti_brani WHERE chiaveBrano = :chiave") suspend fun togliBrano(chiave: String)
    @Query("SELECT EXISTS(SELECT 1 FROM preferiti_brani WHERE chiaveBrano = :chiave)") fun branoPreferito(chiave: String): Flow<Boolean>
    @Query("SELECT b.* FROM preferiti_brani p JOIN brani b ON b.chiave = p.chiaveBrano ORDER BY p.quando DESC")
    fun brani(): Flow<List<BranoEntita>>

    @Upsert suspend fun aggiungiAlbum(p: PreferitoAlbum)
    @Query("DELETE FROM preferiti_album WHERE albumId = :id") suspend fun togliAlbum(id: String)
    @Query("SELECT EXISTS(SELECT 1 FROM preferiti_album WHERE albumId = :id)") fun albumPreferito(id: String): Flow<Boolean>
    @Query("SELECT a.* FROM preferiti_album p JOIN album a ON a.id = p.albumId ORDER BY p.quando DESC")
    fun albumPreferiti(): Flow<List<AlbumEntita>>

    /** v6: artisti seguiti (Segui nella pagina dell'artista, filtro Artisti della Libreria). */
    @Upsert suspend fun segui(a: ArtistaSeguito)
    @Query("DELETE FROM artisti_seguiti WHERE id = :id") suspend fun smettiDiSeguire(id: String)
    @Query("SELECT EXISTS(SELECT 1 FROM artisti_seguiti WHERE id = :id)") fun artistaSeguito(id: String): Flow<Boolean>
    @Query("SELECT * FROM artisti_seguiti ORDER BY quando DESC") fun artistiSeguiti(): Flow<List<ArtistaSeguito>>

    /** v7: playlist e album fissati in cima alla Libreria ("Fissa in cima"), dalla prima fissata. */
    @Upsert suspend fun fissa(f: Fissata)
    @Query("DELETE FROM fissate WHERE chiave = :chiave") suspend fun togliFissata(chiave: String)
    @Query("SELECT * FROM fissate ORDER BY quando, chiave") fun fissate(): Flow<List<Fissata>>
    @Query("SELECT * FROM fissate ORDER BY quando, chiave") suspend fun fissateAdesso(): List<Fissata>
    /** Gli uid delle playlist e gli id degli album preferiti: gli elementi che si possono fissare (Libreria.fissa). */
    @Query("SELECT uid FROM playlist WHERE uid IS NOT NULL") suspend fun uidPlaylist(): List<String>
    @Query("SELECT albumId FROM preferiti_album") suspend fun idAlbumPreferiti(): List<String>
    @Query("SELECT uid FROM playlist WHERE id = :id") suspend fun uidDellaPlaylist(id: Long): String?

    /** v7: l'ordine personalizzato di un elenco (i brani preferiti), scritto dal trascinamento. */
    @Upsert suspend fun salvaOrdine(o: OrdinePersonale)
    @Query("DELETE FROM ordini_personali WHERE elenco = :elenco") suspend fun togliOrdine(elenco: String)
    @Query("SELECT * FROM ordini_personali WHERE elenco = :elenco") fun ordine(elenco: String): Flow<OrdinePersonale?>
    /** Quando ogni brano è diventato preferito: per l'ordine personalizzato (i cuori nuovi vanno in cima). */
    @Query("SELECT * FROM preferiti_brani") fun quandoPreferiti(): Flow<List<PreferitoBrano>>
}

/**
 * Una playlist con il numero di brani e la copertina del primo, per gli elenchi della Libreria. [uid]: il codice
 * dell'allineamento, che serve a fissarla in cima (v7).
 */
data class PlaylistRiassunto(
    val id: Long, val nome: String, val origine: String, val seguita: Boolean, val autore: String?,
    val modificataIl: Long, val brani: Int, val copertina: String?, val uid: String? = null,
)

@Dao
interface PlaylistVisteDao {
    @Query("""
        SELECT p.id, p.nome, p.origine, p.seguita, p.autore, p.modificataIl, p.uid,
               (SELECT COUNT(*) FROM voci_playlist v WHERE v.playlistId = p.id) AS brani,
               COALESCE(p.copertina, (SELECT b.copertina FROM voci_playlist v JOIN brani b ON b.chiave = v.chiaveBrano
                                      WHERE v.playlistId = p.id ORDER BY v.posizione LIMIT 1)) AS copertina
        FROM playlist p ORDER BY p.modificataIl DESC
    """)
    fun tutte(): Flow<List<PlaylistRiassunto>>

    @Query("SELECT b.* FROM voci_playlist v JOIN brani b ON b.chiave = v.chiaveBrano WHERE v.playlistId = :id ORDER BY v.posizione")
    fun brani(id: Long): Flow<List<BranoEntita>>

    @Query("SELECT * FROM playlist WHERE id = :id") fun playlist(id: Long): Flow<PlaylistEntita?>
    @Query("SELECT MAX(posizione) FROM voci_playlist WHERE playlistId = :id") suspend fun ultimaPosizione(id: Long): Int?
    @Insert suspend fun inserisciVoci(voci: List<VocePlaylist>)
    @Query("UPDATE playlist SET modificataIl = :adesso WHERE id = :id") suspend fun tocca(id: Long, adesso: Long)

    /** Aggiunge in fondo, senza doppioni (un brano già presente non si ripete). */
    @Transaction
    suspend fun aggiungiInFondo(id: Long, chiavi: List<String>, adesso: Long): Int {
        val presenti = presenti(id).toSet()
        val nuove = chiavi.distinct().filter { it !in presenti }
        var pos = (ultimaPosizione(id) ?: -1) + 1
        inserisciVoci(nuove.map { VocePlaylist(id, pos++, it) })
        tocca(id, adesso)
        return nuove.size
    }
    @Query("SELECT chiaveBrano FROM voci_playlist WHERE playlistId = :id") suspend fun presenti(id: Long): List<String>

    /** Le playlist che contengono il brano [chiave] (il + della barra del PC, 11/12). */
    @Query("SELECT DISTINCT playlistId FROM voci_playlist WHERE chiaveBrano = :chiave") fun conBrano(chiave: String): Flow<List<Long>>

    /** I brani della playlist [id] nel loro ordine. */
    @Query("SELECT chiaveBrano FROM voci_playlist WHERE playlistId = :id ORDER BY posizione") suspend fun inOrdine(id: Long): List<String>
}

@Dao
interface AbbinamentiDao {
    @Upsert suspend fun salvaTutti(a: List<AbbinamentoSpotify>)
    @Query("SELECT * FROM abbinamenti_spotify WHERE chiaveSpotify IN (:chiavi)") suspend fun di(chiavi: List<String>): List<AbbinamentoSpotify>
    @Query("SELECT chiaveSpotify FROM abbinamenti_spotify") suspend fun fatti(): List<String>
    @Query("SELECT * FROM abbinamenti_spotify WHERE esito = 'INCERTO' AND chiaveSpotify NOT LIKE 'album|%' ORDER BY titolo") fun incerti(): Flow<List<AbbinamentoSpotify>>
    @Query("SELECT * FROM abbinamenti_spotify WHERE esito = 'NESSUNO' AND chiaveSpotify NOT LIKE 'album|%' ORDER BY titolo") fun nonTrovati(): Flow<List<AbbinamentoSpotify>>
    @Query("UPDATE abbinamenti_spotify SET esito = :esito WHERE chiaveSpotify = :chiave") suspend fun cambiaEsito(chiave: String, esito: String)
    @Query("SELECT COUNT(*) FROM abbinamenti_spotify") suspend fun quanti(): Int
    @Query("DELETE FROM abbinamenti_spotify WHERE esito = 'NESSUNO'") suspend fun dimenticaNonTrovati()

    /*
     * Ricontrollo dei non trovati (patch 0.9, P2b). Ogni brano ricontrollato si risalva con l'ora del ricontrollo:
     * così, se il lavoro si interrompe, riprende dai brani con l'ora più vecchia, e l'esito si conta dal database.
     */
    /** I brani non trovati cercati l'ultima volta prima di [prima]: quelli ancora da ricontrollare. */
    @Query("SELECT * FROM abbinamenti_spotify WHERE esito = 'NESSUNO' AND quando < :prima AND chiaveSpotify NOT LIKE 'album|%' ORDER BY titolo")
    suspend fun nonTrovatiPrima(prima: Long): List<AbbinamentoSpotify>
    /** I brani (non gli album) cercati da [dal] in poi: quelli già ricontrollati. */
    @Query("SELECT * FROM abbinamenti_spotify WHERE quando >= :dal AND chiaveSpotify NOT LIKE 'album|%'")
    suspend fun cercatiDal(dal: Long): List<AbbinamentoSpotify>

    @Query("""
        SELECT a.chiaveSpotify, a.titolo, a.artisti, a.chiaveBrano, b.titolo AS titoloYt, b.artisti AS artistiYt, b.copertina
        FROM abbinamenti_spotify a JOIN brani b ON b.chiave = a.chiaveBrano
        WHERE a.esito = 'INCERTO' AND a.chiaveSpotify NOT LIKE 'album|%' ORDER BY a.titolo
    """)
    fun daControllare(): Flow<List<IncertoVista>>
    /** I brani trovati con certezza su SoundCloud ("sc:..."): nella pagina Importa si vedono a parte, per riconoscerli. */
    @Query("""
        SELECT a.chiaveSpotify, a.titolo, a.artisti, a.chiaveBrano, b.titolo AS titoloYt, b.artisti AS artistiYt, b.copertina
        FROM abbinamenti_spotify a JOIN brani b ON b.chiave = a.chiaveBrano
        WHERE a.esito = 'CERTO' AND a.chiaveBrano LIKE 'sc:%' ORDER BY a.titolo
    """)
    fun suSoundCloud(): Flow<List<IncertoVista>>
}

data class IncertoVista(
    val chiaveSpotify: String, val titolo: String, val artisti: String, val chiaveBrano: String,
    val titoloYt: String, val artistiYt: String, val copertina: String?,
)
