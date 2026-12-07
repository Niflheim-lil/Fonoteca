package it.fonoteca.pc.aggiornamenti

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Le regole pure degli aggiornamenti del PC: gli stessi casi di AggiornamentiTest del telefono, più i controlli del file. */
class RegoleAggiornamentiTest {
    private val piuNuova = RegoleAggiornamenti::piuNuova

    @Test fun confrontoVersioni() {
        assertTrue(piuNuova("0.1.10", "0.1.9"))
        assertTrue(piuNuova("v0.2.0", "0.1.14"))
        assertTrue(piuNuova("1.0", "0.9.9"))
        assertFalse(piuNuova("0.1.4", "0.1.4"))
        assertFalse(piuNuova("0.1.4", "0.1.5-prova"))
        assertFalse(piuNuova("0.1.4-prova", "0.1.4"))
    }

    @Test fun anteprimaPoiVersioneVera() {
        // Chi ha l'anteprima 0.9.0-anteprima2 deve vedere l'avviso della 0.9.0 vera, e non quello di un'anteprima.
        assertTrue(piuNuova("0.9.0", "0.9.0-anteprima2"))
        assertFalse(piuNuova("0.9.0-anteprima2", "0.9.0"))
        assertFalse(piuNuova("0.9.0-anteprima2", "0.9.0-anteprima1"))
        assertFalse(piuNuova("0.8.2", "0.9.0-anteprima1"))
        assertTrue(piuNuova("0.9.0-anteprima1", "0.8.2"))
    }

    /**
     * La versione dei build locali (0.0.0-sviluppo, senza FONOTECA_VERSION_NAME): ogni rilascio vero è più nuovo, lei non
     * lo è mai di niente. Non conta in pratica: in locale l'indirizzo è vuoto e il controllo resta spento.
     */
    @Test fun versioneDiSviluppo() {
        assertTrue(piuNuova("0.10.0", "0.0.0-sviluppo"))
        assertTrue(piuNuova("0.0.1-anteprima1", "0.0.0-sviluppo"))
        assertFalse(piuNuova("0.0.0-sviluppo", "0.0.0-sviluppo"))
        assertFalse(piuNuova("0.0.0-sviluppo", "0.10.0"))
        assertFalse(piuNuova("0.0.0-sviluppo", "0.0.0"))
        assertNull(sceltaSorgente(true, "", null, File("C:/Utenti/x/AppData/Roaming/Brotify")).sorgente)
    }

    private val impronta = "a".repeat(64)

    @Test fun letturaRilascioGitHub() {
        val json = """{"tag_name":"v0.2.0","name":"Brotify 0.2.0","body":"Novità: testi a tempo.\r\n","prerelease":false,"assets":[
            {"name":"note.txt","browser_download_url":"https://x/note.txt","size":10},
            {"name":"brotify-0.2.0.apk","browser_download_url":"https://x/brotify-0.2.0.apk","size":4400000,"digest":"sha256:${"b".repeat(64)}"},
            {"name":"Brotify-Setup-0.2.0.exe","browser_download_url":"https://github.com/u/f/releases/download/v0.2.0/Brotify-Setup-0.2.0.exe",
             "size":84000000,"digest":"sha256:${impronta.uppercase()}"}]}"""
        val r = RegoleAggiornamenti.leggi(json)!!
        assertEquals("0.2.0", r.versione); assertEquals("Novità: testi a tempo.", r.note)
        assertTrue(r.urlInstallatore.endsWith("/Brotify-Setup-0.2.0.exe")); assertEquals(84_000_000, r.byte)
        assertEquals(impronta, r.sha256)
    }

    @Test fun senzaInstallatoreONonPubblicatoNienteAggiornamento() {
        // Il rilascio del solo telefono (l'APK) non è un aggiornamento del PC.
        assertNull(RegoleAggiornamenti.leggi("""{"tag_name":"v1","assets":[{"name":"brotify-1.apk","browser_download_url":"https://x/a.apk","size":1}]}"""))
        assertNull(RegoleAggiornamenti.leggi("""{"tag_name":"v1","assets":[]}"""))
        val conExe = """"assets":[{"name":"Brotify-Setup-1.0.0.exe","browser_download_url":"https://x/s.exe","size":1}]"""
        assertNull(RegoleAggiornamenti.leggi("""{"tag_name":"v1.0.0","prerelease":true,$conExe}"""))
        assertNull(RegoleAggiornamenti.leggi("""{"tag_name":"v1.0.0","draft":true,$conExe}"""))
        assertEquals("1.0.0", RegoleAggiornamenti.leggi("""{"tag_name":"v1.0.0",$conExe}""")!!.versione)
    }

    @Test fun improntaSoloSha256Valida() {
        fun conDigest(d: String) = RegoleAggiornamenti.leggi(
            """{"tag_name":"v1","assets":[{"name":"Brotify-Setup-1.exe","browser_download_url":"https://x/s.exe","size":1,"digest":"$d"}]}""")!!.sha256
        assertEquals(impronta, conDigest("sha256:$impronta"))
        assertNull(conDigest("sha512:$impronta"))
        assertNull(conDigest("sha256:abc"))
        assertNull(conDigest("sha256:${"z".repeat(64)}"))
        assertNull(RegoleAggiornamenti.leggi("""{"tag_name":"v1","assets":[{"name":"Brotify-Setup-1.exe","browser_download_url":"https://x/s.exe"}]}""")!!.sha256)
    }

    private val buono = RilascioPc("0.11.0", "", "https://x/Brotify-Setup-0.11.0.exe", 7_000_000, impronta)
    private val mz = byteArrayOf('M'.code.toByte(), 'Z'.code.toByte())

    @Test fun fileBuonoSiInstalla() = assertNull(RegoleAggiornamenti.problema(buono, 7_000_000, impronta.uppercase(), mz, "0.10.0"))

    @Test fun cinqueProblemiCinqueMessaggi() {
        val troncato = RegoleAggiornamenti.problema(buono, 3_500_000, impronta, mz, "0.10.0")!!
        val senza = RegoleAggiornamenti.problema(buono.copy(sha256 = null), 7_000_000, impronta, mz, "0.10.0")!!
        val diversa = RegoleAggiornamenti.problema(buono, 7_000_000, "c".repeat(64), mz, "0.10.0")!!
        val nonExe = RegoleAggiornamenti.problema(buono, 7_000_000, impronta, "PK".toByteArray(), "0.10.0")!!
        val vecchio = RegoleAggiornamenti.problema(buono, 7_000_000, impronta, mz, "0.11.0")!!
        assertTrue(troncato, troncato.contains("interrotto") && troncato.contains("3,5 MB su 7,0"))
        assertTrue(senza, senza.contains("impronta"))
        assertTrue(diversa, diversa.contains("impronta è diversa"))
        assertTrue(nonExe, nonExe.contains("non è un programma per Windows"))
        assertTrue(vecchio, vecchio.contains("non è più nuovo"))
        assertEquals(5, setOf(troncato, senza, diversa, nonExe, vecchio).size)
        // Un file vuoto non ha nemmeno "MZ".
        assertEquals(nonExe, RegoleAggiornamenti.problema(buono.copy(byte = 0), 0, impronta, ByteArray(0), "0.10.0"))
    }

    @Test fun comandoSilenziosoDiInnoSetup() {
        val f = File("C:/x/Brotify-Setup-0.11.0.exe")
        assertEquals(listOf(f.absolutePath, "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS", "/RIAPRI=1"), RegoleAggiornamenti.comando(f))
    }

    @Test fun installatoSoloConLaProprieta() {
        assertTrue(programmaInstallato("true"))
        assertFalse(programmaInstallato(null))
        assertFalse(programmaInstallato("false"))
        assertFalse(programmaInstallato(""))
    }

    @Test fun testiSenzaParoleDelTelefonoNeTrattini() {
        val testi = listOf(TestiAggiornamentiPc.SPENTO, TestiAggiornamentiPc.SPIEGAZIONE, TestiAggiornamentiPc.SOPRA, TestiAggiornamentiPc.NON_RIUSCITO,
            TestiAggiornamentiPc.NON_PARTE, TestiAggiornamentiPc.INTERROTTO, TestiAggiornamentiPc.SENZA_IMPRONTA, TestiAggiornamentiPc.IMPRONTA_DIVERSA,
            TestiAggiornamentiPc.NON_PROGRAMMA, TestiAggiornamentiPc.NON_PIU_NUOVO, TestiAggiornamentiPc.avanzamento(0.4f), TestiAggiornamentiPc.AGGIORNA)
        for (t in testi) {
            assertFalse(t, it.fonoteca.pc.ui.PAROLE_DEL_TELEFONO.containsMatchIn(t))
            assertFalse("niente trattini lunghi: $t", t.contains('—') || t.contains('–') || t.contains(" - "))
        }
        assertEquals("Download… 40%", TestiAggiornamentiPc.avanzamento(0.4f))
    }
}
