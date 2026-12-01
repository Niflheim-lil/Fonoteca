package it.fonoteca.aggiornamenti

import org.junit.Assert.*
import org.junit.Test

class AggiornamentiTest {
    @Test fun confrontoVersioni() {
        assertTrue(Aggiornamenti.piuNuova("0.1.10", "0.1.9"))
        assertTrue(Aggiornamenti.piuNuova("v0.2.0", "0.1.14"))
        assertTrue(Aggiornamenti.piuNuova("1.0", "0.9.9"))
        assertFalse(Aggiornamenti.piuNuova("0.1.4", "0.1.4"))
        assertFalse(Aggiornamenti.piuNuova("0.1.4", "0.1.5-prova"))
        assertFalse(Aggiornamenti.piuNuova("0.1.4-prova", "0.1.4"))
    }

    @Test fun anteprimaPoiVersioneVera() {
        // Chi ha l'anteprima 0.9.0-anteprima2 deve vedere l'avviso della 0.9.0 vera, e non quello di un'anteprima.
        assertTrue(Aggiornamenti.piuNuova("0.9.0", "0.9.0-anteprima2"))
        assertFalse(Aggiornamenti.piuNuova("0.9.0-anteprima2", "0.9.0"))
        assertFalse(Aggiornamenti.piuNuova("0.9.0-anteprima2", "0.9.0-anteprima1"))
        assertFalse(Aggiornamenti.piuNuova("0.8.2", "0.9.0-anteprima1"))
        assertTrue(Aggiornamenti.piuNuova("0.9.0-anteprima1", "0.8.2"))
    }

    @Test fun letturaRilascioGitHub() {
        val json = """{"tag_name":"v0.2.0","name":"Fonoteca 0.2.0","body":"Novità: testi a tempo.\r\n","assets":[
            {"name":"note.txt","browser_download_url":"https://x/note.txt","size":10},
            {"name":"fonoteca-0.2.0.apk","browser_download_url":"https://github.com/u/fonoteca/releases/download/v0.2.0/fonoteca-0.2.0.apk","size":4400000}]}"""
        val r = Aggiornamenti.leggi(json)!!
        assertEquals("0.2.0", r.versione); assertEquals("Novità: testi a tempo.", r.note)
        assertTrue(r.urlApk.endsWith(".apk")); assertEquals(4_400_000, r.byte)
        assertNull(Aggiornamenti.leggi("""{"tag_name":"v1","assets":[]}"""))
    }

    // Controllo prima dell'installazione (piano del 26/11, punto 3): quattro problemi, quattro messaggi diversi.
    private val installata = Aggiornamenti.Identita("it.fonoteca", 601, setOf("b7311c66"))
    private val buono = Aggiornamenti.Identita("it.fonoteca", 602, setOf("b7311c66"))

    @Test fun apkBuonoSiInstalla() = assertNull(Aggiornamenti.problema(7_000_000, 7_000_000, buono, installata))

    @Test fun quattroProblemiQuattroMessaggi() {
        val troncato = Aggiornamenti.problema(7_000_000, 3_500_000, null, installata)!!
        val diverso = Aggiornamenti.problema(7_000_000, 7_000_000, buono.copy(pacchetto = "com.altra.app"), installata)!!
        val vecchio = Aggiornamenti.problema(7_000_000, 7_000_000, buono.copy(versione = 600), installata)!!
        val uguale = Aggiornamenti.problema(7_000_000, 7_000_000, buono.copy(versione = 601), installata)!!
        val firma = Aggiornamenti.problema(7_000_000, 7_000_000, buono.copy(firme = setOf("deadbeef")), installata)!!
        assertTrue(troncato, troncato.contains("interrotto") && troncato.contains("3,5 MB su 7,0"))
        assertTrue(diverso, diverso.contains("com.altra.app"))
        assertTrue(vecchio, vecchio.contains("non è più nuovo"))
        assertEquals(vecchio, uguale)
        assertTrue(firma, firma.contains("chiave diversa"))
        assertEquals(4, setOf(troncato, diverso, vecchio, firma).size)
        // Completo ma illeggibile (non è un APK).
        assertTrue(Aggiornamenti.problema(7_000_000, 7_000_000, null, installata)!!.contains("non è un'app valida"))
    }

    @Test fun senzaFirmeLeggibiliDecideLInstallatore() {
        assertNull(Aggiornamenti.problema(0, 7_000_000, buono.copy(firme = emptySet()), installata))
    }
}
