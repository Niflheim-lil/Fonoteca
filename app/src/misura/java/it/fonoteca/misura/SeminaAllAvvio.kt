package it.fonoteca.misura

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.util.Log
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.GeneratoreBrani
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Solo variante "misura": al primo avvio, se la Fonoteca è vuota, la riempie con 2000 brani finti archiviati.
 * Così la prova di scorrimento si fa anche sul telefono, senza cavo e senza comandi.
 * (Un ContentProvider viene creato da Android all'avvio dell'app: è il modo più semplice per agganciarsi.)
 */
class SeminaAllAvvio : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext as? FonotecaApp ?: return true
        app.ambito.launch {
            if (app.db.catalogo().archiviati().first().isNotEmpty()) return@launch
            val brani = GeneratoreBrani.brani(2000)
            app.db.brani().salvaTutti(brani)
            val numeri = app.db.catalogo().archiviaTutti(brani.map { it.chiave }, System.currentTimeMillis())
            // Brani finti: risultano già "scaricati" (file inesistente), così il lavoro di archiviazione non li cerca in rete.
            numeri.forEach { app.db.catalogo().registraFile(it, "misura-finto", 4_000_000, "webm") }
            Log.i("Carico", "Primo avvio: seminati 2000 brani")
        }
        return true
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
