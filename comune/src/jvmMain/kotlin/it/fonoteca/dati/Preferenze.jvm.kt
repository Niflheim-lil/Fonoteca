package it.fonoteca.dati

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File

/**
 * Le impostazioni del PC in [file] (un .preferences_pb). Da chiamare una sola volta per file in tutto il processo:
 * due DataStore sullo stesso file si fermano con IllegalStateException.
 */
fun preferenzePc(file: File): Preferenze = Preferenze(PreferenceDataStoreFactory.create(produceFile = { file }))
