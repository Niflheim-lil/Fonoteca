package it.fonoteca.pc.scatti

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import it.fonoteca.pc.ui.IconaBrotify
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lo strumento dell'icona (`gradlew :pc:icona`): disegna [IconaBrotify] a ogni misura e scrive `Brotify.ico`, che
 * usano il pacchetto, l'installatore e il collegamento sul desktop. Il disegno è uno solo, quello della finestra e
 * dell'area di notifica: l'icona del programma non può cambiare senza di lui.
 */
object GeneraIcona {
    /** Le misure che Windows chiede: 16 a 24 per barra e menu, 32 a 64 per l'Esplora risorse, 256 per le icone grandi. */
    val MISURE = listOf(16, 20, 24, 32, 40, 48, 64, 256)

    /** Il PNG quadrato di [lato] pixel dell'icona, con gli angoli trasparenti: la scena senza schermo la disegna a densità 1. */
    @OptIn(ExperimentalComposeUiApi::class)
    fun png(lato: Int): ByteArray {
        val scena = ImageComposeScene(lato, lato, Density(1f)) {
            Box(Modifier.fillMaxSize().paint(IconaBrotify, contentScale = ContentScale.FillBounds))
        }
        try {
            val immagine = scena.render()
            return requireNotNull(immagine.encodeToData(EncodedImageFormat.PNG)) { "PNG non riuscito a $lato px" }.use { it.bytes }
        } finally {
            scena.close()
        }
    }

    /** Il file ICO con una voce per misura, ognuna un PNG (dal formato di Windows Vista: va bene fino a 256). */
    fun ico(misure: List<Int> = MISURE): ByteArray {
        val immagini = misure.map(::png)
        val intestazione = 6 + 16 * misure.size
        val b = ByteBuffer.allocate(intestazione + immagini.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0).putShort(1).putShort(misure.size.toShort())
        var scostamento = intestazione
        misure.forEachIndexed { i, lato ->
            // 256 si scrive 0; piani di colore 1, 32 bit per pixel.
            b.put((lato and 0xFF).toByte()).put((lato and 0xFF).toByte()).put(0).put(0)
            b.putShort(1).putShort(32).putInt(immagini[i].size).putInt(scostamento)
            scostamento += immagini[i].size
        }
        immagini.forEach { b.put(it) }
        return b.array()
    }
}

/**
 * Le immagini dell'installazione guidata di Inno Setup (`WizardImageFile` e `WizardSmallImageFile` in brotify.iss),
 * disegnate dalla stessa [IconaBrotify]. BMP a 24 bit senza trasparenza, che ogni versione di Inno Setup 6 legge.
 * Più misure per ogni immagine: Inno Setup sceglie quella giusta per lo zoom di Windows (100, 150, 200, 250 %).
 */
object ImmaginiInstallatore {
    /** L'immagine grande a sinistra delle pagine di benvenuto e di fine: 164 x 314 a 100 %, sul fondo notte. */
    val GRANDI = listOf(164 to 314, 246 to 471, 328 to 628, 410 to 785)

    /** L'immagine piccola in alto a destra delle altre pagine: 55 x 55 a 100 %, sul fondo bianco della testata. */
    val PICCOLE = listOf(55, 83, 110, 138)

    private val NOTTE = Color(0xFF08071A)
    private val BIANCO = Color.White

    /** Il nome del file di una misura, come lo elenca brotify.iss (es. `installazione-grande-164.bmp`). */
    fun nomeGrande(larghezza: Int) = "installazione-grande-$larghezza.bmp"
    fun nomePiccola(lato: Int) = "installazione-piccola-$lato.bmp"

    /** Grande: l'icona al centro un po' sopra la metà, larga metà dell'immagine, sul fondo notte che continua il suo. */
    fun grande(larghezza: Int, altezza: Int): ByteArray = bmp(larghezza, altezza, NOTTE) { l, a ->
        val lato = l * 0.56f
        Pair(Offset((l - lato) / 2f, a * 0.36f - lato / 2f), lato)
    }

    /** Piccola: l'icona con un margine sottile, sul bianco della testata dell'installazione. */
    fun piccola(lato: Int): ByteArray = bmp(lato, lato, BIANCO) { l, _ ->
        val icona = l * 0.86f
        Pair(Offset((l - icona) / 2f, (l - icona) / 2f), icona)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun bmp(larghezza: Int, altezza: Int, fondo: Color, posto: (Float, Float) -> Pair<Offset, Float>): ByteArray {
        val scena = ImageComposeScene(larghezza, altezza, Density(1f)) {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(fondo)
                val (inizio, lato) = posto(size.width, size.height)
                translate(inizio.x, inizio.y) {
                    with(IconaBrotify) { draw(Size(lato, lato)) }
                }
            }
        }
        val png = try {
            val immagine = scena.render()
            requireNotNull(immagine.encodeToData(EncodedImageFormat.PNG)) { "PNG non riuscito a ${larghezza}x$altezza" }.use { it.bytes }
        } finally {
            scena.close()
        }
        // Da PNG con trasparenza a BMP a 24 bit: il fondo è già pieno, quindi niente si perde.
        val letta = ImageIO.read(ByteArrayInputStream(png))
        val rgb = BufferedImage(larghezza, altezza, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(letta, 0, 0, null); dispose() }
        return ByteArrayOutputStream().also { check(ImageIO.write(rgb, "bmp", it)) { "BMP non riuscito" } }.toByteArray()
    }
}

fun main(argomenti: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    val destinazione = File(argomenti.firstOrNull() ?: "installatore/Brotify.ico")
    val cartella = destinazione.absoluteFile.parentFile.apply { mkdirs() }
    destinazione.writeBytes(GeneraIcona.ico())
    println("Scritta ${destinazione.absolutePath} (${destinazione.length()} byte, misure ${GeneraIcona.MISURE})")
    ImmaginiInstallatore.GRANDI.forEach { (l, a) ->
        File(cartella, ImmaginiInstallatore.nomeGrande(l)).writeBytes(ImmaginiInstallatore.grande(l, a))
    }
    ImmaginiInstallatore.PICCOLE.forEach { lato ->
        File(cartella, ImmaginiInstallatore.nomePiccola(lato)).writeBytes(ImmaginiInstallatore.piccola(lato))
    }
    println("Scritte le immagini dell'installazione in ${cartella.absolutePath}")
}
