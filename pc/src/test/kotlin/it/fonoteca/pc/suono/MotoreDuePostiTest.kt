package it.fonoteca.pc.suono

import it.fonoteca.pc.suono.BancoMotore.Companion.brano
import it.fonoteca.pc.suono.MotivoCambio.AUTO
import it.fonoteca.pc.suono.MotivoCambio.COMANDO
import it.fonoteca.sorgenti.YouTubeInPausa
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.log10
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Il Motore comandato da fuori (W4, L0 della mappa lettore-pc): due posti col successivo deciso da chi comanda,
 * eventi, fine coda senza brano nullo, limiti sugli errori, volume dell'app e volume uniforme che valgono subito,
 * entrata dopo un passaggio da solo. Toni WAV locali, FFmpeg vero, uscita finta registrata: niente rete, niente casse.
 */
class MotoreDuePostiTest {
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

    private fun tono(id: String, hz: Int, secondi: Int, ampiezza: Float = 0.5f, loudnessDb: Double? = null) =
        brano(id, secondi).also { banco.suonabile(id, banco.tono(id, hz, secondi, ampiezza), secondi * 1000L, loudnessDb) }

    /** Fine della prova: registrazione chiusa e letta; quando suonava il livello medio è quello di un tono vero. */
    private fun chiudiERegistrazione(m: Motore, chi: ChiComanda): FloatArray {
        m.close(); registro.close()
        assertEquals("eventi solo sul thread di prova", 0, chi.fuoriThread.get())
        val x = banco.leggiWav(wav)
        assertTrue("la registrazione è vuota", x.size > f / 2)
        assertTrue("quando suona il livello medio è sopra -20 dBFS", banco.db(x, 0, x.size) > -20)
        return x
    }

    /** Aspetta che il brano sia davvero arrivato a [ms]: sotto carico FFmpeg può aprirlo molto dopo un'attesa fissa. */
    private fun aspettaPosizione(m: Motore, ms: Long) {
        val fine = System.currentTimeMillis() + 20_000
        while (m.posizioneMs < ms && System.currentTimeMillis() < fine) Thread.sleep(20)
        assertTrue("il brano non è arrivato a $ms ms in tempo", m.posizioneMs >= ms)
    }

    private fun fotogramma(m: Motore, evento: String) = m.misure.eventi.first { it.first == evento }.second.toInt()

    @Test fun ilSuccessivoCambiatoAMetaBranoValePerIlPassaggio() {
        val a = tono("a", 440, 3); val b = tono("b", 550, 3); val c = tono("c", 660, 3)
        val chi = ChiComanda()
        val m = banco.motore(registro, chi)
        m.apri(a); m.impostaSuccessivo(b)
        Thread.sleep(1000)
        m.impostaSuccessivo(c)
        chi.aspettaFine()
        assertEquals(listOf("a" to COMANDO, "c" to AUTO), chi.cambi.toList())
        assertEquals("c", m.branoCorrente?.id)
        val x = chiudiERegistrazione(m, chi)
        val giunto = m.misure.eventi.last { it.first.startsWith("inizio") }.second.toInt()
        assertEquals("dopo il passaggio suona c (660 Hz)", 660.0, banco.frequenza(x, giunto + f / 2, giunto + 2 * f), 5.0)
        Thread.sleep(1500)
        assertEquals("il successivo scartato non lascia FFmpeg aperti", 0L, banco.ffmpegFigli())
    }

    @Test fun passaggioAutomaticoConUnSoloCambioEUnaSolaFine() {
        val coda = listOf(tono("a", 440, 2), tono("b", 660, 2))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspettaFine()
        Thread.sleep(500)
        assertEquals(listOf("a" to COMANDO, "b" to AUTO), chi.cambi.toList())
        assertEquals(1, chi.fini.get())
        assertTrue("nessun errore: ${chi.errori}", chi.errori.isEmpty())
        assertTrue("posizioni arrivate: ${chi.posizioni}", chi.posizioni.any { it > 1000 })
        assertTrue("caricamento acceso e poi spento: ${chi.caricamenti}", chi.caricamenti.first() && !chi.caricamenti.last())
        chi.caricamenti.zipWithNext().forEach { (p, q) -> assertTrue("caricamento ripetuto: ${chi.caricamenti}", p != q) }
        assertEquals(listOf(0L), m.misure.passaggi.toList())
        chiudiERegistrazione(m, chi)
    }

    @Test fun aFineCodaIlBranoRestaEPlayRiparteDaCapo() {
        val coda = listOf(tono("a", 440, 2))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspettaFine()
        Thread.sleep(300)
        assertEquals("il brano non diventa nullo", "a", m.branoCorrente?.id)
        assertFalse("a fine coda è fermo", m.suona)
        assertTrue("fermo alla fine: ${m.posizioneMs}", m.posizioneMs >= 1800)
        assertEquals(2000L, m.durataMs)
        m.riprendi(); Thread.sleep(700)
        assertTrue("play riparte", m.suona)
        assertTrue("da capo: ${m.posizioneMs}", m.posizioneMs in 100..1200)
        chi.aspettaFine(2)
        assertEquals("ripartire non è un cambio di brano", listOf("a" to COMANDO), chi.cambi.toList())
        chiudiERegistrazione(m, chi)
    }

    @Test fun alTerzoBranoRottoDiFilaSiFermaSenzaScorrereLaCoda() {
        banco.rotto("x1") { IOException("Video non disponibile") }
        banco.suonabile("x2", File(cartella.root, "manca.wav"), 3000)  // l'indirizzo c'è, FFmpeg non apre niente
        banco.rotto("x3") { IOException("Video non disponibile") }
        val coda = listOf(brano("x1", 3), brano("x2", 3), brano("x3", 3), tono("d", 440, 2), tono("e", 550, 2))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspetta("fermata") { chi.fermate.isNotEmpty() }
        Thread.sleep(1000)
        assertEquals(listOf("x3" to MotivoFermata.TRE_BRANI_ROTTI), chi.fermate.toList())
        assertEquals(listOf("x1" to false, "x2" to false, "x3" to false), chi.errori.toList())
        assertEquals(listOf("x1" to COMANDO, "x2" to AUTO, "x3" to AUTO), chi.cambi.toList())
        assertEquals("ogni brano riprovato una volta, i brani dopo mai chiesti", listOf("x1", "x1", "x2", "x2", "x3", "x3"), banco.risolutore.chiesti.toList())
        assertEquals("prima di riprovare l'indirizzo si dimentica", listOf("x1", "x2", "x3"), banco.risolutore.dimenticati.toList())
        assertEquals("x3", m.branoCorrente?.id)
        assertFalse("fermo in pausa", m.suona)
        assertEquals(0, chi.fini.get())
        // Play riprova da dove si era fermato: x3 è ancora rotto (già riprovato in questa coda), si passa a d ed e.
        m.riprendi()
        chi.aspettaFine()
        assertEquals(listOf("x1", "x1", "x2", "x2", "x3", "x3", "x3", "d", "e"), banco.risolutore.chiesti.toList())
        assertEquals("e", m.branoCorrente?.id)
        chiudiERegistrazione(m, chi)
    }

    @Test fun successivoDopoLaFermataPerErroriFaRipartireLaMusica() {
        banco.rotto("x1") { IOException("Video non disponibile") }
        banco.rotto("x2") { IOException("Video non disponibile") }
        banco.rotto("x3") { IOException("Video non disponibile") }
        val coda = listOf(brano("x1", 3), brano("x2", 3), brano("x3", 3), tono("d", 440, 2))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspetta("fermata") { chi.fermate.isNotEmpty() }
        Thread.sleep(300)
        assertFalse("fermo in pausa", m.suona)
        // Il tasto Successivo del lettore (che per lui sta suonando) non deve lasciare il Motore in pausa.
        m.prossimo()
        chi.aspetta("d suona") { m.branoCorrente?.id == "d" && m.suona }
        chi.aspettaFine()
        chiudiERegistrazione(m, chi)
    }

    @Test fun alPrimoErroreDiAperturaSiRiprovaUnaVoltaConUnIndirizzoNuovo() {
        val file = banco.tono("a", 440, 1)
        val guasti = AtomicInteger(1)
        banco.risolutore.sorgenti["a"] = { if (guasti.getAndDecrement() > 0) throw IOException("indirizzo scaduto") else Sorgente(file.path, 1000L, null) }
        val chi = ChiComanda(listOf(brano("a", 1)))
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspettaFine()
        assertEquals(listOf("a" to COMANDO), chi.cambi.toList())
        assertTrue("riprovato senza errori: ${chi.errori}", chi.errori.isEmpty())
        assertEquals(listOf("a", "a"), banco.risolutore.chiesti.toList())
        assertEquals("prima di riprovare l'indirizzo si dimentica", listOf("a"), banco.risolutore.dimenticati.toList())
        // Nella stessa coda il secondo tentativo è già stato usato: un altro guasto è un errore.
        guasti.set(1)
        chi.suona(0)
        chi.aspetta("errore") { chi.errori.isNotEmpty() }
        assertEquals(listOf("a" to false), chi.errori.toList())
        assertEquals(listOf("a", "a", "a"), banco.risolutore.chiesti.toList())
        // Una coda nuova ridà a ogni brano il suo secondo tentativo (l'errore senza brano dopo ha già chiuso la coda).
        Thread.sleep(300)
        val fini = chi.fini.get()
        guasti.set(1)
        m.codaNuova()
        chi.suona(0)
        chi.aspettaFine(fini + 1)
        assertEquals(listOf("a" to false), chi.errori.toList())
        assertEquals(listOf("a", "a", "a", "a", "a"), banco.risolutore.chiesti.toList())
        assertEquals(listOf("a", "a"), banco.risolutore.dimenticati.toList())
        chiudiERegistrazione(m, chi)
    }

    @Test fun dopoUnSaltoLaPrimaPosizioneEQuellaNuova() {
        val chi = ChiComanda(listOf(tono("a", 440, 8)))
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspetta("suona da un secondo") { m.posizioneMs > 1000 }
        val prima = chi.posizioni.size
        m.salta(5000)
        chi.aspetta("arrivato al salto") { chi.posizioni.drop(prima).any { it >= 5500 } }
        val dopo = chi.posizioni.drop(prima)
        val primaNuova = dopo.first { it >= 5000 }
        assertTrue("le posizioni vecchie restano prima del punto: $dopo", dopo.takeWhile { it != primaNuova }.all { it < 3000 })
        // LettorePc accetta dopo un salto solo le posizioni fino a TOLLERANZA_SALTO_MS oltre il punto: il Motore vero
        // ne resta ben dentro.
        assertTrue("prima posizione dopo il salto: $primaNuova", primaNuova - 5000 < TOLLERANZA_PROVATA_MS)
        chi.aspettaFine()
        chiudiERegistrazione(m, chi)
    }

    @Test fun ilLivelloDellUscitaSegueIlSuono() {
        val chi = ChiComanda(listOf(tono("a", 440, 6)))
        val m = banco.motore(registro, chi)
        assertEquals("prima del play: silenzio", Motore.SILENZIO_DB, m.livelloUscitaDb, 0.0)
        chi.suona(0)
        chi.aspetta("suona da due secondi") { m.posizioneMs > 2000 }
        val suona = m.livelloUscitaDb
        // Un tono di ampiezza 0,5 ha un livello medio di -9 dBFS: la media mobile ci arriva in qualche secondo.
        assertTrue("mentre suona: $suona dB", suona > -20 && suona < -8)
        assertTrue("gli sfondi sentono la musica", m.livelloMusica >= 0f)
        m.pausa()
        chi.aspetta("silenzio dopo la pausa") { m.livelloUscitaDb == Motore.SILENZIO_DB }
        chi.aspetta("gli sfondi si calmano") { m.livelloMusica < 0.01f }
        m.close(); registro.close()
    }

    @Test fun laPausaDiYouTubeFermaSubito() {
        val a = tono("a", 440, 2)
        banco.rotto("b") { IOException("Brano non aperto", YouTubeInPausa(System.currentTimeMillis() + 120_000)) }
        val coda = listOf(a, brano("b", 3), tono("c", 550, 2))
        val chi = ChiComanda(coda)
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspetta("fermata") { chi.fermate.isNotEmpty() }
        Thread.sleep(1000)
        assertEquals(listOf("b" to MotivoFermata.YOUTUBE_IN_PAUSA), chi.fermate.toList())
        assertEquals(listOf("b" to true), chi.errori.toList())
        assertEquals(listOf("a" to COMANDO, "b" to AUTO), chi.cambi.toList())
        assertEquals("b chiesto una volta sola, c mai", listOf("a", "b"), banco.risolutore.chiesti.toList())
        assertEquals("b", m.branoCorrente?.id)
        assertFalse(m.suona)
        assertEquals(0, chi.fini.get())
        chiudiERegistrazione(m, chi)
    }

    @Test fun unSuccessivoDatoDuranteIlRinnovoFallitoNonSaltaIlBranoDopo() {
        val a = banco.tono("a", 440, 4)
        val troncato = File(cartella.root, "a-troncato.wav")
        troncato.writeBytes(a.readBytes().copyOf(44 + f * 4))  // intestazione da 4 s, ma ne arriva 1: FFmpeg finisce presto
        var richieste = 0
        banco.risolutore.sorgenti["a"] = {
            if (++richieste == 1) Sorgente(troncato.path, 8000L, null) else { Thread.sleep(700); throw IOException("rete giù") }
        }
        val b = tono("b", 550, 2); val c = tono("c", 660, 2)
        val chi = ChiComanda(listOf(brano("a", 8), b, c))
        val m = banco.motore(registro, chi)
        chi.suona(0)
        chi.aspetta("rinnovo di a in corso") { banco.risolutore.chiesti.count { it == "a" } >= 2 }
        m.prossimo()
        chi.aspettaFine()
        Thread.sleep(300)
        assertEquals("b parte per comando e non viene saltata", listOf("a" to COMANDO, "b" to COMANDO, "c" to AUTO), chi.cambi.toList())
        assertTrue("il comando vince sull'errore: ${chi.errori}", chi.errori.isEmpty())
        chiudiERegistrazione(m, chi)
    }

    @Test fun apriSenzaSuonareNonChiedeNienteAllaReteFinoAlPlay() {
        val a = tono("a", 440, 4)
        val chi = ChiComanda()
        val m = banco.motore(registro, chi)
        m.apri(a, daMs = 1500, suona = false)
        Thread.sleep(500)
        assertTrue("nessuna richiesta: ${banco.risolutore.chiesti}", banco.risolutore.chiesti.isEmpty())
        assertFalse(m.suona)
        assertEquals(1500L, m.posizioneMs)
        m.riprendi()
        chi.aspetta("parte") { m.suona }
        Thread.sleep(500)
        assertEquals(listOf("a"), banco.risolutore.chiesti.toList())
        assertTrue("riparte da 1500 ms: ${m.posizioneMs}", m.posizioneMs >= 1500)
        chiudiERegistrazione(m, chi)
    }

    @Test fun volumeAMenoSeiDecibelSenzaScatti() {
        // La curva (11/12): metà barra -15 dB, il 5 % (ultimo scatto della rotella) -65 dB; -6 dB è il 76 %.
        assertEquals(-15.05, VolumeApp.db(50).toDouble(), 0.01)
        assertEquals(-65.05, VolumeApp.db(5).toDouble(), 0.01)
        assertEquals(-5.96, VolumeApp.db(76).toDouble(), 0.01)
        assertEquals(0f, VolumeApp.ampiezza(0))
        assertEquals(1f, VolumeApp.ampiezza(100))
        val chi = ChiComanda(listOf(tono("a", 440, 4)))
        val m = banco.motore(registro, chi)
        chi.suona(0)
        aspettaPosizione(m, 1500)
        m.volume = 76
        chi.aspettaFine()
        val x = chiudiERegistrazione(m, chi)
        val v = fotogramma(m, "volume 76 %")
        val prima = banco.db(x, v - 8 * f / 10, v - f / 10)
        val dopo = banco.db(x, v + f / 5, v + f)
        assertEquals("76 % = -6 dB", -5.96, dopo - prima, 0.3)
        // La rampa: nei primi 5 periodi del tono (11 ms) il volume è a metà strada, non già sceso; in 100 ms è arrivato.
        val periodi = 5 * f / 440
        val mezzo = banco.db(x, v, v + periodi) - prima
        assertTrue("rampa del volume: $mezzo dB nei primi 11 ms", mezzo > -4.5 && mezzo < -0.8)
        assertEquals(dopo, banco.db(x, v + f / 10, v + f / 5), 0.3)
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun ilVolumeUniformeCambiatoAMetaBranoValeSubito() {
        // Volume percepito -20 dB: il volume uniforme alza di 6 dB (verso -14).
        val chi = ChiComanda(listOf(tono("a", 440, 5, ampiezza = 0.25f, loudnessDb = -20.0)))
        val m = banco.motore(registro, chi)
        m.volumeUniforme = true
        chi.suona(0)
        aspettaPosizione(m, 2000)
        m.volumeUniforme = false
        chi.aspettaFine()
        val x = chiudiERegistrazione(m, chi)
        val u = fotogramma(m, "volume uniforme spento")
        val prima = banco.db(x, u - 8 * f / 10, u - f / 10)
        assertEquals("acceso: tono da 0,25 alzato di 6 dB", 20 * log10(0.5 / Math.sqrt(2.0)), prima, 0.5)
        assertTrue("spento: già sceso dopo mezzo secondo", banco.db(x, u + f / 4, u + f / 2) < prima - 2.0)
        assertEquals("spento: -6 dB", -6.0, banco.db(x, u + 3 * f / 2, u + 23 * f / 10) - prima, 0.5)
        val esito = AnalisiWav.analizza(wav, m.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun entrataDopoUnPassaggioDaSoloAncheConLaDurataIgnota() {
        // Senza la durata di a non si sa quando cominciare un incrocio (W13): b entra in fila, dopo la fine di a.
        banco.suonabile("a", banco.senzaDurata(banco.tono("a", 440, 3)), durataMs = null)
        val a = brano("a", null)
        banco.suonabile("b", banco.senzaDurata(banco.tono("b", 660, 4)), durataMs = null)
        val b = brano("b", null)
        val chi = ChiComanda(listOf(a, b))
        val m = banco.motore(registro, chi)
        m.dissolvenzaSecondi = 1
        chi.suona(0)
        chi.aspetta("suona b") { m.branoCorrente?.id == "b" && m.posizioneMs > 500 }
        assertNull("la durata di b non si sa", m.durataMs)
        chi.aspettaFine()
        assertEquals(listOf("a" to COMANDO, "b" to AUTO), chi.cambi.toList())
        val x = chiudiERegistrazione(m, chi)
        val giunto = m.misure.eventi.last { it.first.startsWith("inizio") }.second.toInt()
        val pieno = banco.db(x, giunto + 2 * f, giunto + 3 * f)
        val entrata = (0 until 20).map { k -> banco.db(x, giunto + k * f / 20, giunto + (k + 1) * f / 20) }
        assertTrue("b parte dal silenzio: ${entrata.first()}", entrata.first() < pieno - 30)
        entrata.zipWithNext().forEach { (p, q) -> assertTrue("in entrata il volume non deve riscendere: $entrata", q >= p - 0.3) }
        assertEquals("a metà entrata circa -22 dB", pieno - 22.5, banco.db(x, giunto + f / 2 - f / 40, giunto + f / 2 + f / 40), 3.0)
        assertTrue("dopo un secondo il volume è pieno", banco.db(x, giunto + f + f / 10, giunto + f + f / 2) > pieno - 0.5)
    }

    /** W7b: la musica che riparte con la radio a coda finita entra lunga come dopo un passaggio da solo; un tocco no. */
    @Test fun lAperturaConLEntrataLungaEntraComeUnPassaggioDaSolo() {
        val a = tono("a", 440, 3); val b = tono("b", 660, 3)
        val chi = ChiComanda()
        val m = banco.motore(registro, chi)
        m.dissolvenzaSecondi = 1
        m.apri(a, entrataLunga = true)
        chi.aspetta("a oltre 2 s") { m.branoCorrente?.id == "a" && m.posizioneMs > 2000 }
        m.apri(b)
        chi.aspettaFine()
        assertEquals(listOf("a" to COMANDO, "b" to COMANDO), chi.cambi.toList())
        val x = chiudiERegistrazione(m, chi)
        val ga = fotogramma(m, "inizio di \"a\"")
        val gb = fotogramma(m, "inizio di \"b\"")
        // A 1 dB dal pieno la curva arriva al 91 % dell'entrata: circa 910 ms per a (1 s), 320 ms per b (350 ms).
        val salitaA = banco.salitaMs(x, ga, banco.db(x, ga + 14 * f / 10, ga + 19 * f / 10))
        val salitaB = banco.salitaMs(x, gb, banco.db(x, gb + 14 * f / 10, gb + 19 * f / 10))
        assertTrue("a entra lunga come la dissolvenza (1 s): $salitaA ms", salitaA in 750..1100)
        assertTrue("b, aperto a mano, entra subito: $salitaB ms", salitaB < 450)
    }
}

/** Il margine misurato con il Motore vero per la prima posizione dopo un salto, sotto la tolleranza di LettorePc. */
private const val TOLLERANZA_PROVATA_MS = 500L
