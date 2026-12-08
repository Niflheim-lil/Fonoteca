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
        // Con le stesse regole dell'app (migrazioni e inneschi dell'allineamento): i tempi contano anche i segni.
        db = Room.databaseBuilder(ctx, FonotecaDb::class.java, "carico.db").regoleFonoteca().build()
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

    /** Compito 8b: un anno di ascolti (50.000) e le classifiche che userà la Home. */
    @Test fun cronologiaDa50000Ascolti() = runBlocking {
        val brani = GeneratoreBrani.brani(n)
        db.brani().salvaTutti(brani)
        val r = kotlin.random.Random(8)
        val adesso = 1_800_000_000_000L
        // I primi 50 brani sono i "preferiti" di chi ascolta: escono molto più spesso.
        val ascolti = (1..50_000).map {
            val i = if (r.nextInt(3) == 0) r.nextInt(50) else r.nextInt(n)
            Ascolto(chiaveBrano = brani[i].chiave, inizio = adesso - r.nextLong(365L * 24 * 3600 * 1000), secondi = 30 + r.nextInt(250), saltato = r.nextInt(10) == 0)
        }
        misura("8b. 50.000 ascolti registrati (a blocchi da 5000)") { ascolti.chunked(5000).forEach { db.ascolti().registraTutti(it) } }
        val settimana = adesso - 7L * 24 * 3600 * 1000
        val top = misura("8b. brani più ascoltati, sempre") { db.ascolti().piuAscoltati(0, 50) }
        misura("8b. brani più ascoltati, ultima settimana") { db.ascolti().piuAscoltati(settimana, 50) }
        val artisti = misura("8b. artisti più ascoltati") { db.ascolti().artistiPiuAscoltati(0, 20) }
        val recenti = misura("8b. ascoltati di recente") { db.ascolti().recenti(30).first() }
        misura("8b. riscoperte") { db.ascolti().riscoperte(adesso - 90L * 24 * 3600 * 1000, 5, 30) }
        // I preferiti (primi 50) dominano la classifica; i saltati non contano.
        assertTrue(top.take(20).count { it.chiave.removePrefix("yt:prova").toInt() <= 50 } >= 18)
        val attesi = ascolti.filter { !it.saltato && it.chiaveBrano == top.first().chiave }.size
        assertEquals(attesi, top.first().volte)
        assertEquals(30, recenti.size); assertEquals(recenti.map { it.ultimo }.sortedDescending(), recenti.map { it.ultimo })
        assertTrue(artisti.isNotEmpty())
    }

    @Test fun preferitiBraniEAlbum() = runBlocking {
        db.brani().salvaTutti(GeneratoreBrani.brani(3))
        db.preferiti().aggiungiBrano(PreferitoBrano("yt:prova2", 1))
        assertTrue(db.preferiti().branoPreferito("yt:prova2").first())
        assertEquals(listOf("yt:prova2"), db.preferiti().brani().first().map { it.chiave })
        db.preferiti().togliBrano("yt:prova2")
        assertTrue(db.preferiti().brani().first().isEmpty())
        db.preferiti().salvaAlbum(AlbumEntita("MPREb_x", "FLOP", "Salmo", "UC", "2021", "Album", null))
        db.preferiti().aggiungiAlbum(PreferitoAlbum("MPREb_x", 1))
        assertEquals("FLOP", db.preferiti().albumPreferiti().first().single().titolo)
    }

    /** Chi ha la 0.1.2-0.1.4 (database versione 2) passa alla 3 senza perdere nulla. */
    @Test fun migrazioneDa2a3ConservaIDati() {
        val nome = "migrazione3.db"
        migrazioni.createDatabase(nome, 2).apply {
            execSQL("INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:a','YOUTUBE_MUSIC','a','Città','Mina','Mina',1)")
            execSQL("INSERT INTO playlist (id, nome, origine, creataIl, modificataIl) VALUES (7, 'Sera', 'fonoteca', 1, 1)")
            close()
        }
        val v3 = migrazioni.runMigrationsAndValidate(nome, 3, true)
        v3.query("SELECT nome, seguita FROM playlist").use { it.moveToFirst(); assertEquals("Sera", it.getString(0)); assertEquals(0, it.getInt(1)) }
        v3.query("SELECT titolo FROM brani").use { it.moveToFirst(); assertEquals("Città", it.getString(0)) }
    }

    /** Chi ha la 0.2 (database versione 3, con preferiti e cronologia) passa alla 4 (importazione da Spotify) senza perdere nulla. */
    @Test fun migrazioneDa3a4ConservaIDati() {
        val nome = "migrazione4.db"
        migrazioni.createDatabase(nome, 3).apply {
            execSQL("INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:a','YOUTUBE_MUSIC','a','Città','Mina','Mina',1)")
            execSQL("INSERT INTO preferiti_brani (chiaveBrano, quando) VALUES ('yt:a', 5)")
            execSQL("INSERT INTO ascolti (chiaveBrano, inizio, secondi, saltato) VALUES ('yt:a', 9, 120, 0)")
            close()
        }
        val v4 = migrazioni.runMigrationsAndValidate(nome, 4, true)
        v4.query("SELECT quando FROM preferiti_brani").use { it.moveToFirst(); assertEquals(5, it.getInt(0)) }
        v4.query("SELECT secondi FROM ascolti").use { it.moveToFirst(); assertEquals(120, it.getInt(0)) }
        v4.query("SELECT COUNT(*) FROM abbinamenti_spotify").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
    }

    /**
     * Chi ha la 0.9 (database versione 4) passa alla 5 (allineamento) senza perdere nulla, con la migrazione scritta a
     * mano dell'elenco unico e lo SQLite del telefono (su Android 8 è il 3.18).
     */
    @Test fun migrazioneDa4a5ConservaIDati() {
        val nome = "migrazione5.db"
        migrazioni.createDatabase(nome, 4).apply {
            execSQL("INSERT INTO brani (chiave, fonte, idFonte, titolo, artisti, artistaPrincipale, aggiuntoIl) VALUES ('yt:a','YOUTUBE_MUSIC','a','Città','Mina','Mina',1)")
            execSQL("INSERT INTO playlist (id, nome, origine, creataIl, modificataIl) VALUES (7, 'Sera', 'fonoteca', 500, 600)")
            execSQL("INSERT INTO voci_playlist VALUES (7, 0, 'yt:a')")
            execSQL("INSERT INTO preferiti_brani (chiaveBrano, quando) VALUES ('yt:a', 5)")
            execSQL("INSERT INTO ascolti (chiaveBrano, inizio, secondi, saltato) VALUES ('yt:a', 9, 120, 0)")
            close()
        }
        val v5 = migrazioni.runMigrationsAndValidate(nome, 5, true, *MIGRAZIONI.toTypedArray())
        v5.query("SELECT uid FROM playlist").use { it.moveToFirst(); assertEquals("p:500:7", it.getString(0)) }
        v5.query("SELECT COUNT(*) FROM voci_playlist").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        v5.query("SELECT secondi FROM ascolti").use { it.moveToFirst(); assertEquals(120, it.getInt(0)) }
        v5.query("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger'").use {
            it.moveToFirst(); assertEquals(InneschiAllineamento.NOMI.size, it.getInt(0))
        }
        // Gli inneschi funzionano anche sullo SQLite del telefono: un preferito nuovo lascia il segno numero 1.
        v5.execSQL("INSERT INTO preferiti_brani (chiaveBrano, quando) VALUES ('yt:b', 6)")
        v5.query("SELECT numero FROM allinea_righe WHERE tipo = 'pb' AND chiave = 'yt:b'").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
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
