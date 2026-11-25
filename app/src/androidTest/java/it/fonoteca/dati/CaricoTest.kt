package it.fonoteca.dati

import android.util.Log
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Prova di carico con 2000 brani (richiesta di Claudio: lui e i suoi conoscenti hanno circa mille preferiti su Spotify).
 * Database su file, come nell'app vera, non in memoria. I tempi finiscono nel registro con l'etichetta "Carico".
 */
@RunWith(AndroidJUnit4::class)
class CaricoTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: FonotecaDb
    private val n = 2000

    @get:Rule val migrazioni = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), FonotecaDb::class.java)

    @Before fun apri() {
        ctx.deleteDatabase("carico.db")
        db = Room.databaseBuilder(ctx, FonotecaDb::class.java, "carico.db").build()
    }
    @After fun chiudi() { db.close(); ctx.deleteDatabase("carico.db") }

    private inline fun <T> misura(cosa: String, blocco: () -> T): T {
        val t0 = System.nanoTime()
        val r = blocco()
        Log.i("Carico", "%-52s %7.1f ms".format(cosa, (System.nanoTime() - t0) / 1e6))
        return r
    }

    @Test fun inserimentoInUnaTransazioneEAGruppi() = runBlocking {
        val brani = GeneratoreBrani.brani(n)
        misura("1a. $n brani in una sola transazione") { db.brani().salvaTutti(brani) }
        db.clearAllTables()
        misura("1b. $n brani a gruppi da 100 (20 transazioni)") { brani.chunked(100).forEach { db.brani().salvaTutti(it) } }
        misura("1c. $n brani uno per uno (caso peggiore)") { db.clearAllTables(); brani.forEach { db.brani().salva(it) } }
        val letto = db.brani().trova("yt:prova777")!!
        assertEquals(brani[776], letto)   // accenti ed emoji tornano identici
    }

    @Test fun playlistPiaciutiDa2000() = runBlocking {
        val brani = GeneratoreBrani.brani(n)
        db.brani().salvaTutti(brani)
        val chiavi = brani.map { it.chiave }
        val id = db.playlist().crea(PlaylistEntita(nome = "Piaciuti su Spotify", origine = "spotify", creataIl = 0, modificataIl = 0))
        misura("2a. playlist con $n voci") { db.playlist().impostaBrani(id, chiavi, 1) }
        val riordinate = chiavi.toMutableList().apply { add(0, removeAt(1500)) }
        misura("2b. riordino (brano 1500 spostato in testa)") { db.playlist().impostaBrani(id, riordinate, 2) }
        val senza = riordinate.toMutableList().apply { removeAt(1000) }
        misura("2c. eliminazione di una voce in mezzo") { db.playlist().impostaBrani(id, senza, 3) }
        db.brani().salva(GeneratoreBrani.brani(n + 1).last())
        val conNuovo = listOf("yt:prova${n + 1}") + senza
        misura("2d. aggiunta di un brano in testa") { db.playlist().impostaBrani(id, conNuovo, 4) }
        val voci = misura("2e. lettura delle $n voci") { db.playlist().voci(id) }
        assertEquals(conNuovo, voci.map { it.chiaveBrano })
        assertEquals((0 until n).toList(), voci.map { it.posizione })
    }

    @Test fun catalogoFntCon2000ScrittureContemporanee() = runBlocking {
        db.brani().salvaTutti(GeneratoreBrani.brani(n))
        val numeri = misura("3. $n archiviazioni contemporanee") {
            withContext(Dispatchers.Default) {
                (1..n).map { i -> async { db.catalogo().archivia("yt:prova$i", i.toLong()) } }.awaitAll()
            }
        }
        assertEquals((1..n).toList(), numeri.sorted())
        assertEquals(n, numeri.toSet().size)
    }

    @Test fun catalogoFntCon2000InBlocco() = runBlocking {
        val brani = GeneratoreBrani.brani(n)
        db.brani().salvaTutti(brani)
        val numeri = misura("3b. $n archiviazioni in blocco (una transazione)") {
            db.catalogo().archiviaTutti(brani.map { it.chiave }, 1)
        }
        assertEquals((1..n).toList(), numeri)
        // Rifarlo non cambia nulla: ogni brano conserva il suo numero, anche uno tolto nel frattempo.
        db.catalogo().segnaRimosso(500, 2)
        assertEquals(numeri, db.catalogo().archiviaTutti(brani.map { it.chiave }, 3))
        assertEquals(n, db.catalogo().archiviati().first().size)
        // Doppioni nella stessa richiesta: un solo numero per brano.
        val nuovi = GeneratoreBrani.brani(n + 2).takeLast(2)
        db.brani().salvaTutti(nuovi)
        val k = nuovi.map { it.chiave }
        assertEquals(listOf(n + 1, n + 2, n + 1), db.catalogo().archiviaTutti(k + k.first(), 4))
    }

    @Test fun interrogazioniDelleVisteCon2000() = runBlocking {
        val brani = GeneratoreBrani.brani(n)
        db.brani().salvaTutti(brani)
        db.catalogo().archiviaTutti(brani.map { it.chiave }, 1)
        val c = db.catalogo()
        repeat(2) { c.perTitolo() }   // riscaldamento: la prima chiamata prepara le istruzioni SQL
        val t = misura("4a. elenco per titolo") { c.perTitolo() }
        val a = misura("4b. elenco per artista") { c.perArtista() }
        val d = misura("4c. elenco per data di aggiunta") { c.perDataAggiunta() }
        val r = misura("4d. ricerca in libreria \"notte\"") { c.cercaInLibreria("notte") }
        val e = misura("4e. ricerca con accento \"città\"") { c.cercaInLibreria("città") }
        val ga = misura("4f. raggruppamento per artista") { c.artisti() }
        val gb = misura("4g. raggruppamento per album") { c.album() }
        val f = misura("4h. elenco completo come Flow (vista Brani)") { c.archiviati().first() }
        assertEquals(n, t.size); assertEquals(n, a.size); assertEquals(n, d.size); assertEquals(n, f.size)
        assertTrue(r.isNotEmpty() && r.all { "notte" in (it.titolo + it.artisti + it.album).lowercase() })
        assertTrue(e.isNotEmpty())
        assertEquals(n, ga.sumOf { it.brani }); assertEquals(n, gb.sumOf { it.brani })
        assertTrue(t.zipWithNext().all { (x, y) -> x.titolo.lowercase() <= y.titolo.lowercase() })
        Log.i("Carico", "   artisti distinti ${ga.size}, album distinti ${gb.size}, risultati \"notte\" ${r.size}")
        Unit
    }

    /** Chi ha la 0.1.1 (database versione 1) passa alla 2 senza perdere nulla. */
    @Test fun migrazioneDa1a2ConservaIDati() {
        val nome = "migrazione.db"
        migrazioni.createDatabase(nome, 1).apply {
            execSQL("INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:a','YOUTUBE_MUSIC','a','Città','Mina','Mina',1)")
            execSQL("INSERT INTO catalogo (fnt, chiaveBrano, archiviatoIl, byte) VALUES (1, 'yt:a', 1, 0)")
            close()
        }
        val v2 = migrazioni.runMigrationsAndValidate(nome, 2, true)
        v2.query("SELECT titolo FROM brani").use { it.moveToFirst(); assertEquals("Città", it.getString(0)) }
        v2.query("SELECT fnt FROM catalogo").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }
}
