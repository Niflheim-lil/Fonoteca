package it.fonoteca.dati

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

/**
 * L'unico DataStore delle impostazioni nel processo, su files/datastore/impostazioni.preferences_pb come prima del
 * modulo comune: un secondo DataStore sullo stesso file farebbe chiudere l'app (IllegalStateException).
 */
private val Context.archivioPreferenze: DataStore<Preferences> by preferencesDataStore(name = "impostazioni")

/** Le impostazioni del telefono: si può chiamare più volte (FonotecaApp e ServizioFonoteca), il DataStore è sempre lo stesso. */
fun Preferenze(context: Context): Preferenze = Preferenze(context.applicationContext.archivioPreferenze)
