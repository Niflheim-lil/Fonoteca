package it.fonoteca.misura

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * Solo variante "misura": una cronologia realistica con brani VERI (cercati su YouTube Music), per provare la Home.
 * adb shell am broadcast -n it.fonoteca.misura/it.fonoteca.misura.SeminaAscolti
 */
class SeminaAscolti : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as FonotecaApp
        app.ambito.launch {
            runCatching {
                val ytm = YouTubeMusic()
                val giorno = 86_400_000L; val adesso = System.currentTimeMillis(); val r = Random(26)
                val recenti = listOf("salmo", "lucio dalla", "maneskin", "marracash").flatMap { ytm.cercaBrani(it).take(8) }
                val vecchi = listOf("franco battiato", "pino daniele").flatMap { ytm.cercaBrani(it).take(6) }
                app.db.brani().inserisciSeMancano((recenti + vecchi).map { it.entita() })
                val ascolti = mutableListOf<Ascolto>()
                recenti.forEachIndexed { i, b -> repeat(30 - i / 2) { ascolti += Ascolto(chiaveBrano = b.chiave(), inizio = adesso - r.nextLong(55 * giorno), secondi = 120 + r.nextInt(100), saltato = r.nextInt(12) == 0) } }
                vecchi.forEach { b -> repeat(6) { ascolti += Ascolto(chiaveBrano = b.chiave(), inizio = adesso - (120 + r.nextInt(60)) * giorno, secondi = 180, saltato = false) } }
                app.db.ascolti().registraTutti(ascolti)
                Log.i("Carico", "Seminati ${ascolti.size} ascolti su ${recenti.size + vecchi.size} brani veri")
                app.home.aggiorna()
                Log.i("Carico", "Home aggiornata: ${app.home.contenuto.value?.let { "consigliati ${it.consigliati.size}, novità ${it.novita.size}, fuori tema ${it.fuoriTema.size}, raccolte ${it.raccolte.map { r -> r.titolo + " " + r.brani.size }}" }}")
            }.onFailure { Log.w("Carico", "Semina ascolti non riuscita", it) }
        }
    }
}
