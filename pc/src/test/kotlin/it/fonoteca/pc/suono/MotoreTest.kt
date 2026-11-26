package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Il motore del PC con brani finti (toni in file WAV locali) e FFmpeg vero, senza rete né casse: passaggio senza
 * pause, dissolvenza che scende e risale liscia, pausa e salto senza clic.
 */
class MotoreTest {
    @get:Rule val cartella = TemporaryFolder()
    private val f = Decodificatore.FREQUENZA

    @Before fun soloWindows() = assumeTrue("ffmpeg.exe c'è solo per Windows", System.getProperty("os.name").startsWith("Windows"))

    /** Un tono che finisce a fase zero (frequenza × secondi intero), così fra due toni non c'è un salto naturale. */
    private fun tono(nome: String, hz: Int, secondi: Int, ampiezza: Float = 0.5f): File {
        val file = cartella.newFile("$nome.wav")
        RegistratoreWav(file).use { w ->
            val campioni = FloatArray(f * 2)
            val pcm = ByteArray(f * 4)
            repeat(secondi) { s ->
                for (i in 0 until f) { val v = ampiezza * sin(2 * PI * hz * (s * f + i) / f).toFloat(); campioni[2 * i] = v; campioni[2 * i + 1] = v }
                aPcm16(campioni, f * 2, pcm); w.scrivi(pcm, f)
            }
        }
        return file
    }

    private fun brano(id: String, secondi: Int) = Brano(Fonte.YOUTUBE_MUSIC, id, id, listOf("Prova"), null, secondi, null)

    private fun motore(file: Map<String, File>, registro: RegistratoreWav): Motore {
        val m = Motore(LineaFinta(), { b -> Sorgente(file.getValue(b.id).path, (b.durataSecondi ?: 0) * 1000L, null) }, "Brotify-prova", registro)
        m.effetti.eqAttivo = false; m.volumeUniforme = false
        return m
    }

    private fun aspettaFine(m: Motore, massimoMs: Long = 20_000) {
        val fine = System.currentTimeMillis() + massimoMs
        Thread.sleep(300)
        while (m.branoCorrente != null && System.currentTimeMillis() < fine) Thread.sleep(20)
        assertTrue("la coda non è finita in tempo", m.branoCorrente == null)
    }

    private fun leggiWav(file: File): FloatArray {
        val b = file.readBytes()
        val bb = ByteBuffer.wrap(b, 44, b.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray((b.size - 44) / 4) { val s = bb.getShort() / 32768f; bb.getShort(); s }
    }

    private fun db(x: FloatArray, da: Int, a: Int): Double {
        var s = 0.0; for (i in da until a) s += x[i] * x[i]
        return 20 * log10(sqrt(s / (a - da)).coerceAtLeast(1e-7))
    }

    @Test fun passaggioSenzaPauseConLaDissolvenzaSpenta() {
        val file = mapOf("a" to tono("a", 440, 3), "b" to tono("b", 660, 3))
        val wav = cartella.newFile("uscita.wav")
        val r = RegistratoreWav(wav)
        val m = motore(file, r)
        m.suona(listOf(brano("a", 3), brano("b", 3)))
        aspettaFine(m); m.close(); r.close()
        assertEquals("silenzio fra i due brani", listOf(0L), m.misure.passaggi.toList())
        assertEquals(0, m.misure.sottoalimentazioni)
        val x = leggiWav(wav)
        assertEquals("durata totale: due brani da 3 s, niente di più", 6.0, x.size.toDouble() / f, 0.03)
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun laDissolvenzaScendeFinoAlSilenzioERisale() {
        val file = mapOf("a" to tono("a", 440, 3), "b" to tono("b", 660, 3))
        val wav = cartella.newFile("uscita.wav")
        val r = RegistratoreWav(wav)
        val m = motore(file, r)
        m.dissolvenzaSecondi = 1 // un secondo di uscita e uno di entrata
        m.suona(listOf(brano("a", 3), brano("b", 3)))
        aspettaFine(m); m.close(); r.close()
        val x = leggiWav(wav)
        val giunto = m.misure.eventi.last { it.first.startsWith("inizio") }.second.toInt()
        val pieno = db(x, f / 2, f)                       // a metà del primo brano, prima della dissolvenza
        // Ogni 50 ms nell'ultimo secondo il volume scende, nel primo secondo del successivo sale.
        val prima = (0 until 20).map { k -> db(x, giunto - f + k * f / 20, giunto - f + (k + 1) * f / 20) }
        val dopo = (0 until 20).map { k -> db(x, giunto + k * f / 20, giunto + (k + 1) * f / 20) }
        prima.zipWithNext().forEach { (p, q) -> assertTrue("in uscita il volume non deve risalire: $prima", q <= p + 0.3) }
        dopo.zipWithNext().forEach { (p, q) -> assertTrue("in entrata il volume non deve riscendere: $dopo", q >= p - 0.3) }
        assertTrue("alla fine del primo brano si arriva al silenzio: ${prima.last()}", prima.last() < pieno - 40)
        assertTrue("il secondo parte dal silenzio: ${dopo.first()}", dopo.first() < pieno - 40)
        assertEquals("a metà dissolvenza circa -22 dB", pieno - 22.5, db(x, giunto - f / 2 - f / 40, giunto - f / 2 + f / 40), 3.0)
        assertTrue("dopo l'entrata il volume è pieno", db(x, giunto + f + f / 10, giunto + f + f / 2) > pieno - 0.5)
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun pausaESaltoSenzaClic() {
        val file = mapOf("a" to tono("a", 330, 8))
        val wav = cartella.newFile("uscita.wav")
        val r = RegistratoreWav(wav)
        val m = motore(file, r)
        m.suona(listOf(brano("a", 8)))
        Thread.sleep(1500); m.pausa(); Thread.sleep(600)
        assertTrue("in pausa", !m.suona)
        val ferma = m.posizioneMs
        Thread.sleep(400)
        assertEquals("in pausa la posizione non avanza", ferma, m.posizioneMs)
        m.riprendi(); Thread.sleep(800)
        m.salta(5000); Thread.sleep(1500)
        assertTrue("dopo il salto a 5 s si è oltre i 5 s: ${m.posizioneMs}", m.posizioneMs in 5000..7000)
        aspettaFine(m); m.close(); r.close()
        assertEquals(1, m.misure.salti.size)
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun comandiRapidiNonLascianoFfmpegAperti() {
        val file = mapOf("a" to tono("a", 440, 6), "b" to tono("b", 550, 6), "c" to tono("c", 660, 6))
        val r = RegistratoreWav(cartella.newFile("uscita.wav"))
        val m = motore(file, r)
        val coda = listOf(brano("a", 6), brano("b", 6), brano("c", 6))
        // Una raffica di comandi, come chi tocca in fretta: nuove code, successivo, salti, pausa, stop.
        m.suona(coda); Thread.sleep(150); m.suona(coda, 1); m.prossimo(); m.salta(3000); Thread.sleep(400)
        m.pausa(); m.salta(1000); m.riprendi(); m.prossimo(); Thread.sleep(300); m.suona(coda, 2, 2000); Thread.sleep(500)
        assertEquals("dopo la raffica suona il terzo brano", "c", m.branoCorrente?.id)
        m.ferma(); Thread.sleep(500)
        fun ffmpegFigli() = ProcessHandle.current().descendants().filter { p -> p.info().command().map { it.endsWith("ffmpeg.exe") }.orElse(false) }.count()
        assertEquals("fermato: nessun FFmpeg aperto", 0L, ffmpegFigli())
        m.suona(coda); Thread.sleep(600)
        m.close(); r.close(); Thread.sleep(1500)
        assertEquals("chiuso: nessun FFmpeg aperto", 0L, ffmpegFigli())
    }
}
