package it.fonoteca.pc.suono

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Fase 4: dopo un aggiornamento le cartelle di FFmpeg delle versioni di prima si tolgono (70 MB l'una). */
class FfmpegVersioniTest {
    @get:Rule val cartelle = TemporaryFolder()

    @Test fun restaSoloLaVersioneAttuale() {
        val ffmpeg = cartelle.newFolder("Brotify", "ffmpeg")
        val vecchia = File(ffmpeg, "ffmpeg-8.0.0-1.5.13-windows-x86_64").apply { mkdirs(); File(this, "ffmpeg.exe").writeText("x") }
        val attuale = File(ffmpeg, "ffmpeg-8.1.2-1.5.14-windows-x86_64").apply { mkdirs(); File(this, "ffmpeg.exe").writeText("y") }
        val file = File(ffmpeg, "un-file.txt").apply { writeText("resta") }

        assertEquals(listOf(vecchia.name), togliVersioniVecchie(attuale))
        assertFalse(vecchia.exists())
        assertTrue(File(attuale, "ffmpeg.exe").isFile)
        assertTrue(file.isFile)
    }

    /** installDist e Brotify.exe (jar con l'impronta nel nome) usano la stessa cartella. */
    @Test fun stessaCartellaPerInstallDistEPacchetto() {
        assertEquals("ffmpeg-8.1.2-1.5.14-windows-x86_64", versioneDelJar("ffmpeg-8.1.2-1.5.14-windows-x86_64.jar"))
        assertEquals("ffmpeg-8.1.2-1.5.14-windows-x86_64", versioneDelJar("ffmpeg-8.1.2-1.5.14-windows-x86_64-8a812cc534b4a44602ae0b27e28864.jar"))
        assertEquals("ffmpeg-9.0", versioneDelJar("ffmpeg-9.0.jar"))
    }

    @Test fun primoAvvioSenzaCartelle() {
        assertTrue(togliVersioniVecchie(File(cartelle.root, "Brotify/ffmpeg/ffmpeg-8.1.2-1.5.14-windows-x86_64")).isEmpty())
    }
}
