package it.fonoteca.pc

import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.ptr.PointerByReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume
import org.junit.Test
import java.io.File

/** L'AppUserModelID di Brotify: lo stesso nel programma e nei collegamenti dell'installatore. */
class IdentitaWindowsTest {
    @Test fun ilCollegamentoDellInstallatoreHaLaStessaIdentita() {
        val iss = File("installatore/brotify.iss").readText()
        val trovati = Regex("""AppUserModelID:\s*"([^"]*)"""").findAll(iss).map { it.groupValues[1] }.toList()
        assertEquals("menu Start e desktop", listOf(ID_APP_WINDOWS, ID_APP_WINDOWS), trovati)
        assertEquals("una parola, senza spazi né versione", "Brotify", ID_APP_WINDOWS)
    }

    @Test fun suWindowsIlProcessoPrendeLIdentitaDiBrotify() {
        Assume.assumeTrue(System.getProperty("os.name").orEmpty().startsWith("Windows"))
        assertNull(impostaIdentitaWindows())
        val id = PointerByReference()
        assertEquals(0, Shell32.INSTANCE.GetCurrentProcessExplicitAppUserModelID(id).toInt())
        try {
            assertEquals(ID_APP_WINDOWS, id.value.getWideString(0))
        } finally {
            Ole32.INSTANCE.CoTaskMemFree(id.value)
        }
    }
}
