package it.fonoteca.pc.suono

import it.fonoteca.pc.suono.BancoMotore.Companion.brano
import it.fonoteca.pc.suono.MotivoCambio.AUTO
import it.fonoteca.pc.suono.MotivoCambio.COMANDO
import it.fonoteca.sorgenti.Brano
import java.io.File
import java.io.IOException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * W13 (L8 della mappa lettore-pc): l'incrocio vero fra due brani e il Successivo rapido, sul Motore con toni WAV locali,
 * FFmpeg vero, un risolutore finto che conta le richieste (e a volte ci mette quanto YouTube) e l'uscita finta
 * registrata. Si controlla con i numeri: livello dei due insieme mai sotto -3 dB, nessun clic, durata dell'incrocio,
 * un solo cambio di brano all'inizio dell'incrocio, una sola richiesta per brano, nessuna richiesta senza play.
 */
class MotoreIncrocioTest {
    @get:Rule val cartella = TemporaryFolder()
    private lateinit var banco: BancoMotore
    private val f = Decodificatore.FREQUENZA
    private lateinit var wav: File
    private lateinit var registro: RegistratoreWav

    @Before fun prepara() {
        assumeTrue("ffmpeg.exe c'è solo per Windows", System.getProperty("os.name").startsWith("Windows"))
        banco = BancoMotore(cartella)
        wav = cartella.newFile("uscita.wav")
        registro = RegistratoreWav(wav)
    }

    @After fun chiudi() { if (::banco.isInitialized) banco.close() }

    /** Un tono di [secondi] con la durata nota; con [ritardoMs] il suo indirizzo arriva tardi, come da YouTube (~2,5 s). */
    private fun tono(id: String, hz: Int, secondi: Int, ritardoMs: Long = 0): Brano {
        val file = banco.tono(id, hz, secondi)
        banco.risolutore.sorgenti[id] = { if (ritardoMs > 0) Thread.sleep(ritardoMs); Sorgente(file.path, secondi * 1000L, null) }
        return brano(id, secondi)
    }

    private fun chiudiERegistrazione(m: Motore, chi: ChiComanda): FloatArray {
        m.close(); registro.close()
        assertEquals("eventi solo sul thread di prova", 0, chi.fuoriThread.get())
        return banco.leggiWav(wav)
    }

    private fun evento(m: Motore, inizio: String) = m.misure.eventi.first { it.first.startsWith(inizio) }

    /** Ampiezza della componente a [hz] fra i campioni [da] e [a] (Goertzel). */
    private fun ampiezza(x: FloatArray, da: Int, a: Int, hz: Int): Double {
        val w = 2 * PI * hz / f
        var re = 0.0; var im = 0.0
        for (i in da until a) { re += x[i] * cos(w * i); im -= x[i] * sin(w * i) }
        return 2 * sqrt(re * re + im * im) / (a - da)
    }

    /** Il livello in finestre da 50 ms (11 periodi della differenza fra 440 e 660 Hz) fra i fotogrammi [da] e [a]. */
    private fun livelli(x: FloatArray, da: Int, a: Int): List<Double> = (da until a - f / 20 step f / 20).map { banco.db(x, it, it + f / 20) }

    private fun nessunClic(m: Motore) {
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun dueBraniSiSovrappongonoSenzaVuotiNeClic() {
        val coda = listOf(tono("a", 440, 8), tono("b", 660, 8))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        m.dissolvenzaSecondi = 2
        chi.suona(0)
        chi.aspetta("incrocio in corso") { m.inIncrocio }
        // Il cambio di brano arriva all'inizio dell'incrocio, mentre a suona ancora.
        chi.aspetta("cambio a b durante l'incrocio", 1000) { chi.cambi.size == 2 }
        assertTrue("ancora nell'incrocio", m.inIncrocio)
        assertEquals("b", m.branoCorrente?.id)
        assertTrue("la posizione è quella di b: ${m.posizioneMs}", m.posizioneMs < 1500)
        chi.aspettaFine()
        assertEquals("un solo cambio, all'inizio", listOf("a" to COMANDO, "b" to AUTO), chi.cambi.toList())
        assertEquals(1, chi.fini.get())
        val x = chiudiERegistrazione(m, chi)
        val (nome, inizio) = evento(m, "incrocio di")
        assertEquals("incrocio di 2000 ms", nome)
        assertEquals("il cambio è all'inizio dell'incrocio", inizio, evento(m, "inizio di \"b\"").second)
        val fine = evento(m, "fine dell'incrocio").second
        assertEquals("comincia 2 s prima della fine di a", 6.0, inizio.toDouble() / f, 0.03)
        assertEquals("dura 2 s", 2.0, (fine - inizio).toDouble() / f, 0.03)
        assertEquals("in tutto 8 + 8 - 2 s", 14.0, x.size.toDouble() / f, 0.05)
        val i = inizio.toInt(); val e = fine.toInt()
        val pieno = banco.db(x, i - 2 * f, i - f)
        livelli(x, i - f / 2, e + f / 2).forEachIndexed { k, l ->
            assertTrue("a ${k * 50 - 500} ms dall'inizio: ${l - pieno} dB (mai sotto -3)", l > pieno - 3 && l < pieno + 1)
        }
        val meta = i + f
        assertEquals("a metà, a a -3 dB", 0.354, ampiezza(x, meta - f / 20, meta + f / 20, 440), 0.03)
        assertEquals("a metà, b a -3 dB", 0.354, ampiezza(x, meta - f / 20, meta + f / 20, 660), 0.03)
        assertEquals("prima, solo a", 0.0, ampiezza(x, i - f, i - f / 2, 660), 0.01)
        assertEquals("dopo, solo b", 0.0, ampiezza(x, e + f / 2, e + f, 440), 0.01)
        nessunClic(m)
        Thread.sleep(1500)
        assertEquals("niente FFmpeg rimasti aperti", 0L, banco.ffmpegFigli())
    }

    @Test fun ilSuccessivoInRitardoAccorciaLIncrocio() {
        // b arriva dopo 8,5 s: l'incrocio di 4 s (da 8 s) aspetta fino a metà (10 s) e si fa nel tempo che resta.
        val coda = listOf(tono("a", 440, 12), tono("b", 660, 12, ritardoMs = 8500))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        m.dissolvenzaSecondi = 4
        chi.suona(0)
        chi.aspetta("b in ascolto", 30_000) { m.branoCorrente?.id == "b" }
        chi.aspetta("fine dell'incrocio", 10_000) { !m.inIncrocio }
        Thread.sleep(500)
        assertEquals(listOf("a" to COMANDO, "b" to AUTO), chi.cambi.toList())
        val x = chiudiERegistrazione(m, chi)
        assertFalse("nessun incrocio mancato", m.misure.eventi.any { it.first == "incrocio mancato" })
        val (nome, inizio) = evento(m, "incrocio di")
        val durata = nome.removePrefix("incrocio di ").removeSuffix(" ms").toLong()
        assertTrue("accorciato: $durata ms", durata in 1500..3900)
        assertEquals("finisce con a", 12.0, evento(m, "fine dell'incrocio").second.toDouble() / f, 0.05)
        val i = inizio.toInt()
        val pieno = banco.db(x, 6 * f, 7 * f)
        assertTrue("aspettando b, a resta piena", banco.db(x, 8 * f, i) > pieno - 0.5)
        livelli(x, i, 12 * f).forEach { l -> assertTrue("insieme mai sotto -3 dB: ${l - pieno}", l > pieno - 3) }
        assertEquals("una sola richiesta per brano", listOf("a", "b"), banco.risolutore.chiesti.toList())
        nessunClic(m)
    }

    @Test fun seIlSuccessivoNonArrivaAMetaIncrocioEsceInFilaSenzaScatti() {
        // L'incrocio di 2 s comincerebbe a 4 s; b arriva dopo 9 s: a metà (5 s) a esce da sola nel secondo che resta.
        val coda = listOf(tono("a", 440, 6), tono("b", 660, 6, ritardoMs = 9000))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        m.dissolvenzaSecondi = 2
        chi.suona(0)
        chi.aspetta("b suona", 30_000) { m.branoCorrente?.id == "b" && m.posizioneMs > 500 }
        assertEquals(listOf("a" to COMANDO, "b" to AUTO), chi.cambi.toList())
        val x = chiudiERegistrazione(m, chi)
        assertFalse("nessun incrocio", m.misure.eventi.any { it.first.startsWith("incrocio di") })
        val mancato = evento(m, "incrocio mancato").second.toInt()
        assertEquals("deciso a metà dell'incrocio", 5.0, mancato.toDouble() / f, 0.05)
        val pieno = banco.db(x, 2 * f, 3 * f)
        assertTrue("fino a metà a resta piena", banco.db(x, 4 * f, mancato) > pieno - 0.5)
        val uscita = livelli(x, mancato, 6 * f)
        uscita.zipWithNext().forEach { (p, q) -> assertTrue("poi scende senza risalire: $uscita", q <= p + 0.3) }
        assertTrue("fino al silenzio: ${uscita.last() - pieno}", uscita.last() < pieno - 30)
        nessunClic(m)
    }

    @Test fun seIlSuccessivoNonSiApreLaDissolvenzaRestaInFila() {
        banco.rotto("b") { IOException("Video non disponibile") }
        val coda = listOf(tono("a", 440, 6), brano("b", 4), tono("c", 660, 3))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        m.dissolvenzaSecondi = 2
        chi.suona(0)
        chi.aspettaFine()
        assertEquals(listOf("a" to COMANDO, "b" to AUTO, "c" to AUTO), chi.cambi.toList())
        assertEquals(listOf("b" to false), chi.errori.toList())
        assertEquals("b chiesto due volte (in anticipo e riprovando), mai di più", 2, banco.risolutore.chiesti.count { it == "b" })
        val x = chiudiERegistrazione(m, chi)
        assertFalse("nessun incrocio", m.misure.eventi.any { it.first.startsWith("incrocio") })
        val pieno = banco.db(x, 2 * f, 3 * f)
        // L'uscita in fila di sempre: -22 dB a metà dei suoi 2 s, silenzio alla fine.
        assertEquals("a metà uscita", pieno - 22.5, banco.db(x, 5 * f - f / 40, 5 * f + f / 40), 3.0)
        assertTrue("alla fine di a il silenzio", banco.db(x, 6 * f - f / 20, 6 * f) < pieno - 40)
        nessunClic(m)
    }

    @Test fun conLIndirizzoProntoSuccessivoParteInMenoDiUnSecondoConUnaSolaRichiesta() {
        // Ogni indirizzo costa 1,5 s, come una risoluzione di YouTube (misura del 26/11: circa 2,5 s).
        val coda = listOf(tono("a", 440, 30, ritardoMs = 1500), tono("b", 660, 6, ritardoMs = 1500))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspetta("indirizzo di b pronto in anticipo") { m.successivoPronto }
        assertEquals(listOf("a", "b"), banco.risolutore.chiesti.toList())
        assertTrue("a suona ancora all'inizio: ${m.posizioneMs}", m.posizioneMs < 10_000)
        m.prossimo()
        chi.aspetta("b suona") { m.branoCorrente?.id == "b" && m.suona && m.posizioneMs > 0 }
        val ms = m.misure.aperture.last()
        assertTrue("Successivo al primo suono: $ms ms (a freddo almeno 1500)", ms < 1000)
        assertEquals("b chiesto una volta sola", listOf("a", "b"), banco.risolutore.chiesti.toList())
        assertEquals(listOf("a" to COMANDO, "b" to COMANDO), chi.cambi.toList())
        chiudiERegistrazione(m, chi)
    }

    @Test fun conLaPrecaricaSpentaIlSuccessivoSiChiedeSoloQuandoServe() {
        val coda = listOf(tono("a", 440, 30, ritardoMs = 1500), tono("b", 660, 6, ritardoMs = 1500))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        m.anticipo = false
        chi.suona(0)
        chi.aspetta("a suona da 2 s") { m.posizioneMs > 2000 }
        assertEquals("niente in anticipo", listOf("a"), banco.risolutore.chiesti.toList())
        assertFalse(m.successivoPronto)
        m.prossimo()
        chi.aspetta("b suona") { m.branoCorrente?.id == "b" && m.suona && m.posizioneMs > 0 }
        val ms = m.misure.aperture.last()
        assertTrue("a freddo aspetta l'indirizzo: $ms ms", ms >= 1400)
        assertEquals(listOf("a", "b"), banco.risolutore.chiesti.toList())
        chiudiERegistrazione(m, chi)
    }

    @Test fun senzaPlayNessunaRichiestaNemmenoInAnticipo() {
        val a = tono("a", 440, 30); val b = tono("b", 660, 6)
        val chi = ChiComanda()
        val m = banco.motore(registro, chi)
        m.apri(a, daMs = 2000, suona = false); m.impostaSuccessivo(b)
        Thread.sleep(800)
        assertTrue("nessuna richiesta: ${banco.risolutore.chiesti}", banco.risolutore.chiesti.isEmpty())
        assertFalse(m.successivoPronto)
        m.riprendi()
        chi.aspetta("dopo il play l'indirizzo di b arriva in anticipo") { m.successivoPronto }
        assertEquals(listOf("a", "b"), banco.risolutore.chiesti.toList())
        chiudiERegistrazione(m, chi)
    }

    @Test fun iSaltiRapidiNonAccumulanoRichieste() {
        val coda = listOf("a", "b", "c", "d", "e", "f").mapIndexed { k, id -> tono(id, 330 + 110 * k, 30, ritardoMs = 300) }
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspetta("b pronto in anticipo") { m.successivoPronto }
        // Quattro volte Successivo, appena chi comanda ha detto il brano dopo: i brani si saltano mentre si aprono.
        repeat(4) {
            val n = chi.cambi.size
            m.prossimo()
            chi.aspetta("cambio n. ${n + 1}") { chi.cambi.size > n }
            Thread.sleep(80)
        }
        chi.aspetta("e suona") { m.branoCorrente?.id == "e" && m.suona && m.posizioneMs > 300 }
        Thread.sleep(1000)
        val chiesti = banco.risolutore.chiesti.toList()
        assertEquals("ogni brano al massimo una volta: $chiesti", chiesti.distinct(), chiesti)
        // Un brano saltato prima che la sua apertura partisse non si chiede affatto.
        assertTrue("solo i brani toccati e il successivo dell'ultimo: $chiesti", chiesti.all { it in listOf("a", "b", "c", "d", "e", "f") })
        assertTrue("quello in ascolto e il suo successivo: $chiesti", chiesti.containsAll(listOf("a", "b", "e", "f")))
        chiudiERegistrazione(m, chi)
    }
}
