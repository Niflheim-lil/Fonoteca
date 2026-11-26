package it.fonoteca.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Gli effetti sono passati nel modulo comune `suono` (26/11) per usarli anche sul PC: il telefono deve suonare
 * IDENTICO, campione per campione. Si confronta il processore nuovo con la copia congelata di quello vecchio, con lo
 * stesso suono e gli stessi cambi di impostazioni durante il brano.
 */
class ProcessoreFonotecaTest {

    private fun prepara(p: AudioProcessor, fs: Int, canali: Int, codifica: Int) {
        p.configure(AudioFormat(fs, canali, codifica)); p.flush()
    }

    /** Un suono di prova: due toni, rumore e picchi oltre il fondo scala (per far lavorare il limitatore). */
    private fun suono(campioni: Int, canali: Int, seme: Int): FloatArray {
        val r = Random(seme)
        return FloatArray(campioni) { i ->
            val t = (i / canali) / 48000.0
            (0.6 * sin(2 * PI * 220 * t) + 0.35 * sin(2 * PI * 3100 * t + i % canali) + 0.25 * (r.nextDouble() - 0.5)).toFloat() *
                (if (i % 9000 < 600) 1.6f else 1f)
        }
    }

    private fun blocco(x: FloatArray, da: Int, n: Int, float: Boolean): ByteBuffer {
        val b = ByteBuffer.allocateDirect(n * (if (float) 4 else 2)).order(ByteOrder.nativeOrder())
        for (i in da until da + n) if (float) b.putFloat(x[i]) else b.putShort((x[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        b.flip(); return b
    }

    private fun leggi(p: AudioProcessor): ByteArray {
        val o = p.output; val a = ByteArray(o.remaining()); o.get(a); return a
    }

    private fun confronta(fs: Int, canali: Int, codifica: Int, seme: Int) {
        val nuovo = ProcessoreFonoteca(); val vecchio = ProcessoreVecchio()
        prepara(nuovo, fs, canali, codifica); prepara(vecchio, fs, canali, codifica)
        val float = codifica == C.ENCODING_PCM_FLOAT
        val x = suono(fs * canali * 6, canali, seme)
        val r = Random(seme + 1)
        var pos = 0; var giro = 0
        while (pos < x.size) {
            // Impostazioni che cambiano durante il brano, come quando Claudio tocca l'equalizzatore.
            when (giro % 7) {
                1 -> { nuovo.eqAttivo = true; vecchio.eqAttivo = true }
                2 -> Preset.entries[giro % Preset.entries.size].guadagni.let { nuovo.guadagni = it; vecchio.guadagni = it }
                3 -> (r.nextFloat() * 12f - 6f).let { nuovo.guadagnoBranoDb = it; vecchio.guadagnoBranoDb = it }
                4 -> (giro % 2 == 0).let { nuovo.compressione = it; vecchio.compressione = it }
                5 -> if (giro == 26) { nuovo.reset(); vecchio.reset(); prepara(nuovo, fs, canali, codifica); prepara(vecchio, fs, canali, codifica) }
                6 -> if (giro % 3 == 0) { nuovo.eqAttivo = false; vecchio.eqAttivo = false }
            }
            val n = minOf(canali * (1 + r.nextInt(2400)), x.size - pos)
            nuovo.queueInput(blocco(x, pos, n, float)); vecchio.queueInput(blocco(x, pos, n, float))
            assertArrayEquals("blocco $giro ($fs Hz, $canali canali, float=$float)", leggi(vecchio), leggi(nuovo))
            assertEquals(vecchio.livello, LivelloAudio.valore, 0f)
            pos += n; giro++
        }
    }

    @Test fun identicoA16bitStereo48k() = confronta(48000, 2, C.ENCODING_PCM_16BIT, 1)
    @Test fun identicoA16bitStereo44k() = confronta(44100, 2, C.ENCODING_PCM_16BIT, 2)
    @Test fun identicoInFloatStereo48k() = confronta(48000, 2, C.ENCODING_PCM_FLOAT, 3)
    @Test fun identicoInFloatMono() = confronta(44100, 1, C.ENCODING_PCM_FLOAT, 4)
}
