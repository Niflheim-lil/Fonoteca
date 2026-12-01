package it.fonoteca.player

import android.util.Log

/**
 * Misura dei passaggi fra i brani (compito 60: "a volte la canzone attacca subito al massimo, a volte in ritardo e si
 * sente il vuoto"), solo nelle build di prova e di misura: `adb logcat -s Dissolvenza`. Il servizio gli passa il cambio
 * di brano e ogni giro del volume; una riga per l'uscita del brano che finisce, una per il cambio e una per l'attacco.
 * Il "vuoto" è il tempo fra l'ultimo giro in cui il precedente si sentiva e il primo in cui si sente il nuovo, sia
 * sopra il fondo della curva (-45 dB) sia sopra -30 dB (piano ma chiaro).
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
        cambioMs = ora; giroMassimoMs = 0; uscitaSegnata = false; primoGiroDaSegnare = true
        for (s in listOf(fondo, chiaro)) { s.primoDopoIlCambio = -1; s.vuotoMs = -1 }
    }

    /**
     * Un giro del volume: [v] il volume calcolato, [uscita] il fattore dell'uscita del brano (sotto 1 = sta sfumando),
     * [volumeLettore] quello che il lettore ha davvero, [suona] se il lettore suona.
     */
    fun giro(pos: Long, durata: Long, v: Float, uscita: Float, volumeLettore: Float, suona: Boolean) {
        if (!attivo) return
        val ora = adesso()
        if (giroPrecedenteMs > 0 && ora - cambioMs < 5000) giroMassimoMs = maxOf(giroMassimoMs, ora - giroPrecedenteMs)
        giroPrecedenteMs = ora
        if (primoGiroDaSegnare) {
            primoGiroDaSegnare = false
            Log.d(ETICHETTA, "PRIMO GIRO ${ora - cambioMs} ms dopo il cambio: pos $pos, volume del lettore %.3f, suona $suona".format(volumeLettore))
        }
        if (!uscitaSegnata && uscita < 1f && suona) {
            uscitaSegnata = true
            Log.d(ETICHETTA, "USCITA parte a pos $pos di $durata ms (${durata - pos} ms dalla fine)")
        }
        for (s in listOf(fondo, chiaro)) {
            val sente = suona && v > s.livello
            if (sente && s.primoDopoIlCambio < 0 && cambioMs > 0 && pos > 0) {
                s.primoDopoIlCambio = ora - cambioMs
                s.vuotoMs = if (s.ultimoMs > 0) ora - s.ultimoMs else -1
            }
            if (sente) s.ultimoMs = ora
        }
        if (cambioMs > 0 && chiaro.primoDopoIlCambio >= 0) {
            // L'entrata breve del processore (cambi a mano), se è partita per questo cambio.
            val processore = (entrataProcessoreNs() / 1_000_000 - cambioMs).takeIf { kotlin.math.abs(it) < 3000 }
            Log.d(ETICHETTA, "ATTACCO: sopra -45 dB ${fondo.primoDopoIlCambio} ms dopo il cambio (vuoto ${fondo.vuotoMs} ms), " +
                "sopra -30 dB ${chiaro.primoDopoIlCambio} ms dopo (vuoto ${chiaro.vuotoMs} ms); giro più lungo $giroMassimoMs ms; " +
                "entrata nel processore ${processore?.let { "$it ms dopo il cambio" } ?: "no"}")
            cambioMs = 0
        }
        if (suona) { ultimaPos = pos; ultimaDurata = durata }
    }

    private companion object {
        const val ETICHETTA = "Dissolvenza"
    }
}
