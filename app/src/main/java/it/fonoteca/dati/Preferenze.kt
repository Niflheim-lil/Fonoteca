package it.fonoteca.dati

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import it.fonoteca.ui.tema.Fascia
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.ImpostazioniAspetto
import it.fonoteca.ui.tema.ModoAspetto
import it.fonoteca.ui.tema.TipoRotazione
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.archivioPreferenze: DataStore<Preferences> by preferencesDataStore(name = "impostazioni")

/** Impostazioni dell'app salvate sul telefono. Valori sconosciuti (per esempio da versioni future) tornano al predefinito. */
class Preferenze(context: Context) {
    private val ds = context.applicationContext.archivioPreferenze

    private object K {
        val modo = stringPreferencesKey("aspetto_modo")
        val temaFisso = stringPreferencesKey("aspetto_tema_fisso")
        val inRotazione = stringSetPreferencesKey("aspetto_in_rotazione")
        val tipo = stringPreferencesKey("aspetto_tipo_rotazione")
        val riduci = booleanPreferencesKey("aspetto_riduci_animazioni")
        val aperture = longPreferencesKey("aspetto_aperture")
        val ultimoTema = stringPreferencesKey("aspetto_ultimo_tema")
        fun fascia(f: Fascia) = stringPreferencesKey("aspetto_fascia_${f.name.lowercase()}")
    }

    val aspetto: Flow<ImpostazioniAspetto> = ds.data.map { p ->
        val base = ImpostazioniAspetto()
        ImpostazioniAspetto(
            modo = p[K.modo].enumO(base.modo),
            temaFisso = p[K.temaFisso].enumO(base.temaFisso),
            inRotazione = p[K.inRotazione]?.mapNotNull { n -> IdTema.entries.find { it.name == n } }?.toSet() ?: base.inRotazione,
            tipo = p[K.tipo].enumO(base.tipo),
            perFascia = Fascia.entries.associateWith { f -> p[K.fascia(f)].enumO(base.perFascia.getValue(f)) },
            riduciAnimazioni = p[K.riduci] ?: base.riduciAnimazioni,
        )
    }

    suspend fun salvaAspetto(imp: ImpostazioniAspetto) {
        ds.edit { p ->
            p[K.modo] = imp.modo.name
            p[K.temaFisso] = imp.temaFisso.name
            p[K.inRotazione] = imp.inRotazione.map { it.name }.toSet()
            p[K.tipo] = imp.tipo.name
            imp.perFascia.forEach { (f, t) -> p[K.fascia(f)] = t.name }
            p[K.riduci] = imp.riduciAnimazioni
        }
    }

    /** Conta un'apertura dell'app e restituisce quante ce n'erano prima di questa. */
    suspend fun contaApertura(): Long {
        var prima = 0L
        ds.edit { p -> prima = p[K.aperture] ?: 0L; p[K.aperture] = prima + 1 }
        return prima
    }

    private val kIndiceCoda = androidx.datastore.preferences.core.intPreferencesKey("coda_indice")
    private val kPosizioneCoda = longPreferencesKey("coda_posizione_ms")

    suspend fun salvaPosizioneCoda(indice: Int, ms: Long) { ds.edit { it[kIndiceCoda] = indice; it[kPosizioneCoda] = ms } }
    suspend fun posizioneCoda(): Pair<Int, Long> = ds.data.first().let { (it[kIndiceCoda] ?: 0) to (it[kPosizioneCoda] ?: 0L) }

    suspend fun ultimoTema(): IdTema? = ds.data.first()[K.ultimoTema]?.let { n -> IdTema.entries.find { it.name == n } }
    suspend fun salvaUltimoTema(t: IdTema) { ds.edit { it[K.ultimoTema] = t.name } }
}

private inline fun <reified E : Enum<E>> String?.enumO(predefinito: E): E =
    this?.let { n -> enumValues<E>().find { it.name == n } } ?: predefinito
