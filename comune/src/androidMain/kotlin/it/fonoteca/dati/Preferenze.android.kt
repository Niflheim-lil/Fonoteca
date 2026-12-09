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

/**
 * Le impostazioni del telefono: il DataStore è sempre lo stesso. [allinea] è l'aggancio dei segni dell'allineamento
 * (vedi [Preferenze]); l'app ne costruisce una sola istanza, con l'aggancio, in FonotecaApp.
 */
fun Preferenze(
    context: Context,
    allinea: (suspend (gruppo: String, valore: String) -> Unit)? = null,
): Preferenze = Preferenze(context.applicationContext.archivioPreferenze, allinea)
