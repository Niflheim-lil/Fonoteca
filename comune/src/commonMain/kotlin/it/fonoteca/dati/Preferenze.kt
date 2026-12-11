package it.fonoteca.dati

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.libreria.OrdineLibreria
import it.fonoteca.ui.tema.Fascia
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.ImpostazioniAspetto
import it.fonoteca.ui.tema.ModoAspetto
import it.fonoteca.ui.tema.TipoRotazione
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Impostazioni dell'app salvate sul dispositivo (telefono o PC). Valori sconosciuti (per esempio da versioni future) tornano al predefinito.
 * Il DataStore arriva da fuori, uno solo per file: su Android Preferenze(context), sul PC Preferenze(archivioPreferenzePc(file)).
 * Nomi e tipi delle chiavi non cambiano mai, altrimenti chi aggiorna perde le impostazioni in silenzio.
 *
 * [allinea] (fase 5, piano 2.1): chi lo passa riceve il testo di un gruppo allineato ([GruppiImpostazioni]) a ogni
 * salvataggio di Aspetto, dell'audio e del modo della radio, e lo scrive in `allinea_impostazioni` (dove l'innesco
 * lascia il segno), ma solo se il testo del gruppo è davvero cambiato. Null, il predefinito: nessun segno, tutto come
 * prima della fase 5.
 */
class Preferenze(
    private val ds: DataStore<Preferences>,
    private val allinea: (suspend (gruppo: String, valore: String) -> Unit)? = null,
) {

    private val _allineati = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /**
     * Il gruppo ([GruppiImpostazioni]) appena scritto da [applicaAllineato]: chi tiene i valori in memoria (MotoreTemi)
     * li rilegge, altrimenti il tema arrivato dall'altro dispositivo si vedrebbe solo al riavvio e il primo cambio a
     * mano lo cancellerebbe.
     */
    val allineati: SharedFlow<String> = _allineati.asSharedFlow()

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

    /**
     * Lettura del valore vecchio, scrittura e segno sono un passo solo: due salvataggi ravvicinati dello stesso gruppo
     * (due tocchi veloci) non devono leggere lo stesso valore vecchio e lasciare nel database un segno che non c'è più.
     */
    private val salvataggiAllineati = Mutex()

    suspend fun salvaAspetto(imp: ImpostazioniAspetto) = salvataggiAllineati.withLock {
        val cambiato = cambia(GruppiImpostazioni.ASPETTO, GruppiImpostazioni.aspetto(imp))
        ds.edit { p ->
            p[K.modo] = imp.modo.name
            p[K.temaFisso] = imp.temaFisso.name
            p[K.inRotazione] = imp.inRotazione.map { it.name }.toSet()
            p[K.tipo] = imp.tipo.name
            imp.perFascia.forEach { (f, t) -> p[K.fascia(f)] = t.name }
            p[K.riduci] = imp.riduciAnimazioni
        }
        cambiato?.let { allinea?.invoke(GruppiImpostazioni.ASPETTO, it) }
        Unit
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
        val precarica = stringPreferencesKey("audio_precarica")
    }
    val audio: Flow<ImpostazioniAudio> = ds.data.map { p ->
        ImpostazioniAudio(
            eqAttivo = p[A.eq] ?: false,
            guadagni = p[A.guadagni]?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 10 }?.toFloatArray() ?: FloatArray(10),
            preset = p[A.preset],
            volumeUniforme = p[A.uniforme] ?: true,
            compressione = p[A.compressione] ?: false,
            dissolvenzaSecondi = p[A.dissolvenza] ?: 0,
            precarica = p[A.precarica].enumO(Precarica.WIFI),
        )
    }
    suspend fun salvaAudio(a: ImpostazioniAudio) = salvataggiAllineati.withLock {
        val cambiato = cambia(GruppiImpostazioni.AUDIO, GruppiImpostazioni.audio(a))
        ds.edit { p ->
            p[A.eq] = a.eqAttivo; p[A.guadagni] = a.guadagni.joinToString(","); a.preset?.let { p[A.preset] = it } ?: p.remove(A.preset)
            p[A.uniforme] = a.volumeUniforme; p[A.compressione] = a.compressione; p[A.dissolvenza] = a.dissolvenzaSecondi
            p[A.precarica] = a.precarica.name
        }
        cambiato?.let { allinea?.invoke(GruppiImpostazioni.AUDIO, it) }
        Unit
    }

    // ---- Come continua la musica a fine coda (scelta nella Coda, 26/11)
    /** Scaricamenti solo con il Wi-Fi (piano del 26/11, punto 9): vale anche per i nuovi tentativi automatici. */
    private val kSoloWifi = booleanPreferencesKey("scaricamenti_solo_wifi")
    val soloWifi: Flow<Boolean> = ds.data.map { p -> p[kSoloWifi] ?: false }
    suspend fun salvaSoloWifi(v: Boolean) { ds.edit { p -> p[kSoloWifi] = v } }

    /**
     * L'ordine della Libreria (Recenti, Titolo, Artista: vale per preferiti, album e playlist), chiesto da Claudio il
     * 10/12 perché ripartiva sempre da Recenti. Di ogni dispositivo: non è un gruppo allineato. Si salva il nome
     * dell'ordine: dall'11/12 ci sono anche "Aggiunti per primi" e "Personalizzato", e i nomi di prima restano validi.
     */
    private val kOrdineLibreria = stringPreferencesKey("libreria_ordine")
    val ordineLibreria: Flow<OrdineLibreria> = ds.data.map { p -> p[kOrdineLibreria].enumO(OrdineLibreria.RECENTI) }
    suspend fun salvaOrdineLibreria(o: OrdineLibreria) { ds.edit { p -> p[kOrdineLibreria] = o.name } }

    private val kModoRadio = stringPreferencesKey("coda_modo_radio")
    val modoRadio: Flow<ModoRadio> = ds.data.map { p -> p[kModoRadio].enumO(ModoRadio.GENERE) }
    suspend fun salvaModoRadio(m: ModoRadio) = salvataggiAllineati.withLock {
        val cambiato = cambia(GruppiImpostazioni.RADIO, GruppiImpostazioni.radio(m))
        ds.edit { p -> p[kModoRadio] = m.name }
        cambiato?.let { allinea?.invoke(GruppiImpostazioni.RADIO, it) }
        Unit
    }

    /** [nuovo] se è diverso dal testo salvato del gruppo (e se c'è chi lo allinea), altrimenti null: salvare lo stesso valore non lascia segni. */
    private suspend fun cambia(gruppo: String, nuovo: String): String? =
        if (allinea != null && valoreAllineato(gruppo) != nuovo) nuovo else null

    /** Il testo di adesso del gruppo allineato [gruppo] ([GruppiImpostazioni]); null se il gruppo non esiste. */
    suspend fun valoreAllineato(gruppo: String): String? = when (gruppo) {
        GruppiImpostazioni.ASPETTO -> GruppiImpostazioni.aspetto(aspetto.first())
        GruppiImpostazioni.AUDIO -> GruppiImpostazioni.audio(audio.first())
        GruppiImpostazioni.RADIO -> GruppiImpostazioni.radio(modoRadio.first())
        else -> null
    }

    /**
     * Scrive il gruppo arrivato dall'altro dispositivo (motore dell'allineamento) senza passare da [allinea]: il segno
     * l'ha già scritto il motore, con la versione di chi l'ha cambiato. Un testo che non si legge non cambia niente;
     * valori sconosciuti (di una versione più nuova) tornano al predefinito alla lettura, come sempre.
     */
    suspend fun applicaAllineato(gruppo: String, valore: String) {
        fun <T> leggi(s: kotlinx.serialization.KSerializer<T>): T? = try {
            GruppiImpostazioni.json.decodeFromString(s, valore)
        } catch (_: IllegalArgumentException) {
            null
        }
        when (gruppo) {
            GruppiImpostazioni.ASPETTO -> leggi(GruppiImpostazioni.Aspetto.serializer())?.let { a ->
                ds.edit { p ->
                    p[K.modo] = a.modo
                    p[K.temaFisso] = a.temaFisso
                    p[K.inRotazione] = a.inRotazione.toSet()
                    p[K.tipo] = a.tipo
                    Fascia.entries.forEach { f -> a.perFascia[f.name]?.let { p[K.fascia(f)] = it } }
                    p[K.riduci] = a.riduciAnimazioni
                }
            }
            GruppiImpostazioni.AUDIO -> leggi(GruppiImpostazioni.Audio.serializer())?.let { a ->
                ds.edit { p -> p[A.uniforme] = a.volumeUniforme; p[A.compressione] = a.compressione; p[A.dissolvenza] = a.dissolvenzaSecondi }
            }
            GruppiImpostazioni.RADIO -> leggi(GruppiImpostazioni.Radio.serializer())?.let { r -> ds.edit { p -> p[kModoRadio] = r.modo } }
        }
        _allineati.tryEmit(gruppo)
    }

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
    /** 0 = senza pause (gapless); 2..10 = i due brani si sovrappongono per tanti secondi. */
    val dissolvenzaSecondi: Int = 0,
    /** Quando il brano dopo si carica in anticipo (P4b). */
    val precarica: Precarica = Precarica.WIFI,
) {
    override fun equals(other: Any?) = other is ImpostazioniAudio && eqAttivo == other.eqAttivo && guadagni.contentEquals(other.guadagni) &&
        preset == other.preset && volumeUniforme == other.volumeUniforme && compressione == other.compressione &&
        dissolvenzaSecondi == other.dissolvenzaSecondi && precarica == other.precarica
    override fun hashCode() = (guadagni.contentHashCode() * 31 + dissolvenzaSecondi) * 31 + precarica.hashCode()
}

/**
 * Precarica del brano dopo (P4b, Claudio: "si può decidere se permetterlo con il wi-fi, con i dati o di non usarlo"):
 * mentre suona un brano, il successivo si carica in un secondo lettore, così il salto con Successivo parte subito e la
 * sovrapposizione comincia in tempo. Costa i dati di un brano che magari si salta.
 */
enum class Precarica(val nome: String, val spiegazione: String) {
    WIFI("Con il Wi-Fi", "Su una rete senza limiti di traffico; con i dati del telefono si carica quando parte."),
    DATI("Anche con i dati", "Sempre pronto; con i dati del telefono consuma qualcosa in più se poi lo salti."),
    MAI("Mai", "Il brano dopo si carica quando parte (con la dissolvenza, pochi secondi prima); il salto aspetta il caricamento.");

    /** Si può caricare adesso il brano dopo, su una rete [aConsumo] (dati del telefono o Wi-Fi a consumo)? */
    fun permessa(aConsumo: Boolean): Boolean = when (this) {
        WIFI -> !aConsumo
        DATI -> true
        MAI -> false
    }
}
