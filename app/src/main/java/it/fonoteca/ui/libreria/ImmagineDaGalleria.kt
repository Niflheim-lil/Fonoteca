package it.fonoteca.ui.libreria

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import it.fonoteca.Registro
import it.fonoteca.ui.LocalAvvisi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * "Cambia immagine" di una playlist sul telefono (compito 62): il selettore di foto di Android, che non chiede
 * permessi (l'app riceve solo la foto scelta; sui telefoni senza il selettore nuovo androidx ripiega su quello dei
 * documenti). La foto si ritaglia e si riduce fuori dal thread dell'interfaccia. Va chiamata nella pagina, non in una
 * finestra che si chiude aprendo il selettore: con la finestra se ne andrebbe anche il risultato.
 */
@Composable
fun SceltaImmagineGalleria(alRisultato: (ByteArray) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val avvisi = LocalAvvisi.current
    val ambito = rememberCoroutineScope()
    val risultato by rememberUpdatedState(alRisultato)
    val selettore = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) ambito.launch {
            val jpeg = withContext(Dispatchers.Default) {
                runCatching { ImmagineQuadrata.da(ctx, uri) }.onFailure { Registro.w("Immagine", "Immagine non letta", it) }.getOrNull()
            }
            if (jpeg != null) risultato(jpeg) else avvisi.avvisa("Non riesco a leggere questa immagine.")
        }
    }
    return remember(selettore) { { selettore.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) } }
}

/** Ritaglio quadrato centrato, dritto secondo l'EXIF delle foto, al massimo [LATO] pixel di lato, in JPEG. */
object ImmagineQuadrata {
    const val LATO = 600

    fun da(ctx: Context, uri: Uri): ByteArray? {
        val cr = ctx.contentResolver
        val misure = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Solo le misure: con inJustDecodeBounds decodeStream restituisce sempre null, conta misure.
        (cr.openInputStream(uri) ?: return null).use { BitmapFactory.decodeStream(it, null, misure) }
        val lato = minOf(misure.outWidth, misure.outHeight)
        if (lato <= 0) return null
        // Le foto della fotocamera sono enormi: si legge già ridotta (potenze di 2), restando sopra il lato finale.
        var campione = 1
        while (lato / (campione * 2) >= LATO) campione *= 2
        val immagine = cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = campione })
        } ?: return null
        val gradi = runCatching { cr.openInputStream(uri)?.use { gradiExif(ExifInterface(it)) } }.getOrNull() ?: 0
        return quadrata(immagine, gradi)
    }

    private fun gradiExif(exif: ExifInterface) = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }

    private fun quadrata(immagine: Bitmap, gradi: Int): ByteArray {
        val lato = minOf(immagine.width, immagine.height)
        val scala = minOf(1f, LATO.toFloat() / lato)
        val m = Matrix().apply { postScale(scala, scala); postRotate(gradi.toFloat()) }
        val finale = Bitmap.createBitmap(immagine, (immagine.width - lato) / 2, (immagine.height - lato) / 2, lato, lato, m, true)
        return ByteArrayOutputStream().use { finale.compress(Bitmap.CompressFormat.JPEG, 88, it); it.toByteArray() }
    }
}
