package it.fonoteca.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/**
 * Copia congelata del processore com'era il 26/11, prima che gli effetti passassero nel modulo comune `suono`.
 * Serve solo a `ProcessoreFonotecaTest` per dimostrare che il telefono suona identico: NON modificarla.
 * (Unica differenza: il livello va in un campo invece che nell'oggetto globale LivelloAudio.)
 */
class ProcessoreVecchio : BaseAudioProcessor() {
    @Volatile var eqAttivo = false
    @Volatile var guadagni: FloatArray = FloatArray(10)
    /** Volume uniforme: guadagno del brano in dB (da loudness di YouTube). Cambia piano, mai di colpo (vedi sotto). */
    @Volatile var guadagnoBranoDb = 0f
    @Volatile var compressione = false

    private var formato = AudioFormat.NOT_SET
    private var filtri: Array<Array<Campana>> = emptyArray()
    private var guadagniUsati: FloatArray? = null
    /** Guadagno applicato davvero: insegue quello voluto in circa mezzo secondo (prima saltava, anche a metà brano). */
    private var guadagnoAttuale = 1f
    private var primoBlocco = true
    private var inviluppo = 0f
    private var livelloLento = 0f
    var livello = 0f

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
        val bersaglio = 10f.pow(guadagnoBranoDb / 20f) * pre * (if (compressione) 1.4f else 1f)
        if (primoBlocco) { guadagnoAttuale = bersaglio; primoBlocco = false }
        // Costante di tempo di 0,4 s: un cambio di volume uniforme (brano nuovo) o di equalizzatore non si sente come scatto.
        val passo = 1f - kotlin.math.exp(-1f / (0.4f * formato.sampleRate * canali))
        var g = guadagnoAttuale
        val rilascio = 0.9995f; val soglia = 0.89f
        var somma = 0f
        ingresso.order(ByteOrder.nativeOrder()); uscita.order(ByteOrder.nativeOrder())
        for (i in 0 until campioni) {
            var x = if (float) ingresso.float else ingresso.short / 32768f
            if (eq) for (c in filtri[i % canali]) x = c.passa(x)
            g += (bersaglio - g) * passo
            x *= g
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
        guadagnoAttuale = g
        livelloLento = livelloLento * 0.7f + sqrt(somma / campioni) * 3f * 0.3f
        livello = livelloLento.coerceIn(0f, 1f)
        uscita.flip()
    }

    override fun onReset() { filtri = emptyArray(); guadagniUsati = null; inviluppo = 0f; primoBlocco = true }
}
