package it.fonoteca.player

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import it.fonoteca.dati.ImmaginiPlaylist
import it.fonoteca.sorgenti.Rete
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Copertine per Android Auto: il cruscotto non scarica immagini da internet, le legge solo da un "content://".
 * Qui si serve la copertina dal disco (cache dell'app) e, se non c'è ancora, la si scarica la prima volta.
 *
 * Sicurezza: si servono solo immagini che l'app stessa ha messo nell'albero di Android Auto (registrate in
 * [indirizzi] con un'impronta), mai un indirizzo scelto da chi chiede. Sola lettura.
 */
class ProviderCopertine : ContentProvider() {
    companion object {
        private val indirizzi = ConcurrentHashMap<String, String>()
        private val IMPRONTA = Regex("[0-9a-f]{40}")
        private const val MASSIMO_FILE = 600

        /** L'indirizzo content:// da dare al cruscotto per la copertina [url] (null se non c'è copertina). */
        fun uri(ctx: Context, url: String?): Uri? {
            if (url.isNullOrBlank()) return null
            // Le immagini delle playlist scelte a mano (file: nella memoria dell'app) si servono dal loro file.
            if (!url.startsWith("https://") && ImmaginiPlaylist.file(url, ctx.filesDir) == null) return null
            val id = impronta(url)
            indirizzi[id] = url
            return Uri.Builder().scheme("content").authority("${ctx.packageName}.copertine").appendPath("$id.jpg").build()
        }

        private fun impronta(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Copertine in sola lettura")
        val ctx = context ?: throw FileNotFoundException()
        val id = uri.lastPathSegment?.removeSuffix(".jpg")?.takeIf { IMPRONTA.matches(it) } ?: throw FileNotFoundException("$uri")
        ImmaginiPlaylist.file(indirizzi[id], ctx.filesDir)?.let { return ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        val cartella = File(ctx.cacheDir, "copertine").apply { mkdirs() }
        val file = File(cartella, "$id.jpg")
        if (file.length() == 0L) {
            val url = indirizzi[id] ?: throw FileNotFoundException("Copertina sconosciuta")
            val temp = File(cartella, "$id.parziale")
            try {
                Rete.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw FileNotFoundException("HTTP ${r.code}")
                    temp.outputStream().use { r.body.byteStream().copyTo(it) }
                }
                temp.renameTo(file)
            } catch (e: Exception) {
                temp.delete(); throw FileNotFoundException("Copertina non scaricata: ${e.message}")
            }
            pulisci(cartella)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Tiene la cache piccola: oltre [MASSIMO_FILE] copertine si tolgono le più vecchie. */
    private fun pulisci(cartella: File) {
        val tutti = cartella.listFiles()?.filter { it.name.endsWith(".jpg") } ?: return
        if (tutti.size <= MASSIMO_FILE) return
        tutti.sortedBy { it.lastModified() }.take(tutti.size - MASSIMO_FILE + 100).forEach { it.delete() }
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
