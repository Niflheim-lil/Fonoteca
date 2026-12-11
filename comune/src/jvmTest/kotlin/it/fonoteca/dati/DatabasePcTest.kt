package it.fonoteca.dati

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Il database sul PC, con lo SQLite incluso (apriDatabasePc): le stesse regole di DatabaseTest sul telefono, più
 * l'apertura di un fonoteca.db vero preso dall'emulatore con la versione di prima del modulo comune.
 */
class DatabasePcTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<FonotecaDb>()

    private fun apri(nome: String = "fonoteca.db") = apriDatabasePc(cartella.root.resolve(nome)).also { aperti += it }
    @After fun chiudi() = aperti.forEach { it.close() }

    @Test fun numeriBtyProgressiviConCinquantaArchiviazioniInsieme() = runTest {
        val db = apri()
        db.brani().salvaTutti((1..50).map(::branoDiProva))
        // Cinquanta archiviazioni contemporanee su thread veri: ogni brano un numero diverso, da 1 a 50.
        val numeri = withContext(Dispatchers.Default) {
            (1..50).map { n -> async { db.catalogo().archivia("yt:id$n", n.toLong()) } }.awaitAll()
        }
        assertEquals((1..50).toList(), numeri.sorted())
    }

    @Test fun unNumeroToltoNonSiRiusa() = runTest {
        val db = apri()
        db.brani().salvaTutti((1..3).map(::branoDiProva))
        val a = db.catalogo().archivia("yt:id1", 1)
        val b = db.catalogo().archivia("yt:id2", 2)
        db.catalogo().segnaRimosso(b, 5)
        assertEquals(1, db.catalogo().archiviati().first().size)
        // Tolto l'ultimo numero, il brano nuovo non lo riprende: va oltre.
        assertEquals(3, db.catalogo().archivia("yt:id3", 6))
        // Riarchiviare il brano tolto gli ridà il suo numero di prima.
        assertEquals(b, db.catalogo().archivia("yt:id2", 7))
        assertEquals(a, db.catalogo().archivia("yt:id1", 8))
        assertEquals(3, db.catalogo().archiviati().first().size)
    }

    @Test fun eliminandoUnaPlaylistSeneVannoLeSueVoci() = runTest {
        val db = apri()
        db.brani().salvaTutti((1..3).map(::branoDiProva))
        val id = db.playlist().crea(PlaylistEntita(nome = "Sera", origine = "fonoteca", creataIl = 0, modificataIl = 0))
        db.playlist().impostaBrani(id, listOf("yt:id1", "yt:id2", "yt:id3"), 1)
        db.playlist().impostaBrani(id, listOf("yt:id3", "yt:id1", "yt:id2"), 2)
        assertEquals(listOf("yt:id3", "yt:id1", "yt:id2"), db.playlist().voci(id).map { it.chiaveBrano })
        db.playlist().elimina(id)
        // La cascata della chiave esterna: nessuna voce orfana, i brani restano.
        assertTrue(db.copia().vociPlaylist().isEmpty())
        assertEquals(3, db.copia().brani().size)
    }

    /** Compito 62: l'immagine originale di un'importazione si aggiorna, ma non copre mai quella scelta a mano. */
    @Test fun lImmagineOriginaleNonCopreQuellaSceltaAMano() = runTest {
        val db = apri()
        val importata = db.playlist().crea(PlaylistEntita(nome = "Da link", origine = "spotify", creataIl = 0, modificataIl = 5, seguita = true))
        val mia = db.playlist().crea(PlaylistEntita(nome = "Mia", origine = "spotify", creataIl = 0, modificataIl = 5,
            copertina = "file:/dati/immagini-playlist/playlist-2-1.jpg"))
        db.playlist().immagineOriginale(importata, "https://esempio.invalid/vecchia.jpg")
        db.playlist().immagineOriginale(importata, "https://esempio.invalid/nuova.jpg")
        db.playlist().immagineOriginale(mia, "https://esempio.invalid/nuova.jpg")
        val p = db.copia().playlist().associateBy { it.id }
        assertEquals("https://esempio.invalid/nuova.jpg", p.getValue(importata).copertina)
        assertEquals("file:/dati/immagini-playlist/playlist-2-1.jpg", p.getValue(mia).copertina)
        // Nessuna playlist salta in cima alla Libreria solo per l'immagine.
        assertEquals(listOf(5L, 5L), p.values.map { it.modificataIl })
    }

    @Test fun codaSalvataERipresaDopoLaRiapertura() = runTest {
        val primo = apri()
        primo.brani().salvaTutti((1..3).map(::branoDiProva))
        primo.coda().sostituisci(listOf("yt:id2", "yt:id3", "yt:id1"))
        primo.close()
        val secondo = apri()
        assertEquals(listOf("yt:id2", "yt:id3", "yt:id1"), secondo.coda().voci().map { it.chiaveBrano })
        secondo.coda().sostituisci(emptyList())
        assertTrue(secondo.coda().voci().isEmpty())
    }

    /**
     * fonoteca.db (con -wal e -shm) della variante misura 0.1.0-misura, commit 00e87bf, su emulatore API 34: 2000 brani
     * finti di SeminaAllAvvio più preferiti, playlist, ascolti, coda e abbinamenti finti. I numeri attesi sono quelli
     * letti con python sqlite3 sullo stesso file.
     */
    @Test fun ilDatabaseDelTelefonoSiApreSulPcConGliStessiDati() = runTest {
        copiaDiProva("fonoteca.db-wal", cartella.root)
        copiaDiProva("fonoteca.db-shm", cartella.root)
        val file = copiaDiProva("fonoteca.db", cartella.root)
        val db = apri()
        val d = db.copia()
        assertEquals(2000, d.brani().size)
        assertEquals(2000, d.catalogo().size)
        assertEquals(listOf(7, 2000), d.catalogo().filter { it.rimossoIl != null }.map { it.fnt })
        assertEquals(1998, db.catalogo().archiviati().first().size)
        assertEquals(2, d.playlist().size)
        assertEquals(7, d.vociPlaylist().size)
        assertEquals(listOf("yt:prova4", "yt:prova2", "yt:prova9", "yt:prova5"), db.playlist().voci(1).map { it.chiaveBrano })
        assertEquals(listOf("yt:prova20", "yt:prova21", "yt:prova22", "yt:prova23", "yt:prova24", "yt:prova25"), db.coda().voci().map { it.chiaveBrano })
        assertEquals(8, d.ascolti().size)
        assertEquals(3, d.preferitiBrani().size)
        assertEquals(1, d.album().size)
        assertEquals(1, d.preferitiAlbum().size)
        assertEquals(4, d.abbinamenti().size)
        // Il numero 2000 è stato tolto ma resta riservato: il brano archiviato dopo prende il 2001.
        db.brani().salva(branoDiProva(1))
        assertEquals(2001, db.catalogo().archivia("yt:id1", 1))
        db.close()
        // Il file era alla versione 4 (impronta 9e37a5ed...): migrato alla 6 con le migrazioni scritte a mano (fasi 5 e 7),
        // senza ricreare niente (i numeri sopra sono quelli di prima).
        val connessione = BundledSQLiteDriver().open(file.absolutePath)
        try {
            connessione.prepare("PRAGMA user_version").use { assertTrue(it.step()); assertEquals(6L, it.getLong(0)) }
            connessione.prepare("SELECT identity_hash FROM room_master_table WHERE id = 42").use {
                assertTrue(it.step()); assertEquals("a11c796d0fbb74467b98f4f3686d5c01", it.getText(0))
            }
            connessione.prepare("PRAGMA quick_check").use { assertTrue(it.step()); assertEquals("ok", it.getText(0)) }
        } finally {
            connessione.close()
        }
    }
}
