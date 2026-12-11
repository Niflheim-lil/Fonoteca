package it.fonoteca.dati

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import it.fonoteca.allineamento.SEPARATORE_ALLINEAMENTO
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.impronta
import it.fonoteca.allineamento.vista
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * La migrazione da 4 a 5 (fase 5, fetta Z2) con il MigrationTestHelper del PC sugli schemi esportati, da 1 a 5, il
 * database vero dell'emulatore migrato con gli stessi numeri, e i due costruttori con le stesse regole.
 */
class MigrazioneCinqueTest {
    private val cartella: File = Files.createTempDirectory("migrazione5").toFile()
    private val file = File(cartella, "migrazione.db")

    @get:Rule val aiuto = MigrationTestHelper(
        schemaDirectoryPath = Paths.get(System.getProperty("brotify.schemi") ?: "schemas"),
        databasePath = file.toPath(),
        driver = BundledSQLiteDriver(),
        databaseClass = FonotecaDb::class,
    )

    @After fun pulisci() { cartella.deleteRecursively() }

    private fun SQLiteConnection.numero(sql: String): Long = prepare(sql).use { it.step(); it.getLong(0) }
    private fun SQLiteConnection.testi(sql: String): List<String> = prepare(sql).use { st ->
        buildList { while (st.step()) add(if (st.isNull(0)) "NULL" else st.getText(0)) }
    }
    private fun SQLiteConnection.conteggi(): Map<String, Long> =
        testi("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'allinea_%' ORDER BY name")
            .associateWith { numero("SELECT count(*) FROM `$it`") }

    /** Un database 4 con qualcosa in ogni tabella, come quello di chi aggiorna dalla 0.9.0. */
    private fun SQLiteConnection.riempi4() {
        listOf(
            "INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:a','YOUTUBE_MUSIC','a','Città','Mina','Mina',1)",
            "INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:b','YOUTUBE_MUSIC','b','Sera','Mina','Mina',2)",
            "INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('sc:c','SOUNDCLOUD','c','Notte','Lei','Lei',3)",
            "INSERT INTO catalogo (fnt, chiaveBrano, archiviatoIl, byte) VALUES (1, 'yt:a', 1, 0)",
            "INSERT INTO playlist (id, nome, origine, creataIl, modificataIl) VALUES (7, 'Mia', 'fonoteca', 500, 600)",
            "INSERT INTO playlist (id, nome, origine, creataIl, modificataIl, seguita, idEsterno) VALUES (8, 'Seguita', 'soundcloud', 510, 610, 1, 'sc:pl:1')",
            // Due playlist con lo stesso idEsterno (non dovrebbe succedere): la seconda non può prendere lo stesso codice.
            "INSERT INTO playlist (id, nome, origine, creataIl, modificataIl, seguita, idEsterno) VALUES (9, 'Doppia', 'soundcloud', 520, 620, 1, 'sc:pl:1')",
            "INSERT INTO playlist (id, nome, origine, creataIl, modificataIl, idEsterno) VALUES (10, 'Zip', 'spotify', 530, 630, 'spotify:zip:Corsa')",
            "INSERT INTO voci_playlist VALUES (7, 0, 'yt:a')",
            "INSERT INTO voci_playlist VALUES (7, 1, 'yt:b')",
            "INSERT INTO voci_playlist VALUES (8, 0, 'sc:c')",
            "INSERT INTO voci_playlist VALUES (10, 0, 'yt:b')",
            "INSERT INTO coda VALUES (0, 'yt:b')",
            "INSERT INTO ascolti (chiaveBrano, inizio, secondi, saltato) VALUES ('yt:a', 700, 120, 0)",
            "INSERT INTO ascolti (chiaveBrano, inizio, secondi, saltato) VALUES ('yt:b', 800, 10, 1)",
            "INSERT INTO preferiti_brani VALUES ('yt:a', 900)",
            "INSERT INTO album VALUES ('MPREb_x', 'FLOP', 'Salmo', NULL, '2021', 'Album', NULL)",
            "INSERT INTO preferiti_album VALUES ('MPREb_x', 950)",
            "INSERT INTO abbinamenti_spotify VALUES ('spotify:track:1', 'Città', 'Mina', 'yt:a', 'CERTO', 1.0, 990)",
        ).forEach(::execSQL)
    }

    @Test fun da4a5ConservaIDatiEScriveCodiciSegniEInneschi() {
        val prima = aiuto.createDatabase(4).run { riempi4(); val c = conteggi(); close(); c }
        val v5 = aiuto.runMigrationsAndValidate(5, MIGRAZIONI)
        assertEquals("in ogni tabella gli stessi numeri", prima, v5.conteggi())
        assertEquals(listOf("p:500:7", "ext:sc:pl:1", "p:520:9", "ext:spotify:zip:Corsa"), v5.testi("SELECT uid FROM playlist ORDER BY id"))
        assertEquals("Città", v5.testi("SELECT titolo FROM brani WHERE chiave = 'yt:a'").single())
        // I segni degli elementi di prima: numero 0, ora quella che il database conosce, voci solo delle non seguite.
        // Gli ascolti no: la tabella ascolti è già il loro registro.
        val s = SEPARATORE_ALLINEAMENTO
        assertEquals(listOf(
            "im aspetto 0", "im audio 0", "im radio 0",
            "op ext:sc:pl:1 610", "op ext:spotify:zip:Corsa 630", "op p:500:7 600", "op p:520:9 620",
            "pa MPREb_x 950", "pb yt:a 900",
            "pl ext:sc:pl:1 610", "pl ext:spotify:zip:Corsa 630", "pl p:500:7 600", "pl p:520:9 620",
            "sp spotify:track:1 990",
            "vp ext:spotify:zip:Corsa${s}yt:b 630", "vp p:500:7${s}yt:a 600", "vp p:500:7${s}yt:b 600",
        ), v5.testi("SELECT tipo || ' ' || chiave || ' ' || ora FROM allinea_righe WHERE numero = 0 AND cancellato = 0 ORDER BY tipo, chiave"))
        assertEquals(0L, v5.numero("SELECT count(*) FROM allinea_righe WHERE numero <> 0 OR cancellato <> 0 OR valore IS NOT NULL"))
        assertEquals(InneschiAllineamento.NOMI_5.sorted(), v5.testi("SELECT name FROM sqlite_master WHERE type = 'trigger' ORDER BY name"))
        // Stato: un codice a caso di 16 cifre, l'orologio già oltre l'ora più alta dei segni, nessun numero usato.
        assertTrue(v5.testi("SELECT dispositivo FROM allinea_stato").single().matches(Regex("[0-9a-f]{16}")))
        assertEquals(990L, v5.numero("SELECT orologio FROM allinea_stato"))
        assertEquals(0L, v5.numero("SELECT contatore + inviato + applica FROM allinea_stato"))
        assertEquals("ok", v5.testi("PRAGMA integrity_check").single())
        v5.close()
    }

    @Test fun da1a5ConservaIDati() {
        aiuto.createDatabase(1).apply {
            execSQL("INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:a','YOUTUBE_MUSIC','a','Città','Mina','Mina',1)")
            execSQL("INSERT INTO catalogo (fnt, chiaveBrano, archiviatoIl, byte) VALUES (1, 'yt:a', 1, 0)")
            execSQL("INSERT INTO playlist (id, nome, origine, creataIl, modificataIl) VALUES (3, 'Sera', 'fonoteca', 40, 50)")
            execSQL("INSERT INTO voci_playlist VALUES (3, 0, 'yt:a')")
            close()
        }
        val v5 = aiuto.runMigrationsAndValidate(5, MIGRAZIONI)
        assertEquals("Città", v5.testi("SELECT titolo FROM brani").single())
        assertEquals(1L, v5.numero("SELECT fnt FROM catalogo"))
        assertEquals("p:40:3", v5.testi("SELECT uid FROM playlist").single())
        assertEquals(1L, v5.numero("SELECT count(*) FROM voci_playlist"))
        assertEquals(InneschiAllineamento.NOMI_5.size.toLong(), v5.numero("SELECT count(*) FROM sqlite_master WHERE type = 'trigger'"))
        v5.close()
    }

    /** Il database migrato si apre con il costruttore vero del PC: niente da rifare all'apertura, e i segni partono. */
    @Test fun dopoLaMigrazioneApriDatabasePcNonRifaNienteEGliInneschiSegnano() = runBlocking {
        aiuto.createDatabase(4).apply { riempi4(); close() }
        val db = apriDatabasePc(file)
        try {
            db.preferiti().aggiungiBrano(PreferitoBrano("yt:b", 1_000))
            val segno = db.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:b")!!
            assertEquals(1L, segno.numero)
            assertTrue("l'orologio non torna mai indietro", segno.ora > 990)
        } finally {
            db.close()
        }
        // Gli inneschi della migrazione sono proprio quelli che l'apertura vuole: il controllo non rifà niente.
        BundledSQLiteDriver().open(file.absolutePath).use { c -> assertEquals(0, InneschiAllineamento.controlla(c)) }
    }

    /**
     * Il database migrato (segni con numero 0, ascolti senza segni) e uno nuovo con gli stessi contenuti, rimessi come
     * fa il ripristino di una copia: per le regole sono la stessa libreria (stessa impronta, stessi codici).
     */
    @Test fun ilDatabaseMigratoHaLaStessaImprontaDiUnoNuovo() = runBlocking {
        aiuto.createDatabase(4).apply { riempi4(); close() }
        val migrato = apriDatabasePc(file)
        val nuovo = apriDatabasePc(File(cartella, "nuovo.db"))
        try {
            val c = nuovo.copia()
            c.metti(listOf("yt:a", "yt:b", "sc:c").map { BranoEntita(it, "YOUTUBE_MUSIC", it, it, it, it, null, null, null, null, null, null, null, 1) })
            c.mettiPlaylist(listOf(
                PlaylistEntita(7, "Mia", "fonoteca", 500, 600),
                PlaylistEntita(8, "Seguita", "soundcloud", 510, 610, seguita = true, idEsterno = "sc:pl:1"),
                PlaylistEntita(9, "Doppia", "soundcloud", 520, 620, seguita = true, idEsterno = "sc:pl:1"),
                PlaylistEntita(10, "Zip", "spotify", 530, 630, idEsterno = "spotify:zip:Corsa"),
            ))
            c.mettiVociPlaylist(listOf(VocePlaylist(7, 0, "yt:a"), VocePlaylist(7, 1, "yt:b"), VocePlaylist(8, 0, "sc:c"), VocePlaylist(10, 0, "yt:b")))
            c.mettiAscolti(listOf(Ascolto(chiaveBrano = "yt:b", inizio = 800, secondi = 10, saltato = true),
                Ascolto(chiaveBrano = "yt:a", inizio = 700, secondi = 120, saltato = false)))
            c.mettiPreferitiBrani(listOf(PreferitoBrano("yt:a", 900)))
            c.mettiAlbum(listOf(AlbumEntita("MPREb_x", "FLOP", "Salmo", null, "2021", "Album", null)))
            c.mettiPreferitiAlbum(listOf(PreferitoAlbum("MPREb_x", 950)))
            c.mettiAbbinamenti(listOf(AbbinamentoSpotify("spotify:track:1", "Città", "Mina", "yt:a", "CERTO", 1.0, 990)))
            val v = vista(migrato.statoAllineato())
            assertEquals(setOf("p:500:7", "ext:sc:pl:1", "p:520:9", "ext:spotify:zip:Corsa"), v.playlist.keys)
            assertEquals(2, v.ascolti.size)
            assertEquals(v, vista(nuovo.statoAllineato()))
            assertEquals(impronta(migrato.statoAllineato()), impronta(nuovo.statoAllineato()))
        } finally {
            migrato.close()
            nuovo.close()
        }
    }

    /** Inneschi tolti, cambiati o vecchi: alla riapertura tornano quelli di questa versione, in una transazione. */
    @Test fun gliInneschiSiRifannoAllApertura() = runBlocking {
        // Database nuovo: Room crea le tabelle alla prima lettura, l'apertura crea stato e inneschi.
        apriDatabasePc(file).apply { assertEquals(0L, allineamento().stato()!!.contatore); close() }
        BundledSQLiteDriver().open(file.absolutePath).use { c ->
            listOf("allinea_pb_ins", "allinea_vp_del", "allinea_pl_del").forEach { c.execSQL("DROP TRIGGER $it") }
            c.execSQL("DROP TRIGGER allinea_as_upd")
            c.execSQL("CREATE TRIGGER allinea_as_upd AFTER INSERT ON ascolti BEGIN SELECT 1; END")
            c.execSQL("CREATE TRIGGER allinea_vecchio AFTER INSERT ON coda BEGIN SELECT 1; END")
            c.execSQL("DELETE FROM allinea_stato")
            assertEquals(4, InneschiAllineamento.controlla(c))
            assertEquals(InneschiAllineamento.NOMI.sorted(), c.testi("SELECT name FROM sqlite_master WHERE type = 'trigger' ORDER BY name"))
            assertEquals(1L, c.numero("SELECT count(*) FROM allinea_stato"))
            assertEquals("la seconda volta solo letture", 0, InneschiAllineamento.controlla(c))
        }
        val db = apriDatabasePc(file)
        try {
            db.brani().salva(branoDiProva(1))
            db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 5))
            assertEquals(1L, db.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:id1")!!.numero)
        } finally {
            db.close()
        }
    }

    /**
     * Un solo elenco di migrazioni: i due costruttori (telefono e PC) passano entrambi da regoleFonoteca() e nessuno dei
     * due aggiunge migrazioni o richiami per conto suo. Il PC lo prova anche la migrazione vera qui sopra.
     */
    @Test fun iDueCostruttoriUsanoLeStesseRegole() {
        val sorgenti = File("src")
        for (nome in listOf("androidMain/kotlin/it/fonoteca/dati/Database.android.kt", "jvmMain/kotlin/it/fonoteca/dati/Database.jvm.kt")) {
            val testo = File(sorgenti, nome).readText()
            assertEquals("$nome: un costruttore", 1, Regex("Room\\.databaseBuilder").findAll(testo).count())
            assertEquals("$nome: con regoleFonoteca()", 1, Regex("\\.regoleFonoteca\\(\\)").findAll(testo).count())
            assertTrue("$nome: migrazioni solo da regoleFonoteca", "addMigrations" !in testo && "addCallback" !in testo)
            assertTrue("$nome: niente fallback distruttivo", "fallbackToDestructiveMigration" !in testo)
        }
        assertEquals(listOf(Migrazione4a5, Migrazione5a6, Migrazione6a7), MIGRAZIONI)
        val tutte = File(sorgenti, "commonMain/kotlin/it/fonoteca/dati").listFiles()!!.filter { it.extension == "kt" }
        assertEquals("addMigrations solo in regoleFonoteca", listOf("InneschiAllineamento.kt"),
            tutte.filter { "addMigrations(" in it.readText() }.map { it.name })
    }

    /**
     * Il database vero dell'emulatore (dati di Claudio, dal tar più recente in fase2-strumenti/dati-emulatore, estratto
     * in una cartella temporanea): si accende con -PdbVero=<cartella con fonoteca.db>. Mai nel repository.
     */
    @Test fun ilDatabaseVeroSiMigraConGliStessiNumeri() = runBlocking {
        val origine = System.getProperty("brotify.dbVero")
        assumeTrue("serve -PdbVero", origine != null)
        val dir = File(origine!!)
        listOf("fonoteca.db", "fonoteca.db-wal", "fonoteca.db-shm").map { File(dir, it) }.filter { it.isFile }
            .forEach { it.copyTo(File(cartella, it.name.replace("fonoteca", "vero")), overwrite = true) }
        val vero = File(cartella, "vero.db")
        val prima = BundledSQLiteDriver().open(vero.absolutePath).use { c ->
            assertEquals(4L, c.numero("PRAGMA user_version"))
            c.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
            c.conteggi()
        }
        assertEquals(1939L, prima["brani"])
        assertEquals(19L, prima["playlist"])
        val byte4 = vero.length()
        val db = apriDatabasePc(vero)
        try {
            assertEquals(19, db.copia().playlist().size)
            assertNull(db.copia().playlist().firstOrNull { it.uid == null })
            // Le regole leggono il database migrato con gli stessi numeri dell'app.
            val v = vista(db.statoAllineato())
            assertEquals(19, v.playlist.size)
            assertEquals(db.copia().preferitiBrani().size, v.preferitiBrani.size)
            assertEquals(db.copia().preferitiAlbum().size, v.preferitiAlbum.size)
            assertEquals(db.copia().ascolti().map { it.chiaveBrano to it.inizio }.toSet().size, v.ascolti.size)
            assertEquals(db.copia().abbinamenti().size, v.abbinamenti.size)
            val voci = db.copia().vociPlaylist().groupBy { it.playlistId }
            for (p in db.copia().playlist()) {
                assertEquals(p.nome, voci[p.id].orEmpty().map { it.chiaveBrano }, v.playlist.getValue(p.uid!!).brani)
            }
            println("Vista del database vero: ${v.playlist.size} playlist, ${v.preferitiBrani.size} preferiti, " +
                "${v.ascolti.size} ascolti, impronta ${impronta(db.statoAllineato()).take(12)}")
        } finally {
            db.close()
        }
        BundledSQLiteDriver().open(vero.absolutePath).use { c ->
            c.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
            assertEquals(7L, c.numero("PRAGMA user_version"))
            // Dalla 6 c'è in più la tabella degli artisti seguiti, dalla 7 quelle delle fissate e degli ordini: vuote.
            assertEquals("in ogni tabella gli stessi numeri", prima, c.conteggi() - setOf("artisti_seguiti", "fissate", "ordini_personali"))
            assertEquals("ok", c.testi("PRAGMA integrity_check").single())
            val segni = c.testi("SELECT tipo || '=' || count(*) FROM allinea_righe GROUP BY tipo ORDER BY tipo")
            val voci = c.numero("SELECT count(*) FROM voci_playlist v JOIN playlist p ON p.id = v.playlistId WHERE p.seguita = 0")
            assertEquals(3 + 19 * 2L + voci + prima.getValue("preferiti_brani") +
                prima.getValue("preferiti_album") + prima.getValue("abbinamenti_spotify"), c.numero("SELECT count(*) FROM allinea_righe"))
            println("Database vero: $prima")
            println("Segni dopo la migrazione: $segni; inneschi ${c.numero("SELECT count(*) FROM sqlite_master WHERE type = 'trigger'")}")
            println("Dimensione: ${byte4} byte prima, ${vero.length()} byte dopo (pagine ${c.numero("PRAGMA page_count")})")
        }
    }
}
