package it.fonoteca.pc.suono

import it.fonoteca.pc.suono.BancoMotore.Companion.brano
import it.fonoteca.sorgenti.Brano
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Il motore del PC con brani finti (toni in file WAV locali) e FFmpeg vero, senza rete né casse: passaggio senza
 * pause, dissolvenza in fila che scende e risale liscia, pausa e salto senza clic (l'incrocio vero in MotoreIncrocioTest). Chi comanda è finto ([ChiComanda]): a ogni
 * cambio dice il brano dopo nella lista.
 */
class MotoreTest {
    @get:Rule val cartella = TemporaryFolder()
    private lateinit var banco: BancoMotore
    private val f = Decodificatore.FREQUENZA

    @Before fun prepara() {
        assumeTrue("ffmpeg.exe c'è solo per Windows", System.getProperty("os.name").startsWith("Windows"))
        banco = BancoMotore(cartella)
    }

    @After fun chiudi() { if (::banco.isInitialized) banco.close() }

    /** I brani [file] (id → tono) diventano suonabili con la durata nota. */
    private fun coda(vararg file: Pair<String, Pair<File, Int>>): List<Brano> =
        file.map { (id, t) -> banco.suonabile(id, t.first, t.second * 1000L); brano(id, t.second) }

    @Test fun passaggioSenzaPauseConLaDissolvenzaSpenta() {
        val coda = coda("a" to (banco.tono("a", 440, 3) to 3), "b" to (banco.tono("b", 660, 3) to 3))
        val wav = cartella.newFile("uscita.wav")
        val r = RegistratoreWav(wav)
        val chi = ChiComanda(coda)
        val m = banco.motore(r, chi)
        chi.suona(0)
        chi.aspettaFine(); m.close(); r.close()
        assertEquals("silenzio fra i due brani", listOf(0L), m.misure.passaggi.toList())
        assertEquals(0, m.misure.sottoalimentazioni)
        val x = banco.leggiWav(wav)
        assertEquals("durata totale: due brani da 3 s, niente di più", 6.0, x.size.toDouble() / f, 0.03)
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    /**
     * Senza incrocio (qui "ripeti uno": il successivo è lo stesso brano, come sul telefono) la dissolvenza resta in fila:
     * il brano scende fino al silenzio e quello dopo risale.
     */
    @Test fun senzaIncrocioLaDissolvenzaScendeFinoAlSilenzioERisale() {
        val a = coda("a" to (banco.tono("a", 440, 3) to 3)).single()
        val wav = cartella.newFile("uscita.wav")
        val r = RegistratoreWav(wav)
        val chi = ChiComanda()
        val m = banco.motore(r, chi)
        m.dissolvenzaSecondi = 1 // un secondo di uscita e uno di entrata
        m.apri(a); m.impostaSuccessivo(a)
        chi.aspetta("di nuovo a, da solo") { chi.cambi.size == 2 }
        m.impostaSuccessivo(null)
        chi.aspettaFine(); m.close(); r.close()
        assertEquals("nessun incrocio", 0, m.misure.eventi.count { it.first.startsWith("incrocio") })
        val x = banco.leggiWav(wav)
        val giunto = m.misure.eventi.last { it.first.startsWith("inizio") }.second.toInt()
        val pieno = banco.db(x, f / 2, f)                       // a metà del primo brano, prima della dissolvenza
        // Ogni 50 ms nell'ultimo secondo il volume scende, nel primo secondo del successivo sale.
        val prima = (0 until 20).map { k -> banco.db(x, giunto - f + k * f / 20, giunto - f + (k + 1) * f / 20) }
        val dopo = (0 until 20).map { k -> banco.db(x, giunto + k * f / 20, giunto + (k + 1) * f / 20) }
        prima.zipWithNext().forEach { (p, q) -> assertTrue("in uscita il volume non deve risalire: $prima", q <= p + 0.3) }
        dopo.zipWithNext().forEach { (p, q) -> assertTrue("in entrata il volume non deve riscendere: $dopo", q >= p - 0.3) }
        assertTrue("alla fine del primo brano si arriva al silenzio: ${prima.last()}", prima.last() < pieno - 40)
        assertTrue("il secondo parte dal silenzio: ${dopo.first()}", dopo.first() < pieno - 40)
        assertEquals("a metà dissolvenza circa -22 dB", pieno - 22.5, banco.db(x, giunto - f / 2 - f / 40, giunto - f / 2 + f / 40), 3.0)
        assertTrue("dopo l'entrata il volume è pieno", banco.db(x, giunto + f + f / 10, giunto + f + f / 2) > pieno - 0.5)
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun pausaESaltoSenzaClic() {
        val coda = coda("a" to (banco.tono("a", 330, 8) to 8))
        val wav = cartella.newFile("uscita.wav")
        val r = RegistratoreWav(wav)
        val chi = ChiComanda(coda)
        val m = banco.motore(r, chi)
        chi.suona(0)
        Thread.sleep(1500); m.pausa(); Thread.sleep(600)
        assertTrue("in pausa", !m.suona)
        val ferma = m.posizioneMs
        Thread.sleep(400)
        assertEquals("in pausa la posizione non avanza", ferma, m.posizioneMs)
        m.riprendi(); Thread.sleep(800)
        m.salta(5000); Thread.sleep(1500)
        assertTrue("dopo il salto a 5 s si è oltre i 5 s: ${m.posizioneMs}", m.posizioneMs in 5000..7000)
        chi.aspettaFine(); m.close(); r.close()
        assertEquals(1, m.misure.salti.size)
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun comandiRapidiNonLascianoFfmpegAperti() {
        val coda = coda("a" to (banco.tono("a", 440, 6) to 6), "b" to (banco.tono("b", 550, 6) to 6), "c" to (banco.tono("c", 660, 6) to 6))
        val r = RegistratoreWav(cartella.newFile("uscita.wav"))
        val chi = ChiComanda(coda)
        val m = banco.motore(r, chi)
        // Una raffica di comandi, come chi tocca in fretta: nuove code, successivo, salti, pausa, stop.
        chi.suona(0); Thread.sleep(150); chi.suona(1); m.prossimo(); m.salta(3000); Thread.sleep(400)
        m.pausa(); m.salta(1000); m.riprendi(); m.prossimo(); Thread.sleep(300); chi.suona(2, 2000); Thread.sleep(500)
        assertEquals("dopo la raffica suona il terzo brano", "c", m.branoCorrente?.id)
        m.ferma(); Thread.sleep(500)
        assertEquals("fermato: nessun FFmpeg aperto", 0L, banco.ffmpegFigli())
        chi.suona(0); Thread.sleep(600)
        m.close(); r.close(); Thread.sleep(1500)
        assertEquals("chiuso: nessun FFmpeg aperto", 0L, banco.ffmpegFigli())
        assertEquals("eventi solo sul thread di prova", 0, chi.fuoriThread.get())
    }
}
