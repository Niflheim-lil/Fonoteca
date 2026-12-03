package it.fonoteca.pc.ui

import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.pc.CopiaPc
import it.fonoteca.pc.TestiCopiaPc
import it.fonoteca.pc.VERSIONE_PC
import it.fonoteca.ui.Avvisatore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Il comportamento di CopiaFinestra con una scelta di file finta (la finestra di Windows non si prova in automatico):
 * scelta annullata, un lavoro alla volta, esito nella sezione o come avviso. Il dispatcher "interfaccia" è
 * Unconfined, così il lavoro parte subito; il database si ferma su un lucchetto finché la prova non lo apre.
 */
class CopiaFinestraTest {
    @get:Rule val cartelle = TemporaryFolder()
    private val aperti = mutableListOf<AutoCloseable>()
    private val avvisati = mutableListOf<String>()
    private val lucchetto = CountDownLatch(1)

    @After fun chiudi() {
        lucchetto.countDown()
        aperti.reversed().forEach { it.close() }
    }

    private class SceltaFinta(var salvare: File?, var aprire: File?) : SceltaFile {
        var richieste = 0
        override fun daAprire(): File? { richieste++; return aprire }
        override fun doveSalvare(nomeProposto: String): File? { richieste++; return salvare }
    }

    private fun finestra(scelta: SceltaFile): CopiaFinestra {
        val dati = cartelle.newFolder("dati")
        val db: FonotecaDb = apriDatabasePc(File(dati, "fonoteca.db")).also { aperti += AutoCloseable { it.close() } }
        val copia = CopiaPc({ lucchetto.await(10, TimeUnit.SECONDS); db }, dati, VERSIONE_PC)
        return CopiaFinestra(copia, Avvisatore { avvisati += it }, scelta, Dispatchers.Unconfined)
    }

    private fun aspettaFine(f: CopiaFinestra) {
        val limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (f.inCorso && System.nanoTime() < limite) Thread.sleep(10)
        assertFalse("Il lavoro non è finito", f.inCorso)
    }

    @Test fun laSceltaAnnullataNonFaPartireNulla() {
        val scelta = SceltaFinta(null, null)
        val f = finestra(scelta)
        f.scegliESalva()
        f.scegliERipristina()
        assertEquals(2, scelta.richieste)
        assertFalse(f.inCorso)
        assertNull(f.messaggio)
        assertTrue(avvisati.isEmpty())
    }

    @Test fun unLavoroAllaVoltaEPoiLEsito() {
        val file = File(cartelle.newFolder("copie"), "copia.json")
        val scelta = SceltaFinta(file, null)
        val f = finestra(scelta)
        f.scegliESalva()
        assertTrue(f.inCorso)

        // Mentre il primo lavoro è in corso, il secondo non parte e il primo non viene toccato.
        assertEquals(TestiCopiaPc.IN_CORSO, runBlocking { f.salva(File(file.parentFile, "altra.json")) }.testo)
        f.scegliESalva()
        f.scegliERipristina()
        assertEquals(1, scelta.richieste)
        f.dimentica()
        assertTrue(f.inCorso)

        lucchetto.countDown()
        aspettaFine(f)
        assertTrue(file.isFile)
        assertFalse(File(file.parentFile, "altra.json").exists())
        // Pagina chiusa: l'esito arriva anche come avviso.
        assertEquals(listOf(f.messaggio), avvisati)
        assertTrue(f.messaggio!!.startsWith("Copia salvata in copia.json"))
        f.dimentica()
        assertNull(f.messaggio)
    }

    @Test fun conLaPaginaApertaNonCeAvviso() {
        val file = File(cartelle.newFolder("copie"), "copia.json")
        val f = finestra(SceltaFinta(file, null))
        lucchetto.countDown()
        f.paginaAperta(true)
        val esito = runBlocking { f.salva(file) }
        assertTrue(esito.riuscita)
        assertEquals(esito.testo, f.messaggio)
        assertTrue(avvisati.isEmpty())
    }
}
