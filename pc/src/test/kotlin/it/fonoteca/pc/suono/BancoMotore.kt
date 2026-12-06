package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.asCoroutineDispatcher
import org.junit.Assert.assertTrue
import org.junit.rules.TemporaryFolder

/**
 * Il banco delle prove del Motore: toni in file WAV locali, un risolutore finto, gli eventi su un thread di prova
 * ("prova-eventi", al posto di quello di Swing), un'uscita finta che registra in WAV. Niente rete, niente casse.
 */
class BancoMotore(private val cartella: TemporaryFolder) : AutoCloseable {
    val f = Decodificatore.FREQUENZA
    private val esecutore = Executors.newSingleThreadExecutor { r -> Thread(r, THREAD_EVENTI).apply { isDaemon = true } }
    val risolutore = RisolutoreFinto()

    companion object {
        const val THREAD_EVENTI = "prova-eventi"
        fun brano(id: String, secondi: Int?) = Brano(Fonte.YOUTUBE_MUSIC, id, id, listOf("Prova"), null, secondi, null)
    }

    /** Un tono che finisce a fase zero (frequenza × secondi intero), così fra due toni non c'è un salto naturale. */
    fun tono(nome: String, hz: Int, secondi: Int, ampiezza: Float = 0.5f): File {
        val file = cartella.newFile("$nome.wav")
        RegistratoreWav(file).use { w ->
            val campioni = FloatArray(f * 2)
            val pcm = ByteArray(f * 4)
            repeat(secondi) { s ->
                for (i in 0 until f) { val v = ampiezza * sin(2 * PI * hz * (s * f + i) / f).toFloat(); campioni[2 * i] = v; campioni[2 * i + 1] = v }
                aPcm16(campioni, f * 2, pcm); w.scrivi(pcm, f)
            }
        }
        return file
    }

    /** Lo stesso suono in FLAC scritto da FFmpeg in un tubo: senza la durata nell'intestazione ("Duration: N/A"). */
    fun senzaDurata(wav: File): File {
        val flac = File(wav.parentFile, wav.nameWithoutExtension + ".flac")
        val p = ProcessBuilder(Ffmpeg.eseguibile(), "-nostdin", "-loglevel", "error", "-i", wav.path, "-f", "flac", "pipe:1")
            .redirectOutput(flac).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        assertTrue("FFmpeg non ha scritto il FLAC", p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0)
        return flac
    }

    /** Un brano che si apre dal file [file] (durata nota se [durataMs] non è null). */
    fun suonabile(id: String, file: File, durataMs: Long?, loudnessDb: Double? = null) {
        risolutore.sorgenti[id] = { Sorgente(file.path, durataMs, loudnessDb) }
    }

    fun rotto(id: String, errore: () -> Throwable) { risolutore.sorgenti[id] = { throw errore() } }

    fun motore(registro: RegistratoreWav, chi: ChiComanda, uscita: () -> Linea = { LineaFinta() }, pausaLungaMs: Long = Motore.PAUSA_LUNGA_MS): Motore {
        val m = Motore(uscita, risolutore, "Brotify-prova", esecutore.asCoroutineDispatcher(), registro, pausaLungaMs = pausaLungaMs)
        m.effetti.eqAttivo = false; m.volumeUniforme = false
        chi.motore = m; m.ascoltatore = chi
        return m
    }

    fun leggiWav(file: File): FloatArray {
        val b = file.readBytes()
        val bb = ByteBuffer.wrap(b, 44, b.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray((b.size - 44) / 4) { val s = bb.getShort() / 32768f; bb.getShort(); s }
    }

    /** Livello (dBFS) fra i campioni [da] e [a] del canale sinistro. */
    fun db(x: FloatArray, da: Int, a: Int): Double {
        var s = 0.0; for (i in da until a) s += x[i] * x[i]
        return 20 * log10(sqrt(s / (a - da)).coerceAtLeast(1e-7))
    }

    /**
     * Quanti ms ci mette l'entrata: dal primo suono dopo il fotogramma [da] (un brano aperto a mano può partire dopo un
     * attimo di silenzio, il tempo di aprire FFmpeg) a 1 dB dal livello [pieno], a blocchi di 10 ms.
     */
    fun salitaMs(x: FloatArray, da: Int, pieno: Double): Long {
        val passo = f / 100
        var i = da
        while (i + passo < x.size && db(x, i, i + passo) < -70) i += passo
        val inizio = i
        while (i + passo < x.size && db(x, i, i + passo) < pieno - 1) i += passo
        return (i - inizio) * 1000L / f
    }

    /** Frequenza dominante fra [da] e [a], dai passaggi per lo zero. */
    fun frequenza(x: FloatArray, da: Int, a: Int): Double {
        var passaggi = 0
        for (i in da + 1 until a) if ((x[i - 1] < 0f) != (x[i] < 0f)) passaggi++
        return passaggi / 2.0 / ((a - da).toDouble() / f)
    }

    fun ffmpegFigli(): Long = ProcessHandle.current().descendants()
        .filter { p -> p.info().command().map { it.endsWith("ffmpeg.exe") }.orElse(false) }.count()

    override fun close() { esecutore.shutdownNow() }
}

/**
 * Le uscite delle prove sui guasti: ogni apertura dà una [LineaFinta] che si guasta a comando ([guasta]: la scrittura
 * lancia [UscitaPersa], come le cuffie staccate), oppure non si apre affatto finché [senzaDispositivi] è vero.
 */
class UsciteGuastabili {
    @Volatile var senzaDispositivi = false
    @Volatile var guasta = false
    val aperture = AtomicInteger()
    val chiuse = AtomicInteger()

    fun apri(): Linea {
        if (senzaDispositivi) throw IllegalStateException("nessun dispositivo audio")
        aperture.incrementAndGet()
        guasta = false
        val finta = LineaFinta()
        return object : Linea by finta {
            override fun scrivi(pcm: ByteArray, fotogrammi: Int) {
                if (guasta) throw UscitaPersa("cuffie staccate (finto)")
                finta.scrivi(pcm, fotogrammi)
            }
            override fun close() { chiuse.incrementAndGet() }
        }
    }
}

/** Indirizzi dai file locali; conta cosa si chiede e cosa si dimentica. */
class RisolutoreFinto : RisolutoreAudio {
    val sorgenti = ConcurrentHashMap<String, () -> Sorgente>()
    val chiesti: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val dimenticati: MutableList<String> = Collections.synchronizedList(mutableListOf())
    override fun risolvi(brano: Brano): Sorgente { chiesti += brano.id; return sorgenti.getValue(brano.id)() }
    override fun dimentica(brano: Brano) { dimenticati += brano.id }
}

/**
 * Chi comanda, finto: con una [coda] risponde a ogni cambio col brano dopo (come farà LettorePc), senza coda non
 * risponde mai; con [ripetiUno] ridice lo stesso brano, come LettorePc con "ripeti uno". Registra gli eventi e
 * controlla che arrivino tutti sul thread di prova.
 */
class ChiComanda(private val coda: List<Brano>? = null, private val ripetiUno: Boolean = false) : AscoltatoreMotore {
    lateinit var motore: Motore
    val cambi: MutableList<Pair<String, MotivoCambio>> = Collections.synchronizedList(mutableListOf())
    val errori: MutableList<Pair<String, Boolean>> = Collections.synchronizedList(mutableListOf())
    val fermate: MutableList<Pair<String, MotivoFermata>> = Collections.synchronizedList(mutableListOf())
    val posizioni: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    val caricamenti: MutableList<Boolean> = Collections.synchronizedList(mutableListOf())
    val fini = AtomicInteger()
    val fuoriThread = AtomicInteger()

    /** Suona la coda dal brano [i], come un tocco su una riga. */
    fun suona(i: Int, daMs: Long = 0) {
        val c = coda!!
        motore.apri(c[i], daMs); motore.impostaSuccessivo(if (ripetiUno) c[i] else c.getOrNull(i + 1))
    }

    // Con le asserzioni accese le coroutine aggiungono " @coroutine#n" al nome del thread.
    private fun controlla() { if (!Thread.currentThread().name.startsWith(BancoMotore.THREAD_EVENTI)) fuoriThread.incrementAndGet() }

    override fun alCambio(brano: Brano, motivo: MotivoCambio) {
        controlla(); cambi += brano.id to motivo
        coda?.let { c -> motore.impostaSuccessivo(if (ripetiUno) brano else c.getOrNull(c.indexOfFirst { it.id == brano.id } + 1)) }
    }
    override fun allaFine() { controlla(); fini.incrementAndGet() }
    override fun alErrore(brano: Brano, rifiuto: Boolean) { controlla(); errori += brano.id to rifiuto }
    override fun allaFermata(brano: Brano, motivo: MotivoFermata) { controlla(); fermate += brano.id to motivo }
    override fun allaPosizione(posizioneMs: Long, durataMs: Long?) { controlla(); posizioni += posizioneMs }
    override fun alCaricamento(inCaricamento: Boolean) { controlla(); caricamenti += inCaricamento }

    fun aspetta(cosa: String, massimoMs: Long = 20_000, condizione: () -> Boolean) {
        val fine = System.currentTimeMillis() + massimoMs
        while (!condizione() && System.currentTimeMillis() < fine) Thread.sleep(20)
        assertTrue("non è successo in tempo: $cosa", condizione())
    }

    fun aspettaFine(volte: Int = 1, massimoMs: Long = 20_000) = aspetta("fine della coda n. $volte", massimoMs) { fini.get() >= volte }
}
