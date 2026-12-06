package it.fonoteca.pc.lettore

import it.fonoteca.dati.ImpostazioniAudio
import it.fonoteca.pc.suono.AnalisiWav
import it.fonoteca.pc.suono.BancoMotore
import it.fonoteca.pc.suono.Decodificatore
import it.fonoteca.pc.suono.LineaFinta
import it.fonoteca.pc.suono.Motore
import it.fonoteca.pc.suono.RegistratoreWav
import it.fonoteca.pc.suono.aPcm16
import it.fonoteca.player.audio.BANDE
import it.fonoteca.player.audio.Campana
import it.fonoteca.player.audio.Preset
import it.fonoteca.player.audio.TimerSpegnimento
import it.fonoteca.sorgenti.Brano
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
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
 * Le impostazioni Audio e il timer sul PC (W7c, L7 della mappa lettore-pc), montati come in Main: SuonoPc con le
 * impostazioni da un flusso (al posto di `preferenze.audio`), LettorePc sul Motore vero, uscita finta registrata in WAV,
 * toni locali. I cambi valgono subito a metà brano; il timer sfuma e mette in pausa. Niente rete, niente casse.
 */
class AudioTimerPcTest {
    @get:Rule val cartella = TemporaryFolder()
    private lateinit var banco: BancoMotore
    private val esecutore = Executors.newSingleThreadExecutor { r -> Thread(r, "prova-principale").apply { isDaemon = true } }
    private val principale = esecutore.asCoroutineDispatcher()
    private val f = Decodificatore.FREQUENZA
    private lateinit var wav: File
    private lateinit var registro: RegistratoreWav
    private val audio = MutableStateFlow(ImpostazioniAudio(volumeUniforme = false))
    /** L'orologio del timer del Motore va avanti di tanto rispetto a quello vero: un timer di 15 minuti scade in pochi secondi. */
    private val anticipo = AtomicLong(0)

    @Before fun prepara() {
        assumeTrue("ffmpeg.exe c'è solo per Windows", System.getProperty("os.name").startsWith("Windows"))
        TimerSpegnimento.annulla()
        banco = BancoMotore(cartella)
        wav = cartella.newFile("uscita.wav")
        registro = RegistratoreWav(wav)
    }

    @After fun chiudi() {
        TimerSpegnimento.annulla()
        esecutore.shutdownNow()
        if (::banco.isInitialized) banco.close()
    }

    private fun suono() = SuonoPc(
        Motore({ LineaFinta() }, banco.risolutore, "Brotify-prova", principale, registro, orologio = { System.currentTimeMillis() + anticipo.get() }),
        principale, audio = audio,
    )

    private fun tono(id: String, hz: Int, secondi: Int, ampiezza: Float = 0.5f, loudnessDb: Double? = null) =
        BancoMotore.brano(id, secondi).also { banco.suonabile(id, banco.tono(id, hz, secondi, ampiezza), secondi * 1000L, loudnessDb) }

    /** Un brano con due toni insieme, uno basso e uno medio (per vedere l'equalizzatore sullo spettro). */
    private fun dueToni(id: String, basso: Int, medio: Int, secondi: Int): Brano {
        val file = cartella.newFile("$id.wav")
        RegistratoreWav(file).use { w ->
            val campioni = FloatArray(f * 2)
            val pcm = ByteArray(f * 4)
            repeat(secondi) { s ->
                for (i in 0 until f) {
                    val t = (s * f + i).toDouble() / f
                    val v = (0.25 * sin(2 * PI * basso * t) + 0.25 * sin(2 * PI * medio * t)).toFloat()
                    campioni[2 * i] = v; campioni[2 * i + 1] = v
                }
                aPcm16(campioni, f * 2, pcm); w.scrivi(pcm, f)
            }
        }
        banco.suonabile(id, file, secondi * 1000L)
        return BancoMotore.brano(id, secondi)
    }

    private fun <T> sulPrincipale(azione: () -> T): T = esecutore.submit(Callable(azione)).get()

    private fun aspetta(cosa: String, massimoMs: Long = 20_000, condizione: () -> Boolean) {
        val fine = System.currentTimeMillis() + massimoMs
        while (!condizione() && System.currentTimeMillis() < fine) Thread.sleep(20)
        assertTrue("non è successo in tempo: $cosa", condizione())
    }

    private fun posizione(s: SuonoPc) = sulPrincipale { s.lettore.stato.value.posizioneMs }

    /** Chiude suono e registrazione e la legge (canale sinistro). */
    private fun chiudiERegistrazione(s: SuonoPc): FloatArray {
        s.close(); registro.close()
        return banco.leggiWav(wav)
    }

    private fun fotogramma(s: SuonoPc, evento: String) = s.motore.misure.eventi.first { it.first == evento }.second.toInt()

    /** Ampiezza della componente a [hz] fra i campioni [da] e [a] (Goertzel: una sola frequenza). */
    private fun ampiezza(x: FloatArray, da: Int, a: Int, hz: Int): Double {
        val w = 2 * PI * hz / f
        var re = 0.0; var im = 0.0
        for (i in da until a) { re += x[i] * cos(w * i); im -= x[i] * sin(w * i) }
        return 2 * sqrt(re * re + im * im) / (a - da)
    }

    private fun dbFra(x: FloatArray, da: Double, a: Double, rispetto: Int) = banco.db(x, rispetto + (da * f).toInt(), rispetto + (a * f).toInt())

    @Test fun lEqualizzatoreAccesoAMetaBranoAlzaSubitoIBassi() {
        val a = dueToni("a", 60, 1000, 4)
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(a), 0) }
        aspetta("a oltre 1,5 s") { posizione(s) > 1500 }
        audio.value = audio.value.copy(eqAttivo = true, preset = Preset.BASSI.name, guadagni = Preset.BASSI.guadagni.copyOf())
        aspetta("fine di a") { sulPrincipale { !s.lettore.stato.value.inRiproduzione } }
        val x = chiudiERegistrazione(s)
        val e = fotogramma(s, "equalizzatore acceso")
        assertTrue("acceso a metà brano: ${e / f.toDouble()} s", e > f && e < 3 * f)
        fun rapportoDb(da: Int, a: Int) = 20 * log10(ampiezza(x, da, a, 60) / ampiezza(x, da, a, 1000))
        val prima = rapportoDb(e - 6 * f / 10, e - f / 10)
        // Dopo 100 ms (il tempo dei filtri a 60 Hz) lo spettro è già quello dei Bassi: 60 Hz alzati rispetto ai 1000.
        val dopo = rapportoDb(e + f / 10, e + 6 * f / 10)
        fun guadagnoDb(hz: Int) = BANDE.indices.filter { Preset.BASSI.guadagni[it] != 0f }
            .sumOf { 20 * log10(Campana(f.toFloat(), BANDE[it], Preset.BASSI.guadagni[it]).guadagnoA(hz.toFloat(), f.toFloat())) }
        assertEquals("spento: i due toni uguali", 0.0, prima, 0.5)
        assertEquals("acceso: 60 Hz sopra i 1000 come dicono i filtri", guadagnoDb(60) - guadagnoDb(1000), dopo, 1.0)
        assertTrue("i bassi salgono di almeno 4 dB: $dopo", dopo > 4)
        val esito = AnalisiWav.analizza(wav, s.motore.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun ilVolumeUniformeSpentoAMetaBranoValeSubito() {
        audio.value = ImpostazioniAudio(volumeUniforme = true)
        // Volume percepito -20 dB: il volume uniforme alza di 6 dB (verso -14).
        val a = tono("a", 440, 5, ampiezza = 0.25f, loudnessDb = -20.0)
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(a), 0) }
        aspetta("a oltre 2 s") { posizione(s) > 2000 }
        audio.value = audio.value.copy(volumeUniforme = false)
        aspetta("fine di a") { sulPrincipale { !s.lettore.stato.value.inRiproduzione } }
        val x = chiudiERegistrazione(s)
        val u = fotogramma(s, "volume uniforme spento")
        val prima = dbFra(x, -0.8, -0.1, u)
        assertEquals("acceso: tono da 0,25 alzato di 6 dB", 20 * log10(0.5 / sqrt(2.0)), prima, 0.5)
        assertTrue("spento: già sceso dopo mezzo secondo", dbFra(x, 0.25, 0.5, u) < prima - 2.0)
        assertEquals("spento: -6 dB", -6.0, dbFra(x, 1.5, 2.3, u) - prima, 0.5)
    }

    @Test fun laCompressioneAccesaAMetaBranoAbbassaIPicchiDelTonoForte() {
        // Tono a 0,8: senza compressione il picco resta 0,8; con la compressione sopra -12 dBFS e il suo guadagno di 1,4 scende a 0,685.
        val a = tono("a", 440, 5, ampiezza = 0.8f)
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(a), 0) }
        aspetta("a oltre 1,5 s") { posizione(s) > 1500 }
        audio.value = audio.value.copy(compressione = true)
        aspetta("fine di a") { sulPrincipale { !s.lettore.stato.value.inRiproduzione } }
        val x = chiudiERegistrazione(s)
        val c = fotogramma(s, "compressione accesa")
        assertTrue("acceso a metà brano: ${c / f.toDouble()} s", c > f && c < 3 * f)
        fun picco(da: Double, a: Double) = (c + (da * f).toInt() until c + (a * f).toInt()).maxOf { abs(x[it]) }
        val prima = picco(-0.8, -0.1)
        // Il guadagno segue con costante di 0,4 s: dopo 1,5 s è arrivato.
        val dopo = picco(1.5, 2.5)
        assertEquals("spenta: il picco è quello del tono", 0.8, prima.toDouble(), 0.03)
        assertEquals("accesa: il picco scende al valore compresso", 0.685, dopo.toDouble(), 0.04)
        // Niente controllo dei clic: la compressione agisce subito sul campione (solo il guadagno è morbido), quindi
        // accenderla su un tono forte è un piccolo scalino di livello per com'è fatta CatenaEffetti, uguale sul telefono.
    }

    /** W13: la dissolvenza scelta a metà brano vale già per il passaggio, che dal lettore diventa un incrocio vero. */
    @Test fun conLaDissolvenzaSceltaAMetaBranoIDueBraniSiIncrociano() {
        val a = tono("a", 440, 7); val b = tono("b", 660, 7)
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(a, b), 0) }
        aspetta("a oltre 1 s") { posizione(s) > 1000 }
        // 2 s, meno di un terzo di 7 s: l'incrocio dura quanto scelto.
        audio.value = audio.value.copy(dissolvenzaSecondi = 2)
        aspetta("b oltre 3 s") { sulPrincipale { s.lettore.stato.value.let { it.brano?.id == "b" && it.posizioneMs > 3000 } } }
        val x = chiudiERegistrazione(s)
        val inizio = fotogramma(s, "incrocio di 2000 ms")
        val fine = fotogramma(s, "fine dell'incrocio")
        assertEquals("l'incrocio dura 2 s", 2.0, (fine - inizio).toDouble() / f, 0.03)
        assertEquals("a esce 2 s prima della sua fine", 5.0, inizio.toDouble() / f, 0.05)
        val pieno = dbFra(x, -2.0, -1.0, inizio)
        // Ogni 50 ms (11 periodi della differenza fra i due toni) i due insieme restano al livello di uno solo.
        for (k in 0 until 40) {
            val l = dbFra(x, k * 0.05, (k + 1) * 0.05, inizio)
            assertTrue("a ${k * 50} ms dall'inizio dell'incrocio: ${l - pieno} dB", l > pieno - 3 && l < pieno + 1)
        }
        // A metà tutti e due a -3 dB (0,5 · cos 45°): si sentono insieme.
        val meta = inizio + f
        assertEquals("a a metà incrocio", 0.354, ampiezza(x, meta - f / 20, meta + f / 20, 440), 0.03)
        assertEquals("b a metà incrocio", 0.354, ampiezza(x, meta - f / 20, meta + f / 20, 660), 0.03)
        assertEquals("dopo l'incrocio resta solo b", 0.0, ampiezza(x, fine + f / 2, fine + f, 440), 0.01)
        val esito = AnalisiWav.analizza(wav, s.motore.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun ilTimerAMinutiSfumaGliUltimiDieciSecondiEPoiMetteInPausa() {
        val a = tono("a", 440, 30)
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(a), 0) }
        aspetta("a oltre 1 s") { posizione(s) > 1000 }
        TimerSpegnimento.imposta(15)
        // Per il Motore mancano 11 s: il primo secondo pieno, poi i 10 s della sfumatura.
        anticipo.set(15 * 60_000L - 11_000)
        aspetta("pausa del timer", 20_000) { sulPrincipale { !s.lettore.stato.value.inRiproduzione } }
        assertFalse("il timer si annulla", TimerSpegnimento.attivo)
        assertEquals("il brano resta", "a", sulPrincipale { s.lettore.stato.value.brano?.id })
        Thread.sleep(500)
        assertFalse("in pausa", s.motore.suona)
        // Play riprende al volume pieno: il timer non c'è più.
        sulPrincipale { s.lettore.playPausa() }
        aspetta("ripresa") { s.motore.misure.eventi.any { it.first == "ripresa" } }
        Thread.sleep(1200)
        val x = chiudiERegistrazione(s)
        val p = fotogramma(s, "pausa del timer")
        val pieno = dbFra(x, -10.9, -10.4, p)
        assertEquals("prima della sfumatura il tono è pieno", 20 * log10(0.5 / sqrt(2.0)), pieno, 0.5)
        // La curva della dissolvenza: -1,3 dB a 9 s dalla fine, -16 a 6 s, -35 a 3 s, poi quasi zero.
        assertTrue("a 9 s: ${dbFra(x, -9.1, -8.9, p) - pieno}", dbFra(x, -9.1, -8.9, p) - pieno in -3.5..0.0)
        assertTrue("a 6 s: ${dbFra(x, -6.1, -5.9, p) - pieno}", dbFra(x, -6.1, -5.9, p) - pieno in -21.0..-11.0)
        assertTrue("a 3 s: ${dbFra(x, -3.1, -2.9, p) - pieno}", dbFra(x, -3.1, -2.9, p) - pieno in -41.0..-29.0)
        assertTrue("l'ultimo mezzo secondo è quasi silenzio", dbFra(x, -0.5, 0.0, p) < pieno - 40)
        val r = fotogramma(s, "ripresa")
        val fraPausaERipresa = (p until r).maxOf { abs(x[it]) }
        assertTrue("dopo la pausa niente suono: $fraPausaERipresa", fraPausaERipresa < 0.01f)
        assertEquals("dopo la ripresa il volume è di nuovo pieno", pieno, dbFra(x, 0.4, 0.9, r), 0.5)
        val esito = AnalisiWav.analizza(wav, s.motore.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }

    @Test fun ilTimerAFineBranoSfumaGliUltimiOttoSecondiEFermaIlBranoDopoSenzaAprirlo() {
        val a = tono("a", 440, 10); val b = tono("b", 660, 4)
        TimerSpegnimento.fineBrano()
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(a, b), 0) }
        aspetta("b in ascolto, in pausa") { sulPrincipale { s.lettore.stato.value.let { it.brano?.id == "b" && !it.inRiproduzione } } }
        assertFalse("il timer si annulla", TimerSpegnimento.attivo)
        Thread.sleep(1500)
        assertEquals("b non parte e non si chiede il suo indirizzo", listOf("a"), banco.risolutore.chiesti.toList())
        assertFalse(s.motore.misure.eventi.any { it.first == "inizio di \"b\"" })
        assertEquals("b", s.motore.branoCorrente?.id)
        val x = chiudiERegistrazione(s)
        val p = fotogramma(s, "pausa del timer a fine brano")
        val pieno = dbFra(x, -9.4, -8.4, p)
        assertEquals("prima degli ultimi 8 s il tono è pieno", 20 * log10(0.5 / sqrt(2.0)), pieno, 0.5)
        // La curva su 8 s: -22,5 dB a metà, -43 a 1 s dalla fine.
        assertTrue("a 4 s dalla fine: ${dbFra(x, -4.1, -3.9, p) - pieno}", dbFra(x, -4.1, -3.9, p) - pieno in -27.0..-18.0)
        assertTrue("a 1 s dalla fine: ${dbFra(x, -1.1, -0.9, p) - pieno}", dbFra(x, -1.1, -0.9, p) - pieno < -35)
        val dopo = (p until x.size).maxOfOrNull { abs(x[it]) } ?: 0f
        assertTrue("dopo il passaggio niente suono: $dopo", dopo < 0.01f)
    }

    @Test fun annullareIlTimerRimetteIlVolume() {
        val a = tono("a", 440, 30)
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(a), 0) }
        aspetta("a oltre 1 s") { posizione(s) > 1000 }
        TimerSpegnimento.imposta(15)
        anticipo.set(15 * 60_000L - 9_500)
        Thread.sleep(4000)
        TimerSpegnimento.annulla()
        aspetta("annullo visto dal Motore") { s.motore.misure.eventi.any { it.first == "timer annullato" } }
        Thread.sleep(1000)
        assertTrue("il brano va avanti", sulPrincipale { s.lettore.stato.value.inRiproduzione })
        val x = chiudiERegistrazione(s)
        val u = fotogramma(s, "timer annullato")
        val pieno = dbFra(x, 0.4, 0.9, u)
        assertEquals("dopo l'annullo il volume è pieno", 20 * log10(0.5 / sqrt(2.0)), pieno, 0.5)
        assertTrue("prima dell'annullo si sfumava: ${dbFra(x, -0.5, -0.1, u) - pieno}", dbFra(x, -0.5, -0.1, u) < pieno - 12)
        val esito = AnalisiWav.analizza(wav, s.motore.misure.eventi.toList())
        assertEquals(esito.testo, 0, esito.clic)
    }
}
