package it.fonoteca.pc

import it.fonoteca.account.ProfiloSoundCloudSalvato
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** soundcloud.json del PC: le chiavi del telefono, scrittura con rinomina, file mancante o rotto = non collegato. */
class ArchivioSoundCloudPcTest {
    @get:Rule val cartelle = TemporaryFolder()

    @Test fun senzaFileNonCollegato() {
        val archivio = ArchivioSoundCloudPc(File(cartelle.root, "soundcloud.json"))
        assertEquals(ProfiloSoundCloudSalvato(), archivio.leggi())
        assertEquals(0L, archivio.id())
        // Scollegare senza file non crea niente.
        archivio.cancella()
        assertFalse(File(cartelle.root, "soundcloud.json").exists())
    }

    @Test fun scritturaELetturaConLeChiaviDelTelefono() {
        val file = File(cartelle.root, "soundcloud.json")
        val archivio = ArchivioSoundCloudPc(file)
        archivio.salvaProfilo("SoundCloud", "https://soundcloud.com/soundcloud", 193L)
        assertEquals(ProfiloSoundCloudSalvato("SoundCloud", "https://soundcloud.com/soundcloud"), archivio.leggi())
        archivio.salvaConteggi(870, 18)
        assertEquals(ProfiloSoundCloudSalvato("SoundCloud", "https://soundcloud.com/soundcloud", 870, 18), archivio.leggi())
        assertEquals(193L, archivio.id())
        assertEquals(
            JsonObject(mapOf("nome" to JsonPrimitive("SoundCloud"), "link" to JsonPrimitive("https://soundcloud.com/soundcloud"),
                "id" to JsonPrimitive(193L), "mi_piace" to JsonPrimitive(870), "playlist" to JsonPrimitive(18))),
            Json.parseToJsonElement(file.readText()),
        )
        // Nessun file temporaneo resta accanto.
        assertEquals(listOf("soundcloud.json"), cartelle.root.list()!!.toList())
        // Un altro avvio rilegge lo stesso profilo.
        assertEquals(archivio.leggi(), ArchivioSoundCloudPc(file).leggi())
        archivio.cancella()
        assertFalse(file.exists())
        assertEquals(ProfiloSoundCloudSalvato(), archivio.leggi())
    }

    @Test fun unFileRottoValeComeNonCollegato() {
        val file = File(cartelle.root, "soundcloud.json").apply { writeText("{\"nome\": \"Sound") }
        val archivio = ArchivioSoundCloudPc(file)
        assertEquals(ProfiloSoundCloudSalvato(), archivio.leggi())
        assertEquals(0L, archivio.id())
        // Collegando di nuovo il file torna buono.
        archivio.salvaProfilo("SoundCloud", "https://soundcloud.com/soundcloud", 193L)
        assertEquals("SoundCloud", archivio.leggi().nome)
        assertTrue(file.readText().startsWith("{"))
    }
}
