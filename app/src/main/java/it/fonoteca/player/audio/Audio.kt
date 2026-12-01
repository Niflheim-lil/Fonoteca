package it.fonoteca.player.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

// Equalizzatore, preset, dissolvenza, volume uniforme e timer stanno nel modulo comune `suono` (stesso pacchetto),
// condiviso con Brotify per il PC.

/** Livello della musica da 0 a 1, aggiornato a ogni blocco di suono (per i temi animati, compito 4c). */
object LivelloAudio { @Volatile var valore = 0f }

/**
 * Il processore audio di Fonoteca dentro ExoPlayer (compiti 15, 16, 17). Gli effetti veri (equalizzatore, volume
 * uniforme, compressione, limitatore) sono in [CatenaEffetti], codice comune con il PC: qui si convertono soltanto i
 * campioni da e verso il formato di Media3 (PCM 16 bit o float).
 */
class ProcessoreFonoteca : BaseAudioProcessor() {
    private val catena = CatenaEffetti()
    var eqAttivo: Boolean get() = catena.eqAttivo; set(v) { catena.eqAttivo = v }
    var guadagni: FloatArray get() = catena.guadagni; set(v) { catena.guadagni = v }
    /** Volume uniforme: guadagno del brano in dB (da loudness di YouTube). Cambia piano, mai di colpo. */
    var guadagnoBranoDb: Float get() = catena.guadagnoBranoDb; set(v) { catena.guadagnoBranoDb = v }
    var compressione: Boolean get() = catena.compressione; set(v) { catena.compressione = v }
    /** L'entrata breve dopo un cambio di brano a mano, sui campioni (compito 60): il servizio la arma prima del salto. */
    val entrata = EntrataDopoUnSalto()
    /** Solo il lettore della sessione muove gli sfondi: durante la sovrapposizione l'altro suona ma non conta (P4b). */
    @Volatile var misuraIlLivello = true

    private var formato = AudioFormat.NOT_SET
    private var appoggio = FloatArray(0)

    override fun onConfigure(f: AudioFormat): AudioFormat {
        if (f.encoding != C.ENCODING_PCM_16BIT && f.encoding != C.ENCODING_PCM_FLOAT) throw UnhandledAudioFormatException(f)
        formato = f
        catena.configura(f.sampleRate, f.channelCount)
        entrata.configura(f.sampleRate, f.channelCount)
        return f
    }

    /** Il suono riparte (salto, brano riaperto): se il servizio l'ha armata, qui comincia l'entrata. */
    override fun onFlush(flusso: androidx.media3.common.audio.AudioProcessor.StreamMetadata) { entrata.ripartiSeArmata() }

    override fun queueInput(ingresso: ByteBuffer) {
        val n = ingresso.remaining()
        if (n == 0) return
        val uscita = replaceOutputBuffer(n)
        val float = formato.encoding == C.ENCODING_PCM_FLOAT
        val campioni = n / (if (float) 4 else 2)
        if (appoggio.size < campioni) appoggio = FloatArray(campioni)
        val a = appoggio
        ingresso.order(ByteOrder.nativeOrder()); uscita.order(ByteOrder.nativeOrder())
        for (i in 0 until campioni) a[i] = if (float) ingresso.float else ingresso.short / 32768f
        catena.elabora(a, campioni)
        entrata.applica(a, campioni)
        for (i in 0 until campioni) {
            val x = a[i]
            if (float) uscita.putFloat(x) else uscita.putShort((x * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
        }
        if (misuraIlLivello) LivelloAudio.valore = catena.livello
        uscita.flip()
    }

    override fun onReset() { catena.azzera() }
}
