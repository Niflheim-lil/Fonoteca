package it.fonoteca.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import it.fonoteca.MainActivity
import it.fonoteca.R
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Il cuore della riproduzione: gira in un servizio in primo piano, così la musica continua a schermo spento.
 * Notifica, schermata di blocco, tasti delle cuffie e del Bluetooth arrivano da Media3 tramite la sessione.
 * Più avanti la stessa sessione servirà ad Android Auto (compito 22).
 */
class ServizioFonoteca : MediaLibraryService() {
    private var sessione: MediaLibrarySession? = null
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Brani già riprovati una volta dopo un errore (si svuota a ogni nuova coda). */
    private val riprovati = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        Rete.inizializza()
        // Ogni indirizzo fonoteca:// viene risolto nell'URL vero al momento di caricarlo.
        // DefaultDataSource: rete (OkHttp) per lo streaming, file locali per i brani archiviati.
        val dati = ResolvingDataSource.Factory(
            androidx.media3.datasource.DefaultDataSource.Factory(this, OkHttpDataSource.Factory(Rete.client).setUserAgent(Rete.USER_AGENT_BROWSER)),
            Risolutore,
        )
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dati))
            // Focus audio: pausa con le chiamate e le altre app; abbassa il volume con le notifiche.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            // Cuffie staccate o Bluetooth che si spegne: pausa.
            .setHandleAudioBecomingNoisy(true)
            // Rete e processore restano svegli mentre suona a schermo spento.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(object : Player.Listener {
            // Appena cambia brano si prepara già l'indirizzo del successivo: passaggio senza pause.
            override fun onMediaItemTransition(voce: MediaItem?, motivo: Int) {
                if (motivo == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) riprovati.clear()
                chiudiAscolto(completato = motivo == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
                apriAscolto(voce)
                preparaSuccessivo(player)
                radioSeServe(player)
            }
            override fun onPlayerError(errore: androidx.media3.common.PlaybackException) {
                val voce = player.currentMediaItem ?: return
                voce.localConfiguration?.uri?.let(Risolutore::dimentica)
                // Primo errore su questo brano (es. 403 di YouTube su un indirizzo): si chiede un indirizzo nuovo e si
                // riprova dallo stesso punto. Al secondo errore si passa al successivo invece di fermarsi.
                if (riprovati.add(voce.mediaId)) {
                    android.util.Log.w("Servizio", "Errore su ${voce.mediaId}, riprovo con un indirizzo nuovo", errore)
                    player.seekTo(player.currentMediaItemIndex, player.currentPosition); player.prepare(); player.play()
                } else if (player.hasNextMediaItem()) {
                    android.util.Log.w("Servizio", "Errore ripetuto su ${voce.mediaId}, passo al successivo")
                    player.seekToNextMediaItem(); player.prepare(); player.play()
                }
            }
        })
        val apriApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        sessione = MediaLibrarySession.Builder(this, player, object : MediaLibrarySession.Callback {})
            .setSessionActivity(apriApp)
            .build()
        // Ogni 2 secondi, mentre suona, si annota fin dove è arrivato l'ascolto (serve alla cronologia).
        ambito.launch(Dispatchers.Main) {
            while (true) {
                kotlinx.coroutines.delay(2000)
                ascolto?.let { a -> if (player.currentMediaItem?.mediaId == a.voce.mediaId) a.massimoMs = maxOf(a.massimoMs, player.currentPosition) }
            }
        }
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notifica) })
    }

    // ---------------------------------------------------------------- Cronologia degli ascolti (compito 8b)

    private data class AscoltoInCorso(val voce: MediaItem, val inizio: Long, var massimoMs: Long = 0)
    private var ascolto: AscoltoInCorso? = null

    private fun apriAscolto(voce: MediaItem?) { ascolto = voce?.let { AscoltoInCorso(it, System.currentTimeMillis()) } }

    /** Registra l'ascolto appena finito. Saltato = lasciato prima di 30 s e prima di metà brano. Sotto i 5 s non conta. */
    private fun chiudiAscolto(completato: Boolean) {
        val a = ascolto ?: return
        ascolto = null
        val secondi = (a.massimoMs / 1000).toInt()
        if (secondi < 5) return
        val brano = Riproducibile.brano(a.voce) ?: return
        val durata = brano.durataSecondi ?: 0
        val saltato = !completato && secondi < 30 && (durata == 0 || secondi < durata / 2)
        val app = application as it.fonoteca.FonotecaApp
        app.ambito.launch(Dispatchers.IO) {
            runCatching {
                app.db.brani().inserisciSeMancano(listOf(brano.entita()))
                app.db.ascolti().registra(it.fonoteca.dati.Ascolto(chiaveBrano = brano.chiave(), inizio = a.inizio, secondi = secondi, saltato = saltato))
            }.onFailure { android.util.Log.w("Servizio", "Ascolto non registrato", it) }
        }
    }

    /** Semi già usati per la radio, per non chiedere due volte la stessa. */
    private val semiRadio = mutableSetOf<String>()

    /**
     * Radio a fine coda: arrivati al penultimo brano (senza "ripeti"), si aggiungono brani simili all'ultimo brano
     * di YouTube Music in coda, senza doppioni. La musica non si ferma.
     */
    private fun radioSeServe(player: Player) {
        if (player.repeatMode != Player.REPEAT_MODE_OFF || player.mediaItemCount == 0) return
        if (player.currentMediaItemIndex < player.mediaItemCount - 2) return
        val seme = (player.mediaItemCount - 1 downTo 0).map { player.getMediaItemAt(it) }.firstOrNull { it.mediaId.startsWith("yt:") } ?: return
        val videoId = seme.mediaId.removePrefix("yt:")
        if (!semiRadio.add(videoId)) return
        val presenti = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
        ambito.launch {
            val nuovi = runCatching { it.fonoteca.sorgenti.YouTubeMusic().radio(videoId) }.getOrDefault(emptyList())
                .map(Riproducibile::voce).filter { it.mediaId !in presenti }.take(25)
            if (nuovi.isNotEmpty()) kotlinx.coroutines.withContext(Dispatchers.Main) { player.addMediaItems(nuovi) }
            android.util.Log.d("Servizio", "Radio da $videoId: ${nuovi.size} brani aggiunti")
        }
    }

    private fun preparaSuccessivo(player: Player) {
        val i = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: return
        val uri = player.getMediaItemAt(i).localConfiguration?.uri ?: return
        ambito.launch { runCatching { Risolutore.indirizzo(uri) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = sessione

    /** Se l'utente chiude l'app dalle recenti mentre è in pausa, il servizio si ferma; se suona, continua. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = sessione?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        chiudiAscolto(completato = false)
        sessione?.run { player.release(); release() }
        sessione = null
        ambito.cancel()
        super.onDestroy()
    }
}
