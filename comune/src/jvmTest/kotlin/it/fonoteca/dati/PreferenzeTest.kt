package it.fonoteca.dati

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Le impostazioni salvate prima del modulo comune si rileggono uguali: le chiavi si scrivono qui con i nomi e i tipi di
 * oggi (non con Preferenze), poi il file si riapre con archivioPreferenzePc. Se una chiave cambiasse nome o tipo, chi aggiorna
 * perderebbe tema, rotazione, equalizzatore e coda senza nessun errore.
 */
class PreferenzeTest {
    @get:Rule val cartella = TemporaryFolder()

    /** Scrive [valori] con un DataStore a parte, poi ne cancella lo scope: il file resta libero per Preferenze. */
    private suspend fun scrivi(file: File, valori: (MutablePreferences) -> Unit) {
        val lavoro = Job()
        val ds = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + lavoro), produceFile = { file })
        ds.edit(valori)
        lavoro.cancelAndJoin()
    }

    private fun file(nome: String = "impostazioni.preferences_pb") = cartella.root.resolve(nome)

    @Test fun leChiaviDiOggiSiRileggonoGiuste() = runTest {
        val file = file()
        scrivi(file) { p ->
            p[stringPreferencesKey("aspetto_modo")] = "ROTAZIONE"
            p[stringPreferencesKey("aspetto_tema_fisso")] = "SEGNALE"
            p[stringSetPreferencesKey("aspetto_in_rotazione")] = setOf("CROMO", "FREQUENZA")
            p[stringPreferencesKey("aspetto_tipo_rotazione")] = "ORARIA"
            p[stringPreferencesKey("aspetto_fascia_mattina")] = "CROMO"
            p[stringPreferencesKey("aspetto_fascia_pomeriggio")] = "SEGNALE"
            p[stringPreferencesKey("aspetto_fascia_sera")] = "FREQUENZA"
            p[stringPreferencesKey("aspetto_fascia_notte")] = "CROMO"
            p[booleanPreferencesKey("aspetto_riduci_animazioni")] = true
            p[longPreferencesKey("aspetto_aperture")] = 41L
            p[stringPreferencesKey("aspetto_ultimo_tema")] = "SEGNALE"
            p[booleanPreferencesKey("audio_eq")] = true
            p[stringPreferencesKey("audio_guadagni")] = "1.0,2.0,3.0,4.0,5.0,-1.0,-2.0,-3.0,-4.0,6.5"
            p[stringPreferencesKey("audio_preset")] = "Rock"
            p[booleanPreferencesKey("audio_volume_uniforme")] = false
            p[booleanPreferencesKey("audio_compressione")] = true
            p[intPreferencesKey("audio_dissolvenza_s")] = 6
            p[booleanPreferencesKey("scaricamenti_solo_wifi")] = true
            p[stringPreferencesKey("coda_modo_radio")] = "SCOPERTE"
            p[intPreferencesKey("coda_indice")] = 3
            p[longPreferencesKey("coda_posizione_ms")] = 61_500L
            p[longPreferencesKey("spotify_ascolti_fino_a")] = 1_700_000_000_000L
        }

        val preferenze = Preferenze(archivioPreferenzePc(file))
        assertEquals(
            ImpostazioniAspetto(
                modo = ModoAspetto.ROTAZIONE, temaFisso = IdTema.SEGNALE, inRotazione = setOf(IdTema.CROMO, IdTema.FREQUENZA),
                tipo = TipoRotazione.ORARIA,
                perFascia = mapOf(
                    Fascia.MATTINA to IdTema.CROMO, Fascia.POMERIGGIO to IdTema.SEGNALE,
                    Fascia.SERA to IdTema.FREQUENZA, Fascia.NOTTE to IdTema.CROMO,
                ),
                riduciAnimazioni = true,
            ),
            preferenze.aspetto.first(),
        )
        val audio = preferenze.audio.first()
        assertEquals(
            ImpostazioniAudio(
                eqAttivo = true, guadagni = floatArrayOf(1f, 2f, 3f, 4f, 5f, -1f, -2f, -3f, -4f, 6.5f), preset = "Rock",
                volumeUniforme = false, compressione = true, dissolvenzaSecondi = 6,
            ),
            audio,
        )
        assertEquals(true, preferenze.soloWifi.first())
        assertEquals(ModoRadio.SCOPERTE, preferenze.modoRadio.first())
        assertEquals(3 to 61_500L, preferenze.posizioneCoda())
        assertEquals(1_700_000_000_000L, preferenze.ascoltiSpotifyFinoA())
        assertEquals(IdTema.SEGNALE, preferenze.ultimoTema())
        assertEquals(41L, preferenze.contaApertura())
    }

    @Test fun iNomiSconosciutiTornanoAiPredefiniti() = runTest {
        val file = file()
        scrivi(file) { p ->
            p[stringPreferencesKey("aspetto_modo")] = "VECCHIO"
            p[stringPreferencesKey("aspetto_tema_fisso")] = "ARCOBALENO"
            p[stringSetPreferencesKey("aspetto_in_rotazione")] = setOf("CROMO", "ARCOBALENO")
            p[stringPreferencesKey("aspetto_tipo_rotazione")] = "SETTIMANALE"
            p[stringPreferencesKey("aspetto_fascia_sera")] = "ARCOBALENO"
            p[stringPreferencesKey("aspetto_ultimo_tema")] = "ARCOBALENO"
            p[stringPreferencesKey("audio_guadagni")] = "1.0,2.0"
            p[stringPreferencesKey("coda_modo_radio")] = "TELEPATIA"
        }

        val preferenze = Preferenze(archivioPreferenzePc(file))
        val base = ImpostazioniAspetto()
        // I nomi che non esistono più si scartano uno per uno: nella rotazione resta il tema che c'è ancora.
        assertEquals(base.copy(inRotazione = setOf(IdTema.CROMO)), preferenze.aspetto.first())
        assertArrayEquals(FloatArray(10), preferenze.audio.first().guadagni, 0f)
        assertEquals(ModoRadio.GENERE, preferenze.modoRadio.first())
        assertNull(preferenze.ultimoTema())
    }

    @Test fun unFileNuovoDaIPredefiniti() = runTest {
        val preferenze = Preferenze(archivioPreferenzePc(file()))
        assertEquals(ImpostazioniAspetto(), preferenze.aspetto.first())
        assertEquals(ImpostazioniAudio(), preferenze.audio.first())
        assertEquals(false, preferenze.soloWifi.first())
        assertEquals(0 to 0L, preferenze.posizioneCoda())
        assertEquals(0L, preferenze.ascoltiSpotifyFinoA())
        assertEquals(0L, preferenze.contaApertura())
    }

    /** L'ordine della Libreria (R1): si rilegge alla riapertura, Recenti se manca o se il nome è sconosciuto. */
    @Test fun lOrdineDellaLibreriaResta() = runTest {
        assertEquals(OrdineLibreria.RECENTI, Preferenze(archivioPreferenzePc(file("nuovo.preferences_pb"))).ordineLibreria.first())

        val sconosciuto = file("sconosciuto.preferences_pb")
        scrivi(sconosciuto) { p -> p[stringPreferencesKey("libreria_ordine")] = "DURATA" }
        assertEquals(OrdineLibreria.RECENTI, Preferenze(archivioPreferenzePc(sconosciuto)).ordineLibreria.first())

        val salvato = file()
        scrivi(salvato) { p -> p[stringPreferencesKey("libreria_ordine")] = "ARTISTA" }
        val preferenze = Preferenze(archivioPreferenzePc(salvato))
        assertEquals(OrdineLibreria.ARTISTA, preferenze.ordineLibreria.first())
        preferenze.salvaOrdineLibreria(OrdineLibreria.TITOLO)
        assertEquals(OrdineLibreria.TITOLO, preferenze.ordineLibreria.first())
        // Gli ordini dell'11/12 (aggiunti per primi, personalizzato) si salvano e si rileggono allo stesso modo.
        preferenze.salvaOrdineLibreria(OrdineLibreria.PERSONALIZZATO)
        assertEquals(OrdineLibreria.PERSONALIZZATO, preferenze.ordineLibreria.first())
    }

    @Test fun contaAperturaRestituisceLeAperturePrecedenti() = runTest {
        val file = file()
        scrivi(file) { p -> p[longPreferencesKey("aspetto_aperture")] = 7L }

        val preferenze = Preferenze(archivioPreferenzePc(file))
        assertEquals(7L, preferenze.contaApertura())
        assertEquals(8L, preferenze.contaApertura())
    }

    /**
     * Il file vero della variante misura (dati finti), salvato dall'app di prima del modulo comune dopo aver scelto
     * dall'interfaccia: rotazione Secondo l'ora senza Segnale, Mattina con Cromo, Riduci animazioni, equalizzatore Rock
     * e poi la banda di 1 kHz a mano (il preset si toglie), volume uniforme spento, compressione, dissolvenza 6 s,
     * Solo con il Wi-Fi e radio Scoperte.
     */
    @Test fun ilFileVeroDelTelefonoSiLegge() = runTest {
        val preferenze = Preferenze(archivioPreferenzePc(copiaDiProva("impostazioni.preferences_pb", cartella.root)))
        assertEquals(
            ImpostazioniAspetto(
                modo = ModoAspetto.ROTAZIONE, temaFisso = IdTema.CROMO, inRotazione = setOf(IdTema.CROMO, IdTema.FREQUENZA),
                tipo = TipoRotazione.ORARIA,
                perFascia = mapOf(
                    Fascia.MATTINA to IdTema.CROMO, Fascia.POMERIGGIO to IdTema.FREQUENZA,
                    Fascia.SERA to IdTema.CROMO, Fascia.NOTTE to IdTema.SEGNALE,
                ),
                riduciAnimazioni = true,
            ),
            preferenze.aspetto.first(),
        )
        assertEquals(
            ImpostazioniAudio(
                eqAttivo = true, guadagni = floatArrayOf(4f, 3f, 2f, 0f, -1f, 7.5f, 0f, 2f, 3f, 4f), preset = null,
                volumeUniforme = false, compressione = true, dissolvenzaSecondi = 6,
            ),
            preferenze.audio.first(),
        )
        assertEquals(true, preferenze.soloWifi.first())
        assertEquals(ModoRadio.SCOPERTE, preferenze.modoRadio.first())
        assertEquals(46 to 0L, preferenze.posizioneCoda())
        assertEquals(1_795_654_380_000L, preferenze.ascoltiSpotifyFinoA())
        assertEquals(IdTema.FREQUENZA, preferenze.ultimoTema())
        assertEquals(19L, preferenze.contaApertura())
    }
}
