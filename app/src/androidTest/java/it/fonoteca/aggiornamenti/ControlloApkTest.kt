package it.fonoteca.aggiornamenti

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.fonoteca.FonotecaApp
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Il controllo dell'aggiornamento (piano del 26/11, punto 3) sul telefono vero: Android deve saper leggere pacchetto,
 * versione e firma di un APK scaricato. Si usa l'APK dell'app stessa, che è sul telefono, e una sua copia troncata.
 */
@RunWith(AndroidJUnit4::class)
class ControlloApkTest {
    private val app = ApplicationProvider.getApplicationContext<FonotecaApp>()
    private val proprio = File(app.applicationInfo.sourceDir)

    @Test fun androidLeggePacchettoVersioneEFirmaDiUnApk() {
        val apk = Aggiornamenti.identitaApk(app, proprio)!!
        val installata = Aggiornamenti.identitaInstallata(app)
        assertEquals(app.packageName, apk.pacchetto)
        assertEquals(installata.versione, apk.versione)
        assertTrue("firme lette", apk.firme.isNotEmpty())
        assertEquals(installata.firme, apk.firme)
        // Lo stesso APK non è un aggiornamento: non si installa.
        val r = Rilascio("x", "", "", proprio.length())
        val copia = File(app.cacheDir, "copia.apk").apply { proprio.copyTo(this, overwrite = true) }
        assertEquals("Il file scaricato non è più nuovo della versione installata: non serve installarlo.", Aggiornamenti.verifica(app, r, copia))
        assertFalse("un APK scartato si cancella", copia.exists())
    }

    @Test fun unApkTroncatoNonSiApre() {
        val troncato = File(app.cacheDir, "troncato.apk")
        proprio.inputStream().use { i -> troncato.outputStream().use { o -> val b = ByteArray(200_000); o.write(b, 0, i.read(b)) } }
        assertNull(Aggiornamenti.identitaApk(app, troncato))
        val motivo = Aggiornamenti.verifica(app, Rilascio("x", "", "", proprio.length()), troncato)!!
        assertTrue(motivo, motivo.contains("interrotto"))
    }
}
