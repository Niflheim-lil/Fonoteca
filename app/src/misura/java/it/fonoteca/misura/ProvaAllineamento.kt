package it.fonoteca.misura

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import it.fonoteca.FonotecaApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Solo variante "misura": l'interruttore di prova dell'allineamento con il PC (fetta Z7), per la sessione completa dal
 * PC attraverso `adb forward tcp:47123 tcp:47123`. Lo può mandare solo la shell di adb (permesso DUMP nel manifesto).
 * adb shell am broadcast -n it.fonoteca.misura/it.fonoteca.misura.ProvaAllineamento --es fai accendi
 * fai: accendi (porta fissa 47123 e codice fisso), spegni, sportello (abbinamento con il codice fisso, a interruttore
 * acceso), lavoro (il corpo del lavoro periodico), stato (una riga nel registro "ProvaAllineamento", mai chiavi né
 * codici).
 */
class ProvaAllineamento : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as FonotecaApp
        val a = app.allineamento
        val attesa = goAsync()
        app.ambito.launch {
            runCatching {
                when (intent.getStringExtra("fai")) {
                    "accendi" -> a.impostaProva(true)
                    "spegni" -> {
                        a.chiudiSportello()
                        a.impostaProva(false)
                    }
                    "sportello" -> if (!a.apriSportelloDiProva()) Log.w(ETICHETTA, "sportello di prova: prima accendi l'interruttore")
                    // Il corpo del lavoro periodico subito (WorkManager non anticipa un lavoro periodico): in secondo
                    // piano, al massimo un minuto senza PC.
                    "lavoro" -> app.ambito.launch {
                        a.lavora()
                        Log.i(ETICHETTA, "Lavoro finito: ${a.descrizione()}")
                    }
                    else -> Unit
                }
                delay(300)
                Log.i(ETICHETTA, "Stato: ${a.descrizione()}, sportello ${a.sportello.value}, abbinamenti ${a.archivio.haAbbinamenti()}")
            }.onFailure { Log.w(ETICHETTA, "Comando non riuscito (${it::class.simpleName})") }
            attesa.finish()
        }
    }

    private companion object { const val ETICHETTA = "ProvaAllineamento" }
}
