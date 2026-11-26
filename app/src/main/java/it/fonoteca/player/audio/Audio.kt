package it.fonoteca.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Le dieci bande dell'equalizzatore (Hz). */
val BANDE = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)

enum class Preset(val nome: String, val guadagni: FloatArray) {
    PIATTO("Piatto", FloatArray(10)),
    BASSI("Bassi", floatArrayOf(6f, 5f, 3.5f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f)),
    POP("Pop", floatArrayOf(-1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 0f, 1f)),
    ROCK("Rock", floatArrayOf(4f, 3f, 2f, 0f, -1f, -1f, 0f, 2f, 3f, 4f)),
    ELETTRONICA("Elettronica", floatArrayOf(5f, 4f, 1f, 0f, -2f, 1f, 0f, 1f, 4f, 5f)),
    VOCE("Voce", floatArrayOf(-2f, -1f, 0f, 2f, 4f, 4f, 3f, 1f, 0f, -1f)),
    ACUSTICO("Acustico", floatArrayOf(3f, 3f, 2f, 1f, 1f, 1f, 2f, 2f, 2f, 1f)),
    NOTTE("Notte", floatArrayOf(-3f, -2f, 0f, 1f, 2f, 2f, 1f, -1f, -3f, -4f)),
}

/** Filtro a campana (formule RBJ "Audio EQ Cookbook"). Un filtro per banda e per canale. */
class Campana(fs: Float, f: Float, guadagnoDb: Float, q: Float = 1.41f) {
    private val b0: Float; private val b1: Float; private val b2: Float; private val a1: Float; private val a2: Float
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f
    init {
        val a = 10.0.pow(guadagnoDb / 40.0)
        val w0 = 2 * PI * f / fs
        val alfa = sin(w0) / (2 * q)
        val a0 = 1 + alfa / a
        b0 = ((1 + alfa * a) / a0).toFloat(); b1 = (-2 * cos(w0) / a0).toFloat(); b2 = ((1 - alfa * a) / a0).toFloat()
        a1 = (-2 * cos(w0) / a0).toFloat(); a2 = ((1 - alfa / a) / a0).toFloat()
    }
    fun passa(x: Float): Float {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }
    /** Guadagno alla frequenza [f] (per i test). */
    fun guadagnoA(f: Float, fs: Float): Double {
        val w = 2 * PI * f / fs
        fun modulo(c0: Float, c1: Float, c2: Float): Double {
            val re = c0 + c1 * cos(-w) + c2 * cos(-2 * w); val im = c1 * sin(-w) + c2 * sin(-2 * w)
            return sqrt(re * re + im * im)
        }
        return modulo(b0, b1, b2) / modulo(1f, a1, a2)
    }
}

/** Livello della musica da 0 a 1, aggiornato a ogni blocco di suono (per i temi animati, compito 4c). */
object LivelloAudio { @Volatile var valore = 0f }

/**
 * Il processore audio di Fonoteca (compiti 15, 16, 17), dentro ExoPlayer: equalizzatore, volume uniforme del brano,
 * compressione leggera, dissolvenza (passaggi tra brani e timer), limitatore. Lavora su PCM 16 bit e float.
 */
class ProcessoreFonoteca : BaseAudioProcessor() {
    @Volatile var eqAttivo = false
    @Volatile var guadagni: FloatArray = FloatArray(10)
    /** Volume uniforme: guadagno del brano in dB (da loudness di YouTube). */
    @Volatile var guadagnoBranoDb = 0f
    @Volatile var compressione = false
    /** Dissolvenza (0..1) decisa dal servizio: passaggi tra brani e timer di spegnimento. */
    @Volatile var dissolvenza = 1f

    private var formato = AudioFormat.NOT_SET
    private var filtri: Array<Array<Campana>> = emptyArray()
    private var guadagniUsati: FloatArray? = null
    private var dissolvenzaPrima = 1f
    private var inviluppo = 0f
    private var livelloLento = 0f

    override fun onConfigure(f: AudioFormat): AudioFormat {
        if (f.encoding != C.ENCODING_PCM_16BIT && f.encoding != C.ENCODING_PCM_FLOAT) throw UnhandledAudioFormatException(f)
        formato = f; guadagniUsati = null
        return f
    }

    private fun preparaFiltri() {
        val g = guadagni
        if (guadagniUsati?.contentEquals(g) == true && filtri.size == formato.channelCount) return
        val fs = formato.sampleRate.toFloat()
        filtri = Array(formato.channelCount) { BANDE.indices.filter { g[it] != 0f && BANDE[it] < fs / 2 }.map { Campana(fs, BANDE[it], g[it]) }.toTypedArray() }
        guadagniUsati = g.copyOf()
    }

    override fun queueInput(ingresso: ByteBuffer) {
        val n = ingresso.remaining()
        if (n == 0) return
        val uscita = replaceOutputBuffer(n)
        val canali = formato.channelCount
        val float = formato.encoding == C.ENCODING_PCM_FLOAT
        val campioni = n / (if (float) 4 else 2)
        val eq = eqAttivo
        if (eq) preparaFiltri()
        // Pre-attenuazione: se l'equalizzatore alza qualche banda, si abbassa tutto della metà del massimo (niente distorsione).
        val pre = if (eq) 10f.pow(-(guadagni.maxOrNull()?.coerceAtLeast(0f) ?: 0f) / 2f / 20f) else 1f
        val brano = 10f.pow(guadagnoBranoDb / 20f) * pre * (if (compressione) 1.4f else 1f)
        val dDa = dissolvenzaPrima; val dA = dissolvenza; dissolvenzaPrima = dA
        val rilascio = 0.9995f; val soglia = 0.89f
        var somma = 0f
        ingresso.order(ByteOrder.nativeOrder()); uscita.order(ByteOrder.nativeOrder())
        for (i in 0 until campioni) {
            var x = if (float) ingresso.float else ingresso.short / 32768f
            if (eq) for (c in filtri[i % canali]) x = c.passa(x)
            // La dissolvenza cambia gradualmente lungo il blocco: niente scatti.
            x *= brano * (dDa + (dA - dDa) * i / campioni)
            if (compressione) {
                // Compressione leggera 2:1 sopra -12 dBFS.
                val a = abs(x); if (a > 0.25f) x = sign(x) * (0.25f + (a - 0.25f) / 2f)
            }
            // Limitatore: l'inviluppo segue i picchi, il guadagno scende solo quando servirebbe.
            inviluppo = max(abs(x), inviluppo * rilascio)
            if (inviluppo > soglia) x *= soglia / inviluppo
            somma += x * x
            if (float) uscita.putFloat(x) else uscita.putShort((x * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
        }
        livelloLento = livelloLento * 0.7f + sqrt(somma / campioni) * 3f * 0.3f
        LivelloAudio.valore = livelloLento.coerceIn(0f, 1f)
        uscita.flip()
    }

    override fun onReset() { filtri = emptyArray(); guadagniUsati = null; inviluppo = 0f }
}

/** Volume uniforme: dal volume percepito di YouTube (es. -18 dB) al guadagno da applicare, verso -14 dB, con limiti. */
fun guadagnoUniforme(loudnessDb: Double?): Float = loudnessDb?.let { (-14.0 - it).toFloat().coerceIn(-10f, 6f) } ?: 0f

/** Timer di spegnimento (compito 16): minuti o "a fine brano"; il servizio lo legge e sfuma prima di fermare. */
object TimerSpegnimento {
    @Volatile var scadenzaMs: Long = 0
    @Volatile var aFineBrano = false
    /** Durata scelta, per mostrarla selezionata nella pagina del timer. */
    @Volatile var minuti: Int? = null
    fun imposta(minuti: Int) { aFineBrano = false; this.minuti = minuti; scadenzaMs = System.currentTimeMillis() + minuti * 60_000L }
    fun fineBrano() { scadenzaMs = 0; minuti = null; aFineBrano = true }
    fun annulla() { scadenzaMs = 0; minuti = null; aFineBrano = false }
    val attivo get() = scadenzaMs > 0 || aFineBrano
}
