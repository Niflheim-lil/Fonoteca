package it.fonoteca.pc.lettore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Rete
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Solo con -Pdalvivo: UNA ricerca radio vera ("Stesso genere", la sola radio di YouTube Music), senza doppioni del seme. */
class RadioPcDalVivoTest {
    @get:Rule val cartella = TemporaryFolder()

    @Test fun unaRadioVera() {
        Rete.inizializza()
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val db = apriDatabasePc(File(cartella.root, "fonoteca.db"))
        val prefs = Preferenze(PreferenceDataStoreFactory.create(scope = ambito, produceFile = { File(cartella.root, "radio.preferences_pb") }))
        val radio = RadioPc.delPc({ db }, prefs)
        try {
            val seme = Brano(Fonte.YOUTUBE_MUSIC, "dQw4w9WgXcQ", "Never Gonna Give You Up", listOf("Rick Astley"), null, 213, null)
            val prima = Rete.vigile.passate
            val arrivati = CompletableDeferred<List<Brano>>()
            radio.aFineCoda(seme, listOf(seme), ModoRadio.GENERE) { arrivati.complete(it) }
            val brani = runBlocking { withTimeout(60_000) { arrivati.await() } }
            println("Radio dal vivo: ${brani.size} brani, richieste del Vigile ${Rete.vigile.passate - prima}")
            assertTrue("nessun brano dalla radio", brani.isNotEmpty())
            assertTrue("il seme non torna", brani.none { it.id == seme.id })
        } finally {
            radio.close(); db.close(); ambito.cancel()
        }
    }
}
