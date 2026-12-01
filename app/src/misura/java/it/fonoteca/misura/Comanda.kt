package it.fonoteca.misura

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.Precarica
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Solo variante "misura": comandi per misurare i passaggi fra i brani (P4b) senza toccare lo schermo, con il lettore
 * dell'app (gli stessi comandi del mini player). Una sola ricerca su YouTube Music per riempire la coda.
 * adb shell am broadcast -n it.fonoteca.misura/it.fonoteca.misura.Comanda --es fai cerca --es testo "lucio dalla"
 * fai: cerca (testo, quanti), fine (ms dalla fine, predefinito 15000), successivo, pausa, stato,
 * audio (--ei secondi 6 --es precarica WIFI|DATI|MAI).
 */
class Comanda : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as FonotecaApp
        val r = app.riproduzione
        val attesa = goAsync()
        app.ambito.launch {
            runCatching {
                when (intent.getStringExtra("fai")) {
                    "cerca" -> {
                        val brani = YouTubeMusic().cercaBrani(intent.getStringExtra("testo") ?: "lucio dalla").take(intent.getIntExtra("quanti", 12))
                        Log.i(ETICHETTA, "Coda: ${brani.joinToString { "${it.id} ${it.titolo} (${it.durataSecondi} s)" }}")
                        withContext(Dispatchers.Main) { r.suona(brani, 0) }
                    }
                    "fine" -> withContext(Dispatchers.Main) {
                        val s = r.stato.value
                        r.vaiA((s.durataMs - intent.getIntExtra("ms", 15_000)).coerceAtLeast(0))
                    }
                    "successivo" -> withContext(Dispatchers.Main) { r.successivo() }
                    "pausa" -> withContext(Dispatchers.Main) { r.playPausa() }
                    "audio" -> {
                        val a = app.preferenze.audio.first()
                        val p = intent.getStringExtra("precarica")?.let { n -> Precarica.entries.find { it.name == n } } ?: a.precarica
                        app.preferenze.salvaAudio(a.copy(dissolvenzaSecondi = intent.getIntExtra("secondi", a.dissolvenzaSecondi), precarica = p))
                    }
                    else -> Unit
                }
                val s = r.stato.value
                Log.i(ETICHETTA, "Stato: ${s.brano?.id} «${s.brano?.titolo}», ${s.posizioneMs}/${s.durataMs} ms, suona ${s.inRiproduzione}, " +
                    "in ascolto ${r.inAscolto.value}, audio ${app.preferenze.audio.first().let { "${it.dissolvenzaSecondi} s, precarica ${it.precarica}" }}")
            }.onFailure { Log.w(ETICHETTA, "Comando non riuscito", it) }
            attesa.finish()
        }
    }

    private companion object { const val ETICHETTA = "Comanda" }
}
