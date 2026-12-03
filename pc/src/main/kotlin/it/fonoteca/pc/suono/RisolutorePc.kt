package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Flussi
import it.fonoteca.sorgenti.FlussoAudio
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.YouTubeInPausa
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Da dove arrivano i flussi audio: sul PC quelli veri di [Flussi], nelle prove una sorgente finta senza rete. */
interface SorgenteFlussi {
    fun youtube(videoId: String): FlussoAudio
    fun soundcloud(urlBrano: String): FlussoAudio
}

/** I flussi veri, con la stessa scelta del telefono: YouTube il progressivo migliore, SoundCloud l'HLS se c'è. */
object FlussiVeri : SorgenteFlussi {
    override fun youtube(videoId: String) = Flussi.youtube(videoId)
    override fun soundcloud(urlBrano: String) = Flussi.soundcloud(urlBrano, preferisciHls = true)
}

/**
 * Brano → indirizzo audio da dare al Motore, con le regole del Risolutore del telefono e poche richieste a YouTube
 * (una risoluzione costa 6-7 richieste): cache di 4 ore per chiave (l'indirizzo ne vale circa 6), un lucchetto per
 * brano (due richieste insieme dello stesso brano ne fanno una sola) e [dimentica] dopo un indirizzo scaduto.
 * Risolve solo quando glielo chiede chi comanda (il brano in ascolto e al massimo il successivo): nessun ciclo e
 * nessuna risoluzione anticipata di code intere. Con il Vigile in pausa un brano di YouTube fallisce subito, senza richieste; una pausa arrivata durante la
 * risoluzione esce come [YouTubeInPausa].
 *
 * [pausaVigile] dà la pausa del Vigile se è in corso, [orologio] i millisecondi (iniettabili per le prove).
 */
class RisolutorePc(
    private val sorgente: SorgenteFlussi = FlussiVeri,
    private val orologio: () -> Long = System::currentTimeMillis,
    private val pausaVigile: () -> YouTubeInPausa? = { if (Rete.vigile.inPausa) YouTubeInPausa(Rete.vigile.pausaFinoA) else null },
) : RisolutoreAudio {
    private class Risolto(val sorgente: Sorgente, val scade: Long)

    private val cache = ConcurrentHashMap<String, Risolto>()
    /** Un lucchetto per brano (pochi byte ciascuno, solo per i brani aperti in questa sessione). */
    private val lucchetti = ConcurrentHashMap<String, Any>()

    override fun risolvi(brano: Brano): Sorgente {
        val chiave = chiave(brano)
        valida(chiave)?.let { return it }
        // Il Vigile in pausa: errore subito, senza nemmeno provare (ogni richiesta fallirebbe).
        if (brano.fonte != Fonte.SOUNDCLOUD) pausaVigile()?.let { throw it }
        synchronized(lucchetti.getOrPut(chiave) { Any() }) {
            valida(chiave)?.let { return it }
            return richiedi(brano, chiave)
        }
    }

    override fun dimentica(brano: Brano) { cache.remove(chiave(brano)) }

    /** Volume percepito dell'ultimo indirizzo ricordato per [brano] (per il volume uniforme), se c'è. */
    fun loudness(brano: Brano): Double? = valida(chiave(brano))?.loudnessDb

    private fun valida(chiave: String): Sorgente? = cache[chiave]?.takeIf { it.scade > orologio() }?.sorgente

    private fun richiedi(brano: Brano, chiave: String): Sorgente {
        val flusso = try {
            if (brano.fonte == Fonte.SOUNDCLOUD) sorgente.soundcloud(brano.id) else sorgente.youtube(brano.id)
        } catch (e: Exception) {
            // Flussi avvolge ogni errore in una SorgenteException: la pausa del Vigile arrivata a metà risoluzione
            // sta nella catena delle cause e si rilancia com'è, così chi comanda si ferma invece di contare un brano rotto.
            if (Vigile.eRifiuto(e)) generateSequence<Throwable>(e) { it.cause }.filterIsInstance<YouTubeInPausa>().firstOrNull()?.let { throw it }
            throw IOException("Brano non disponibile", e)
        }
        // Durata 0 = sconosciuta (come sul telefono): vale allora quella letta da FFmpeg.
        val s = Sorgente(flusso.url, brano.durataSecondi?.takeIf { it > 0 }?.times(1000L), flusso.loudnessDb)
        cache[chiave] = Risolto(s, orologio() + DURATA_MS)
        return s
    }

    companion object {
        const val DURATA_MS = 4 * 60 * 60 * 1000L

        /** La chiave del telefono (`Riproducibile.chiave`): "sc:<url>" per SoundCloud, "yt:<id>" per il resto. */
        fun chiave(b: Brano) = if (b.fonte == Fonte.SOUNDCLOUD) "sc:${b.id}" else "yt:${b.id}"
    }
}
