package it.fonoteca.pc.suono

import java.io.File
import java.io.RandomAccessFile
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.math.roundToInt

/** Dove va il suono: le casse di Windows ([LineaJavaSound]) o un orologio finto per le prove ([LineaFinta]). */
interface Linea : AutoCloseable {
    /** Fotogrammi che la linea tiene in coda, al massimo. */
    val capienza: Int
    /** Scrive [fotogrammi] fotogrammi PCM 16 bit stereo; aspetta se la linea è piena. */
    fun scrivi(pcm: ByteArray, fotogrammi: Int)
    /** Fotogrammi già suonati dall'apertura. */
    fun suonati(): Long
    fun ferma()
    fun riparti()
    /** Aspetta che quello che è in coda sia suonato. */
    fun svuotaSuonando()
    /** Butta via quello che è in coda (dopo una rampa a zero, quindi senza clic). */
    fun butta()
}

/**
 * Java Sound sul mixer predefinito. Su Windows è DirectSound aperto sul "Primary Sound Driver" (GUID nullo, verificato
 * nel sorgente di OpenJDK): Windows sposta da solo il suono quando cambia il dispositivo predefinito (cuffie).
 */
class LineaJavaSound(frequenza: Int = Decodificatore.FREQUENZA, millisecondi: Int = 150) : Linea {
    private val formato = AudioFormat(frequenza.toFloat(), 16, 2, true, false)
    private val linea: SourceDataLine = AudioSystem.getSourceDataLine(formato)
    private var scritti = 0L

    init {
        linea.open(formato, frequenza * 4 * millisecondi / 1000)
        linea.start()
    }

    override val capienza: Int get() = linea.bufferSize / 4
    /** Nome del mixer, per i messaggi. */
    val descrizione: String = "${linea.lineInfo} buffer ${linea.bufferSize / 4} fotogrammi"

    override fun scrivi(pcm: ByteArray, fotogrammi: Int) {
        var fatti = 0
        val byte = fotogrammi * 4
        while (fatti < byte) {
            val n = linea.write(pcm, fatti, byte - fatti)
            if (n <= 0) break // linea chiusa o fermata
            fatti += n
        }
        scritti += fotogrammi
    }

    override fun suonati(): Long = linea.longFramePosition
    override fun ferma() = linea.stop()
    override fun riparti() = linea.start()
    override fun svuotaSuonando() = linea.drain()
    override fun butta() = linea.flush()
    override fun close() { linea.stop(); linea.flush(); linea.close() }
}

/** Una linea senza casse: lascia passare il tempo come una vera (per le prove automatiche e i PC senza audio). */
class LineaFinta(private val frequenza: Int = Decodificatore.FREQUENZA, millisecondi: Int = 150) : Linea {
    override val capienza = frequenza * millisecondi / 1000
    private var scritti = 0L
    private var inizioNs = System.nanoTime()
    private var suonatiPrima = 0L
    private var ferma = false

    @Synchronized override fun suonati(): Long =
        if (ferma) suonatiPrima else minOf(scritti, suonatiPrima + (System.nanoTime() - inizioNs) * frequenza / 1_000_000_000)

    override fun scrivi(pcm: ByteArray, fotogrammi: Int) {
        while (true) {
            val inCoda = synchronized(this) { scritti - suonati() }
            if (inCoda + fotogrammi <= capienza) break
            Thread.sleep(2)
        }
        synchronized(this) {
            // Se la linea era rimasta vuota, il tempo riparte da adesso (come una scheda audio che aspetta dati).
            if (scritti == suonati() && !ferma) { suonatiPrima = scritti; inizioNs = System.nanoTime() }
            scritti += fotogrammi
        }
    }

    @Synchronized override fun ferma() { suonatiPrima = suonati(); ferma = true }
    @Synchronized override fun riparti() { if (ferma) { ferma = false; inizioNs = System.nanoTime() } }
    override fun svuotaSuonando() { while (synchronized(this) { scritti - suonati() } > 0 && !ferma) Thread.sleep(2) }
    @Synchronized override fun butta() { suonatiPrima = suonati(); scritti = suonatiPrima; inizioNs = System.nanoTime() }
    override fun close() {}
}

/** Registra in un WAV 16 bit stereo quello che va alle casse (per controllare passaggi e dissolvenze a orecchio o coi numeri). */
class RegistratoreWav(file: File, private val frequenza: Int = Decodificatore.FREQUENZA) : AutoCloseable {
    private val f = RandomAccessFile(file, "rw").apply { setLength(0); write(ByteArray(44)) }
    private var byte = 0L

    fun scrivi(pcm: ByteArray, fotogrammi: Int) { f.write(pcm, 0, fotogrammi * 4); byte += fotogrammi * 4 }

    override fun close() {
        fun le32(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        f.seek(0)
        f.write("RIFF".toByteArray()); f.write(le32(36 + byte)); f.write("WAVEfmt ".toByteArray())
        f.write(le32(16)); f.write(le16(1)); f.write(le16(2)); f.write(le32(frequenza.toLong())); f.write(le32(frequenza * 4L))
        f.write(le16(4)); f.write(le16(16)); f.write("data".toByteArray()); f.write(le32(byte))
        f.close()
    }
}

/** Da float (-1..1) a PCM 16 bit little endian, arrotondando come il processore del telefono. */
fun aPcm16(campioni: FloatArray, n: Int, uscita: ByteArray, muto: Boolean = false) {
    for (i in 0 until n) {
        val v = if (muto) 0 else (campioni[i] * 32767f).roundToInt().coerceIn(-32768, 32767)
        uscita[2 * i] = v.toByte(); uscita[2 * i + 1] = (v shr 8).toByte()
    }
}
