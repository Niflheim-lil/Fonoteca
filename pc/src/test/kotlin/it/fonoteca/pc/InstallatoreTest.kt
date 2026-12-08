package it.fonoteca.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Il disinstallatore di Inno Setup (pc/installatore/brotify.iss) toglie tutta la cache di %LOCALAPPDATA%\Brotify e
 * niente dei dati. Nella prova in Windows Sandbox (Y7) restavano le copertine per i controlli di Windows.
 */
class InstallatoreTest {
    private val iss = File("installatore/brotify.iss").readText()

    /** Le cartelle che [UninstallDelete] toglie da {localappdata}\Brotify. */
    private val tolte = run {
        val sezione = iss.substringAfter("[UninstallDelete]").substringBefore("\n[")
        Regex("""Type:\s*filesandordirs;\s*Name:\s*"\{localappdata}\\Brotify\\([^"]+)"""").findAll(sezione).map { it.groupValues[1] }.toSet()
    }

    @Test fun ilDisinstallatoreToglieTutteLeCartelleDellaCache() {
        val cache = File("C:/Users/prova/AppData/Local/Brotify")
        val vera = File("C:/Users/prova/AppData/Roaming/Brotify")
        val prova = File("C:/prova-dati/giro1")
        val copertine = listOf(vera, prova).flatMap { listOf(cartellaCopertine(it, cache), cartellaCopertineWindows(it, cache)) }.map { it.name }
        assertEquals(listOf("copertine", "copertine-windows", "copertine-prova", "copertine-prova-windows"), copertine)
        // FFmpeg (Ffmpeg.kt), DLL dei controlli (DllSmtc.kt), accesso e SWT (accesso), installatori scaricati (AggiornatorePc.kt).
        val attese = copertine + listOf("ffmpeg", "nativo", "accesso", "swt", "aggiornamenti")
        assertEquals(attese.toSet(), tolte)
    }

    @Test fun iDatiNonSiToccanoMai() {
        assertFalse("%APPDATA%\\Brotify", iss.contains("{userappdata}", ignoreCase = true) || iss.contains("{appdata}", ignoreCase = true))
    }
}
