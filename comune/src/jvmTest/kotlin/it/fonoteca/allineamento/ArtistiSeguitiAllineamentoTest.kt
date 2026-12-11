package it.fonoteca.allineamento

import it.fonoteca.dati.ArtistaSeguito
import it.fonoteca.dati.Copia
import it.fonoteca.dati.EsitoRipristino
import it.fonoteca.dati.Libreria
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Gli artisti seguiti (11/12/2026) passano fra telefono e PC come i preferiti: seguito da una parte compare dall'altra
 * con nome e foto, tolto da una parte sparisce dall'altra; e tornano con la copia di sicurezza.
 */
class ArtistiSeguitiAllineamentoTest {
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

    private suspend fun allineati(pc: DispositivoDiProva, telefono: DispositivoDiProva) {
        val esito = allinea(pc, telefono)
        assertTrue("$esito", esito is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
    }

    @Test fun seguitoSulTelefonoArrivaSulPcEToltoSulPcSparisceDalTelefono() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        telefono.brani(1)
        telefono.cuore(1)
        unisci(pc, telefono)

        libreria(telefono).cambiaArtistaSeguito("UCsalmo", "Salmo", "https://esempio.invalid/salmo.jpg", true).join()
        allineati(pc, telefono)
        assertEquals(listOf(ArtistaSeguito("UCsalmo", "Salmo", "https://esempio.invalid/salmo.jpg",
            telefono.db.copia().artistiSeguiti().single().quando)), pc.db.copia().artistiSeguiti())
        assertTrue(libreria(pc).artistaSeguito("UCsalmo").first())

        libreria(pc).cambiaArtistaSeguito("UCsalmo", "Salmo", null, false).join()
        allineati(pc, telefono)
        assertFalse(libreria(telefono).artistaSeguito("UCsalmo").first())
        assertTrue(telefono.db.copia().artistiSeguiti().isEmpty())
    }

    @Test fun seguitiInPrimaUnioneDaTutteEDuePartiRestanoTutti() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        libreria(pc).cambiaArtistaSeguito("UClazza", "Lazza", null, true).join()
        libreria(telefono).cambiaArtistaSeguito("UCsalmo", "Salmo", null, true).join()
        unisci(pc, telefono)
        uguali(pc, telefono)
        assertEquals(setOf("UClazza", "UCsalmo"), pc.db.copia().artistiSeguiti().map { it.id }.toSet())
    }

    @Test fun laCopiaDiSicurezzaLiPortaConSe() = runBlocking {
        val vecchio = dispositivo("vecchio")
        libreria(vecchio).cambiaArtistaSeguito("UCsalmo", "Salmo", null, true).join()
        val testo = Copia.esporta(vecchio.db, "0.12.0", vecchio.dati)
        val nuovo = dispositivo("nuovo")
        assertTrue(Copia.ripristina(nuovo.db, testo, nuovo.dati) is EsitoRipristino.Fatto)
        assertEquals(listOf("Salmo"), nuovo.db.copia().artistiSeguiti().map { it.nome })
        // Le copie di prima (senza il campo) si leggono ancora.
        assertTrue(Copia.leggi(testo.replace("\"artistiSeguiti\"", "\"campoIgnoto\"")).first!!.artistiSeguiti.isEmpty())
    }
}
