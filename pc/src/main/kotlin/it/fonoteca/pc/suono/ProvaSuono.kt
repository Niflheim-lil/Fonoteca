package it.fonoteca.pc.suono

import it.fonoteca.player.audio.Preset
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Flussi
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.SoundCloud
import it.fonoteca.sorgenti.YouTubeMusic
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers

/**
 * Prova del motore del suono per il PC (fase 0, compito 55). Cerca "Ho paura di uscire", il brano dopo dalla radio e
 * un brano SoundCloud (HLS), poi: passaggio con dissolvenza, pausa, salti avanti e indietro, passaggio a SoundCloud,
 * salto in HLS, fine coda. Alla fine stampa le misure e analizza la registrazione.
 *
 * Senza argomenti le casse restano mute (si registra soltanto in pc/build/prova-suono/uscita.wav).
 * Per ascoltare: gradlew :pc:run --args="--ad-alta-voce"
 */
fun main(args: Array<String>) {
    val adAltaVoce = "--ad-alta-voce" in args
    val cartella = File(args.firstOrNull { !it.startsWith("--") } ?: "build/prova-suono").apply { mkdirs() }
    val inizio = System.nanoTime()
    fun t() = "%6.1f s".format((System.nanoTime() - inizio) / 1e9)
    fun diario(s: String) = println("[${t()}] $s")
    fun attendi(ms: Long) = Thread.sleep(ms)

    Rete.inizializza()
    val yt = YouTubeMusic(conAccount = false)
    val a = yt.cercaBrani("Ho paura di uscire").first()
    val b = yt.radio(a.id).first { it.id != a.id && (it.durataSecondi ?: 0) > 150 }
    val c = runCatching { SoundCloud().cercaBrani("lofi hip hop", 10).firstOrNull { (it.durataSecondi ?: 0) in 100..400 } }.getOrNull()
    val coda = listOfNotNull(a, b, c)
    diario("Coda: " + coda.joinToString(" | ") { "${it.titolo} (${it.fonte}, ${it.durataSecondi} s)" })

    val formati = mutableMapOf<String, String>()
    fun trovaIndirizzo(br: Brano): Sorgente = when (br.fonte) {
        Fonte.YOUTUBE_MUSIC -> Flussi.youtube(br.id).let { f ->
            formati[br.titolo] = f.formato + " client " + (Regex("[?&]c=([A-Z_]+)").find(f.url)?.groupValues?.get(1) ?: "?")
            val dur = Regex("[?&]dur=([0-9.]+)").find(f.url)?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 1000).toLong() }
            Sorgente(f.url, dur ?: br.durataSecondi?.times(1000L), f.loudnessDb)
        }
        Fonte.SOUNDCLOUD -> Flussi.soundcloud(br.id, preferisciHls = true).let { f ->
            formati[br.titolo] = f.formato + if (f.progressivo) "" else " HLS"
            Sorgente(f.url, br.durataSecondi?.times(1000L), null)
        }
    }

    val wav = RegistratoreWav(File(cartella, "uscita.wav"))
    // Il Motore la apre al primo brano (e scrive quale nel diario); senza casse, l'orologio finto.
    val uscita: () -> Linea = { runCatching<Linea> { LineaJavaSound() }.getOrElse { diario("Nessuna uscita audio ($it): uso l'orologio finto"); LineaFinta() } }
    val risolutore = object : RisolutoreAudio {
        override fun risolvi(brano: Brano) = trovaIndirizzo(brano)
        override fun dimentica(brano: Brano) {} // nessuna cache qui: ogni risoluzione è già nuova
    }
    val m = Motore(uscita, risolutore, Rete.USER_AGENT_BROWSER, Dispatchers.Default.limitedParallelism(1), wav, ::diario)
    // Chi comanda, il più semplice: il successivo è il brano dopo nella lista.
    val finita = AtomicBoolean(false)
    m.ascoltatore = object : AscoltatoreMotore {
        override fun alCambio(brano: Brano, motivo: MotivoCambio) = m.impostaSuccessivo(coda.getOrNull(coda.indexOf(brano) + 1))
        override fun allaFine() = finita.set(true)
    }
    m.muto = !adAltaVoce
    m.dissolvenzaSecondi = 5
    m.effetti.eqAttivo = true; m.effetti.guadagni = Preset.ROCK.guadagni
    diario(if (adAltaVoce) "Casse accese" else "Casse mute: registro soltanto")

    fun aspettaBrano(br: Brano?, massimoMs: Long) {
        val fine = System.currentTimeMillis() + massimoMs
        fun arrivato() = if (br == null) finita.get() else m.branoCorrente == br
        while (!arrivato() && System.currentTimeMillis() < fine) attendi(50)
        if (!arrivato()) diario("⚠ non è arrivato ${br?.titolo ?: "il silenzio"} entro ${massimoMs / 1000} s")
    }
    fun posizione() = diario("   posizione ${m.posizioneMs / 1000.0} s di ${m.durataMs?.div(1000.0)} s")

    // 1. "Ho paura di uscire" da 30 s prima della fine, poi passaggio con dissolvenza al brano della radio.
    val durA = (a.durataSecondi ?: 200) * 1000L
    m.apri(a, daMs = durA - 30_000); m.impostaSuccessivo(b)
    aspettaBrano(a, 20_000); attendi(3000); posizione()
    aspettaBrano(b, 60_000); attendi(2000); posizione()
    // 2. Pausa e ripresa, salti avanti e indietro.
    attendi(6000); m.pausa(); attendi(2000); diario("   in pausa: suona=${m.suona}"); m.riprendi(); attendi(3000); posizione()
    m.salta(60_000); attendi(4000); posizione()
    m.salta(120_000); attendi(4000); posizione()
    m.salta(30_000); attendi(4000); posizione()
    // 3. Verso la fine del secondo brano, poi SoundCloud (HLS) e un salto anche lì.
    val durB = m.durataMs ?: ((b.durataSecondi ?: 200) * 1000L)
    m.salta(durB - 20_000)
    if (c != null) {
        aspettaBrano(c, 60_000); attendi(10_000); posizione()
        m.salta(40_000); attendi(6000); posizione()
        m.salta((m.durataMs ?: 0L) - 3000) // verso la fine: la coda finisce
    }
    aspettaBrano(null, 60_000)

    val durataProva = (System.nanoTime() - inizio) / 1_000_000
    val jvmMs = ManagementFactory.getRuntimeMXBean().let { ProcessHandle.current().info().totalCpuDuration().map { it.toMillis() }.orElse(-1) }
    m.close(); wav.close()
    val ms = m.misure
    val rapporto = buildString {
        appendLine("PROVA DEL SUONO PER IL PC — ${java.time.LocalDateTime.now().withNano(0)}")
        appendLine("FFmpeg: ${Ffmpeg.eseguibile()}")
        appendLine("Brani: " + coda.joinToString(" | ") { "${it.titolo} [${formati[it.titolo]}]" })
        appendLine("Apertura (ms al primo suono): ${ms.aperture}")
        appendLine("Salti (ms dal comando al suono nuovo): ${ms.salti}")
        appendLine("Passaggi automatici (ms di silenzio fra due brani): ${ms.passaggi}")
        appendLine("Blocchi da 10 ms senza suono durante l'ascolto: ${ms.sottoalimentazioni}")
        appendLine("Processore: Java ${jvmMs} ms, FFmpeg ${ms.ffmpegProcessoreMs} ms in ${durataProva / 1000} s " +
            "(= ${"%.1f".format(100.0 * (jvmMs + ms.ffmpegProcessoreMs) / durataProva)}% di un core)")
        appendLine("Errori: ${ms.errori.ifEmpty { listOf("nessuno") }}")
    }
    val analisi = AnalisiWav.analizza(File(cartella, "uscita.wav"), ms.eventi.toList())
    val testo = rapporto + "\n" + analisi.testo
    println("\n" + testo)
    File(cartella, "rapporto.txt").writeText(testo)
    System.exit(0)
}
