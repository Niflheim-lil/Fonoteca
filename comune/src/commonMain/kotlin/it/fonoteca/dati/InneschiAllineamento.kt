package it.fonoteca.dati

import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import it.fonoteca.Registro
import it.fonoteca.allineamento.GRUPPI_IMPOSTAZIONI
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.VocabolarioSql

// Migrazioni scritte a mano e inneschi dell'allineamento (schema 5, piano della fase 5, 2.1-2.4, con le correzioni
// delle prove Z0 c in fase5-strumenti/prove-Z0cd.md). Tutto l'SQL di questo file gira su SQLite 3.18.2 (Android 8.0):
// niente UPSERT, RETURNING, funzioni finestra, RENAME o DROP COLUMN, colonne generate, TRUE/FALSE, iif, NULLS LAST,
// FILTER, UPDATE FROM, sqlite_schema, STRICT, unixepoch, ->>, format, concat, funzioni JSON. Codici dei tipi, separatori e
// formato di chiavi e codici vengono tutti da VocabolarioAllineamento.kt (VocabolarioSql), gli stessi delle regole.

/**
 * Le migrazioni scritte a mano, in un solo elenco per il telefono e per il PC: le registra [regoleFonoteca], chiamata
 * da `FonotecaDb.di` (Database.android.kt) e da `apriDatabasePc` (Database.jvm.kt). Una migrazione dimenticata in uno
 * dei due vorrebbe dire un'app che non si apre più. Le automatiche 1 → 4 stanno nell'annotazione di [FonotecaDb].
 */
val MIGRAZIONI: List<Migration> = listOf(Migrazione4a5, Migrazione5a6, Migrazione6a7)

/**
 * Migrazioni e inneschi di Brotify sul costruttore del database: l'unica strada per aprire [FonotecaDb] con i dati
 * veri, sul telefono e sul PC.
 */
fun <T : RoomDatabase> RoomDatabase.Builder<T>.regoleFonoteca(): RoomDatabase.Builder<T> =
    addMigrations(*MIGRAZIONI.toTypedArray()).addCallback(InneschiAllApertura)

/**
 * Da 4 a 5 (fase 5, allineamento fra telefono e PC): colonna `uid` nelle playlist ("ext:" più idEsterno per le
 * importate e le seguite, "p:" più ora di creazione e numero per le altre), le quattro tabelle `allinea_*`, i segni degli elementi
 * che ci sono già (con le ore che il database conosce, numero 0) e solo alla fine gli inneschi. Room la esegue in una
 * sola transazione: o passa tutta o il database resta alla 4. Si scrive solo `migrate(SQLiteConnection)`, che Room chiama sia sul telefono
 * (SQLite di sistema) sia sul PC (SQLite incluso). Prima di tutto la copia del database com'era
 * ([CopiaPrimaDellaCinque], fetta Z10): se non riesce, la migrazione non parte.
 *
 * **Regola per le versioni dalla 6 in poi.** Niente migrazioni automatiche che ricostruiscono una tabella allineata
 * (`_new_x`, `DROP TABLE`, `RENAME`): sul PC il RENAME fallisce se un innesco nomina la tabella, e il DROP si porta via
 * i suoi inneschi. Ogni migrazione scritta a mano comincia togliendo tutti gli inneschi `allinea_*`
 * ([InneschiAllineamento.TOGLI_TUTTI]); li rimette [InneschiAllApertura] alla prima apertura.
 */
object Migrazione4a5 : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        CopiaPrimaDellaCinque.fai(connection)
        InneschiAllineamento.MIGRAZIONE_4_5.forEach(connection::execSQL)
    }
}

/**
 * Da 5 a 6 (11/12/2026, artisti seguiti per il filtro Artisti della Libreria): con la regola di [Migrazione4a5], prima
 * si tolgono tutti gli inneschi, poi la tabella nuova (vuota: nessun segno di prima da scrivere). Gli inneschi, anche
 * quelli della tabella nuova, li rimette [InneschiAllApertura] alla prima apertura.
 */
object Migrazione5a6 : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        (InneschiAllineamento.TOGLI_TUTTI + InneschiAllineamento.MIGRAZIONE_5_6).forEach(connection::execSQL)
    }
}

/**
 * Da 6 a 7 (11/12/2026, "Fissa in cima" e ordine personalizzato dei preferiti): come [Migrazione5a6], prima si tolgono
 * tutti gli inneschi, poi le due tabelle nuove (vuote). Gli inneschi li rimette [InneschiAllApertura].
 */
object Migrazione6a7 : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        (InneschiAllineamento.TOGLI_TUTTI + InneschiAllineamento.MIGRAZIONE_6_7).forEach(connection::execSQL)
    }
}

/**
 * A ogni apertura controlla che gli inneschi ci siano tutti e uguali a quelli di questa versione e che lo stato
 * dell'allineamento esista (database nuovo, inneschi tolti da una migrazione futura), e altrimenti li rifà. Le
 * scritture stanno dentro BEGIN IMMEDIATE: su Android, fuori da una transazione, un CREATE TRIGGER può finire su una
 * connessione di sola lettura (prove Z0 c). Se non riesce lo scrive nel registro e lascia il database com'è: la
 * libreria resta usabile, manca solo l'allineamento.
 */
internal object InneschiAllApertura : RoomDatabase.Callback() {
    override fun onOpen(connection: SQLiteConnection) {
        runCatching { InneschiAllineamento.controlla(connection) }
            .onFailure { Registro.w("Database", "Inneschi dell'allineamento non controllati", it) }
    }
}

/** L'SQL dell'allineamento: tabelle, segni di partenza e inneschi. */
object InneschiAllineamento {
    /** Millisecondi dal 1970 calcolati in SQL (unixepoch() e 'subsec' non ci sono su SQLite 3.18). */
    private const val ORA_MS = "CAST((julianday('now') - 2440587.5) * 86400000.0 AS INTEGER)"

    /** Gli inneschi tacciono mentre si scrivono le modifiche ricevute ([StatoAllineamento.applica]). */
    private const val ATTIVO = "(SELECT applica FROM allinea_stato WHERE id = 1) = 0"

    /**
     * Il codice delle playlist che non lo hanno: "ext:" più idEsterno per le importate e le seguite (se due hanno lo
     * stesso idEsterno, solo la più vecchia), altrimenti "p:" più ora di creazione e numero. Ora e numero li conserva
     * anche la copia di sicurezza, quindi la copia del telefono ripristinata sul PC prende gli stessi codici.
     */
    private val UID_DI_PRIMA = "UPDATE playlist SET uid = CASE WHEN idEsterno IS NOT NULL AND " +
        "id = (SELECT min(p2.id) FROM playlist p2 WHERE p2.idEsterno = playlist.idEsterno) " +
        "THEN ${VocabolarioSql.uidEsterno("idEsterno")} ELSE ${VocabolarioSql.uidAMano("creataIl", "id")} END WHERE uid IS NULL"

    /** Lo stesso codice per una playlist appena inserita, senza mai urtare un codice che c'è già. */
    private val UID_NUOVO = VocabolarioSql.uidEsterno("NEW.idEsterno").let { esterno ->
        val aMano = VocabolarioSql.uidAMano("NEW.creataIl", "NEW.id")
        "CASE WHEN NEW.idEsterno IS NOT NULL AND NOT EXISTS (SELECT 1 FROM playlist WHERE uid = $esterno) THEN $esterno " +
            "WHEN NOT EXISTS (SELECT 1 FROM playlist WHERE uid = $aMano) THEN $aMano " +
            "ELSE $aMano || ':' || lower(hex(randomblob(4))) END"
    }

    // Le CREATE delle tabelle sono quelle di schemas/5.json: la prova di migrazione le confronta con Room.
    private val TABELLE = listOf(
        "CREATE TABLE IF NOT EXISTS `allinea_righe` (`tipo` TEXT NOT NULL, `chiave` TEXT NOT NULL, `ora` INTEGER NOT NULL, " +
            "`dispositivo` TEXT NOT NULL, `cancellato` INTEGER NOT NULL, `numero` INTEGER NOT NULL, `valore` TEXT, " +
            "PRIMARY KEY(`tipo`, `chiave`))",
        "CREATE INDEX IF NOT EXISTS `index_allinea_righe_numero` ON `allinea_righe` (`numero`)",
        "CREATE TABLE IF NOT EXISTS `allinea_stato` (`id` INTEGER NOT NULL, `dispositivo` TEXT NOT NULL, " +
            "`orologio` INTEGER NOT NULL, `contatore` INTEGER NOT NULL, `inviato` INTEGER NOT NULL, `applica` INTEGER NOT NULL, " +
            "PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `allinea_dispositivi` (`id` TEXT NOT NULL, `nome` TEXT NOT NULL, `tipo` TEXT NOT NULL, " +
            "`abbinatoIl` INTEGER NOT NULL, `ricevutoFino` INTEGER NOT NULL, `ascoltiFino` INTEGER NOT NULL, " +
            "`primaUnioneIl` INTEGER, `ultimoAllineamento` INTEGER, `ultimoIndirizzo` TEXT, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `allinea_impostazioni` (`gruppo` TEXT NOT NULL, `valore` TEXT NOT NULL, PRIMARY KEY(`gruppo`))",
    )

    /** La riga dello stato con un codice a caso del dispositivo (16 cifre esadecimali). */
    private const val STATO = "INSERT OR IGNORE INTO allinea_stato (id, dispositivo, orologio, contatore, inviato, applica) " +
        "VALUES (1, lower(hex(randomblob(8))), 0, 0, 0, 0)"

    private fun segnoDiPrima(tipo: TipoElemento, chiave: String, ora: String, da: String) =
        "INSERT OR IGNORE INTO allinea_righe (tipo, chiave, ora, dispositivo, cancellato, numero, valore) " +
            "SELECT ${VocabolarioSql.tipo(tipo)}, $chiave, $ora, (SELECT dispositivo FROM allinea_stato WHERE id = 1), 0, 0, NULL FROM $da"

    /** I gruppi di impostazioni hanno un segno con l'ora zero: se nessuno li cambia valgono quelli del telefono. */
    private val SEGNI_IMPOSTAZIONI = GRUPPI_IMPOSTAZIONI.map {
        "INSERT OR IGNORE INTO allinea_righe (tipo, chiave, ora, dispositivo, cancellato, numero, valore) " +
            "SELECT ${VocabolarioSql.tipo(TipoElemento.IMPOSTAZIONI)}, '$it', 0, dispositivo, 0, 0, NULL FROM allinea_stato WHERE id = 1"
    }

    /** L'orologio mai indietro rispetto ai segni che ci sono (contratto della Z1). */
    private const val OROLOGIO_OLTRE_I_SEGNI = "UPDATE allinea_stato SET orologio = " +
        "max(orologio, ifnull((SELECT max(ora) FROM allinea_righe), 0)) WHERE id = 1"

    private val SEGNI_DI_PRIMA = listOf(
        segnoDiPrima(TipoElemento.PREFERITO_BRANO, "chiaveBrano", "quando", "preferiti_brani"),
        segnoDiPrima(TipoElemento.PREFERITO_ALBUM, "albumId", "quando", "preferiti_album"),
        segnoDiPrima(TipoElemento.PLAYLIST, "uid", "modificataIl", "playlist"),
        segnoDiPrima(TipoElemento.ORDINE_PLAYLIST, "uid", "modificataIl", "playlist"),
        segnoDiPrima(TipoElemento.VOCE_PLAYLIST, VocabolarioSql.chiaveVoce("p.uid", "v.chiaveBrano"), "p.modificataIl",
            "voci_playlist v JOIN playlist p ON p.id = v.playlistId WHERE p.seguita = 0"),
        segnoDiPrima(TipoElemento.ABBINAMENTO_SPOTIFY, "chiaveSpotify", "quando", "abbinamenti_spotify"),
    ) + SEGNI_IMPOSTAZIONI

    private const val DA_STATO = "FROM allinea_stato WHERE id = 1"

    /**
     * Le istruzioni che scrivono un segno: l'orologio ibrido avanza (il più grande fra l'ora di adesso e l'ultima più
     * uno) e il contatore anche; poi il segno che c'è già si aggiorna sul posto, e se non c'è si inserisce. Aggiornare
     * sul posto costa molto meno che cancellare e reinserire (l'indice della chiave non cambia: misurato nella Z2).
     * "Se non c'è" è `changes() = 0`: dentro un innesco changes() conta le righe dell'ultima istruzione dello stesso
     * innesco (l'UPDATE appena sopra, anche su SQLite 3.18), e risparmia una seconda ricerca della chiave.
     * Mai `INSERT OR REPLACE` dentro un innesco: SQLite userebbe la clausola dell'istruzione esterna (`INSERT OR ABORT`
     * di Room) e la scrittura dell'app fallirebbe sopra un segno che c'è già (prove Z0 c). [se]: una condizione in più
     * sulle tre istruzioni.
     */
    private fun segno(tipo: TipoElemento, chiave: String, cancellato: Boolean, valore: String = "NULL", se: String? = null): String {
        val e = se?.let { " AND ($it)" } ?: ""
        val c = if (cancellato) 1 else 0
        val t = VocabolarioSql.tipo(tipo)
        val questo = "tipo = $t AND chiave = $chiave"
        return "UPDATE allinea_stato SET orologio = max(orologio + 1, $ORA_MS), contatore = contatore + 1 WHERE id = 1$e; " +
            "UPDATE allinea_righe SET ora = (SELECT orologio $DA_STATO), numero = (SELECT contatore $DA_STATO), " +
            "dispositivo = (SELECT dispositivo $DA_STATO), cancellato = $c, valore = $valore WHERE $questo$e; " +
            "INSERT INTO allinea_righe (tipo, chiave, ora, dispositivo, cancellato, numero, valore) " +
            "SELECT $t, $chiave, orologio, dispositivo, $c, contatore, $valore $DA_STATO$e AND changes() = 0;"
    }

    private class Innesco(val nome: String, val testata: String, val corpo: String) {
        val sql = "CREATE TRIGGER $nome $testata BEGIN $corpo END"
    }

    /**
     * Insert, update e delete di una tabella con una chiave semplice (l'upsert di Room fa INSERT o UPDATE).
     * [conInserimento] false: le righe nuove non lasciano segno (gli ascolti, vedi [NOMI]).
     */
    private fun tre(tipo: TipoElemento, tabella: String, conInserimento: Boolean = true, chiave: (String) -> String) = listOfNotNull(
        Innesco("allinea_${tipo.codice}_ins", "AFTER INSERT ON $tabella WHEN $ATTIVO", segno(tipo, chiave("NEW"), false)).takeIf { conInserimento },
        Innesco("allinea_${tipo.codice}_upd", "AFTER UPDATE ON $tabella WHEN $ATTIVO",
            segno(tipo, chiave("OLD"), true, se = "${chiave("OLD")} IS NOT ${chiave("NEW")}") + " " +
                segno(tipo, chiave("NEW"), false)),
        Innesco("allinea_${tipo.codice}_del", "AFTER DELETE ON $tabella WHEN $ATTIVO", segno(tipo, chiave("OLD"), true)),
    )

    private fun uidDi(riga: String) = "(SELECT uid FROM playlist WHERE id = $riga.playlistId)"
    private fun chiaveVoce(riga: String) = VocabolarioSql.chiaveVoce(uidDi(riga), "$riga.chiaveBrano")
    /** Vero se la playlist della voce esiste, ha il codice e non è seguita (le seguite valgono come un blocco). */
    private fun voceSegnata(riga: String) = "(SELECT seguita = 0 AND uid IS NOT NULL FROM playlist WHERE id = $riga.playlistId)"
    /** Vero se nella playlist non resta un'altra copia dello stesso brano. */
    private fun ultimaCopia(riga: String) =
        "NOT EXISTS (SELECT 1 FROM voci_playlist WHERE playlistId = $riga.playlistId AND chiaveBrano = $riga.chiaveBrano)"

    /**
     * Vero se l'ordine della playlist va segnato: la playlist ha il codice e il suo segno d'ordine non è già uno nuovo
     * ancora da mandare (senza valore, numero oltre [StatoAllineamento.inviato]). Così una playlist da 2.000 brani
     * riscritta scrive l'ordine una volta e non 4.000: chi lo riceve lo legge comunque dalle voci di quel momento.
     */
    private fun ordineDaSegnare(riga: String) = "${uidDi(riga)} IS NOT NULL AND NOT EXISTS (SELECT 1 FROM allinea_righe " +
        "WHERE tipo = ${VocabolarioSql.tipo(TipoElemento.ORDINE_PLAYLIST)} AND chiave = ${uidDi(riga)} AND valore IS NULL " +
        "AND numero > (SELECT inviato $DA_STATO))"

    /** I dati di una playlist cancellata, come li legge [DatiPlaylist.daValore] (l'immagine scelta a mano senza percorso). */
    private val valorePlaylist = with(VocabolarioSql) {
        listOf("OLD.nome", "OLD.origine", "OLD.seguita", "ifnull(OLD.autore, $NULLO)", "ifnull(OLD.idEsterno, $NULLO)",
            "CASE WHEN substr(OLD.copertina, 1, 5) = '${DatiPlaylist.SCELTA_A_MANO}' THEN '${DatiPlaylist.SCELTA_A_MANO}' " +
                "ELSE ifnull(OLD.copertina, $NULLO) END", "OLD.creataIl").joinToString(" || $SEPARATORE || ")
    }

    private val COLONNE_PLAYLIST = listOf("nome", "origine", "seguita", "autore", "idEsterno", "copertina")

    /** Gli inneschi della versione 5: la migrazione da 4 a 5 crea solo questi (la tabella degli artisti non c'è ancora). */
    private val ELENCO_5: List<Innesco> =
        tre(TipoElemento.PREFERITO_BRANO, "preferiti_brani") { "$it.chiaveBrano" } +
        tre(TipoElemento.PREFERITO_ALBUM, "preferiti_album") { "$it.albumId" } +
        tre(TipoElemento.ASCOLTO, "ascolti", conInserimento = false) { VocabolarioSql.chiaveAscolto("$it.chiaveBrano", "$it.inizio") } +
        tre(TipoElemento.ABBINAMENTO_SPOTIFY, "abbinamenti_spotify") { "$it.chiaveSpotify" } +
        tre(TipoElemento.IMPOSTAZIONI, "allinea_impostazioni") { "$it.gruppo" } +
        listOf(
            // Il codice si scrive sempre, anche mentre si applicano le modifiche ricevute; il segno solo fuori da lì.
            Innesco("allinea_pl_ins", "AFTER INSERT ON playlist",
                "UPDATE playlist SET uid = $UID_NUOVO WHERE id = NEW.id AND uid IS NULL; " +
                    segno(TipoElemento.PLAYLIST, "(SELECT uid FROM playlist WHERE id = NEW.id)", false, se = ATTIVO)),
            // Solo le colonne allineate e solo se cambiano: tocca (modificataIl) e l'immagine originale rimessa uguale
            // a ogni importazione non lasciano segni.
            Innesco("allinea_pl_upd", "AFTER UPDATE OF ${COLONNE_PLAYLIST.joinToString()} ON playlist WHEN $ATTIVO " +
                "AND NEW.uid IS NOT NULL AND (${COLONNE_PLAYLIST.joinToString(" OR ") { "OLD.$it IS NOT NEW.$it" }})",
                segno(TipoElemento.PLAYLIST, "NEW.uid", false)),
            // La playlist cancellata lascia solo il suo segno, con i suoi dati (contratto di Segno della Z1): i segni dei
            // suoi brani e del suo ordine restano come sono, cosi' una rinomina fatta sull'altro dispositivo la fa tornare
            // con i brani. Le voci tolte dalla cascata non ne lasciano (la playlist non c'e' piu').
            Innesco("allinea_pl_del", "AFTER DELETE ON playlist WHEN $ATTIVO AND OLD.uid IS NOT NULL",
                segno(TipoElemento.PLAYLIST, "OLD.uid", true, valore = valorePlaylist)),
            // Prima della cancellazione l'ordine "da leggere dalle voci" (valore null) si fissa: dopo, le voci non ci sono
            // piu'. Non cambia numero ne' ora: il contenuto e' lo stesso di prima.
            Innesco("allinea_pl_fissa", "BEFORE DELETE ON playlist WHEN $ATTIVO AND OLD.uid IS NOT NULL",
                "UPDATE allinea_righe SET valore = ifnull((SELECT group_concat(chiaveBrano, ${VocabolarioSql.SEPARATORE}) FROM " +
                    "(SELECT chiaveBrano FROM voci_playlist WHERE playlistId = OLD.id ORDER BY posizione)), '') " +
                    "WHERE tipo = ${VocabolarioSql.tipo(TipoElemento.ORDINE_PLAYLIST)} AND chiave = OLD.uid AND valore IS NULL;"),
            // Brani delle playlist non seguite, uno per uno (risposta 1 di Claudio): tolto solo se non ne resta un'altra copia.
            Innesco("allinea_vp_ins", "AFTER INSERT ON voci_playlist WHEN $ATTIVO AND ${voceSegnata("NEW")}",
                segno(TipoElemento.VOCE_PLAYLIST, chiaveVoce("NEW"), false)),
            Innesco("allinea_vp_del", "AFTER DELETE ON voci_playlist WHEN $ATTIVO AND ${voceSegnata("OLD")} AND ${ultimaCopia("OLD")}",
                segno(TipoElemento.VOCE_PLAYLIST, chiaveVoce("OLD"), true)),
            Innesco("allinea_vp_upd", "AFTER UPDATE OF playlistId, chiaveBrano ON voci_playlist WHEN $ATTIVO " +
                "AND (OLD.playlistId IS NOT NEW.playlistId OR OLD.chiaveBrano IS NOT NEW.chiaveBrano)",
                segno(TipoElemento.VOCE_PLAYLIST, chiaveVoce("NEW"), false, se = voceSegnata("NEW")) + " " +
                    segno(TipoElemento.VOCE_PLAYLIST, chiaveVoce("OLD"), true, se = "${voceSegnata("OLD")} AND ${ultimaCopia("OLD")}")),
            // L'ordine di ogni playlist (per le seguite, i brani stessi): segnato senza copiarlo, vedi AllineamentoDao.fissaOrdini.
            Innesco("allinea_op_ins", "AFTER INSERT ON voci_playlist WHEN $ATTIVO AND ${ordineDaSegnare("NEW")}",
                segno(TipoElemento.ORDINE_PLAYLIST, uidDi("NEW"), false)),
            Innesco("allinea_op_del", "AFTER DELETE ON voci_playlist WHEN $ATTIVO AND ${ordineDaSegnare("OLD")}",
                segno(TipoElemento.ORDINE_PLAYLIST, uidDi("OLD"), false)),
            Innesco("allinea_op_upd", "AFTER UPDATE ON voci_playlist WHEN $ATTIVO",
                segno(TipoElemento.ORDINE_PLAYLIST, uidDi("NEW"), false, se = ordineDaSegnare("NEW")) + " " +
                    segno(TipoElemento.ORDINE_PLAYLIST, uidDi("OLD"), false,
                        se = "OLD.playlistId IS NOT NEW.playlistId AND ${ordineDaSegnare("OLD")}")),
        )

    /**
     * Dalla 6 anche gli artisti seguiti, dalla 7 le fissate in cima e gli ordini personalizzati: tutti con la riga
     * intera come valore (letta dalla tabella, come gli abbinamenti).
     */
    private val ELENCO: List<Innesco> = ELENCO_5 + tre(TipoElemento.ARTISTA_SEGUITO, "artisti_seguiti") { "$it.id" } +
        tre(TipoElemento.FISSATA, "fissate") { "$it.chiave" } +
        tre(TipoElemento.ORDINE_PERSONALE, "ordini_personali") { "$it.elenco" }

    /**
     * I nomi degli inneschi di questa versione. Gli ascolti nuovi non hanno innesco: si aggiungono e basta, e la loro
     * tabella fa da registro da sola (id AUTOINCREMENT, mai riusato: le novità sono gli ascolti con id oltre
     * [DispositivoAllineato.ascoltiFino]). Un segno per ogni ascolto nuovo costava quattro volte la cronologia di
     * CaricoTest (misura della Z2); le modifiche e le cancellazioni degli ascolti lasciano invece il loro segno.
     */
    val NOMI: List<String> = ELENCO.map { it.nome }

    /** Le CREATE TRIGGER, nell'ordine (per le prove e per [controlla]). */
    val INNESCHI: List<String> = ELENCO.map { it.sql }

    /** I nomi degli inneschi della versione 5 (quelli che crea la migrazione da 4 a 5). */
    val NOMI_5: List<String> = ELENCO_5.map { it.nome }

    /** Per le migrazioni future: toglie tutti gli inneschi dell'allineamento (li rimette [controlla] all'apertura). */
    val TOGLI_TUTTI: List<String> = NOMI.map { "DROP TRIGGER IF EXISTS $it" }

    internal val MIGRAZIONE_4_5: List<String> =
        listOf("ALTER TABLE `playlist` ADD COLUMN `uid` TEXT", UID_DI_PRIMA,
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_playlist_uid` ON `playlist` (`uid`)") +
            TABELLE + STATO + SEGNI_DI_PRIMA + OROLOGIO_OLTRE_I_SEGNI + ELENCO_5.map { it.sql }

    /** La CREATE della tabella degli artisti seguiti: quella di schemas/6.json (la prova di migrazione la confronta con Room). */
    internal val MIGRAZIONE_5_6: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `artisti_seguiti` (`id` TEXT NOT NULL, `nome` TEXT NOT NULL, `copertina` TEXT, " +
            "`quando` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    )

    /** Le CREATE delle tabelle della 7: quelle di schemas/7.json (la prova di migrazione le confronta con Room). */
    internal val MIGRAZIONE_6_7: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `fissate` (`chiave` TEXT NOT NULL, `quando` INTEGER NOT NULL, PRIMARY KEY(`chiave`))",
        "CREATE TABLE IF NOT EXISTS `ordini_personali` (`elenco` TEXT NOT NULL, `chiavi` TEXT NOT NULL, " +
            "`quando` INTEGER NOT NULL, PRIMARY KEY(`elenco`))",
    )

    private fun normale(sql: String) = sql.trim().replace(Regex("\\s+"), " ")

    /**
     * Rifà gli inneschi che mancano o che sono diversi da quelli di questa versione, toglie quelli che non esistono
     * più, crea la riga dello stato e i segni delle impostazioni se mancano. Restituisce quanti inneschi ha rifatto.
     * Se è già tutto a posto legge soltanto.
     */
    fun controlla(c: SQLiteConnection): Int {
        val presenti = HashMap<String, String>()
        c.prepare("SELECT name, sql FROM sqlite_master WHERE type = 'trigger' AND substr(name, 1, 8) = 'allinea_'").use { st ->
            while (st.step()) presenti[st.getText(0)] = normale(st.getText(1))
        }
        val conStato = c.prepare("SELECT count(*) FROM allinea_stato WHERE id = 1").use { it.step(); it.getLong(0) == 1L }
        val conImpostazioni = c.prepare("SELECT count(*) FROM allinea_righe WHERE tipo = ${VocabolarioSql.tipo(TipoElemento.IMPOSTAZIONI)}")
            .use { it.step(); it.getLong(0) >= GRUPPI_IMPOSTAZIONI.size }
        val daRifare = ELENCO.filter { presenti[it.nome] != normale(it.sql) }
        val vecchi = presenti.keys - NOMI.toSet()
        if (daRifare.isEmpty() && vecchi.isEmpty() && conStato && conImpostazioni) return 0
        c.execSQL("BEGIN IMMEDIATE TRANSACTION")
        try {
            (vecchi + daRifare.map { it.nome }).forEach { c.execSQL("DROP TRIGGER IF EXISTS $it") }
            c.execSQL(STATO)
            SEGNI_IMPOSTAZIONI.forEach(c::execSQL)
            c.execSQL(OROLOGIO_OLTRE_I_SEGNI)
            daRifare.forEach { c.execSQL(it.sql) }
            c.execSQL("END TRANSACTION")
        } catch (e: Throwable) {
            runCatching { c.execSQL("ROLLBACK TRANSACTION") }
            throw e
        }
        return daRifare.size
    }
}
