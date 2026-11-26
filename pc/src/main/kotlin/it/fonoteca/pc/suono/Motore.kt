package it.fonoteca.pc.suono

import it.fonoteca.player.audio.CatenaEffetti
import it.fonoteca.player.audio.Dissolvenza
import it.fonoteca.player.audio.guadagnoUniforme
import it.fonoteca.sorgenti.Brano
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** L'indirizzo vero di un brano, con la durata e il volume percepito se si conoscono. */
data class Sorgente(val url: String, val durataMs: Long?, val loudnessDb: Double?)

/** Numeri raccolti mentre suona, per le prove (fase 0) e per il diario. */
class Misure {
    private fun <T> lista(): MutableList<T> = Collections.synchronizedList(mutableListOf())
    val aperture: MutableList<Long> = lista()     // ms dal comando al primo suono di un brano
    val salti: MutableList<Long> = lista()        // ms dal comando di salto al primo suono nuovo
    val passaggi: MutableList<Long> = lista()     // ms di silenzio fra la fine di un brano e l'inizio del successivo
    @Volatile var sottoalimentazioni = 0          // blocchi da 10 ms senza suono mentre si suonava
    @Volatile var ffmpegProcessoreMs = 0L         // processore usato dai processi FFmpeg chiusi
    val errori: MutableList<String> = lista()
    /** Cosa è successo e a che fotogramma della linea (per analizzare la registrazione). */
    val eventi: MutableList<Pair<String, Long>> = lista()
}

/**
 * Il motore del suono di Brotify per il PC (fase 0). Un solo thread "audio" possiede tutto: coda, brano corrente,
 * linea. Ogni 10 ms prende il suono da FFmpeg, applica gli effetti del telefono ([CatenaEffetti]) e la dissolvenza
 * campione per campione, e lo scrive sulla linea. I comandi arrivano in coda e si eseguono nel thread audio.
 *
 * Pausa, salto, successivo, nuova coda e stop passano sempre da una rampa di 8 ms a zero (niente clic): lo stato dice
 * dove deve andare la rampa, e l'azione si compie quando la rampa è a zero. Il brano successivo si prepara in anticipo
 * con un secondo FFmpeg, così il passaggio è senza pause. Ogni FFmpeg aperto è registrato: fermando la coda si
 * chiudono tutti, anche quelli nati mentre si fermava (revisione con ChatGPT del 26/11).
 */
class Motore(
    private val linea: Linea,
    private val risolvi: (Brano) -> Sorgente,
    private val userAgent: String,
    private val registratore: RegistratoreWav? = null,
    private val diario: (String) -> Unit = {},
) : AutoCloseable {
    companion object {
        private const val F = Decodificatore.FREQUENZA
        private const val C = Decodificatore.CANALI
        /** Un blocco: 10 ms. */
        private const val BLOCCO = F / 100
        private const val RAMPA_PASSO = 1f / (F * 8 / 1000)
        /** Il successivo si prepara quando mancano 15 s (più la dissolvenza). */
        private const val ANTICIPO_MS = 15_000L
        /** Senza suono per tanto tempo, FFmpeg si considera bloccato: si chiude e si riapre il brano. */
        private const val BLOCCATO_NS = 20_000_000_000L
    }

    val effetti = CatenaEffetti().apply { configura(F, C) }
    @Volatile var dissolvenzaSecondi = 0
    @Volatile var volumeUniforme = true
    /** Muto verso le casse (il registratore riceve comunque il suono): per le prove senza disturbare. */
    @Volatile var muto = false
    val misure = Misure()

    /** Quello che l'interfaccia legge: brano, durata e i dati per calcolare la posizione, pubblicati insieme. */
    private class Istantanea(val brano: Brano, val durataMs: Long?, val inizioMs: Long, val fotogrammi: Long,
                             val primoNellaLinea: Long, val silenzi: Long, val suona: Boolean)
    @Volatile private var istantanea: Istantanea? = null

    val branoCorrente: Brano? get() = istantanea?.brano
    val suona: Boolean get() = istantanea?.suona == true
    val durataMs: Long? get() = istantanea?.durataMs
    /** Posizione di quello che si sente adesso (tolto quello che è ancora nella linea). */
    val posizioneMs: Long get() = istantanea?.let { s ->
        val suonati = (linea.suonati() - s.primoNellaLinea - s.silenzi).coerceIn(0, s.fotogrammi)
        s.inizioMs + suonati * 1000 / F
    } ?: 0L

    private sealed interface Comando {
        data class Suona(val coda: List<Brano>, val indice: Int, val daMs: Long) : Comando
        data object Pausa : Comando
        data object Riprendi : Comando
        data class Salta(val ms: Long, val chiestoNs: Long = System.nanoTime()) : Comando
        data object Prossimo : Comando
        data object Ferma : Comando
    }

    private inner class Traccia(val brano: Brano, val sorgente: Sorgente, var dec: Decodificatore) {
        /** Indirizzo in uso: dopo un 403 se ne chiede uno nuovo, e i salti successivi usano quello. */
        var url = sorgente.url
        var inizioMs = dec.inizioMs
        var avvioMs = dec.inizioMs   // da dove è partito (l'entrata si conta da qui, anche partendo a metà brano)
        var fotogrammi = 0L          // fotogrammi presi dal decodificatore da inizioMs
        var primoNellaLinea = 0L     // fotogrammi scritti sulla linea prima di questo brano (o di questo salto)
        var silenzi = 0L             // fotogrammi di silenzio scritti durante questo brano (rete lenta)
        var entrataMs = 0L
        var tentativi = 0
        var chiestoNs = 0L           // per misurare apertura e salto al primo suono vero
        var misuraSalto = false
        var ultimoSuonoNs = System.nanoTime()
        var inSottoalimentazione = false
        val durata: Long? get() = sorgente.durataMs ?: dec.durataMs
        fun posizioneDecodificataMs() = inizioMs + fotogrammi * 1000 / F
    }

    private val comandi = LinkedBlockingQueue<Comando>()
    private val preparatore: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "brotify-prepara").apply { isDaemon = true } }
    @Volatile private var attivo = true
    /** Tutti gli FFmpeg aperti e non ancora chiusi. */
    private val vivi: MutableSet<Decodificatore> = ConcurrentHashMap.newKeySet()
    /** Cambia quando si butta via la coda: un brano preparato per una coda vecchia si chiude da solo. */
    @Volatile private var generazione = 0

    private var coda: List<Brano> = emptyList()
    private var indice = -1
    private var corrente: Traccia? = null
    private var inArrivo: Future<Traccia?>? = null          // il brano successivo, in preparazione
    private var inArrivoRifatto = false
    private var inApertura: Future<Traccia?>? = null        // il brano da suonare adesso, in preparazione
    private var aperturaChiestaNs = 0L
    private var rinnovo: Future<Pair<String, Decodificatore>?>? = null    // riapertura dopo una caduta di rete
    private var salto: Comando.Salta? = null
    private var decSalto: Decodificatore? = null
    /** Prossimo, nuova coda o stop: aspettano che la rampa arrivi a zero. */
    private var cambioInAttesa: Comando? = null
    private var inPausa = false
    private var lineaFerma = false
    private var rampa = 1f
    private var rampaVerso = 1f
    private var scrittiTotali = 0L
    private var silenzioDalPassaggio = -1L                  // >= 0: si contano i fotogrammi di silenzio dopo un passaggio

    private val campioni = FloatArray(BLOCCO * C)
    private val pcm = ByteArray(BLOCCO * C * 2)
    private val pcmRegistro = ByteArray(BLOCCO * C * 2)
    private val silenzio = ByteArray(BLOCCO * C * 2)

    private val filo = thread(name = "brotify-audio", isDaemon = true) { ciclo() }

    // ---- Comandi (da qualunque thread) ----
    fun suona(coda: List<Brano>, indice: Int = 0, daMs: Long = 0) = comandi.put(Comando.Suona(coda, indice, daMs))
    fun pausa() = comandi.put(Comando.Pausa)
    fun riprendi() = comandi.put(Comando.Riprendi)
    fun salta(ms: Long) = comandi.put(Comando.Salta(ms))
    fun prossimo() = comandi.put(Comando.Prossimo)
    fun ferma() = comandi.put(Comando.Ferma)

    // ---- Thread audio ----
    private fun ciclo() {
        try {
            while (attivo) {
                try { passo() } catch (e: InterruptedException) { break } catch (e: Throwable) {
                    misure.errori += "Motore: $e"; diario("ERRORE nel motore: $e"); Thread.sleep(50)
                }
            }
        } finally { chiudiTutto() }
    }

    private fun passo() {
        while (true) esegui(comandi.poll() ?: break)
        inApertura?.let { f ->
            if (!f.isDone) { aspetta(); return }
            inApertura = null
            val t = runCatching { f.get() }.getOrNull()
            if (t == null) { diario("Brano non disponibile, passo al successivo"); vaiA(indice + 1); return }
            avvia(t, entrataMs = Dissolvenza.ENTRATA_A_MANO_MS)
        }
        val t = corrente ?: run { aspetta(); return }

        rinnovo?.let { f ->
            if (!f.isDone) { aspetta(); return }
            rinnovo = null
            val (url, d) = runCatching { f.get() }.getOrNull() ?: run { salto = null; cambiaBrano(automatico = true); return }
            t.url = url; decSalto = d
        }
        controllaInArrivo()

        rampaVerso = if (inPausa || salto != null || cambioInAttesa != null) 0f else 1f
        if (rampa == 0f) {
            cambioInAttesa?.let { c -> cambioInAttesa = null; eseguiCambio(c); return }
            salto?.let { s ->
                val nuovo = decSalto!!
                if (nuovo.campioniPronti == 0) {
                    if (nuovo.finito) {
                        // Il salto non è riuscito (FFmpeg uscito senza suono): si resta dov'eri.
                        diario("⚠ salto non riuscito: ${nuovo.errore}"); misure.errori += "Salto: ${nuovo.errore}"
                        chiudi(nuovo); salto = null; decSalto = null
                    } else if (inPausa) completaPausa() else scriviSilenzio(t)
                    return
                }
                chiudi(t.dec)
                t.dec = nuovo; t.inizioMs = s.ms; t.avvioMs = s.ms; t.fotogrammi = 0; t.silenzi = 0
                t.primoNellaLinea = scrittiTotali; t.entrataMs = 0; t.chiestoNs = s.chiestoNs; t.misuraSalto = true
                t.ultimoSuonoNs = System.nanoTime()
                salto = null; decSalto = null
                misure.eventi += "salto a ${s.ms / 1000} s" to scrittiTotali
                pubblica(t)
                return
            }
            if (inPausa) { completaPausa(); aspetta(); return }
        }

        val n = t.dec.leggi(campioni, 0, campioni.size)
        if (n == 0) {
            if (t.dec.esaurito) { fineBrano(t); return }
            // Niente suono da sfumare: se si stava andando a zero, si è già a zero.
            if (rampaVerso == 0f) { rampa = 0f; return }
            if (System.nanoTime() - t.ultimoSuonoNs > BLOCCATO_NS) {
                diario("⚠ FFmpeg non manda suono da 20 s: lo chiudo e riapro"); t.dec.abbandona("bloccato senza suono"); return
            }
            // Brano appena aperto: si aspetta il primo suono senza riempire la linea di silenzio (arriverebbe dopo).
            // Java Sound, se la linea resta vuota, suona silenzio da solo (DS_clearBuffer nel sorgente di OpenJDK).
            if (t.fotogrammi == 0L && t.silenzi == 0L) { aspettaUnPo(); return }
            scriviSilenzio(t)
            if (t.fotogrammi > 0) {
                misure.sottoalimentazioni++
                if (!t.inSottoalimentazione) { t.inSottoalimentazione = true; misure.eventi += "senza suono a ${t.posizioneDecodificataMs() / 1000} s" to scrittiTotali }
            }
            return
        }
        t.inSottoalimentazione = false
        t.ultimoSuonoNs = System.nanoTime()
        val fotogrammi = n / C
        effetti.elabora(campioni, n)
        val durata = t.durata
        val uscitaMs = if (durata != null) Dissolvenza.durata(dissolvenzaSecondi, durata) else 0L
        for (k in 0 until fotogrammi) {
            val pos = t.inizioMs + (t.fotogrammi + k) * 1000 / F
            var g = Dissolvenza.entrata(pos - t.avvioMs, t.entrataMs)
            if (uscitaMs > 0 && durata != null) g *= Dissolvenza.uscita(durata - pos, uscitaMs)
            if (rampa != rampaVerso) rampa = if (rampaVerso > rampa) minOf(1f, rampa + RAMPA_PASSO) else maxOf(0f, rampa - RAMPA_PASSO)
            g *= rampa
            campioni[C * k] *= g; campioni[C * k + 1] *= g
        }
        // La linea può aver contato del silenzio suo mentre era vuota: la posizione parte da dove si è davvero.
        if (t.fotogrammi == 0L) t.primoNellaLinea = maxOf(t.primoNellaLinea, linea.suonati())
        if (t.fotogrammi == 0L && t.chiestoNs > 0) {
            (if (t.misuraSalto) misure.salti else misure.aperture) += (System.nanoTime() - t.chiestoNs) / 1_000_000
            t.chiestoNs = 0; t.misuraSalto = false
        }
        t.fotogrammi += fotogrammi
        if (silenzioDalPassaggio >= 0) { misure.passaggi += silenzioDalPassaggio * 1000 / F; silenzioDalPassaggio = -1 }
        aPcm16(campioni, n, pcm, muto)
        registratore?.let { r -> if (muto) { aPcm16(campioni, n, pcmRegistro); r.scrivi(pcmRegistro, fotogrammi) } else r.scrivi(pcm, fotogrammi) }
        linea.scrivi(pcm, fotogrammi); scrittiTotali += fotogrammi
        pubblica(t)
        preparaProssimo(t)
    }

    private fun aspetta() { comandi.poll(20, TimeUnit.MILLISECONDS)?.let(::esegui) }
    private fun aspettaUnPo() { comandi.poll(3, TimeUnit.MILLISECONDS)?.let(::esegui) }

    private fun pubblica(t: Traccia?) {
        istantanea = t?.let { Istantanea(it.brano, it.durata, it.inizioMs, it.fotogrammi, it.primoNellaLinea, it.silenzi, !inPausa) }
    }

    private fun scriviSilenzio(t: Traccia?) {
        // La linea non resta mai a secco (niente suoni vecchi ripetuti), ma la posizione del brano non avanza.
        linea.scrivi(silenzio, BLOCCO); scrittiTotali += BLOCCO
        registratore?.scrivi(silenzio, BLOCCO)
        t?.let { it.silenzi += BLOCCO; pubblica(it) }
        if (silenzioDalPassaggio >= 0) silenzioDalPassaggio += BLOCCO
    }

    private fun completaPausa() {
        if (lineaFerma) return
        misure.eventi += "pausa" to scrittiTotali
        linea.svuotaSuonando(); linea.ferma(); lineaFerma = true
        pubblica(corrente)
    }

    private fun esegui(c: Comando) {
        when (c) {
            is Comando.Suona, Comando.Ferma ->
                // Se qualcosa suona, prima la rampa a zero; altrimenti subito.
                if (corrente != null && rampa > 0f && !lineaFerma) cambioInAttesa = c else eseguiCambio(c)
            Comando.Pausa -> { inPausa = true; pubblica(corrente) }
            Comando.Riprendi -> if (inPausa) {
                inPausa = false
                if (lineaFerma) { linea.riparti(); lineaFerma = false; misure.eventi += "ripresa" to scrittiTotali }
                pubblica(corrente)
            }
            is Comando.Salta -> {
                val t = corrente
                when {
                    // Salto mentre il brano si apre: si riapre dalla posizione nuova.
                    t == null && inApertura != null -> { chiudiApertura(); aperturaChiestaNs = System.nanoTime(); vaiA(indice, c.ms) }
                    t == null || rinnovo != null -> {}
                    else -> {
                        decSalto?.let(::chiudi)
                        val ms = c.ms.coerceIn(0, maxOf(0, (t.durata ?: Long.MAX_VALUE) - 500))
                        decSalto = nuovoDecodificatore(t.url, ms)
                        salto = c.copy(ms = ms)
                        if (cambioInAttesa == Comando.Prossimo) cambioInAttesa = null // vince il comando più recente
                    }
                }
            }
            Comando.Prossimo -> when {
                corrente == null && inApertura != null -> { chiudiApertura(); vaiA(indice + 1) }
                corrente != null -> {
                    decSalto?.let(::chiudi); decSalto = null; salto = null
                    if (cambioInAttesa == null) cambioInAttesa = Comando.Prossimo
                }
            }
        }
    }

    /** Nuova coda, stop o successivo: con la rampa già a zero. */
    private fun eseguiCambio(c: Comando) {
        when (c) {
            is Comando.Suona -> {
                chiudiTutto(); linea.butta(); scrittiTotali = linea.suonati()
                if (lineaFerma) { linea.riparti(); lineaFerma = false }
                inPausa = false; coda = c.coda
                aperturaChiestaNs = System.nanoTime()
                vaiA(c.indice, c.daMs)
            }
            Comando.Ferma -> {
                chiudiTutto(); linea.butta(); scrittiTotali = linea.suonati()
                coda = emptyList(); indice = -1; pubblica(null)
            }
            Comando.Prossimo -> cambiaBrano(automatico = false)
            else -> {}
        }
    }

    private fun nuovoDecodificatore(url: String, daMs: Long): Decodificatore =
        Decodificatore(url, daMs, userAgent).also { d -> vivi += d }

    private fun chiudi(d: Decodificatore) {
        d.close()
        if (vivi.remove(d)) d.processoreMs()?.let { misure.ffmpegProcessoreMs += it }
    }

    /** Prepara il brano [i] della coda (risolve l'indirizzo e apre FFmpeg) senza bloccare il thread audio. */
    private fun vaiA(i: Int, daMs: Long = 0) {
        corrente?.let { chiudi(it.dec) }
        corrente = null
        if (i !in coda.indices) { finito(); return }
        indice = i
        if (aperturaChiestaNs == 0L) aperturaChiestaNs = System.nanoTime()
        val b = coda[i]
        val gen = generazione
        inApertura = preparatore.submit(Callable { prepara(b, daMs, gen) })
    }

    private fun prepara(b: Brano, daMs: Long, gen: Int): Traccia? = runCatching {
        val s = risolvi(b)
        if (gen != generazione) return null
        val inizio = daMs.coerceIn(0, maxOf(0, (s.durataMs ?: Long.MAX_VALUE) - 1000))
        val d = nuovoDecodificatore(s.url, inizio)
        // La coda è cambiata mentre si preparava: niente FFmpeg dimenticati aperti.
        if (gen != generazione) { chiudi(d); return null }
        Traccia(b, s, d)
    }.onFailure { misure.errori += "${b.titolo}: $it"; diario("Non riesco ad aprire \"${b.titolo}\": $it") }.getOrNull()

    private fun avvia(t: Traccia, entrataMs: Long) {
        corrente = t
        t.entrataMs = entrataMs
        t.primoNellaLinea = scrittiTotali
        t.ultimoSuonoNs = System.nanoTime()
        // In pausa (pausa premuta mentre si apriva): il brano parte già a zero e la pausa si compie subito.
        rampa = if (inPausa) 0f else 1f
        if (aperturaChiestaNs > 0) { t.chiestoNs = aperturaChiestaNs; aperturaChiestaNs = 0 }
        effetti.guadagnoBranoDb = if (volumeUniforme) guadagnoUniforme(t.sorgente.loudnessDb) else 0f
        misure.eventi += "inizio di \"${t.brano.titolo}\"" to scrittiTotali
        pubblica(t)
        diario("▶ ${t.brano.titolo} — ${t.brano.artisti.joinToString()} (durata ${t.durata?.let { it / 1000 }} s, da ${t.inizioMs / 1000} s)")
    }

    private fun preparaProssimo(t: Traccia) {
        if (inArrivo != null || indice + 1 !in coda.indices) return
        val durata = t.durata ?: return
        val uscitaMs = Dissolvenza.durata(dissolvenzaSecondi, durata)
        if (durata - t.posizioneDecodificataMs() > ANTICIPO_MS + uscitaMs) return
        val b = coda[indice + 1]
        val gen = generazione
        diario("… preparo il successivo: ${b.titolo}")
        inArrivoRifatto = false
        inArrivo = preparatore.submit(Callable { prepara(b, 0, gen) })
    }

    /**
     * Il successivo preparato in anticipo non si è aperto (per esempio YouTube ha risposto 403): lo si rifà subito
     * con un indirizzo nuovo, invece di accorgersene al passaggio (prova del 26/11: 2,2 s di silenzio).
     */
    private fun controllaInArrivo() {
        val f = inArrivo ?: return
        if (!f.isDone || inArrivoRifatto) return
        val p = runCatching { f.get() }.getOrNull()
        val fallito = p == null || (p.dec.finito && p.dec.campioniPronti == 0)
        if (!fallito) return
        diario("⚠ il successivo non si è aperto (${p?.dec?.errore ?: "indirizzo non trovato"}): lo riapro")
        misure.errori += "Successivo: ${p?.dec?.errore}"
        p?.dec?.let(::chiudi)
        val b = coda.getOrNull(indice + 1) ?: return
        val gen = generazione
        inArrivoRifatto = true
        inArrivo = preparatore.submit(Callable { prepara(b, 0, gen) })
    }

    /** FFmpeg ha finito di mandare suono: fine vera, oppure rete caduta (si riprova una volta da dov'era). */
    private fun fineBrano(t: Traccia) {
        val durata = t.durata
        val pos = t.posizioneDecodificataMs()
        val presto = t.dec.errore != null || (durata != null && pos < durata - 3000)
        if (presto && t.tentativi < 1 && !inPausa) {
            t.tentativi++
            diario("⚠ \"${t.brano.titolo}\" interrotto a ${pos / 1000} s (${t.dec.errore ?: "fine anticipata"}): riprovo da lì")
            misure.errori += "Interrotto a ${pos / 1000} s: ${t.dec.errore}"
            chiudi(t.dec)
            // Indirizzo nuovo (quello vecchio può essere scaduto) e FFmpeg da dov'era, senza fermare il thread audio.
            val gen = generazione
            rinnovo = preparatore.submit(Callable {
                runCatching { risolvi(t.brano).url }.getOrNull()?.let { url ->
                    val d = nuovoDecodificatore(url, pos)
                    if (gen != generazione) { chiudi(d); null } else url to d
                }
            })
            salto = Comando.Salta(pos); rampa = 0f
            return
        }
        cambiaBrano(automatico = true)
    }

    private fun cambiaBrano(automatico: Boolean) {
        val vecchio = corrente ?: return
        chiudi(vecchio.dec)
        decSalto?.let(::chiudi); decSalto = null; salto = null
        val f = inArrivo; inArrivo = null
        if (indice + 1 !in coda.indices) { f?.let(::scarta); finito(); return }
        indice++
        corrente = null
        if (f == null) { aperturaChiestaNs = System.nanoTime(); vaiA(indice); return }
        if (!f.isDone) { aperturaChiestaNs = System.nanoTime(); inApertura = f; return } // non ancora pronto: si aspetta
        val p = runCatching { f.get() }.getOrNull() ?: run { vaiA(indice); return }
        val entrata = if (automatico) p.durata?.let { Dissolvenza.durata(dissolvenzaSecondi, it) } ?: 0L else Dissolvenza.ENTRATA_A_MANO_MS
        avvia(p, entrata)
        if (automatico) silenzioDalPassaggio = 0
    }

    private fun scarta(f: Future<Traccia?>) {
        f.cancel(false)
        if (f.isDone && !f.isCancelled) runCatching { f.get()?.dec?.let(::chiudi) }
    }

    private fun chiudiApertura() { inApertura?.let(::scarta); inApertura = null }

    private fun finito() {
        corrente = null; pubblica(null)
        diario("■ Fine della coda")
    }

    /** Chiude ogni FFmpeg (anche quelli in preparazione) e dimentica salti e attese. */
    private fun chiudiTutto() {
        generazione++
        corrente = null
        listOfNotNull(inArrivo, inApertura).forEach { it.cancel(false) }
        rinnovo?.cancel(false)
        inArrivo = null; inApertura = null; rinnovo = null
        decSalto = null; salto = null; cambioInAttesa = null
        vivi.toList().forEach(::chiudi)
    }

    override fun close() {
        attivo = false
        filo.interrupt()
        filo.join(3000)
        vivi.toList().forEach(::chiudi)
        preparatore.shutdownNow()
        linea.close()
    }
}
