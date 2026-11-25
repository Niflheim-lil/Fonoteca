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

    @Test fun letturaRilascioGitHub() {
        val json = """{"tag_name":"v0.2.0","name":"Fonoteca 0.2.0","body":"Novità: testi a tempo.\r\n","assets":[
            {"name":"note.txt","browser_download_url":"https://x/note.txt","size":10},
            {"name":"fonoteca-0.2.0.apk","browser_download_url":"https://github.com/u/fonoteca/releases/download/v0.2.0/fonoteca-0.2.0.apk","size":4400000}]}"""
        val r = Aggiornamenti.leggi(json)!!
        assertEquals("0.2.0", r.versione); assertEquals("Novità: testi a tempo.", r.note)
        assertTrue(r.urlApk.endsWith(".apk")); assertEquals(4_400_000, r.byte)
        assertNull(Aggiornamenti.leggi("""{"tag_name":"v1","assets":[]}"""))
    }
}
