package it.fonoteca.allineamento

import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * "Allineo… 1.200 di 3.400" (Z8): con più blocchi il motore dice quanti elementi sono passati su quanti, dal totale del
 * primo blocco ([AllineamentoDao.quanteNovita]); finito il giro la riga torna allo stato normale. Con un blocco solo
 * niente avanzamento.
 */
class MotoreAvanzamentoTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private fun dispositivo(id: String) = DispositivoDiProva(id, cartella.root, quantiPerBlocco = 5).also { aperti += it }

    /** La conversazione di prova, guardando l'avanzamento di chi chiama a ogni messaggio. */
    private class Osservata(private val dentro: ConversazioneAllineamento, private val guarda: () -> Unit) : ConversazioneAllineamento {
        override suspend fun invia(messaggio: MessaggioAllineamento) {
            guarda()
            dentro.invia(messaggio)
        }

        override suspend fun ricevi(lunga: Boolean): MessaggioAllineamento = dentro.ricevi(lunga).also { guarda() }
    }

    @Test fun piuBlocchiDannoFattiSuTotale() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        telefono.brani(*(1..30).toList().toIntArray())
        (1..30).forEach { telefono.cuore(it) }
        val segni = telefono.db.allineamento().tutti().size
        assertEquals(segni, telefono.db.allineamento().quanteNovita(-1, 0))
        val numeri = telefono.db.allineamento().tutti().map { it.numero }.sorted()
        assertEquals(segni - 5, telefono.db.allineamento().quanteNovita(numeri[4], 0))
        assertEquals(0, telefono.db.allineamento().quanteNovita(numeri.last(), 0))

        val visti = mutableListOf<Avanzamento>()
        val conversazione = Osservata(ConversazioneDiProva(telefono, pc)) { pc.motore.avanzamento.value[telefono.id]?.let(visti::add) }
        assertTrue(pc.motore.chiama(conversazione, telefono.id, "Telefono") is EsitoAllineamento.PrimaUnioneDaConfermare)
        assertTrue("$visti", visti.isNotEmpty())
        assertTrue("$visti", visti.all { it.totale == segni && it.fatti in 1..segni })
        assertEquals(visti.map { it.fatti }.sorted(), visti.map { it.fatti })
        assertEquals(emptyMap<String, Avanzamento>(), pc.motore.avanzamento.value)
    }

    @Test fun unBloccoSoloNienteAvanzamento() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        telefono.brani(1, 2)
        telefono.cuore(1)
        val visti = mutableListOf<Avanzamento>()
        val conversazione = Osservata(ConversazioneDiProva(telefono, pc)) { pc.motore.avanzamento.value[telefono.id]?.let(visti::add) }
        pc.motore.chiama(conversazione, telefono.id, "Telefono")
        assertEquals(emptyList<Avanzamento>(), visti)
    }
}
