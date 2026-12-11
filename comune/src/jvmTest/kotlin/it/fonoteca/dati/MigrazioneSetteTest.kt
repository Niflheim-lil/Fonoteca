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
 * La migrazione da 6 a 7 (fissate in cima e ordine personalizzato dei preferiti, 11/12/2026) sugli schemi esportati:
 * i dati della 6 restano (artisti seguiti compresi), le due tabelle nuove sono vuote, gli inneschi tolti dalla
 * migrazione tornano all'apertura (anche quelli delle tabelle nuove), e finché non si fissa e non si riordina niente
 * l'impronta resta quella di prima.
 */
class MigrazioneSetteTest {
    private val cartella: File = Files.createTempDirectory("migrazione7").toFile()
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

    /**
     * Un database 6 con un cuore, un album preferito e un artista seguito: migrazioni 4 → 5 → 6 vere, così ha segni
     * come quello di chi aggiorna (l'artista e l'album con il loro segno scritto a mano, come l'avrebbe scritto l'innesco).
     */
    private fun seiConDati() {
        aiuto.createDatabase(4).apply {
            execSQL("INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:a','YOUTUBE_MUSIC','a','Città','Mina','Mina',1)")
            execSQL("INSERT INTO preferiti_brani VALUES ('yt:a', 900)")
            execSQL("INSERT INTO album (id, titolo) VALUES ('MPREb_1', 'Mina 25')")
            execSQL("INSERT INTO preferiti_album VALUES ('MPREb_1', 950)")
            close()
        }
        aiuto.runMigrationsAndValidate(5, MIGRAZIONI).close()
        aiuto.runMigrationsAndValidate(6, MIGRAZIONI).apply {
            execSQL("INSERT INTO artisti_seguiti VALUES ('UCsalmo', 'Salmo', NULL, 1000)")
            execSQL("INSERT INTO allinea_righe (tipo, chiave, ora, dispositivo, cancellato, numero, valore) " +
                "SELECT 'ar', 'UCsalmo', 1000, dispositivo, 0, 1, NULL FROM allinea_stato")
            close()
        }
    }

    @Test fun da6a7ConservaIDatiCreaLeTabelleETogliGliInneschi() {
        seiConDati()
        val v7 = aiuto.runMigrationsAndValidate(7, MIGRAZIONI)
        assertEquals(1L, v7.numero("SELECT count(*) FROM preferiti_brani"))
        assertEquals(1L, v7.numero("SELECT count(*) FROM preferiti_album"))
        assertEquals(listOf("Salmo"), v7.testi("SELECT nome FROM artisti_seguiti"))
        assertEquals(listOf("ar UCsalmo", "pa MPREb_1", "pb yt:a"),
            v7.testi("SELECT tipo || ' ' || chiave FROM allinea_righe WHERE tipo IN ('ar', 'pa', 'pb') ORDER BY tipo"))
        assertEquals(0L, v7.numero("SELECT count(*) FROM fissate"))
        assertEquals(0L, v7.numero("SELECT count(*) FROM ordini_personali"))
        // Gli inneschi li rimette l'apertura (InneschiAllApertura), non la migrazione.
        assertEquals(0L, v7.numero("SELECT count(*) FROM sqlite_master WHERE type = 'trigger'"))
        assertEquals("ok", v7.testi("PRAGMA integrity_check").single())
        v7.close()
    }

    @Test fun allAperturaTornanoTuttiGliInneschiEFissateEOrdiniSegnano() = runBlocking {
        seiConDati()
        val prima = apriDatabasePc(file).let { db -> try { impronta(db.statoAllineato()) } finally { db.close() } }
        BundledSQLiteDriver().open(file.absolutePath).use { c ->
            assertEquals(7L, c.numero("PRAGMA user_version"))
            assertEquals(InneschiAllineamento.NOMI.sorted(), c.testi("SELECT name FROM sqlite_master WHERE type = 'trigger' ORDER BY name"))
            assertTrue(InneschiAllineamento.NOMI.containsAll(listOf("allinea_fi_ins", "allinea_fi_del", "allinea_or_ins", "allinea_or_del")))
            assertEquals(0, InneschiAllineamento.controlla(c))
        }
        val db = apriDatabasePc(file)
        try {
            val v = vista(db.statoAllineato())
            assertEquals(setOf("UCsalmo"), v.artisti.keys)
            assertTrue("senza fissate né ordini la vista non li ha", v.fissate.isEmpty() && v.ordiniPersonali.isEmpty())
            db.preferiti().fissa(Fissata("pa:MPREb_1", 2_000))
            db.preferiti().salvaOrdine(OrdinePersonale("preferiti", "yt:a", 2_100))
            assertTrue(db.allineamento().segno(TipoElemento.FISSATA.codice, "pa:MPREb_1")!!.numero > 0)
            assertTrue(db.allineamento().segno(TipoElemento.ORDINE_PERSONALE.codice, "preferiti")!!.numero > 0)
            val dopo = vista(db.statoAllineato())
            assertEquals(setOf("pa:MPREb_1"), dopo.fissate.keys)
            assertTrue("la riga intera viaggia nel valore", dopo.ordiniPersonali.getValue("preferiti").contains("2100"))
            assertNotEquals(prima, impronta(db.statoAllineato()))
            // Tolte tutte e due, l'impronta torna quella di prima (chi non le conosce ancora la calcola uguale).
            db.preferiti().togliFissata("pa:MPREb_1")
            db.preferiti().togliOrdine("preferiti")
            assertEquals(prima, impronta(db.statoAllineato()))
        } finally {
            db.close()
        }
    }
}
