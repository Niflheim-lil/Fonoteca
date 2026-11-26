package it.fonoteca.pc.suono

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Un brano aperto da FFmpeg, come processo separato (scelta del 26/11, vedi tasks/app PC 2026-11-26.md): FFmpeg legge
 * l'indirizzo (YouTube Opus/AAC, SoundCloud HLS/MP3), decodifica e manda il suono crudo — float 32 bit, 48 kHz,
 * stereo — su stdout; un thread lo mette nel serbatoio. Un salto = un decodificatore nuovo con [inizioMs].
 * Se FFmpeg si blocca o sbaglia si chiude il processo: Brotify non cade.
 */
class Decodificatore(
    url: String,
    val inizioMs: Long,
    userAgent: String,
    secondiDiScorta: Int = 4,
    /** Opzioni in più per l'ingresso (prima di -i), per le misure. */
    opzioniIngresso: List<String> = emptyList(),
) : AutoCloseable {
    companion object {
        const val FREQUENZA = 48_000
        const val CANALI = 2
        private val DURATA = Regex("""Duration: (\d+):(\d\d):(\d\d)\.(\d\d)""")
        private val INDIRIZZO = Regex("""https?://\S+""")
    }

    private val serbatoio = AnelloPcm(FREQUENZA * CANALI * secondiDiScorta)
    private val processo: Process
    @Volatile private var chiuso = false

    /** FFmpeg ha finito di mandare suono (fine del brano, o errore). */
    @Volatile var finito = false; private set
    @Volatile var errore: String? = null; private set
    /** Durata del brano letta da FFmpeg (quella intera, anche dopo un salto). */
    @Volatile var durataMs: Long? = null; private set
    val avviatoNs: Long = System.nanoTime()
    @Volatile var primoSuonoNs = 0L; private set
    private val ultimeRighe = ArrayDeque<String>()

    init {
        val comando = buildList {
            add(Ffmpeg.eseguibile())
            addAll(listOf("-nostdin", "-hide_banner", "-nostats", "-loglevel", "info"))
            // Rete: stesso User-Agent del telefono, tempi massimi (microsecondi) e riconnessione limitata.
            // Solo per gli indirizzi web: su un file locale FFmpeg rifiuta le opzioni http ("Option not found").
            if (url.startsWith("http://") || url.startsWith("https://")) {
                addAll(listOf("-user_agent", userAgent, "-rw_timeout", "10000000", "-reconnect", "1",
                    "-reconnect_on_network_error", "1", "-reconnect_max_retries", "3", "-reconnect_delay_total_max", "6"))
                // FFmpeg 8.1, per riusare la connessione, prima di un salto scarica tutto il resto del brano (su Windows
                // la soglia è la finestra TCP, di diversi MB): su YouTube un salto costava 4-8 s. Con 1 si riapre
                // subito dal punto giusto: 0,85-0,9 s (misura del 26/11, MisuraAperture).
                addAll(listOf("-short_seek_size", "1"))
                // SoundCloud (HLS): analisi breve e una connessione alla volta, da 2,7-5,8 s a 0,9-3 s per aprire o saltare.
                if (url.contains(".m3u8") || url.contains("/playlist"))
                    addAll(listOf("-probesize", "65536", "-analyzeduration", "500000", "-http_persistent", "1", "-http_multiple", "0"))
            }
            addAll(opzioniIngresso)
            if (inizioMs > 0) addAll(listOf("-ss", String.format(Locale.ROOT, "%.3f", inizioMs / 1000.0)))
            addAll(listOf("-i", url, "-map", "0:a:0", "-c:a", "pcm_f32le", "-ac", "$CANALI", "-ar", "$FREQUENZA", "-f", "f32le", "pipe:1"))
        }
        processo = ProcessBuilder(comando).start()
        processo.outputStream.close()
        thread(isDaemon = true, name = "ffmpeg-suono") { leggiSuono() }
        thread(isDaemon = true, name = "ffmpeg-messaggi") { leggiMessaggi() }
    }

    val pid: Long get() = processo.pid()

    /** Millisecondi dall'avvio al primo suono (null se non è ancora arrivato). */
    val msAlPrimoSuono: Long? get() = primoSuonoNs.takeIf { it > 0 }?.let { (it - avviatoNs) / 1_000_000 }

    /** Tempo di processore usato da FFmpeg finora (ms), per misurare il consumo. */
    fun processoreMs(): Long? = processo.toHandle().info().totalCpuDuration().map { it.toMillis() }.orElse(null)

    /** Copia fino a [n] campioni (interleaved) in [dst] senza aspettare. */
    fun leggi(dst: FloatArray, da: Int, n: Int): Int = serbatoio.leggi(dst, da, n)

    /** Niente più suono da leggere: FFmpeg ha finito e il serbatoio è vuoto. */
    val esaurito: Boolean get() = finito && serbatoio.disponibili == 0

    val campioniPronti: Int get() = serbatoio.disponibili

    private fun leggiSuono() {
        val ingresso = processo.inputStream
        val byte = ByteArray(32 * 1024)
        val campioni = FloatArray(byte.size / 4)
        var avanzo = 0 // byte di un fotogramma spezzato fra due letture
        try {
            while (true) {
                val n = ingresso.read(byte, avanzo, byte.size - avanzo)
                if (n < 0) break
                val totale = avanzo + n
                val interi = totale / (4 * CANALI) * (4 * CANALI)
                val bb = ByteBuffer.wrap(byte, 0, interi).order(ByteOrder.LITTLE_ENDIAN)
                val k = interi / 4
                for (i in 0 until k) campioni[i] = bb.getFloat()
                if (k > 0 && primoSuonoNs == 0L) primoSuonoNs = System.nanoTime()
                if (!serbatoio.scrivi(campioni, k)) break
                avanzo = totale - interi
                System.arraycopy(byte, interi, byte, 0, avanzo)
            }
        } catch (e: IOException) {
            if (!chiuso) errore = "Lettura interrotta: ${e.message}"
        } finally {
            if (!chiuso) {
                val uscito = runCatching { processo.waitFor(3, TimeUnit.SECONDS) }.getOrDefault(false)
                if (!uscito) {
                    // stdout chiuso ma il processo è ancora vivo: non deve restare in giro.
                    processo.destroyForcibly()
                    errore = errore ?: "FFmpeg non si chiudeva: ${messaggi().lastOrNull().orEmpty()}"
                } else {
                    val codice = processo.exitValue()
                    if (codice != 0) errore = errore ?: "FFmpeg è uscito con $codice: ${messaggi().lastOrNull().orEmpty()}"
                }
            }
            finito = true
        }
    }

    private fun leggiMessaggi() {
        runCatching {
            processo.errorStream.bufferedReader().forEachLine { riga ->
                DURATA.find(riga)?.let { m ->
                    val (h, mi, s, cs) = m.destructured
                    if (durataMs == null) durataMs = ((h.toLong() * 60 + mi.toLong()) * 60 + s.toLong()) * 1000 + cs.toLong() * 10
                }
                // Gli indirizzi firmati non si tengono nei messaggi (scadono, ma restano dati personali di sessione).
                synchronized(ultimeRighe) {
                    ultimeRighe.addLast(riga.replace(INDIRIZZO, "<indirizzo>").take(300))
                    while (ultimeRighe.size > 30) ultimeRighe.removeFirst()
                }
            }
        }
    }

    fun messaggi(): List<String> = synchronized(ultimeRighe) { ultimeRighe.toList() }

    /** Chiude FFmpeg segnando un errore (per esempio bloccato senza suono): chi suona lo vede e riapre il brano. */
    fun abbandona(motivo: String) { errore = errore ?: motivo; close() }

    override fun close() {
        if (chiuso) return
        chiuso = true
        serbatoio.chiudi()
        processo.destroy()
        thread(isDaemon = true, name = "ffmpeg-chiusura") {
            if (!processo.waitFor(1, TimeUnit.SECONDS)) processo.destroyForcibly()
        }
    }
}
