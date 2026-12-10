package it.fonoteca.dati

import it.fonoteca.account.StatoAccount
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.idDaSalvare
import it.fonoteca.sorgenti.Fonte
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Salvare dall'app la playlist di un altro utente (passo S2): diventa una playlist seguita della Libreria con i brani
 * che la pagina ha caricato, una sola anche salvandola più volte, e si toglie. Nessuna richiesta di rete.
 */
class SalvaPlaylistSeguitaTest {
    @get:Rule val cartella = TemporaryFolder()
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val db by lazy { apriDatabasePc(cartella.root.resolve("fonoteca.db")) }
    private val libreria by lazy { Libreria(db, ambito, cartella.root) { false } }

    @After fun chiudi() { ambito.cancel(); db.close() }

    private fun brano(n: Int) = Brano(Fonte.YOUTUBE_MUSIC, "id$n", "Brano $n", listOf("Artista $n"), "Album", 180, "https://esempio.invalid/$n.jpg")
    private val brani = listOf(brano(3), brano(1), brano(2), brano(1))

    private suspend fun salva(id: String = "VLPLsera") =
        libreria.salvaPlaylistSeguita(id, "Sera", "Marta", "https://esempio.invalid/sera.jpg", brani).await()

    @Test fun salvataDiventaUnaPlaylistSeguitaConIBraniDellaPagina() = runBlocking {
        val id = salva()
        val p = db.copia().playlist().single()
        assertEquals(id, p.id)
        assertEquals("Sera", p.nome)
        assertEquals("youtube", p.origine)
        assertTrue(p.seguita)
        assertEquals("Marta", p.autore)
        assertEquals("VLPLsera", p.idEsterno)
        assertEquals("https://esempio.invalid/sera.jpg", p.copertina)
        assertEquals("codice per l'allineamento", "ext:VLPLsera", p.uid)
        // Stessi brani nello stesso ordine della pagina, doppioni compresi, e i brani nel catalogo.
        assertEquals(listOf("yt:id3", "yt:id1", "yt:id2", "yt:id1"), db.playlist().voci(id).map { it.chiaveBrano })
        assertEquals(listOf("Brano 3", "Brano 1", "Brano 2", "Brano 1"), db.playlistViste().brani(id).first().map { it.titolo })
        // In Libreria (e nella barra laterale del PC) come le altre seguite.
        val riassunto = db.playlistViste().tutte().first().single()
        assertTrue(riassunto.seguita)
        assertEquals(4, riassunto.brani)
    }

    @Test fun laPaginaSaSeEGiaSalvata() = runBlocking {
        assertNull(libreria.playlistSalvata("VLPLsera").first())
        val id = salva()
        assertEquals(id, libreria.playlistSalvata("VLPLsera").first())
        assertNull(libreria.playlistSalvata("VLPLaltra").first())
    }

    @Test fun salvataDueVolteRestaUnaSola() = runBlocking {
        val prima = salva()
        val seconda = libreria.salvaPlaylistSeguita("VLPLsera", "Sera di nuovo", null, null, brani.take(1)).await()
        assertEquals(prima, seconda)
        val p = db.copia().playlist().single()
        assertEquals("Sera", p.nome)
        assertEquals(4, db.playlist().voci(prima).size)
        // Anche con cinque tocchi insieme.
        val insieme = (1..5).map { libreria.salvaPlaylistSeguita("VLPLnotte", "Notte", null, null, brani) }.awaitAll()
        assertEquals(1, insieme.toSet().size)
        assertEquals(listOf("Notte", "Sera"), db.copia().playlist().map { it.nome }.sorted())
    }

    @Test fun toltaSparisceDallaLibreriaEIBraniRestano() = runBlocking {
        val id = salva()
        libreria.elimina(id).join()
        assertNull(libreria.playlistSalvata("VLPLsera").first())
        assertTrue(db.copia().playlist().isEmpty())
        assertTrue(db.playlist().voci(id).isEmpty())
        assertEquals(3, db.copia().brani().size)
        // E si può salvare di nuovo.
        val nuova = salva()
        assertEquals(nuova, libreria.playlistSalvata("VLPLsera").first())
    }

    @Test fun lIdEsternoEQuelloDiYouTubeMusicSenzaIBraniCheTiPiacciono() {
        assertEquals("VLPLsera", Libreria.idEsternoYouTube("PLsera"))
        assertEquals("VLPLsera", Libreria.idEsternoYouTube("VLPLsera"))
        assertEquals("VLRDCLAKx", Libreria.idEsternoYouTube("RDCLAKx"))
        assertNull(Libreria.idEsternoYouTube("VLLM"))
        assertNull(Libreria.idEsternoYouTube("LM"))
    }

    @Test fun leProprieDellAccountNonSiSalvano() {
        val collegato = StatoAccount(collegato = true, nome = "Claudio Rossi")
        // Di altri, dalla ricerca: si salva, anche con l'account collegato.
        assertEquals("VLPLsera", idDaSalvare(Destinazione.DiPlaylist("PLsera", "Sera", autore = "Marta"), collegato))
        assertEquals("VLPLsera", idDaSalvare(Destinazione.DiPlaylist("PLsera", "Sera", autore = "Claudio Rossi"), StatoAccount()))
        // Proprie: aperte dalle playlist dell'account, o con l'autore uguale al nome dell'account.
        assertNull(idDaSalvare(Destinazione.DiPlaylist("PLmia", "Mia", dellAccount = true), StatoAccount()))
        assertNull(idDaSalvare(Destinazione.DiPlaylist("PLmia", "Mia", autore = " claudio rossi "), collegato))
        assertNull(idDaSalvare(Destinazione.DiPlaylist("VLLM", "Brani che ti piacciono"), collegato))
    }
}
