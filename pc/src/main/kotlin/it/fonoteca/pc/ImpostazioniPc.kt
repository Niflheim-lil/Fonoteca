package it.fonoteca.pc

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import it.fonoteca.Registro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Le impostazioni che esistono solo sul PC (il volume dell'app e, dalla W11, la finestra ricordata con le sue scelte, dalla
 * W12a anche i tasti multimediali presi, dalla fase 4 l'ora dell'ultimo controllo degli aggiornamenti), nello stesso
 * DataStore delle Preferenze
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

    /** La finestra ricordata; quella della prima volta se il file delle impostazioni è illeggibile (la finestra si apre comunque). */
    suspend fun finestra(): FinestraSalvata {
        val p = try { ds.data.first() } catch (e: Exception) { Registro.w("Impostazioni", "finestra salvata illeggibile, riparto da capo", e); return FinestraSalvata() }
        val x = p[kX]; val y = p[kY]; val l = p[kLarghezza]; val a = p[kAltezza]
        return FinestraSalvata(
            riquadro = if (x != null && y != null && l != null && a != null) Riquadro(x, y, l, a) else null,
            massimizzata = p[kMassimizzata] ?: false,
            scheda = p[kScheda],
            pannelloAperto = p[kPannelloAperto],
            linguetta = p[kLinguetta],
            testoStaccato = p[kTestoStaccato] ?: false,
            sempreInPrimoPiano = p[kSempreInPrimoPiano] ?: false,
            chiudiNelVassoio = p[kChiudiNelVassoio] ?: false,
            motoreGrafico = MotoreGrafico.da(p[kMotoreGrafico]),
            prendiTasti = p[kPrendiTasti] ?: false,
        )
    }

    /** Scrive [f] tutta insieme (all'uscita e a ogni scelta della finestra). */
    suspend fun salvaFinestra(f: FinestraSalvata) {
        ds.edit { p ->
            p.metti(kX, f.riquadro?.x); p.metti(kY, f.riquadro?.y)
            p.metti(kLarghezza, f.riquadro?.larghezza); p.metti(kAltezza, f.riquadro?.altezza)
            p[kMassimizzata] = f.massimizzata
            p.metti(kScheda, f.scheda)
            p.metti(kPannelloAperto, f.pannelloAperto)
            p.metti(kLinguetta, f.linguetta)
            p[kTestoStaccato] = f.testoStaccato
            p[kSempreInPrimoPiano] = f.sempreInPrimoPiano
            p[kChiudiNelVassoio] = f.chiudiNelVassoio
            p[kMotoreGrafico] = f.motoreGrafico.name
            p[kPrendiTasti] = f.prendiTasti
        }
    }

    /** L'ora (ms) dell'ultimo controllo degli aggiornamenti riuscito; 0 la prima volta o se il file è illeggibile. */
    suspend fun ultimoControlloAggiornamenti(): Long =
        try { ds.data.first()[kUltimoControllo] ?: 0L } catch (e: Exception) { Registro.w("Impostazioni", "ultimo controllo illeggibile", e); 0L }

    suspend fun segnaControlloAggiornamenti(ms: Long) { ds.edit { it[kUltimoControllo] = ms } }

    private fun <T> MutablePreferences.metti(k: Preferences.Key<T>, v: T?) { if (v == null) remove(k) else set(k, v) }

    private val kX = intPreferencesKey("pc_finestra_x")
    private val kY = intPreferencesKey("pc_finestra_y")
    private val kLarghezza = intPreferencesKey("pc_finestra_larghezza")
    private val kAltezza = intPreferencesKey("pc_finestra_altezza")
    private val kMassimizzata = booleanPreferencesKey("pc_finestra_massimizzata")
    private val kScheda = stringPreferencesKey("pc_scheda")
    private val kPannelloAperto = booleanPreferencesKey("pc_pannello_aperto")
    private val kLinguetta = stringPreferencesKey("pc_linguetta")
    private val kTestoStaccato = booleanPreferencesKey("pc_testo_staccato")
    private val kSempreInPrimoPiano = booleanPreferencesKey("pc_sempre_in_primo_piano")
    private val kChiudiNelVassoio = booleanPreferencesKey("pc_chiudi_nel_vassoio")
    private val kMotoreGrafico = stringPreferencesKey("pc_motore_grafico")
    private val kPrendiTasti = booleanPreferencesKey("pc_prendi_tasti_multimediali")
    private val kUltimoControllo = longPreferencesKey("pc_aggiornamenti_ultimo_controllo")

    /** Scrive subito quello che resta da scrivere (all'uscita, prima di chiudere l'ambito). */
    fun scriviOra() {
        scrittore.cancel()
        daScrivere.value?.let { v -> runBlocking { ds.edit { it[kVolume] = v } } }
        daScrivere.value = null
    }
}
