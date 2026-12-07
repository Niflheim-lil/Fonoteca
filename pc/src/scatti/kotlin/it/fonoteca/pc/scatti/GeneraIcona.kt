package it.fonoteca.pc.scatti

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Density
import it.fonoteca.pc.ui.IconaBrotify
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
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

fun main(argomenti: Array<String>) {
    System.setProperty("java.awt.headless", "true")
    val destinazione = File(argomenti.firstOrNull() ?: "installatore/Brotify.ico")
    destinazione.absoluteFile.parentFile.mkdirs()
    destinazione.writeBytes(GeneraIcona.ico())
    println("Scritta ${destinazione.absolutePath} (${destinazione.length()} byte, misure ${GeneraIcona.MISURE})")
}
