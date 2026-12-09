package it.fonoteca.dati

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest

/**
 * La copia del database prima della migrazione da 4 a 5 (fetta Z10): si apre come schema 4 con gli stessi numeri,
 * porta anche il -wal, non si rifà né si sovrascrive, e se non riesce la migrazione non parte.
 */
class CopiaPrimaDellaCinqueTest {
    private val cartella: File = Files.createTempDirectory("copia-prima-5").toFile()
    private val file = File(cartella, CopiaPrimaDellaCinque.DATABASE)
    private val copia = File(cartella, CopiaPrimaDellaCinque.NOME)
    private val copiaWal = File(cartella, "${CopiaPrimaDellaCinque.NOME}-wal")

    @get:Rule val aiuto = MigrationTestHelper(
        schemaDirectoryPath = Paths.get(System.getProperty("brotify.schemi") ?: "schemas"),
        databasePath = file.toPath(),
        driver = BundledSQLiteDriver(),
        databaseClass = FonotecaDb::class,
    )

    @After fun pulisci() { cartella.deleteRecursively() }

    private fun SQLiteConnection.numero(sql: String): Long = prepare(sql).use { it.step(); it.getLong(0) }
    private fun SQLiteConnection.testi(sql: String): List<String> = prepare(sql).use { st ->
        buildList { while (st.step()) add(st.getText(0)) }
    }
    private fun SQLiteConnection.conteggi(): Map<String, Long> =
        testi("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")
            .associateWith { numero("SELECT count(*) FROM `$it`") }

    private fun SQLiteConnection.brano(n: Int) = execSQL("INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, " +
        "artistaPrincipale, aggiuntoIl) VALUES ('yt:$n','YOUTUBE_MUSIC','$n','Brano $n','Mina','Mina',$n)")

    /** Un database 4 come quello della 0.9.0: qualche brano, una playlist, la coda. */
    private fun crea4() = aiuto.createDatabase(4).apply {
        (1..3).forEach { brano(it) }
        execSQL("INSERT INTO playlist (id, nome, origine, creataIl, modificataIl) VALUES (7, 'Mia', 'fonoteca', 500, 600)")
        execSQL("INSERT INTO voci_playlist VALUES (7, 0, 'yt:1')")
        execSQL("INSERT INTO coda VALUES (0, 'yt:2')")
        close()
    }

    /** Apre la libreria come fa il PC e la chiude: la prima query fa partire la migrazione. */
    private fun apriEChiudi() = runBlocking {
        val db = apriDatabasePc(file)
        try { db.copia().playlist() } finally { db.close() }
    }

    /** La copia (.db e -wal) letta da un'altra cartella: aprirla qui la cambierebbe (checkpoint alla chiusura). */
    private fun <R> leggiCopia(blocco: (SQLiteConnection) -> R): R {
        val altrove = Files.createTempDirectory("copia-letta").toFile()
        try {
            listOf(copia, copiaWal).filter { it.isFile }.forEach { it.copyTo(File(altrove, it.name)) }
            return BundledSQLiteDriver().open(File(altrove, copia.name).absolutePath).use(blocco)
        } finally {
            altrove.deleteRecursively()
        }
    }

    private fun impronta(vararg file: File): List<String> = file.map { f ->
        if (!f.exists()) "assente" else MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
    }

    /**
     * Le ultime modifiche ancora nel -wal (un'altra connessione aperta senza checkpoint, come sul telefono): la copia
     * le porta, si apre come schema 4 con gli stessi numeri e alla seconda apertura non cambia.
     */
    @Test fun laCopiaEUnDatabase4ConGliStessiNumeriAncheDalWal() {
        crea4()
        val prima: Map<String, Long>
        BundledSQLiteDriver().open(file.absolutePath).use { altra ->
            assertEquals("wal", altra.testi("PRAGMA journal_mode = WAL").single())
            altra.execSQL("PRAGMA wal_autocheckpoint = 0")
            (4..6).forEach { altra.brano(it) }
            prima = altra.conteggi()
            assertEquals(6L, prima["brani"])
            assertTrue("le ultime modifiche sono nel -wal", File("${file.path}-wal").length() > 0)
            apriEChiudi()
        }
        assertTrue(copia.isFile)
        assertTrue("la copia porta il -wal", copiaWal.length() > 0)
        assertFalse(File(cartella, "${CopiaPrimaDellaCinque.NOME}.parziale").exists())
        leggiCopia { c ->
            assertEquals(4L, c.numero("PRAGMA user_version"))
            assertEquals("ok", c.testi("PRAGMA integrity_check").single())
            assertEquals(prima, c.conteggi())
            assertEquals(0L, c.numero("SELECT count(*) FROM sqlite_master WHERE name LIKE 'allinea_%'"))
        }
        BundledSQLiteDriver().open(file.absolutePath).use { c ->
            assertEquals(5L, c.numero("PRAGMA user_version"))
            assertEquals(6L, c.numero("SELECT count(*) FROM brani"))
        }
        // Seconda apertura, già alla 5: nessuna migrazione, la copia resta identica.
        val impronte = impronta(copia, copiaWal)
        apriEChiudi()
        assertEquals(impronte, impronta(copia, copiaWal))
    }

    /** Una copia che c'è già (per esempio da un tentativo di prima) non si sovrascrive. */
    @Test fun unaCopiaCheCeGiaNonSiSovrascrive() {
        crea4()
        copia.writeText("copia di prima")
        apriEChiudi()
        assertEquals("copia di prima", copia.readText())
        assertFalse(copiaWal.exists())
        BundledSQLiteDriver().open(file.absolutePath).use { assertEquals(5L, it.numero("PRAGMA user_version")) }
    }

    /** Se la copia non riesce la migrazione non parte: l'apertura fallisce e il database resta alla 4, intatto. */
    @Test fun seLaCopiaNonRiesceLaMigrazioneNonParte() {
        crea4()
        val prima = BundledSQLiteDriver().open(file.absolutePath).use { it.conteggi() }
        // Al posto del -wal della copia una cartella piena, che non si può togliere né scrivere.
        File(copiaWal, "dentro").apply { parentFile.mkdirs(); writeText("x") }
        val errore = runCatching { apriEChiudi() }.exceptionOrNull()
        assertTrue("l'apertura fallisce", errore != null)
        assertFalse(copia.exists())
        BundledSQLiteDriver().open(file.absolutePath).use { c ->
            assertEquals(4L, c.numero("PRAGMA user_version"))
            assertEquals(prima, c.conteggi())
            assertEquals(0L, c.numero("SELECT count(*) FROM sqlite_master WHERE name LIKE 'allinea_%'"))
        }
        // Tolto l'ostacolo, l'apertura dopo fa la copia e la migrazione.
        copiaWal.deleteRecursively()
        apriEChiudi()
        assertTrue(copia.isFile)
        leggiCopia { assertEquals(prima, it.conteggi()) }
    }

    /** Un database nuovo (onCreate) nasce alla 5: nessuna copia, né alla prima né alla seconda apertura. */
    @Test fun suUnDatabaseNuovoNessunaCopia() {
        apriEChiudi()
        apriEChiudi()
        assertEquals(listOf("assente", "assente"), impronta(copia, copiaWal))
    }

    /** Solo la libreria vera: i database delle prove (come migrazione5.db sul telefono) non fanno la copia. */
    @Test fun soloPerLaLibreria() {
        crea4()
        val altro = File(cartella, "migrazione5.db")
        for (fine in listOf("", "-wal", "-shm")) File("${file.path}$fine").takeIf { it.exists() }?.renameTo(File("${altro.path}$fine"))
        assertTrue(altro.isFile)
        runBlocking { apriDatabasePc(altro).apply { try { copia().playlist() } finally { close() } } }
        BundledSQLiteDriver().open(altro.absolutePath).use { assertEquals(5L, it.numero("PRAGMA user_version")) }
        assertEquals(emptyList<String>(), cartella.list()!!.filter { "prima-della-5" in it })
    }

    /**
     * Il database vero dell'emulatore (dati di Claudio, dal tar prima-Z9 estratto in una cartella temporanea, mai
     * l'emulatore): si accende con -PdbVero=<cartella con fonoteca.db>. La copia ha 1939 brani, 19 playlist e 35 brani
     * in coda, come prima della migrazione.
     */
    @Test fun ilDatabaseVeroLasciaUnaCopiaCon1939Brani() {
        val origine = System.getProperty("brotify.dbVero")
        assumeTrue("serve -PdbVero", origine != null)
        listOf("fonoteca.db", "fonoteca.db-wal", "fonoteca.db-shm").map { File(origine!!, it) }.filter { it.isFile }
            .forEach { it.copyTo(File(cartella, it.name), overwrite = true) }
        apriEChiudi()
        leggiCopia { c ->
            assertEquals(4L, c.numero("PRAGMA user_version"))
            assertEquals("ok", c.testi("PRAGMA integrity_check").single())
            assertEquals(1939L, c.numero("SELECT count(*) FROM brani"))
            assertEquals(19L, c.numero("SELECT count(*) FROM playlist"))
            assertEquals(35L, c.numero("SELECT count(*) FROM coda"))
        }
        BundledSQLiteDriver().open(file.absolutePath).use { c ->
            assertEquals(5L, c.numero("PRAGMA user_version"))
            assertEquals(1939L, c.numero("SELECT count(*) FROM brani"))
        }
        println("Copia del database vero: ${copia.length()} byte, -wal ${copiaWal.length()} byte")
    }
}
