package it.fonoteca.pc

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import it.fonoteca.Registro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Le impostazioni che esistono solo sul PC (per ora il volume dell'app), nello stesso DataStore delle Preferenze
 * comuni, con chiavi che il telefono non conosce: niente tabelle nuove, niente secondo file. Una copia di sicurezza del
 * telefono non le porta e non le tocca.
 */
class ImpostazioniPc(private val ds: DataStore<Preferences>, ambito: CoroutineScope) {
    private val kVolume = intPreferencesKey("pc_volume_app")
    /** L'ultimo volume chiesto e non ancora scritto: la rotella ne manda tanti di fila, si scrive l'ultimo. */
    private val daScrivere = MutableStateFlow<Int?>(null)
    private val scrittore: Job = ambito.launch {
        daScrivere.filterNotNull().collect { v -> ds.edit { it[kVolume] = v }; daScrivere.compareAndSet(v, null) }
    }

    /** Il volume salvato, 100 % la prima volta o se il file delle impostazioni è illeggibile (la finestra si apre comunque). */
    suspend fun volume(): Int {
        val salvato = try { ds.data.first()[kVolume] } catch (e: Exception) { Registro.w("Impostazioni", "volume salvato illeggibile, uso 100", e); null }
        return (salvato ?: 100).coerceIn(0, 100)
    }

    fun salvaVolume(v: Int) { daScrivere.value = v.coerceIn(0, 100) }

    /** Scrive subito quello che resta da scrivere (all'uscita, prima di chiudere l'ambito). */
    fun scriviOra() {
        scrittore.cancel()
        daScrivere.value?.let { v -> runBlocking { ds.edit { it[kVolume] = v } } }
        daScrivere.value = null
    }
}
