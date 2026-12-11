package it.fonoteca.pc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import it.fonoteca.Registro
import it.fonoteca.ui.LocalAvvisi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/**
 * "Cambia immagine" di una playlist sul PC (11/12, dimenticata nella fase 2): la finestra "Apri" di Windows, poi il
 * ritaglio quadrato fuori dal thread dell'interfaccia, come fa il telefono con la galleria. [scegli] apre la finestra
 * (che è modale: si chiama dal thread dell'interfaccia).
 */
@Composable
fun SceltaImmaginePc(alRisultato: (ByteArray) -> Unit, scegli: () -> File? = DialogoFileWindows::immagine): () -> Unit {
    val avvisi = LocalAvvisi.current
    val ambito = rememberCoroutineScope()
    val risultato by rememberUpdatedState(alRisultato)
    return remember(ambito, avvisi) {
        {
            val file = scegli()
            if (file != null) ambito.launch {
                val jpeg = withContext(Dispatchers.IO) {
                    runCatching { ImmagineQuadrataPc.da(file) }.onFailure { Registro.w("Immagine", "Immagine non letta", it) }.getOrNull()
                }
                if (jpeg != null) risultato(jpeg) else avvisi.avvisa("Non riesco a leggere questa immagine.")
            }
        }
    }
}

/** Ritaglio quadrato centrato, al massimo [LATO] pixel di lato, in JPEG: lo stesso del telefono (ImmagineQuadrata). */
object ImmagineQuadrataPc {
    const val LATO = 600
    private const val QUALITA = 0.88f

    /** null se il file non è un'immagine che Java sa leggere. */
    fun da(file: File): ByteArray? = ImageIO.read(file)?.let(::quadrata)

    fun quadrata(immagine: BufferedImage): ByteArray? {
        val lato = minOf(immagine.width, immagine.height)
        if (lato <= 0) return null
        val finale = minOf(lato, LATO)
        // Fondo nero sotto le parti trasparenti (PNG): il JPEG non ha trasparenza.
        val tela = BufferedImage(finale, finale, BufferedImage.TYPE_INT_RGB)
        val g = tela.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.color = Color.BLACK
            g.fillRect(0, 0, finale, finale)
            val x = (immagine.width - lato) / 2
            val y = (immagine.height - lato) / 2
            g.drawImage(immagine, 0, 0, finale, finale, x, y, x + lato, y + lato, null)
        } finally {
            g.dispose()
        }
        val scrittore = ImageIO.getImageWritersByFormatName("jpeg").next()
        return ByteArrayOutputStream().use { uscita ->
            ImageIO.createImageOutputStream(uscita).use { flusso ->
                scrittore.output = flusso
                val parametri = scrittore.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = QUALITA
                }
                scrittore.write(null, IIOImage(tela, null, null), parametri)
                scrittore.dispose()
            }
            uscita.toByteArray()
        }
    }
}
