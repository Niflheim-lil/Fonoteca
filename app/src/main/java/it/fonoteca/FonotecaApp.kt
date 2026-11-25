package it.fonoteca

import android.app.Application
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Preferenze
import it.fonoteca.player.Riproduzione
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.tema.MotoreTemi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Punto di partenza dell'app: un solo database, una sola copia delle impostazioni e del motore dei temi. */
class FonotecaApp : Application() {
    val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db by lazy { FonotecaDb.di(this) }
    val preferenze by lazy { Preferenze(this) }
    val temi by lazy { MotoreTemi(preferenze, ambito) }
    val libreria by lazy { it.fonoteca.dati.Libreria(db, ambito) }
    val riproduzione by lazy { Riproduzione(this, ambito, db, preferenze).also { r -> r.alCambioBrano += { temi.cambioBrano() } } }

    override fun onCreate() {
        super.onCreate()
        ambito.launch { temi.avvia() }
        ambito.launch(Dispatchers.IO) { Rete.inizializza() }
    }
}
