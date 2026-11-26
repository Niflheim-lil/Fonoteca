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
import it.fonoteca.sorgenti.ModoRadio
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

    // ---- Audio (compiti 15-17)
    private object A {
        val eq = booleanPreferencesKey("audio_eq")
        val guadagni = stringPreferencesKey("audio_guadagni")
        val preset = stringPreferencesKey("audio_preset")
        val uniforme = booleanPreferencesKey("audio_volume_uniforme")
        val compressione = booleanPreferencesKey("audio_compressione")
        val dissolvenza = androidx.datastore.preferences.core.intPreferencesKey("audio_dissolvenza_s")
    }
    val audio: Flow<ImpostazioniAudio> = ds.data.map { p ->
        ImpostazioniAudio(
            eqAttivo = p[A.eq] ?: false,
            guadagni = p[A.guadagni]?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 10 }?.toFloatArray() ?: FloatArray(10),
            preset = p[A.preset],
            volumeUniforme = p[A.uniforme] ?: true,
            compressione = p[A.compressione] ?: false,
            dissolvenzaSecondi = p[A.dissolvenza] ?: 0,
        )
    }
    suspend fun salvaAudio(a: ImpostazioniAudio) = ds.edit { p ->
        p[A.eq] = a.eqAttivo; p[A.guadagni] = a.guadagni.joinToString(","); a.preset?.let { p[A.preset] = it } ?: p.remove(A.preset)
        p[A.uniforme] = a.volumeUniforme; p[A.compressione] = a.compressione; p[A.dissolvenza] = a.dissolvenzaSecondi
    }

    // ---- Come continua la musica a fine coda (scelta nella Coda, 26/11)
    /** Scaricamenti solo con il Wi-Fi (piano del 26/11, punto 9): vale anche per i nuovi tentativi automatici. */
    private val kSoloWifi = booleanPreferencesKey("scaricamenti_solo_wifi")
    val soloWifi: Flow<Boolean> = ds.data.map { p -> p[kSoloWifi] ?: false }
    suspend fun salvaSoloWifi(v: Boolean) { ds.edit { p -> p[kSoloWifi] = v } }

    private val kModoRadio = stringPreferencesKey("coda_modo_radio")
    val modoRadio: Flow<ModoRadio> = ds.data.map { p -> p[kModoRadio].enumO(ModoRadio.GENERE) }
    suspend fun salvaModoRadio(m: ModoRadio) { ds.edit { p -> p[kModoRadio] = m.name } }

    private val kIndiceCoda = androidx.datastore.preferences.core.intPreferencesKey("coda_indice")
    private val kPosizioneCoda = longPreferencesKey("coda_posizione_ms")
    private val kAscoltiSpotify = longPreferencesKey("spotify_ascolti_fino_a")

    /** Cronologia di Spotify già importata fino a questo momento (così una seconda importazione non raddoppia gli ascolti). */
    suspend fun ascoltiSpotifyFinoA(): Long = ds.data.first()[kAscoltiSpotify] ?: 0L
    suspend fun impostaAscoltiSpotifyFinoA(t: Long) { ds.edit { it[kAscoltiSpotify] = t } }

    suspend fun salvaPosizioneCoda(indice: Int, ms: Long) { ds.edit { it[kIndiceCoda] = indice; it[kPosizioneCoda] = ms } }
    suspend fun posizioneCoda(): Pair<Int, Long> = ds.data.first().let { (it[kIndiceCoda] ?: 0) to (it[kPosizioneCoda] ?: 0L) }

    suspend fun ultimoTema(): IdTema? = ds.data.first()[K.ultimoTema]?.let { n -> IdTema.entries.find { it.name == n } }
    suspend fun salvaUltimoTema(t: IdTema) { ds.edit { it[K.ultimoTema] = t.name } }
}

private inline fun <reified E : Enum<E>> String?.enumO(predefinito: E): E =
    this?.let { n -> enumValues<E>().find { it.name == n } } ?: predefinito

data class ImpostazioniAudio(
    val eqAttivo: Boolean = false,
    val guadagni: FloatArray = FloatArray(10),
    val preset: String? = null,
    val volumeUniforme: Boolean = true,
    val compressione: Boolean = false,
    /** 0 = senza pause (gapless); 2..10 = dissolvenza tra un brano e l'altro. */
    val dissolvenzaSecondi: Int = 0,
) {
    override fun equals(other: Any?) = other is ImpostazioniAudio && eqAttivo == other.eqAttivo && guadagni.contentEquals(other.guadagni) &&
        preset == other.preset && volumeUniforme == other.volumeUniforme && compressione == other.compressione && dissolvenzaSecondi == other.dissolvenzaSecondi
    override fun hashCode() = guadagni.contentHashCode() * 31 + dissolvenzaSecondi
}
