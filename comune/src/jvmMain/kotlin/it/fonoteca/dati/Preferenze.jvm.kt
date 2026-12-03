package it.fonoteca.dati

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File

/**
 * Il DataStore del PC in [file] (un .preferences_pb). Da chiamare una sola volta per file in tutto il processo: due
 * DataStore sullo stesso file si fermano con IllegalStateException. Lo condividono le Preferenze comuni e le
 * impostazioni del solo PC.
 */
fun archivioPreferenzePc(file: File): DataStore<Preferences> = PreferenceDataStoreFactory.create(produceFile = { file })

