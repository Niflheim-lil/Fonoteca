package it.fonoteca.player

import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Flussi
import it.fonoteca.sorgenti.Fonte
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Brano → voce del player. L'indirizzo è "fonoteca://yt/<videoId>" o "fonoteca://sc/<url codificato>":
 * quello vero si chiede a YouTube o SoundCloud solo quando il brano deve suonare (gli URL scadono dopo qualche ora).
 */
object Riproducibile {
    const val SCHEMA = "fonoteca"

    fun chiave(b: Brano) = if (b.fonte == Fonte.SOUNDCLOUD) "sc:${b.id}" else "yt:${b.id}"

    /** Da dove viene una voce della coda: messa "in coda" a mano o aggiunta dalla radio (null = scelta dall'utente). */
    enum class Origine { A_MANO, RADIO }

    fun origine(m: MediaItem): Origine? = m.mediaMetadata.extras?.getString("origine")?.let { o -> Origine.entries.find { it.name == o } }

    fun voce(b: Brano, origine: Origine? = null): MediaItem {
        val uri = if (b.fonte == Fonte.SOUNDCLOUD) "$SCHEMA://sc/${Uri.encode(b.id)}" else "$SCHEMA://yt/${b.id}"
        val extra = Bundle().apply {
            origine?.let { putString("origine", it.name) }
            putString("fonte", b.fonte.name); putString("id", b.id)
            putStringArrayList("idArtisti", ArrayList(b.idArtisti)); b.albumId?.let { putString("albumId", it) }
            b.durataSecondi?.let { putInt("durata", it) }
        }
        return MediaItem.Builder()
            .setMediaId(chiave(b))
            .setUri(uri)
            // SoundCloud trasmette in HLS: va detto al player prima, perché l'indirizzo fonoteca:// non lo rivela.
            .apply { if (b.fonte == Fonte.SOUNDCLOUD) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(b.titolo)
                    .setArtist(b.artisti.joinToString(", "))
                    .setAlbumTitle(b.album)
                    .setArtworkUri(b.copertina?.toUri())
                    .setIsPlayable(true).setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setExtras(extra)
                    .build(),
            )
            .build()
    }

    /** Ricostruisce il brano da una voce del player (per la coda salvata e la cronologia). */
    fun brano(m: MediaItem): Brano? {
        val e = m.mediaMetadata.extras ?: return null
        return Brano(
            fonte = runCatching { Fonte.valueOf(e.getString("fonte") ?: return null) }.getOrNull() ?: return null,
            id = e.getString("id") ?: return null,
            titolo = m.mediaMetadata.title?.toString().orEmpty(),
            artisti = m.mediaMetadata.artist?.toString()?.split(", ")?.filter { it.isNotBlank() }.orEmpty(),
            album = m.mediaMetadata.albumTitle?.toString(),
            durataSecondi = e.getInt("durata").takeIf { it > 0 },
            copertina = m.mediaMetadata.artworkUri?.toString(),
            idArtisti = e.getStringArrayList("idArtisti").orEmpty(),
            albumId = e.getString("albumId"),
        )
    }
}

/** Trova l'indirizzo audio vero e lo ricorda per 4 ore (gli URL di YouTube durano circa 6 ore). */
object Risolutore : ResolvingDataSource.Resolver {
    /** Se un brano è archiviato, il suo file locale: suona senza rete (impostato da FonotecaApp). */
    @Volatile var fileArchiviato: ((String) -> String?)? = null
    /** [chiaveCache]: la chiave dei suoi byte nella cache dei flussi ([DatiFlussi]); null = il suo URL. */
    private data class Risolto(val url: String, val scade: Long, val loudnessDb: Double?, val chiaveCache: String? = null)
    private val cache = ConcurrentHashMap<String, Risolto>()
    private const val DURATA_MS = 4 * 60 * 60 * 1000L

    /** Volume percepito dell'ultimo brano risolto (per il volume uniforme, compito 16). */
    fun loudness(chiave: String): Double? = cache[chiave]?.loudnessDb

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        if (uri.scheme != Riproducibile.SCHEMA) return dataSpec
        val r = risolto(uri)
        return dataSpec.buildUpon().setUri(r.url.toUri()).setKey(r.chiaveCache).build()
    }

    /** Chiamato anche in anticipo per il brano successivo, così il passaggio è senza pause. */
    fun indirizzo(uri: Uri): String = risolto(uri).url

    private fun risolto(uri: Uri): Risolto {
        val chiave = "${uri.host}:${uri.lastPathSegment}"
        fileArchiviato?.invoke(chiave)?.let { return Risolto(Uri.fromFile(java.io.File(it)).toString(), 0, null) }
        cache[chiave]?.takeIf { it.scade > System.currentTimeMillis() }?.let { return it }
        // Lo stesso brano chiesto due volte insieme (indirizzo del successivo e precarica, P4b): una richiesta sola.
        synchronized(lucchetti.getOrPut(chiave) { Any() }) {
            cache[chiave]?.takeIf { it.scade > System.currentTimeMillis() }?.let { return it }
            return risolvi(uri, chiave)
        }
    }
    /** Un lucchetto per brano (pochi byte ciascuno, solo per i brani aperti in questa sessione). */
    private val lucchetti = ConcurrentHashMap<String, Any>()

    private fun risolvi(uri: Uri, chiave: String): Risolto {
        val flusso = try {
            when (uri.host) {
                "yt" -> Flussi.youtube(uri.lastPathSegment ?: throw IOException("Brano senza id"))
                "sc" -> Flussi.soundcloud(uri.lastPathSegment ?: throw IOException("Brano senza indirizzo"), preferisciHls = true)
                else -> throw IOException("Fonte sconosciuta: ${uri.host}")
            }
        } catch (e: Exception) {
            Log.w("Risolutore", "Non risolto $uri", e)
            throw IOException("Brano non disponibile", e)
        }
        Log.d("Risolutore", "$chiave → client ${Regex("[?&]c=([A-Z_]+)").find(flusso.url)?.groupValues?.get(1)} ${flusso.formato}")
        return Risolto(flusso.url, System.currentTimeMillis() + DURATA_MS, flusso.loudnessDb, chiaveCache(chiave, flusso.url, flusso.progressivo))
            .also { cache[chiave] = it }
    }

    /**
     * La chiave dei byte di un brano di YouTube nella cache dei flussi: brano, formato (itag) e lunghezza del file (clen),
     * che restano uguali quando l'URL cambia (scade, o dopo un errore si chiede un indirizzo nuovo). Con un formato o un
     * file diverso la chiave cambia, così nella cache non si mescolano mai i byte di due file. Null (la chiave è l'URL)
     * per SoundCloud, che trasmette in HLS a pezzi con indirizzi propri, e se l'URL non dice formato e lunghezza.
     */
    internal fun chiaveCache(chiave: String, url: String, progressivo: Boolean): String? {
        if (!chiave.startsWith("yt:") || !progressivo) return null
        fun parametro(nome: String) = Regex("[?&]$nome=([0-9]+)(&|$)").find(url)?.groupValues?.get(1)
        val itag = parametro("itag") ?: return null
        val clen = parametro("clen") ?: return null
        return "$chiave:$itag:$clen"
    }

    fun dimentica(uri: Uri) { cache.remove("${uri.host}:${uri.lastPathSegment}") }
}
