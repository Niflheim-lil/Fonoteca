package it.fonoteca.pc.suono

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.math.roundToInt

/**
 * Dove va il suono: le casse di Windows ([LineaJavaSound]) o un orologio finto per le prove ([LineaFinta]). Una linea
 * che non suona più (cuffie staccate, dispositivo sparito) lo dice con [UscitaPersa]: il Motore si ferma in pausa e al
 * play ne apre una nuova.
 */
interface Linea : AutoCloseable {
    /** Fotogrammi che la linea tiene in coda, al massimo. */
    val capienza: Int
    /** Che uscita è, per il registro. */
    val descrizione: String
    /** Scrive [fotogrammi] fotogrammi PCM 16 bit stereo; aspetta se la linea è piena, [UscitaPersa] se non suona più. */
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

/** L'uscita audio non suona più (o non si apre): cuffie staccate, dispositivo cambiato o sparito. */
class UscitaPersa(messaggio: String, causa: Throwable? = null) : IOException(messaggio, causa)

/**
 * Si accorge di una linea ferma: se i fotogrammi suonati non cambiano per più di [massimoNs] mentre si aspetta posto,
 * la linea non suona più. [riparti] a ogni nuova attesa, così una pausa lunga non conta.
 */
class SentinellaLinea(private val massimoNs: Long = 2_000_000_000L, private val orologio: () -> Long = System::nanoTime) {
    private var ultimo = Long.MIN_VALUE
    private var dalNs = 0L

    fun riparti() { ultimo = Long.MIN_VALUE }

    fun controlla(suonati: Long) {
        val ora = orologio()
        if (suonati != ultimo) { ultimo = suonati; dalNs = ora; return }
        if (ora - dalNs > massimoNs) throw UscitaPersa("la linea non suona da ${(ora - dalNs) / 1_000_000} ms")
    }
}

/**
 * Java Sound sul mixer predefinito. Su Windows è DirectSound aperto sul "Primary Sound Driver" (GUID nullo, verificato
 * nel sorgente di OpenJDK), che di solito segue il dispositivo predefinito quando cambia (cuffie). Se invece la linea
 * smette di suonare, `write` di Java Sound aspetterebbe per sempre: qui si scrive solo il posto libero e una linea
 * ferma per 2 s diventa [UscitaPersa], così il thread audio non resta appeso.
 */
class LineaJavaSound(private val frequenza: Int = Decodificatore.FREQUENZA, millisecondi: Int = 150) : Linea {
    private val formato = AudioFormat(frequenza.toFloat(), 16, 2, true, false)
    private val linea: SourceDataLine = AudioSystem.getSourceDataLine(formato)
    private val sentinella = SentinellaLinea()
    private var scritti = 0L

    init {
        linea.open(formato, frequenza * 4 * millisecondi / 1000)
        linea.start()
    }

    override val capienza: Int get() = linea.bufferSize / 4
    /** Nome del mixer, per i messaggi. */
    override val descrizione: String = "${linea.lineInfo} buffer ${linea.bufferSize / 4} fotogrammi"

    override fun scrivi(pcm: ByteArray, fotogrammi: Int) {
        var fatti = 0
        val byte = fotogrammi * 4
        sentinella.riparti()
        while (fatti < byte) {
            if (!linea.isOpen) throw UscitaPersa("linea chiusa")
            val libero = linea.available() / 4 * 4
            val n = if (libero == 0) 0 else try { linea.write(pcm, fatti, minOf(libero, byte - fatti)) } catch (e: RuntimeException) {
                throw UscitaPersa("scrittura rifiutata", e)
            }
            if (n > 0) fatti += n else { sentinella.controlla(linea.longFramePosition); Thread.sleep(2) }
        }
        scritti += fotogrammi
    }

    override fun suonati(): Long = linea.longFramePosition
    override fun ferma() = comando { linea.stop() }
    override fun riparti() = comando { linea.start() }

    /** Aspetta che suoni quello che è in coda, ma non oltre la capienza e 300 ms: una linea persa non blocca la pausa. */
    override fun svuotaSuonando() {
        val fine = System.nanoTime() + (capienza * 1000L / frequenza + 300) * 1_000_000
        while (suonati() < scritti && System.nanoTime() < fine) Thread.sleep(2)
    }

    override fun butta() = comando { linea.flush(); scritti = suonati() }
    override fun close() { runCatching { linea.stop(); linea.flush() }; linea.close() }

    private fun comando(azione: () -> Unit) = try { azione() } catch (e: RuntimeException) { throw UscitaPersa("comando rifiutato", e) }
}

/** Una linea senza casse: lascia passare il tempo come una vera (per le prove automatiche e i PC senza audio). */
class LineaFinta(private val frequenza: Int = Decodificatore.FREQUENZA, millisecondi: Int = 150) : Linea {
    override val capienza = frequenza * millisecondi / 1000
    override val descrizione = "finta (senza casse)"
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
