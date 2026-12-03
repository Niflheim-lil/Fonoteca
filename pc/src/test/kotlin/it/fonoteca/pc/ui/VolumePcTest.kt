package it.fonoteca.pc.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import it.fonoteca.pc.ImpostazioniPc
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Il volume dell'app sul PC: passi del 5 % della rotella, limiti, e il salvataggio nelle impostazioni del PC. */
class VolumePcTest {
    @get:Rule val cartella = TemporaryFolder()

    @Test fun laRotellaVaAiMultipliDiCinque() {
        assertEquals(50, VolumePc.passoSu(47)); assertEquals(55, VolumePc.passoSu(50)); assertEquals(5, VolumePc.passoSu(0))
        assertEquals(45, VolumePc.passoGiu(47)); assertEquals(45, VolumePc.passoGiu(50)); assertEquals(95, VolumePc.passoGiu(100))
        val applicati = mutableListOf<Int>(); val salvati = mutableListOf<Int>()
        val v = VolumePc(98, applica = { applicati += it }, salva = { salvati += it })
        v.alza(); v.alza()
        assertEquals("fermo a 100", 100, v.percento)
        v.imposta(3); v.abbassa(); v.abbassa()
        assertEquals("fermo a 0", 0, v.percento)
        assertEquals("all'inizio si applica e non si salva", listOf(98, 100, 3, 0), applicati)
        assertEquals(listOf(100, 3, 0), salvati)
        v.imposta(140)
        assertEquals(100, v.percento)
    }

    @Test fun ilVolumeSiRitrovaAllAvvioDopo() {
        val file = File(cartella.root, "impostazioni.preferences_pb")
        val prima = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds = PreferenceDataStoreFactory.create(scope = prima, produceFile = { file })
        val imp = ImpostazioniPc(ds, prima)
        assertEquals("la prima volta 100 %", 100, runBlocking { imp.volume() })
        // La rotella ne manda tanti di fila: all'uscita si scrive l'ultimo, anche se lo scrittore non ci è arrivato.
        for (v in listOf(95, 90, 85, 80, 35)) imp.salvaVolume(v)
        imp.scriviOra()
        prima.cancel()
        Thread.sleep(200)

        val dopo = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds2 = PreferenceDataStoreFactory.create(scope = dopo, produceFile = { file })
        assertEquals(35, runBlocking { ImpostazioniPc(ds2, dopo).volume() })
        dopo.cancel()
    }

    @Test fun unFileRovinatoDaIlVolumeDiPartenza() {
        val file = File(cartella.root, "rovinato.preferences_pb")
        file.writeBytes(ByteArray(64) { (it * 7 + 3).toByte() })
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds = PreferenceDataStoreFactory.create(scope = ambito, produceFile = { file })
        assertEquals("la finestra si apre comunque, a 100 %", 100, runBlocking { ImpostazioniPc(ds, ambito).volume() })
        ambito.cancel()
    }
}
