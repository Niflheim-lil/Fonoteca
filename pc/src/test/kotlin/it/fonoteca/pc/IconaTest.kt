package it.fonoteca.pc

import it.fonoteca.pc.scatti.GeneraIcona
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Y3: l'icona del pacchetto (pc/installatore/Brotify.ico) ha tutte le misure e le licenze di terzi stanno nel pacchetto. */
class IconaTest {
    private val misureAttese = listOf(16, 20, 24, 32, 40, 48, 64, 256)

    /** Legge l'intestazione dell'ICO e restituisce (lato dichiarato, PNG) di ogni voce. */
    private fun voci(ico: ByteArray): List<Pair<Int, ByteArray>> {
        val b = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("riservato", 0, b.getShort(0).toInt())
        assertEquals("tipo icona", 1, b.getShort(2).toInt())
        return (0 until b.getShort(4).toInt()).map { i ->
            val voce = 6 + 16 * i
            val lato = (b.get(voce).toInt() and 0xFF).let { if (it == 0) 256 else it }
            assertEquals("larghezza e altezza uguali", lato, (b.get(voce + 1).toInt() and 0xFF).let { if (it == 0) 256 else it })
            assertEquals("32 bit per pixel", 32, b.getShort(voce + 6).toInt())
            val dimensione = b.getInt(voce + 8)
            val inizio = b.getInt(voce + 12)
            lato to ico.copyOfRange(inizio, inizio + dimensione)
        }
    }

    private fun controlla(ico: ByteArray) {
        val v = voci(ico)
        assertEquals(misureAttese, v.map { it.first })
        v.forEach { (lato, png) ->
            val immagine = ImageIO.read(ByteArrayInputStream(png))
            assertEquals("PNG di $lato px", lato, immagine.width)
            assertEquals(lato, immagine.height)
            assertTrue("angolo non opaco a $lato px", immagine.getRGB(0, 0) ushr 24 < 255)
            assertTrue("centro opaco a $lato px", immagine.getRGB(lato / 2, lato / 2) ushr 24 == 255)
        }
    }

    @Test fun ilFileDelRepositoryHaTutteLeMisure() {
        val file = File("installatore/Brotify.ico")
        assertTrue("manca ${file.absolutePath}: si crea con gradlew :pc:icona", file.isFile)
        controlla(file.readBytes())
    }

    @Test fun ilGeneratoreScriveLeStesseMisure() = controlla(GeneraIcona.ico())

    @Test fun leLicenzeDiTerziSonoNelPacchetto() {
        val cartella = File("licenze")
        listOf("TERZE-PARTI.txt", "LGPL-3.0.txt", "GPL-3.0.txt", "MPL-2.0.txt", "EPL-2.0.txt", "Apache-2.0.txt", "MIT.txt", "BSD-3-Clausole.txt").forEach {
            assertTrue("manca licenze/$it", File(cartella, it).length() > 500)
        }
        // SWT della finestra di accesso (X3), con la WebView2Loader.dll di Microsoft che porta dentro.
        assertTrue("Eclipse Public License - v 2.0" in File(cartella, "EPL-2.0.txt").readText())
        assertTrue("SWT" in File(cartella, "TERZE-PARTI.txt").readText() && "EPL-2.0.txt" in File(cartella, "TERZE-PARTI.txt").readText())
        assertTrue("Copyright (C) Microsoft Corporation" in File(cartella, "BSD-3-Clausole.txt").readText())
        assertTrue("GNU LESSER GENERAL PUBLIC LICENSE" in File(cartella, "LGPL-3.0.txt").readText())
        assertTrue("GNU GENERAL PUBLIC LICENSE" in File(cartella, "GPL-3.0.txt").readText())
        assertTrue("Apache License" in File(cartella, "Apache-2.0.txt").readText())
        assertTrue("MIT License" in File(cartella, "MIT.txt").readText())
        assertTrue("Mozilla Public License Version 2.0" in File(cartella, "MPL-2.0.txt").readText())
        assertTrue("Redistributions in binary form" in File(cartella, "BSD-3-Clausole.txt").readText())
        val elenco = File(cartella, "TERZE-PARTI.txt").readText()
        listOf("Rhino", "protobuf-javalite", "jsoup", "nanojson", "jsr305", "libwinpthread-1.dll", "Reorderable", "JSpecify", "Bouncy Castle")
            .forEach { assertTrue("$it manca in TERZE-PARTI.txt", it in elenco) }
        // Le righe di copyright lette dal sorgente di ogni libreria (nanojson: le intestazioni dei file della copia di
        // TeamNewPipe, perché il suo POM e il suo jar non ne hanno).
        listOf("Copyright 2011 The nanojson Authors", "Copyright (c) 2023 Selemba", "Copyright (c) 2000-2026 the FFmpeg developers")
            .forEach { assertTrue("manca \"$it\" in TERZE-PARTI.txt", it in elenco) }
        assertTrue("(C) 2010 Lockless Inc." in File(cartella, "BSD-3-Clausole.txt").readText())
        // Le librerie compilate dentro FFmpeg: un file di licenza ciascuna, citato nell'elenco, e nessuna parte GPL (x264, x265).
        listOf("lame", "speex", "opus", "opencore-amr", "vo-amrwbenc", "openssl", "openh264", "libvpx", "freetype", "harfbuzz",
            "libxml2", "srt", "libwebp", "libaom", "svt-av1", "zimg", "zlib", "mfx_dispatch", "nv-codec-headers").forEach {
            assertTrue("manca licenze/ffmpeg/$it.txt", File(cartella, "ffmpeg/$it.txt").length() > 500)
            assertTrue("ffmpeg/$it.txt manca in TERZE-PARTI.txt", "ffmpeg/$it.txt" in elenco)
        }
        assertTrue("x264" !in elenco.replace("senza x264 e x265", ""))
        // Le librerie compilate dentro FFmpeg: un file di licenza ciascuna, citato nell'elenco, e nessuna parte GPL (x264, x265).
        val dentroFfmpeg = listOf("lame", "speex", "opus", "opencore-amr", "vo-amrwbenc", "openssl", "openh264", "libvpx", "freetype",
            "harfbuzz", "libxml2", "srt", "libwebp", "libaom", "svt-av1", "zimg", "zlib", "mfx_dispatch", "nv-codec-headers")
        dentroFfmpeg.forEach {
            assertTrue("manca licenze/ffmpeg/$it.txt", File(cartella, "ffmpeg/$it.txt").length() > 500)
            assertTrue("ffmpeg/$it.txt manca in TERZE-PARTI.txt", "ffmpeg/$it.txt" in elenco)
        }
        assertTrue("x264" !in elenco.replace("senza x264 e x265", ""))
        assertTrue("Copyright (c) 2011 mingw-w64 project" in File(cartella, "MIT.txt").readText())
        assertTrue("The Legion of the Bouncy Castle Inc." in File(cartella, "MIT.txt").readText())
    }

    /** Le Informazioni leggono l'elenco dal jar del PC: se processResources non portasse più la cartella licenze la voce sparirebbe in silenzio. */
    @Test fun leLicenzeDiTerziSonoNelJarDelPc() {
        listOf("TERZE-PARTI.txt", "MPL-2.0.txt", "EPL-2.0.txt", "BSD-3-Clausole.txt").forEach {
            val flusso = IconaTest::class.java.getResourceAsStream("/licenze/$it")
            assertTrue("manca /licenze/$it nel classpath", flusso != null)
            flusso?.close()
        }
    }
}
