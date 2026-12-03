package it.fonoteca.dati

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Precarica del brano dopo (P4b): quando è permessa e come si salva. Senza rete. */
class PrecaricaTest {
    @get:Rule val cartella = TemporaryFolder()

    @Test fun conIlWifiSoloSuUnaReteSenzaConsumo() {
        assertTrue(Precarica.WIFI.permessa(aConsumo = false))
        assertFalse(Precarica.WIFI.permessa(aConsumo = true))
    }

    @Test fun ancheConIDatiSempre() {
        assertTrue(Precarica.DATI.permessa(aConsumo = false))
        assertTrue(Precarica.DATI.permessa(aConsumo = true))
    }

    @Test fun maiVuolDireMai() {
        assertFalse(Precarica.MAI.permessa(aConsumo = false))
        assertFalse(Precarica.MAI.permessa(aConsumo = true))
    }

    @Test fun predefinitaConIlWifiAncheSuiFileDiPrima() = runTest {
        // Chi aggiorna non ha la chiave: vale "Con il Wi-Fi", senza migrazione.
        assertEquals(Precarica.WIFI, ImpostazioniAudio().precarica)
        assertEquals(Precarica.WIFI, Preferenze(archivioPreferenzePc(cartella.root.resolve("vuoto.preferences_pb"))).audio.first().precarica)
    }

    @Test fun laSceltaSiSalvaESiRilegge() = runTest {
        val file = cartella.root.resolve("impostazioni.preferences_pb")
        val p = Preferenze(archivioPreferenzePc(file))
        val scelta = ImpostazioniAudio(dissolvenzaSecondi = 6, precarica = Precarica.MAI)
        p.salvaAudio(scelta)
        assertEquals(scelta, p.audio.first())
        p.salvaAudio(scelta.copy(precarica = Precarica.DATI))
        assertEquals(Precarica.DATI, p.audio.first().precarica)
        assertFalse("la precarica conta nel confronto", scelta == scelta.copy(precarica = Precarica.DATI))
    }

    @Test fun unValoreSconosciutoTornaAlWifi() = runTest {
        val file = cartella.root.resolve("futuro.preferences_pb")
        val lavoro = Job()
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + lavoro), produceFile = { file })
            .edit { it[stringPreferencesKey("audio_precarica")] = "SOLO_DI_NOTTE" }
        lavoro.cancelAndJoin()
        assertEquals(Precarica.WIFI, Preferenze(archivioPreferenzePc(file)).audio.first().precarica)
    }
}
