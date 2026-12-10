package it.fonoteca.allineamento

import it.fonoteca.dati.Libreria
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
 * Una playlist di altri salvata dall'app (passo S2) passa fra telefono e PC come le altre seguite, con il protocollo
 * di oggi: salvata da una parte compare dall'altra con i suoi brani, tolta da una parte sparisce dall'altra.
 */
class SalvaPlaylistAllineamentoTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        ambito.cancel()
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private fun dispositivo(id: String) = DispositivoDiProva(id, cartella.root).also { aperti += it }
    private fun libreria(d: DispositivoDiProva) = Libreria(d.db, ambito, d.dati) { false }
    private fun brano(n: Int) = Brano(Fonte.YOUTUBE_MUSIC, "id$n", "Brano $n", listOf("Artista"), "Album", 200, null)

    private suspend fun allineati(pc: DispositivoDiProva, telefono: DispositivoDiProva) {
        val esito = allinea(pc, telefono)
        assertTrue("$esito", esito is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
    }

    @Test fun salvataSulTelefonoArrivaSulPcEToltaSulPcSparisceDalTelefono() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        telefono.brani(1)
        telefono.playlist("Corsa", 1)
        unisci(pc, telefono)

        // Brani che il PC non ha ancora: arrivano con la playlist.
        libreria(telefono).salvaPlaylistSeguita("VLPLsera", "Sera", "Marta", "https://esempio.invalid/sera.jpg",
            listOf(brano(7), brano(5), brano(7))).await()
        allineati(pc, telefono)
        val arrivata = pc.db.copia().playlist().single { it.idEsterno == "VLPLsera" }
        assertTrue(arrivata.seguita)
        assertEquals("Sera", arrivata.nome)
        assertEquals("youtube", arrivata.origine)
        assertEquals("Marta", arrivata.autore)
        assertEquals("https://esempio.invalid/sera.jpg", arrivata.copertina)
        assertEquals(listOf("yt:id7", "yt:id5", "yt:id7"), pc.db.playlist().voci(arrivata.id).map { it.chiaveBrano })

        // Sul PC risulta già salvata: salvarla anche lì non fa un doppione, né qui né sul telefono.
        assertEquals(arrivata.id, libreria(pc).playlistSalvata("VLPLsera").first())
        assertEquals(arrivata.id, libreria(pc).salvaPlaylistSeguita("VLPLsera", "Sera", null, null, listOf(brano(5))).await())
        allineati(pc, telefono)
        assertEquals(listOf("Corsa", "Sera"), telefono.nomi())

        libreria(pc).elimina(arrivata.id).join()
        allineati(pc, telefono)
        assertNull(libreria(telefono).playlistSalvata("VLPLsera").first())
        assertEquals(listOf("Corsa"), telefono.nomi())
    }
}
