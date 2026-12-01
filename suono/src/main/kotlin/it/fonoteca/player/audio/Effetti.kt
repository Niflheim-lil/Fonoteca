package it.fonoteca.player.audio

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

/**
 * Gli effetti di Brotify (compiti 15, 16, 17) su campioni float interleaved (-1..1): equalizzatore, volume uniforme del
 * brano, compressione leggera, limitatore, misura del livello. Li usano il telefono (dentro il processore di Media3) e
 * il PC (motore con FFmpeg): stesso codice, stesso suono. Spostati qui dal processore Android il 26/11 senza cambiare
 * un campione (lo dimostra `ProcessoreFonotecaTest` nell'app).
 */
class CatenaEffetti {
    @Volatile var eqAttivo = false
    @Volatile var guadagni: FloatArray = FloatArray(10)
    /** Volume uniforme: guadagno del brano in dB (da loudness di YouTube). Cambia piano, mai di colpo (vedi sotto). */
    @Volatile var guadagnoBranoDb = 0f
    @Volatile var compressione = false

    /** Livello della musica da 0 a 1 dopo l'ultimo blocco (per i temi animati, compito 4c). */
    val livello: Float get() = livelloLento.coerceIn(0f, 1f)

    private var frequenza = 0
    private var canali = 0
    private var filtri: Array<Array<Campana>> = emptyArray()
    private var guadagniUsati: FloatArray? = null
    /** Guadagno applicato davvero: insegue quello voluto in circa mezzo secondo (prima saltava, anche a metà brano). */
    private var guadagnoAttuale = 1f
    private var primoBlocco = true
    private var inviluppo = 0f
    private var livelloLento = 0f

    /** Formato del suono in arrivo; i filtri si rifanno al blocco successivo. */
    fun configura(frequenza: Int, canali: Int) {
        this.frequenza = frequenza; this.canali = canali; guadagniUsati = null
    }

    /** Dimentica lo stato (filtri, limitatore, guadagno): il prossimo blocco riparte come il primo. */
    fun azzera() { filtri = emptyArray(); guadagniUsati = null; inviluppo = 0f; primoBlocco = true }

    private fun preparaFiltri() {
        val g = guadagni
        if (guadagniUsati?.contentEquals(g) == true && filtri.size == canali) return
        val fs = frequenza.toFloat()
        filtri = Array(canali) { BANDE.indices.filter { g[it] != 0f && BANDE[it] < fs / 2 }.map { Campana(fs, BANDE[it], g[it]) }.toTypedArray() }
        guadagniUsati = g.copyOf()
    }

    /** Elabora sul posto i primi [n] campioni di [campioni] (interleaved, fotogrammi interi). */
    fun elabora(campioni: FloatArray, n: Int) {
        if (n == 0) return
        val eq = eqAttivo
        if (eq) preparaFiltri()
        // Pre-attenuazione: se l'equalizzatore alza qualche banda, si abbassa tutto della metà del massimo (niente distorsione).
        val pre = if (eq) 10f.pow(-(guadagni.maxOrNull()?.coerceAtLeast(0f) ?: 0f) / 2f / 20f) else 1f
        val bersaglio = 10f.pow(guadagnoBranoDb / 20f) * pre * (if (compressione) 1.4f else 1f)
        if (primoBlocco) { guadagnoAttuale = bersaglio; primoBlocco = false }
        // Costante di tempo di 0,4 s: un cambio di volume uniforme (brano nuovo) o di equalizzatore non si sente come scatto.
        val passo = 1f - exp(-1f / (0.4f * frequenza * canali))
        var g = guadagnoAttuale
        val rilascio = 0.9995f; val soglia = 0.89f
        var somma = 0f
        for (i in 0 until n) {
            var x = campioni[i]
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
            campioni[i] = x
        }
        guadagnoAttuale = g
        livelloLento = livelloLento * 0.7f + sqrt(somma / n) * 3f * 0.3f
    }
}

/**
 * Dissolvenza tra i brani, rifatta il 26/11 (riscontro di Claudio sulla 0.8.0: "le canzoni si incrociano, l'audio è
 * sporco, il volume si abbassa tutto insieme e risale quasi a caso"). Il brano che finisce si abbassa piano negli
 * ultimi secondi, il successivo parte dal silenzio e si alza piano: così sul PC e, sul telefono, quando il successivo
 * non si può sovrapporre (fine coda, radio che riparte). Sul telefono dalla 0.9 i due brani si sovrappongono davvero
 * (vedi [uscitaIncrociata]). Sul telefono il volume si regola sul lettore (dove si sente); sul PC campione per campione.
 *
 * La curva è in decibel (fino a -45 dB, poi zero) con partenza e arrivo morbidi: l'orecchio sente un calo regolare,
 * non un crollo alla fine come con un calo lineare dell'ampiezza.
 */
object Dissolvenza {
    private const val PAVIMENTO_DB = -45f
    /** Entrata dopo un cambio fatto a mano (successivo, tocco su un brano): breve, solo per evitare lo scatto. */
    const val ENTRATA_A_MANO_MS = 350L

    /** Volume (0..1) a un punto [p] della dissolvenza: 0 = volume pieno, 1 = silenzio. */
    fun curva(p: Float): Float {
        val q = p.coerceIn(0f, 1f)
        if (q >= 1f) return 0f
        val morbido = q * q * (3f - 2f * q)
        val a = 10f.pow(PAVIMENTO_DB * morbido / 20f)
        // Ultimo 3%: da -45 dB a zero esatto, senza salti.
        return if (q > 0.97f) a * (1f - q) / 0.03f else a
    }

    /** Volume per il brano che finisce: [restaMs] alla fine, uscita lunga [uscitaMs]. */
    fun uscita(restaMs: Long, uscitaMs: Long): Float =
        if (uscitaMs <= 0 || restaMs >= uscitaMs) 1f else curva(1f - restaMs.coerceAtLeast(0).toFloat() / uscitaMs)

    /** Volume per il brano che entra: [posMs] dall'inizio, entrata lunga [entrataMs]. */
    fun entrata(posMs: Long, entrataMs: Long): Float =
        if (entrataMs <= 0 || posMs >= entrataMs) 1f else curva(1f - posMs.coerceAtLeast(0).toFloat() / entrataMs)

    /**
     * Quanto dura l'uscita per una scelta di [secondi] e un brano lungo [durataMs]: mai più di un terzo del brano.
     * L'entrata del successivo dura altrettanto: si abbassa e si rialza con lo stesso passo.
     */
    fun durata(secondi: Int, durataMs: Long): Long =
        if (secondi <= 0 || durataMs <= 0) 0L else minOf(secondi * 1000L, durataMs / 3)

    /**
     * Entrata del brano che arriva da solo: come la sua uscita, ma anche se la durata non è ancora nota ([durataMs] 0)
     * parte dal silenzio, lunga quanto scelto (compito 60: con la durata sconosciuta non deve arrivare al massimo).
     */
    fun entrataAutomatica(secondi: Int, durataMs: Long): Long =
        if (secondi <= 0) 0L else if (durataMs <= 0) secondi * 1000L else durata(secondi, durataMs)

    /**
     * Entrata dopo uno spostamento dentro lo stesso brano, da [daMs]: finita l'entrata non si rifà (tornando
     * all'inizio non si sente un calo), durante l'entrata continua (il brano riaperto dopo un errore non riparte al
     * volume pieno: compito 60).
     */
    fun entrataDopoSpostamento(daMs: Long, entrataMs: Long): Long = if (daMs >= entrataMs) 0L else entrataMs

    // ---- Sovrapposizione vera (P4b, scelta di Claudio del 01/12, solo telefono)
    // Con uscita ed entrata una dopo l'altra il volume restava sotto -30 dB per circa 4,5 s attorno al giunto (6 s,
    // misura di P4): il vuoto che Claudio sentiva. Ora i due brani suonano insieme per tutta la durata scelta, con le
    // curve a potenza costante: coseno per chi esce, seno per chi entra. La somma resta allo stesso livello percepito
    // (a metà ciascuno è a -3 dB), senza buco e senza gobba. Il PC per ora resta con uscita ed entrata in fila (curva).

    /** Volume del brano che finisce, a [restaMs] dalla fine di un incrocio lungo [incrocioMs]: da 1 a 0. */
    fun uscitaIncrociata(restaMs: Long, incrocioMs: Long): Float =
        if (incrocioMs <= 0 || restaMs >= incrocioMs) 1f
        else quartoDiCoseno(1f - restaMs.coerceAtLeast(0).toFloat() / incrocioMs)

    /** Volume del brano che entra, a [posMs] dall'inizio di un incrocio lungo [incrocioMs]: da 0 a 1. */
    fun entrataIncrociata(posMs: Long, incrocioMs: Long): Float =
        if (incrocioMs <= 0 || posMs >= incrocioMs) 1f
        else quartoDiCoseno(1f - posMs.coerceAtLeast(0).toFloat() / incrocioMs)

    /** cos(p·π/2) per p da 0 a 1: da 1 a 0 esatto. L'entrata è la stessa curva letta al contrario (il seno). */
    private fun quartoDiCoseno(p: Float): Float = if (p >= 1f) 0f else cos(p.coerceAtLeast(0f) * PI.toFloat() / 2).coerceIn(0f, 1f)

    /**
     * Quanto dura l'incrocio per una scelta di [secondi]: mai più di un terzo del brano che finisce ([uscenteMs]) né di
     * quello che entra ([entranteMs], 0 se non si sa ancora: allora non limita).
     */
    fun durataIncrocio(secondi: Int, uscenteMs: Long, entranteMs: Long): Long {
        val d = durata(secondi, uscenteMs)
        return if (entranteMs > 0) minOf(d, entranteMs / 3) else d
    }
}

/**
 * L'entrata breve dopo un cambio di brano a mano o un brano riaperto (compito 60), fatta sui campioni nel processore
 * audio del telefono invece che sul volume del lettore. Il volume del lettore lo regola un giro sul thread principale,
 * che col tema "a ogni brano" è arrivato a tardare 0,8 s (misura del 01/12): il brano nuovo restava muto e poi saliva
 * di colpo al massimo. Qui l'entrata parte con il primo campione dopo la ripartenza del suono, qualunque cosa faccia
 * l'interfaccia. Chi comanda il salto la [arma] prima; il processore la fa partire alla ripartenza ([ripartiSeArmata]),
 * così uno spostamento dentro il brano o un passaggio da solo non cambiano.
 */
class EntrataDopoUnSalto(private val durataMs: Long = Dissolvenza.ENTRATA_A_MANO_MS) {
    @Volatile private var armata = false
    private var frequenza = 44_100
    private var canali = 2
    /** Fotogrammi passati dalla ripartenza; all'inizio l'entrata è già finita. */
    private var fatti = Long.MAX_VALUE

    /** Quando è partita l'ultima entrata (System.nanoTime), 0 se mai: per il registro delle prove. */
    @Volatile var partitaNs = 0L
        private set

    fun configura(frequenza: Int, canali: Int) { this.frequenza = frequenza; this.canali = canali }

    /** Il prossimo salto riparte dal silenzio. */
    fun arma() { armata = true }

    /** Il suono riparte da capo (flush del processore): se armata, l'entrata comincia qui. */
    fun ripartiSeArmata() {
        if (!armata) return
        armata = false; fatti = 0; partitaNs = System.nanoTime()
    }

    /** Applica l'entrata ai primi [n] campioni interleaved di [campioni], con la curva della [Dissolvenza]. */
    fun applica(campioni: FloatArray, n: Int) {
        val totale = durataMs * frequenza / 1000
        if (fatti >= totale || totale <= 0) return
        var i = 0
        while (i < n && fatti < totale) {
            val g = Dissolvenza.curva(1f - fatti.toFloat() / totale)
            for (c in 0 until canali) if (i + c < n) campioni[i + c] *= g
            i += canali; fatti++
        }
    }
}

/** Volume uniforme: dal volume percepito di YouTube (es. -18 dB) al guadagno da applicare, verso -14 dB, con limiti. */
fun guadagnoUniforme(loudnessDb: Double?): Float = loudnessDb?.let { (-14.0 - it).toFloat().coerceIn(-10f, 6f) } ?: 0f

/** Timer di spegnimento (compito 16): minuti o "a fine brano"; il lettore lo legge e sfuma prima di fermare. */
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
