package it.fonoteca.misura

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.GeneratoreBrani
import kotlinx.coroutines.launch

/**
 * Riempie la Fonoteca di brani finti archiviati (solo variante "misura").
 * adb shell am broadcast -n it.fonoteca.misura/it.fonoteca.misura.Semina --ei quanti 2000
 */
class Semina : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val quanti = intent.getIntExtra("quanti", 2000)
        val app = context.applicationContext as FonotecaApp
        val attesa = goAsync()
        app.ambito.launch {
            val t0 = System.nanoTime()
            val brani = GeneratoreBrani.brani(quanti)
            app.db.brani().salvaTutti(brani)
            app.db.catalogo().archiviaTutti(brani.map { it.chiave }, System.currentTimeMillis())
                .forEach { app.db.catalogo().registraFile(it, "misura-finto", 4_000_000, "webm") }
            Log.i("Carico", "Seminati $quanti brani archiviati in %.0f ms".format((System.nanoTime() - t0) / 1e6))
            attesa.finish()
        }
    }
}
