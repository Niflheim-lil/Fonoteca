package it.fonoteca.player

import android.util.Log

/**
 * Misura dei passaggi fra i brani (compito 60: "a volte la canzone attacca subito al massimo, a volte in ritardo e si
 * sente il vuoto"; P4b: sovrapposizione vera e precarica), solo nelle build di prova e di misura:
 * `adb logcat -s Dissolvenza`. Il servizio gli passa il cambio di brano e ogni giro del volume; una riga per l'uscita
 * del brano che finisce, una per il cambio e una per l'attacco. Il "vuoto" è il tempo fra l'ultimo giro in cui il
 * precedente si sentiva e il primo in cui si sente il nuovo, sia sopra il fondo della curva (-45 dB) sia sopra -30 dB
 * (piano ma chiaro). Il livello è quello dei due lettori insieme (somma delle potenze), e "SOTTO -30 dB" conta per
 * quanto tempo, negli 11 s prima e dopo il cambio, la musica doveva suonare ma restava sotto -30 dB. Per i salti con
 * Successivo, "SUONA" dice quanto passa dal comando al lettore che suona, con o senza brano precaricato.
 */
class RegistroDissolvenza(val attivo: Boolean, private val entrataProcessoreNs: () -> Long) {
    private var cambioMs = 0L
    /** Stesso orologio di [EntrataDopoUnSalto.partitaNs][it.fonoteca.player.audio.EntrataDopoUnSalto.partitaNs]. */
    private fun adesso() = System.nanoTime() / 1_000_000
    private var giroPrecedenteMs = 0L
    private var giroMassimoMs = 0L
    private val fondo = Soglia(0.0057f)
    private val chiaro = Soglia(0.0316f)
    private var ultimaPos = 0L
    private var ultimaDurata = 0L
    private var uscitaSegnata = false
    private var primoGiroDaSegnare = false
    /** Giri sotto -30 dB mentre la musica doveva suonare (momento, durata), negli ultimi [FINESTRA_MS]. */
    private val sotto = ArrayDeque<Pair<Long, Long>>()
    private var sottoPrima = 0L
    private var attaccoSegnato = false
    private var saltoMs = 0L
    private var saltoPrecaricato = false
    private var precaricaMs = 0L

    /** L'ultimo momento in cui si sentiva qualcosa sopra [livello] e il primo dopo il cambio. */
    private class Soglia(val livello: Float) {
        var ultimoMs = 0L
        var primoDopoIlCambio = -1L
        var vuotoMs = -1L
    }

    /** Cambio di brano: [volumeLettore] è il volume rimasto dal brano precedente. */
    fun cambio(motivo: Int, durataMs: Long, entrataMs: Long, volumeLettore: Float) {
        if (!attivo) return
        val ora = adesso()
        Log.d(ETICHETTA, "CAMBIO motivo $motivo: precedente fermo a $ultimaPos di $ultimaDurata ms " +
            "(${ultimaDurata - ultimaPos} ms dalla fine); nuovo: durata ${if (durataMs > 0) "$durataMs ms" else "NON NOTA"}, " +
            "entrata $entrataMs ms, volume rimasto dal precedente %.3f".format(volumeLettore))
        cambioMs = ora; giroMassimoMs = 0; uscitaSegnata = false; primoGiroDaSegnare = true; attaccoSegnato = false
        for (s in listOf(fondo, chiaro)) { s.primoDopoIlCambio = -1; s.vuotoMs = -1 }
        sottoPrima = sotto.filter { it.first >= ora - FINESTRA_MS }.sumOf { it.second }
    }

    /** L'incrocio comincia a [pos] di [durata] ms, lungo [incrocioMs]; [statoAltro] è lo stato del lettore che entra. */
    fun incrocio(pos: Long, durata: Long, incrocioMs: Long, statoAltro: Int) {
        if (!attivo) return
        Log.d(ETICHETTA, "INCROCIO a pos $pos di $durata ms (${durata - pos} ms dalla fine), lungo $incrocioMs ms; " +
            "brano dopo ${if (statoAltro == 3) "pronto" else "in caricamento (stato $statoAltro)"}")
    }

    /** Il brano dopo comincia a caricarsi nell'altro lettore. */
    fun precarica(chiave: String) {
        if (!attivo) return
        precaricaMs = adesso()
        Log.d(ETICHETTA, "PRECARICA $chiave")
    }

    /** Il brano precaricato è pronto a suonare. */
    fun precaricaPronta() {
        if (!attivo || precaricaMs == 0L) return
        Log.d(ETICHETTA, "PRECARICA pronta in ${adesso() - precaricaMs} ms")
        precaricaMs = 0
    }

    /** Lo scambio dei lettori: quanto ha preso la coda copiata ([codaNs]) e quanto la sessione ([sessioneNs]). */
    fun scambio(codaNs: Long, sessioneNs: Long) {
        if (attivo) Log.d(ETICHETTA, "SCAMBIO dei lettori: coda %.1f ms, sessione %.1f ms".format(codaNs / 1e6, sessioneNs / 1e6))
    }

    /** La coda del brano che esce si ferma a [restaMs] dalla sua fine. */
    fun fineCoda(restaMs: Long) {
        if (attivo) Log.d(ETICHETTA, "CODA del precedente ferma a $restaMs ms dalla fine")
    }

    /** Comando che cambia brano (Successivo, tocco su un brano): parte il cronometro fino al suono. */
    fun salto(precaricato: Boolean, statoDelPronto: Int = 0) {
        if (!attivo) return
        saltoMs = adesso(); saltoPrecaricato = precaricato
        if (precaricato) Log.d(ETICHETTA, "SALTO al brano precaricato (stato $statoDelPronto)")
    }

    /** Il lettore della sessione suona: se c'era un salto in corso, quanto è passato dal comando. */
    fun suona() {
        if (!attivo || saltoMs == 0L) return
        Log.d(ETICHETTA, "SUONA ${adesso() - saltoMs} ms dopo il comando (${if (saltoPrecaricato) "precaricato" else "non precaricato"})")
        saltoMs = 0
    }

    /**
     * Un giro del volume: [v] il volume calcolato, [uscita] il fattore dell'uscita del brano (sotto 1 = sta sfumando),
     * [volumeLettore] quello che il lettore ha davvero, [suona] se il lettore suona, [vCoda] il volume della coda del
     * brano che esce (0 se non suona), [vuole] se la musica dovrebbe suonare (non in pausa).
     */
    fun giro(pos: Long, durata: Long, v: Float, uscita: Float, volumeLettore: Float, suona: Boolean, vCoda: Float, vuole: Boolean) {
        if (!attivo) return
        val ora = adesso()
        val passo = if (giroPrecedenteMs > 0) ora - giroPrecedenteMs else 0L
        if (giroPrecedenteMs > 0 && ora - cambioMs < 5000) giroMassimoMs = maxOf(giroMassimoMs, passo)
        giroPrecedenteMs = ora
        if (primoGiroDaSegnare) {
            primoGiroDaSegnare = false
            Log.d(ETICHETTA, "PRIMO GIRO ${ora - cambioMs} ms dopo il cambio: pos $pos, volume del lettore %.3f, suona $suona".format(volumeLettore))
        }
        if (!uscitaSegnata && uscita < 1f && suona) {
            uscitaSegnata = true
            Log.d(ETICHETTA, "USCITA parte a pos $pos di $durata ms (${durata - pos} ms dalla fine)")
        }
        val vSessione = if (suona) v else 0f
        val livello = kotlin.math.sqrt(vSessione * vSessione + vCoda * vCoda)
        for (s in listOf(fondo, chiaro)) {
            val sente = livello > s.livello
            if (sente && s.primoDopoIlCambio < 0 && cambioMs > 0 && (pos > 0 || vCoda > 0f)) {
                s.primoDopoIlCambio = ora - cambioMs
                s.vuotoMs = if (s.ultimoMs > 0) ora - s.ultimoMs else -1
            }
            if (sente) s.ultimoMs = ora
        }
        if (vuole && livello <= chiaro.livello && passo in 1..1000) sotto.addLast(ora to passo)
        while (sotto.isNotEmpty() && sotto.first().first < ora - 2 * FINESTRA_MS) sotto.removeFirst()
        if (cambioMs > 0 && !attaccoSegnato && chiaro.primoDopoIlCambio >= 0) {
            attaccoSegnato = true
            // L'entrata breve del processore (cambi a mano), se è partita per questo cambio.
            val processore = (entrataProcessoreNs() / 1_000_000 - cambioMs).takeIf { kotlin.math.abs(it) < 3000 }
            Log.d(ETICHETTA, "ATTACCO: sopra -45 dB ${fondo.primoDopoIlCambio} ms dopo il cambio (vuoto ${fondo.vuotoMs} ms), " +
                "sopra -30 dB ${chiaro.primoDopoIlCambio} ms dopo (vuoto ${chiaro.vuotoMs} ms); giro più lungo $giroMassimoMs ms; " +
                "entrata nel processore ${processore?.let { "$it ms dopo il cambio" } ?: "no"}")
        }
        if (cambioMs > 0 && ora - cambioMs >= FINESTRA_MS) {
            val dopo = sotto.filter { it.first > cambioMs }.sumOf { it.second }
            Log.d(ETICHETTA, "SOTTO -30 dB: $sottoPrima ms nei ${FINESTRA_MS / 1000} s prima del cambio, $dopo ms nei ${FINESTRA_MS / 1000} s dopo " +
                "(in tutto ${sottoPrima + dopo} ms)")
            cambioMs = 0
        }
        if (suona) { ultimaPos = pos; ultimaDurata = durata }
    }

    private companion object {
        const val ETICHETTA = "Dissolvenza"
        /** Uscita e entrata più lunghe (10 s) e un po' di margine, senza contare il caricamento dopo lo spostamento a -15 s. */
        const val FINESTRA_MS = 11_000L
    }
}
