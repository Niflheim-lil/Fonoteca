package it.fonoteca.dati

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.impronta
import it.fonoteca.allineamento.vista
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * La migrazione da 5 a 6 (artisti seguiti, 11/12/2026) sugli schemi esportati: i dati restano, la tabella nuova è
 * vuota, gli inneschi tolti dalla migrazione tornano all'apertura (anche quelli degli artisti) e un database 5 senza
 * artisti ha la stessa impronta di prima.
 */
class MigrazioneSeiTest {
    private val cartella: File = Files.createTempDirectory("migrazione6").toFile()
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
        buildList { while (st.step()) add(st.getText(0)) }
    }

    /** Un database 5 con un preferito: migrazione 4 → 5 vera, così ha inneschi e segni come quello di chi aggiorna. */
    private fun cinqueConUnCuore() {
        aiuto.createDatabase(4).apply {
            execSQL("INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:a','YOUTUBE_MUSIC','a','Città','Mina','Mina',1)")
            execSQL("INSERT INTO preferiti_brani VALUES ('yt:a', 900)")
            close()
        }
        aiuto.runMigrationsAndValidate(5, MIGRAZIONI).close()
    }

    @Test fun da5a6ConservaIDatiETogliGliInneschi() {
        cinqueConUnCuore()
        val v6 = aiuto.runMigrationsAndValidate(6, MIGRAZIONI)
        assertEquals(1L, v6.numero("SELECT count(*) FROM preferiti_brani"))
        assertEquals(listOf("pb yt:a"), v6.testi("SELECT tipo || ' ' || chiave FROM allinea_righe WHERE tipo = 'pb'"))
        assertEquals(0L, v6.numero("SELECT count(*) FROM artisti_seguiti"))
        // Gli inneschi li rimette l'apertura (InneschiAllApertura), non la migrazione.
        assertEquals(0L, v6.numero("SELECT count(*) FROM sqlite_master WHERE type = 'trigger'"))
        assertEquals("ok", v6.testi("PRAGMA integrity_check").single())
        v6.close()
    }

    @Test fun allAperturaTornanoTuttiGliInneschiEGliArtistiSegnano() = runBlocking {
        cinqueConUnCuore()
        val prima = apriDatabasePc(file).let { db -> try { impronta(db.statoAllineato()) } finally { db.close() } }
        BundledSQLiteDriver().open(file.absolutePath).use { c ->
            assertEquals(7L, c.numero("PRAGMA user_version"))
            assertEquals(InneschiAllineamento.NOMI.sorted(), c.testi("SELECT name FROM sqlite_master WHERE type = 'trigger' ORDER BY name"))
            assertEquals(0, InneschiAllineamento.controlla(c))
        }
        val db = apriDatabasePc(file)
        try {
            assertEquals("senza artisti l'impronta è quella della 5", prima, impronta(db.statoAllineato()))
            db.preferiti().segui(ArtistaSeguito("UCsalmo", "Salmo", "https://x.invalid/s.jpg", 1_000))
            val segno = db.allineamento().segno(TipoElemento.ARTISTA_SEGUITO.codice, "UCsalmo")!!
            assertTrue(segno.numero > 0)
            val v = vista(db.statoAllineato())
            assertEquals(setOf("UCsalmo"), v.artisti.keys)
            assertTrue("la riga intera viaggia nel valore", v.artisti.getValue("UCsalmo").contains("Salmo"))
            assertNotEquals(prima, impronta(db.statoAllineato()))
        } finally {
            db.close()
        }
    }
}
