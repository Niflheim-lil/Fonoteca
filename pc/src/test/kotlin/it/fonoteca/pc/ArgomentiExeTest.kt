package it.fonoteca.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gli argomenti di Brotify.exe (fase 4): gemelli delle proprietà della prova di fumo. */
class ArgomentiExeTest {
    @Test fun gliArgomentiDiventanoLeProprieta() {
        val a = ArgomentiExe.leggi(arrayOf("--dati=C:\\Utenti\\x\\AppData\\Roaming\\Brotify-prova\\Y2-1", "--esci-dopo=25", "--motore-grafico=SOFTWARE_FAST"))
        assertEquals(
            mapOf(
                "brotify.dati" to "C:\\Utenti\\x\\AppData\\Roaming\\Brotify-prova\\Y2-1",
                "brotify.esciDopo" to "25",
                RENDER_API to "SOFTWARE_FAST",
            ),
            a.proprieta,
        )
        assertTrue(a.sconosciuti.isEmpty())
        // La cartella con gli spazi arriva intera (Windows toglie le virgolette prima del programma).
        assertEquals("D:\\dati di prova", ArgomentiExe.leggi(arrayOf("--dati=D:\\dati di prova")).proprieta["brotify.dati"])
    }

    @Test fun senzaArgomentiNessunaProprieta() {
        val a = ArgomentiExe.leggi(emptyArray())
        assertTrue(a.proprieta.isEmpty())
        assertTrue(a.sconosciuti.isEmpty())
    }

    @Test fun vuotiESconosciutiRestanoFuori() {
        val a = ArgomentiExe.leggi(arrayOf("--dati=", "--dati", "-Dbrotify.dati=C:\\x", "--altro=1", "--esci-dopo=  "))
        assertTrue(a.proprieta.isEmpty())
        assertEquals(listOf("--dati=", "--dati", "-Dbrotify.dati=C:\\x", "--altro=1", "--esci-dopo=  "), a.sconosciuti)
        assertEquals(listOf("--dati=", "--dati", "-Dbrotify.dati=C:\\x"), a.rifiutati)
    }

    @Test fun seSiRipeteVinceLUltimo() {
        assertEquals("40", ArgomentiExe.leggi(arrayOf("--esci-dopo=20", "--esci-dopo=40")).proprieta["brotify.esciDopo"])
    }

    /** --dati= porta la cartella di prova anche a Brotify installato (le prove non toccano mai %APPDATA%\Brotify). */
    @Test fun datiVinceSullInstallato() {
        val dati = ArgomentiExe.leggi(arrayOf("--dati=D:\\prova")).proprieta["brotify.dati"]
        assertEquals(java.io.File("D:\\prova"), cartellaDati(dati, "C:\\Utenti\\x\\AppData\\Roaming", installato = true))
    }
}
