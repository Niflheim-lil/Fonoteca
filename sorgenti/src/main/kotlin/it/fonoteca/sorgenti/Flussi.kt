package it.fonoteca.sorgenti

import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo

/** Trova l'URL audio da suonare. Gli URL scadono dopo qualche ora: si chiedono al momento di suonare. */
object Flussi {

    fun youtube(videoId: String): FlussoAudio {
        Rete.inizializza()
        val info = try {
            StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        } catch (e: Exception) {
            throw SorgenteException("Non riesco ad aprire il brano su YouTube", e, eDefinitivo(e))
        } catch (e: LinkageError) {
            throw incompatibile(e)
        }
        val scelto = migliore(info.audioStreams) ?: throw SorgenteException("Nessun flusso audio per $videoId")
        return FlussoAudio(
            url = scelto.content,
            formato = scelto.format?.name ?: "sconosciuto",
            bitrateKbps = scelto.averageBitrate.takeIf { it > 0 },
            loudnessDb = runCatching { volumeYouTube(videoId) }.getOrNull(),
            progressivo = scelto.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP,
        )
    }

    /**
     * Una funzione di Java che manca su questa versione di Android (NoSuchMethodError, NoClassDefFoundError): senza
     * questa rete l'errore chiudeva l'app al primo brano. Così il brano non si apre ma l'app resta aperta.
     */
    private fun incompatibile(e: LinkageError) =
        SorgenteException("Questa versione di Android non ha una funzione che serve ad aprire il brano: aggiorna l'app", e, definitivo = false)

    /** Con [preferisciHls] si sceglie il flusso HLS (il player lo apre come HLS); altrimenti il progressivo, se c'è. */
    fun soundcloud(urlBrano: String, preferisciHls: Boolean = false): FlussoAudio {
        Rete.inizializza()
        val info = try {
            StreamInfo.getInfo(ServiceList.SoundCloud, urlBrano)
        } catch (e: Exception) {
            throw SorgenteException("Non riesco ad aprire il brano su SoundCloud", e, eDefinitivo(e))
        } catch (e: LinkageError) {
            throw incompatibile(e)
        }
        val hls = info.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.HLS }.maxByOrNull { it.averageBitrate }
        val scelto = (if (preferisciHls) hls else null) ?: migliore(info.audioStreams)
            ?: throw SorgenteException("Nessun flusso audio per $urlBrano")
        return FlussoAudio(
            scelto.content, scelto.format?.name ?: "sconosciuto",
            scelto.averageBitrate.takeIf { it > 0 }, null,
            scelto.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP,
        )
    }

    /** Titolo, artista, durata e copertina di un brano incollato come link (YouTube o SoundCloud). */
    fun branoDaLink(c: Collegamento): Brano? {
        Rete.inizializza()
        val (servizio, url, fonte) = when (c) {
            is Collegamento.BranoYouTube -> Triple(ServiceList.YouTube, "https://www.youtube.com/watch?v=${c.videoId}", Fonte.YOUTUBE_MUSIC)
            is Collegamento.SoundCloud -> if (c.set) return null else Triple(ServiceList.SoundCloud, c.url, Fonte.SOUNDCLOUD)
            else -> return null
        }
        val info = runCatching { StreamInfo.getInfo(servizio, url) }.getOrElse { throw SorgenteException("Non riesco ad aprire il link", it) }
        return Brano(
            fonte, if (c is Collegamento.BranoYouTube) c.videoId else info.url, info.name,
            listOfNotNull(info.uploaderName?.removeSuffix(" - Topic")), null,
            info.duration.toInt().takeIf { it > 0 }, info.thumbnails.maxByOrNull { it.height }?.url,
        )
    }

    /** Preferenza: progressivo (si scarica e si salta avanti facilmente), poi bitrate più alto. */
    internal fun migliore(flussi: List<AudioStream>): AudioStream? =
        flussi.filter { it.isUrl }.maxWithOrNull(
            compareBy<AudioStream> { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                .thenBy { it.averageBitrate }
        )

    /** Volume percepito dal client iOS di YouTube (dato pubblico della risposta "player"). */
    fun volumeYouTube(videoId: String): Double? {
        val corpo = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "IOS"); put("clientVersion", "20.10.4"); put("hl", "it"); put("gl", "IT")
                }
            }
            put("videoId", videoId)
        }
        val richiesta = Request.Builder()
            .url("https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false")
            .post(corpo.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)")
            .build()
        Rete.client.newCall(richiesta).execute().use { r ->
            if (!r.isSuccessful) return null
            val d = Json.parseToJsonElement(r.body.string()).jsonObject
            return d.percorso("playerConfig", "audioConfig", "perceptualLoudnessDb")?.jsonPrimitive?.doubleOrNull
        }
    }
}
