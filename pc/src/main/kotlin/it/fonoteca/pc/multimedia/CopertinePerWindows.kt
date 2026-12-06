package it.fonoteca.pc.multimedia

import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.security.MessageDigest

/**
 * Le copertine per il riquadro del volume di Windows, che le legge solo da file: la stessa immagine delle schermate,
 * presa dalle copertine di Coil (quasi sempre già in cache: nessuna richiesta in più), rimpicciolita e scritta in PNG
 * nella [cartella]. Restano solo le ultime [tenute]: Windows può leggere ancora quella di prima mentre arriva la nuova.
 */
class CopertinePerWindows(
    private val cartella: File,
    private val png: suspend (String) -> ByteArray? = ::pngDaCoil,
    private val tenute: Int = 4,
) {
    /** Il file della copertina [indirizzo], o null se l'immagine non si carica. */
    suspend fun file(indirizzo: String): File? {
        val f = File(cartella, nomeFile(indirizzo))
        if (f.isFile) return f.also { it.setLastModified(System.currentTimeMillis()) }
        val dati = png(indirizzo) ?: return null
        return withContext(Dispatchers.IO) {
            cartella.mkdirs()
            val parziale = File(cartella, f.name + ".parziale")
            parziale.writeBytes(dati)
            if (!parziale.renameTo(f)) { parziale.delete(); return@withContext null }
            cartella.listFiles { x -> x.name.endsWith(".png") }.orEmpty().sortedByDescending { it.lastModified() }.drop(tenute).forEach { it.delete() }
            f
        }
    }

    companion object {
        /** Lato in pixel: il riquadro del volume mostra la copertina piccola. */
        const val LATO = 300

        fun nomeFile(indirizzo: String): String =
            MessageDigest.getInstance("SHA-1").digest(indirizzo.toByteArray()).joinToString("") { "%02x".format(it) } + ".png"

        private suspend fun pngDaCoil(indirizzo: String): ByteArray? {
            val contesto = PlatformContext.INSTANCE
            val r = SingletonImageLoader.get(contesto).execute(ImageRequest.Builder(contesto).data(indirizzo).size(LATO).build())
            val immagine = (r as? SuccessResult)?.image ?: return null
            return withContext(Dispatchers.Default) { Image.makeFromBitmap(immagine.toBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes }
        }
    }
}
