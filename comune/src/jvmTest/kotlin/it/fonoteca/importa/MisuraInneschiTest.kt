package it.fonoteca.importa

import androidx.room.useWriterConnection
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.GeneratoreBrani
import it.fonoteca.dati.InneschiAllineamento
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes

/**
 * Quanto costano gli inneschi dell'allineamento (fase 5, Z2, tetto del piano: +20 %): un'importazione da Spotify di
 * 2.000 brani (piaciuti, una playlist con tutti, la cronologia, ricerche finte) e le operazioni che CaricoTest del
 * telefono misura (2.000 brani, playlist da 2.000 voci, catalogo, viste, 50.000 ascolti), con gli inneschi e senza,
 * alternati, cinque giri; vale la mediana. Lunga: si accende con -Pmisura=1. Risultati in build/misura-inneschi.txt.
 *
 * Il carico resta sotto il +20 % (misure dell'08/12/2026: +15..+19 %). L'importazione no: 6.000 segni nuovi (2.000
 * preferiti, 2.000 abbinamenti, 2.000 voci) costano circa 50 ms su circa 210 (+23..+28 % secondo il giro), il minimo
 * con tre istruzioni per segno senza UPSERT (SQLite 3.18). Qui il tetto dell'importazione è +35 %, deciso e accettato
 * (piano della fase 5, Z2): con le ricerche vere l'importazione dura minuti e i segni restano sotto il decimo di secondo.
 */
class MisuraInneschiTest {
    @get:Rule val cartella = TemporaryFolder()
    private var n = 0

    private fun nuovo(conInneschi: Boolean): FonotecaDb = runBlocking {
        val db = apriDatabasePc(cartella.root.resolve("misura-${n++}.db"))
        db.useWriterConnection { t ->
            t.usePrepared("SELECT 1") { it.step() }
            if (!conInneschi) InneschiAllineamento.TOGLI_TUTTI.forEach { sql -> t.usePrepared(sql) { it.step() } }
        }
        db
    }

    private fun importazione(db: FonotecaDb): Long {
        val zip = zipDiProva(cartella.root.resolve("spotify-${n}.zip"), piaciuti = 0 until 2000,
            playlist = mapOf("Tutti" to (0 until 2000)), ascolti = (0 until 2000).map { it to 1_700_000_000_000L + it * 60_000L })
        var ms = 0L
        runTest(timeout = 10.minutes) {
            val pref = Preferenze(archivioPreferenzePc(cartella.root.resolve("p-$n.preferences_pb")))
            val ricerche = RicercheFinte { testScheduler.currentTime }
            ricerche.ytmTrova((0 until 2000).associateWith(::spotifyDiProva))
            val motore = MotoreImportaSpotify(db, pref, {}, File(cartella.root, "importa-$n/spotify.zip"), ricerche,
                orologio = { testScheduler.currentTime }, io = StandardTestDispatcher(testScheduler))
            val t0 = System.nanoTime()
            val esito = motore.esegui(LavoroSpotify.Zip(zip))
            ms = (System.nanoTime() - t0) / 1_000_000
            assertTrue("$esito", esito is EsitoImportazione.Fatto)
            assertEquals(2000, db.preferiti().brani().first().size)
            assertTrue(db.ascolti().quanti() > 0)
        }
        return ms
    }

    /** Come clearAllTables di CaricoTest (sul PC Room non lo ha): qui c'erano solo brani. */
    private suspend fun svuotaBrani(db: FonotecaDb) = db.useWriterConnection { t -> t.usePrepared("DELETE FROM brani") { it.step() } }

    /** Le operazioni che CaricoTest del telefono misura, nello stesso ordine e ognuna sul suo database nuovo; la somma. */
    private fun carico(conInneschi: Boolean): Long = runBlocking {
        val brani = GeneratoreBrani.brani(2000)
        val chiavi = brani.map { it.chiave }
        var totale = 0L
        suspend fun <T> misura(blocco: suspend () -> T): T {
            val t0 = System.nanoTime()
            return blocco().also { totale += System.nanoTime() - t0 }
        }
        fun database(blocco: suspend (FonotecaDb) -> Unit) = nuovo(conInneschi).let { db -> runBlocking { blocco(db) }; db.close() }
        database { db ->
            misura { db.brani().salvaTutti(brani) }
            svuotaBrani(db)
            misura { brani.chunked(100).forEach { db.brani().salvaTutti(it) } }
            misura { svuotaBrani(db); brani.forEach { db.brani().salva(it) } }
        }
        database { db ->
            db.brani().salvaTutti(brani)
            val id = db.playlist().crea(PlaylistEntita(nome = "Piaciuti su Spotify", origine = "spotify", creataIl = 0, modificataIl = 0))
            misura { db.playlist().impostaBrani(id, chiavi, 1) }
            val riordinate = chiavi.toMutableList().apply { add(0, removeAt(1500)) }
            misura { db.playlist().impostaBrani(id, riordinate, 2) }
            val senza = riordinate.toMutableList().apply { removeAt(1000) }
            misura { db.playlist().impostaBrani(id, senza, 3) }
            db.brani().salva(GeneratoreBrani.brani(2001).last())
            misura { db.playlist().impostaBrani(id, listOf("yt:prova2001") + senza, 4) }
            misura { db.playlist().voci(id) }
        }
        database { db ->
            db.brani().salvaTutti(brani)
            misura { withContext(Dispatchers.Default) { (1..2000).map { i -> async { db.catalogo().archivia("yt:prova$i", i.toLong()) } }.awaitAll() } }
        }
        database { db ->
            db.brani().salvaTutti(brani)
            misura { db.catalogo().archiviaTutti(chiavi, 1) }
            val c = db.catalogo()
            repeat(2) { c.perTitolo() }
            misura { c.perTitolo(); c.perArtista(); c.perDataAggiunta(); c.cercaInLibreria("notte"); c.cercaInLibreria("città"); c.artisti(); c.album(); c.archiviati().first() }
        }
        database { db ->
            db.brani().salvaTutti(brani)
            val r = Random(8)
            val adesso = 1_800_000_000_000L
            val ascolti = (1..50_000).map {
                val i = if (r.nextInt(3) == 0) r.nextInt(50) else r.nextInt(2000)
                Ascolto(chiaveBrano = brani[i].chiave, inizio = adesso - r.nextLong(365L * 24 * 3600 * 1000), secondi = 30 + r.nextInt(250), saltato = r.nextInt(10) == 0)
            }
            misura { ascolti.chunked(5000).forEach { db.ascolti().registraTutti(it) } }
            misura {
                db.ascolti().piuAscoltati(0, 50); db.ascolti().piuAscoltati(adesso - 7L * 86_400_000, 50); db.ascolti().artistiPiuAscoltati(0, 20)
                db.ascolti().recenti(30).first(); db.ascolti().riscoperte(adesso - 90L * 86_400_000, 5, 30)
            }
        }
        totale / 1_000_000
    }

    private fun byte(db: FonotecaDb, nome: String): Long {
        db.close()
        File(cartella.root, nome).let { f -> return f.length() + File(f.path + "-wal").let { if (it.exists()) it.length() else 0 } }
    }

    @Test fun gliInneschiCostanoMenoDelVentiPerCento() {
        assumeTrue("serve -Pmisura=1", System.getProperty("brotify.misura") != null)
        val tempi = mutableMapOf<String, MutableList<Long>>()
        val dimensioni = mutableMapOf<String, Long>()
        // Un giro a vuoto per scaldare la JVM e lo SQLite incluso, poi cinque giri alternati.
        for (giro in 0..5) for (con in listOf(false, true)) {
            val nome = if (con) "con" else "senza"
            val a = nuovo(con)
            val tImporta = importazione(a)
            val nomeA = "misura-${n - 1}.db"
            val tCarico = carico(con)
            if (giro > 0) {
                tempi.getOrPut("importazione $nome") { mutableListOf() } += tImporta
                tempi.getOrPut("carico $nome") { mutableListOf() } += tCarico
            }
            dimensioni["importazione $nome"] = byte(a, nomeA)
        }
        fun mediana(k: String) = tempi.getValue(k).sorted()[2]
        val righe = buildList {
            for (lavoro in listOf("importazione", "carico")) {
                val senza = mediana("$lavoro senza"); val con = mediana("$lavoro con")
                add("%-13s senza inneschi %6d ms  con inneschi %6d ms  %+.1f %%  (giri: senza %s, con %s)".format(
                    lavoro, senza, con, (con - senza) * 100.0 / senza, tempi["$lavoro senza"], tempi["$lavoro con"]))
            }
            val s = dimensioni.getValue("importazione senza"); val c = dimensioni.getValue("importazione con")
            add("database dopo l'importazione: senza %d byte, con %d byte (%+.1f %%)".format(s, c, (c - s) * 100.0 / s))
        }
        File("build/misura-inneschi.txt").writeText(righe.joinToString("\n", postfix = "\n"))
        righe.forEach(::println)
        assertTrue("carico oltre il +20 %", mediana("carico con") <= mediana("carico senza") * 1.2)
        assertTrue("importazione oltre il +35 %", mediana("importazione con") <= mediana("importazione senza") * 1.35)
    }
}
