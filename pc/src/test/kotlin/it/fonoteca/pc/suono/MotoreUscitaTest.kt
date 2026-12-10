package it.fonoteca.pc.suono

import it.fonoteca.pc.suono.BancoMotore.Companion.brano
import it.fonoteca.pc.suono.MotivoCambio.AUTO
import it.fonoteca.pc.suono.MotivoCambio.COMANDO
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Il Motore quando il mondo fuori cambia (W6c, prima della seconda anteprima): l'uscita audio che non si apre o si
 * perde (cuffie staccate), la pausa lunga con l'indirizzo scaduto, la rete che cade a metà brano. Uscite finte che si
 * guastano a comando, toni WAV locali, risolutore finto: niente casse, niente rete.
 */
class MotoreUscitaTest {
    @get:Rule val cartella = TemporaryFolder()
    private lateinit var banco: BancoMotore
    private val f = Decodificatore.FREQUENZA
    private lateinit var wav: File
    private lateinit var registro: RegistratoreWav
    private val uscite = UsciteGuastabili()

    @Before fun prepara() {
        assumeTrue("ffmpeg.exe c'è solo per Windows", System.getProperty("os.name").startsWith("Windows"))
        banco = BancoMotore(cartella)
        wav = cartella.newFile("uscita.wav")
        registro = RegistratoreWav(wav)
    }

    @After fun chiudi() { if (::banco.isInitialized) banco.close() }

    private fun tono(id: String, hz: Int, secondi: Int) =
        brano(id, secondi).also { banco.suonabile(id, banco.tono(id, hz, secondi), secondi * 1000L) }

    private fun chiudiERegistrazione(m: Motore, chi: ChiComanda): FloatArray {
        m.close(); registro.close()
        assertEquals("eventi solo sul thread di prova", 0, chi.fuoriThread.get())
        return banco.leggiWav(wav)
    }

    @Test fun senzaUscitaAllAvvioIlPlaySiFermaSenzaRichiesteEIlPlayDopoRiprova() {
        uscite.senzaDispositivi = true
        val chi = ChiComanda(listOf(tono("a", 440, 2)))
        val m = banco.motore(registro, chi, uscite::apri)
        chi.suona(0)
        chi.aspetta("fermata per l'uscita") { chi.fermate.isNotEmpty() }
        Thread.sleep(300)
        assertEquals(listOf("a" to MotivoFermata.USCITA_AUDIO), chi.fermate.toList())
        assertEquals("senza uscita nessuna richiesta alla rete", emptyList<String>(), banco.risolutore.chiesti.toList())
        assertFalse(m.suona)
        assertEquals("a", m.branoCorrente?.id)
        // Le cuffie arrivano: il play dopo apre l'uscita predefinita e suona.
        uscite.senzaDispositivi = false
        m.riprendi()
        chi.aspettaFine()
        assertEquals(1, uscite.aperture.get())
        assertEquals(listOf("a"), banco.risolutore.chiesti.toList())
        assertEquals(listOf("a" to COMANDO), chi.cambi.toList())
        val x = chiudiERegistrazione(m, chi)
        assertTrue("dopo il secondo play suona: ${banco.db(x, 0, x.size)} dB", banco.db(x, 0, x.size) > -20)
    }

    @Test fun lUscitaPersaMentreSuonaMetteInPausaLaChiudeEIlPlayNeApreUnaNuovaDaDovEra() {
        val chi = ChiComanda(listOf(tono("a", 440, 5)))
        val m = banco.motore(registro, chi, uscite::apri)
        chi.suona(0)
        chi.aspetta("suona da un secondo e mezzo") { m.posizioneMs > 1500 }
        uscite.guasta = true
        chi.aspetta("fermata per l'uscita") { chi.fermate.isNotEmpty() }
        assertEquals(listOf("a" to MotivoFermata.USCITA_AUDIO), chi.fermate.toList())
        assertFalse("in pausa, non in silenzio su un'uscita finta", m.suona)
        assertEquals("l'uscita persa si chiude", 1, uscite.chiuse.get())
        val dove = m.posizioneMs
        assertTrue("ferma dove si era: $dove", dove in 1400..2500)
        Thread.sleep(500)
        assertEquals("in pausa la posizione non scappa", dove, m.posizioneMs)
        val prima = chi.posizioni.size
        m.riprendi()
        chi.aspettaFine()
        assertEquals("al play un'uscita nuova", 2, uscite.aperture.get())
        val dopo = chi.posizioni.drop(prima).filter { it > 0 }
        assertTrue("riparte da dov'era ($dove): $dopo", dopo.first() in dove - 100..dove + 1000)
        assertEquals("un solo brano, nessun errore", listOf("a" to COMANDO), chi.cambi.toList())
        assertTrue(chi.errori.isEmpty())
        chiudiERegistrazione(m, chi)
    }

    @Test fun dopoUnaPausaLungaIlPlayRiapreDaDovEraConUnIndirizzoNuovo() {
        // L'indirizzo vecchio è un tono a 440 Hz; quello nuovo, dopo "dimentica", a 660 Hz: si sente quale suona.
        val vecchio = banco.tono("vecchio", 440, 10)
        val nuovo = banco.tono("nuovo", 660, 10)
        banco.risolutore.sorgenti["a"] = { Sorgente((if (banco.risolutore.dimenticati.isEmpty()) vecchio else nuovo).path, 10_000L, null) }
        val chi = ChiComanda(listOf(brano("a", 10)))
        val m = banco.motore(registro, chi, pausaLungaMs = 400)
        chi.suona(0)
        chi.aspetta("suona da un secondo") { m.posizioneMs > 1000 }
        // Una pausa breve non rifà niente.
        m.pausa(); Thread.sleep(50); m.riprendi()
        chi.aspetta("suona da due secondi") { m.posizioneMs > 2000 }
        assertEquals(emptyList<String>(), banco.risolutore.dimenticati.toList())
        m.pausa()
        Thread.sleep(900)
        val dove = m.posizioneMs
        val prima = chi.posizioni.size
        m.riprendi()
        chi.aspetta("di nuovo avanti") { m.posizioneMs > dove + 1500 }
        assertEquals("l'indirizzo vecchio si dimentica", listOf("a"), banco.risolutore.dimenticati.toList())
        assertEquals("una risoluzione nuova, una sola", listOf("a", "a"), banco.risolutore.chiesti.toList())
        val dopo = chi.posizioni.drop(prima).filter { it > 0 }
        assertTrue("riparte da dov'era ($dove): $dopo", dopo.all { it >= dove - 100 } && dopo.first() < dove + 1000)
        assertTrue("non è un errore: ${chi.errori}", chi.errori.isEmpty())
        val giunto = m.misure.eventi.last { it.first.startsWith("salto a") }.second.toInt()
        val x = chiudiERegistrazione(m, chi)
        // Prima del salto il motore scrive silenzio finché FFmpeg non apre l'indirizzo nuovo, più a lungo col PC carico:
        // il tono vecchio si misura prima di quel silenzio, non a distanza fissa dal salto (falliva sotto carico).
        val passo = f / 50
        var fineVecchio = giunto
        while (fineVecchio - passo > f && banco.db(x, fineVecchio - passo, fineVecchio) < -70) fineVecchio -= passo
        assertEquals("prima della pausa l'indirizzo vecchio", 440.0, banco.frequenza(x, fineVecchio - f / 2, fineVecchio - f / 8), 5.0)
        assertEquals("dopo la pausa quello nuovo", 660.0, banco.frequenza(x, giunto + f / 4, giunto + f), 5.0)
    }

    @Test fun laReteCheCadeAMetaBranoSiRiprovaUnaVoltaPoiSiSaltaSenzaCicli() {
        val a = banco.tono("a", 440, 4)
        // Intestazione da 4 s ma ne arriva 1, con la durata da 8: FFmpeg finisce presto come quando la rete cade.
        val troncato = File(cartella.root, "a-troncato.wav").apply { writeBytes(a.readBytes().copyOf(44 + f * 4)) }
        banco.risolutore.sorgenti["a"] = { Sorgente(troncato.path, 8000L, null) }
        val chi = ChiComanda(listOf(brano("a", 8), tono("b", 550, 2)))
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspettaFine()
        Thread.sleep(1000)
        // b si prepara in anticipo (a dice 8 s): conta quante volte si è chiesto ciascuno, non l'ordine.
        val chiesti = banco.risolutore.chiesti.toList()
        assertEquals("a riprovato una volta sola: $chiesti", 2, chiesti.count { it == "a" })
        assertEquals("b chiesto una volta: $chiesti", 1, chiesti.count { it == "b" })
        assertEquals(listOf("a"), banco.risolutore.dimenticati.toList())
        assertEquals(listOf("a" to false), chi.errori.toList())
        assertEquals(listOf("a" to COMANDO, "b" to AUTO), chi.cambi.toList())
        assertTrue(chi.fermate.isEmpty())
        chiudiERegistrazione(m, chi)
    }

    @Test fun laSentinellaVedeUnaLineaFermaMaNonUnaPausa() {
        var ora = 0L
        val s = SentinellaLinea(massimoNs = 2_000, orologio = { ora })
        s.riparti(); s.controlla(10)
        ora = 1_500; s.controlla(10)
        ora = 1_900; s.controlla(20) // avanza: si riparte a contare
        ora = 3_800; s.controlla(20)
        ora = 4_000; assertThrows(UscitaPersa::class.java) { s.controlla(20) }
        // Dopo una pausa lunga si riparte da capo: lo stesso numero non conta come linea ferma.
        ora = 1_000_000; s.riparti(); s.controlla(20)
        ora = 1_001_000; s.controlla(20)
    }
}
