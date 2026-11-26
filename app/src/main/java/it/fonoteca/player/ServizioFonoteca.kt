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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Il cuore della riproduzione: gira in un servizio in primo piano, così la musica continua a schermo spento.
 * Notifica, schermata di blocco, tasti delle cuffie e del Bluetooth arrivano da Media3 tramite la sessione.
 * La stessa sessione serve ad Android Auto (compito 22, [AlberoAuto]).
 */
class ServizioFonoteca : MediaLibraryService() {
    private var sessione: MediaLibrarySession? = null
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Brani già riprovati una volta dopo un errore (si svuota a ogni nuova coda). */
    private val riprovati = mutableSetOf<String>()
    /** Equalizzatore, volume uniforme, compressione, dissolvenze (compiti 15-17). */
    private val processore = it.fonoteca.player.audio.ProcessoreFonoteca()
    @Volatile private var audio = it.fonoteca.dati.ImpostazioniAudio()
    private lateinit var fabbricaDati: ResolvingDataSource.Factory
    /** Crossfade (compito 17): suona gli ultimi secondi del brano che esce mentre il player principale è già sul successivo. */
    private var coda: ExoPlayer? = null
    private var codaInizio = 0L
    private var codaPronta = false
    /** Brani saltati di fila perché non si aprono: al terzo ci si ferma. */
    private var braniSaltatiDiFila = 0

    override fun onCreate() {
        super.onCreate()
        Rete.inizializza()
        // Ogni indirizzo fonoteca:// viene risolto nell'URL vero al momento di caricarlo.
        // DefaultDataSource: rete (OkHttp) per lo streaming, file locali per i brani archiviati.
        val dati = ResolvingDataSource.Factory(
            androidx.media3.datasource.DefaultDataSource.Factory(this, OkHttpDataSource.Factory(Rete.client).setUserAgent(Rete.USER_AGENT_BROWSER)),
            Risolutore,
        )
        fabbricaDati = dati
        val renderers = renderersCon(processore)
        val player = ExoPlayer.Builder(this, renderers)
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
            override fun onIsPlayingChanged(suona: Boolean) {
                if (suona) braniSaltatiDiFila = 0
                if (!suona && coda != null && player.playbackState != Player.STATE_BUFFERING) chiudiCoda()
            }
            // Coda finita senza radio (per esempio YouTube non ha risposto al momento giusto): la radio riparte da qui
            // e la musica continua invece di fermarsi (riscontro di Claudio sulla 0.6.0).
            override fun onPlaybackStateChanged(stato: Int) {
                if (stato == Player.STATE_ENDED && player.repeatMode == Player.REPEAT_MODE_OFF) radioSeServe(player, ripartiAllaFine = true)
            }
            override fun onMediaItemTransition(voce: MediaItem?, motivo: Int) {
                // Coda nuova: si può ripartire con la radio anche da un brano già usato come seme.
                if (motivo == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) { riprovati.clear(); semiRadio.clear() }
                chiudiAscolto(completato = motivo == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
                volumeDelBrano(voce)
                // Timer "a fine brano": il brano è finito, ci si ferma qui.
                if (it.fonoteca.player.audio.TimerSpegnimento.aFineBrano && motivo == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    player.pause(); it.fonoteca.player.audio.TimerSpegnimento.annulla()
                }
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
                } else if (++braniSaltatiDiFila >= 3) {
                    // Tre brani di fila che non si aprono: la rete o YouTube non rispondono. Ci si ferma invece di
                    // scorrere tutta la coda (con 2000 preferiti sarebbero 2000 richieste, e YouTube blocca la rete).
                    android.util.Log.w("Servizio", "Tre brani di fila non si aprono: mi fermo")
                    braniSaltatiDiFila = 0
                    it.fonoteca.aggiornamenti.Diagnostica.errore()
                    player.pause()
                } else if (player.hasNextMediaItem()) {
                    android.util.Log.w("Servizio", "Errore ripetuto su ${voce.mediaId}, passo al successivo")
                    player.seekToNextMediaItem(); player.prepare(); player.play()
                }
            }
        })
        val apriApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Android Auto (compito 22): l'albero da sfogliare, la ricerca e la ripresa dopo un riavvio.
        sessione = MediaLibrarySession.Builder(this, player, AlberoAuto(application as it.fonoteca.FonotecaApp, ambito))
            .setSessionActivity(apriApp)
            .build()
        // Impostazioni audio: valgono subito, anche a metà brano.
        val app = application as it.fonoteca.FonotecaApp
        ambito.launch {
            app.preferenze.audio.collect { a ->
                audio = a
                processore.eqAttivo = a.eqAttivo; processore.guadagni = a.guadagni; processore.compressione = a.compressione
                if (!a.volumeUniforme) processore.guadagnoBranoDb = 0f
            }
        }
        // Dissolvenze e timer, 10 volte al secondo.
        ambito.launch(Dispatchers.Main) {
            while (true) {
                kotlinx.coroutines.delay(100)
                incrocio(player)
                processore.dissolvenza = fattoreDissolvenza(player)
                // In pausa il processore non lavora: il livello scende piano a zero (gli sfondi si calmano).
                if (!player.isPlaying) it.fonoteca.player.audio.LivelloAudio.valore *= 0.8f
            }
        }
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

    // ---------------------------------------------------------------- Audio (compiti 15-17)

    /** Volume uniforme: il volume percepito del brano (salvato se archiviato, o appena risolto) → guadagno. */
    private fun volumeDelBrano(voce: MediaItem?) {
        val chiave = voce?.mediaId ?: return
        if (!audio.volumeUniforme) { processore.guadagnoBranoDb = 0f; return }
        val app = application as it.fonoteca.FonotecaApp
        ambito.launch {
            var loud = app.db.brani().trova(chiave)?.loudnessDb ?: Risolutore.loudness(chiave)
            if (loud == null) { kotlinx.coroutines.delay(2500); loud = Risolutore.loudness(chiave) }
            processore.guadagnoBranoDb = it.fonoteca.player.audio.guadagnoUniforme(loud)
        }
    }

    /** Dissolvenza tra i brani (all'inizio e alla fine) e timer di spegnimento (ultimi 10 s, poi pausa). */
    private fun fattoreDissolvenza(player: Player): Float {
        val t = it.fonoteca.player.audio.TimerSpegnimento
        var f = 1f
        if (t.scadenzaMs > 0) {
            val resta = t.scadenzaMs - System.currentTimeMillis()
            if (resta <= 0) { player.pause(); t.annulla() } else if (resta < 10_000) f = resta / 10_000f
        }
        val dur = player.duration; val pos = player.currentPosition
        if (t.aFineBrano && dur > 0) f = minOf(f, ((dur - pos) / 8000f).coerceIn(0f, 1f))
        val d = audio.dissolvenzaSecondi * 1000L
        if (d > 0 && dur > 0 && player.isPlaying) {
            val entrata = if (coda != null) (pos.toFloat() / d).coerceIn(0f, 1f) else (pos.toFloat() / (d / 2)).coerceIn(0f, 1f)
            // Senza successivo (ultimo brano, ripeti uno, fine brano) sfuma in chiusura come prima.
            val uscita = if (player.hasNextMediaItem() && !incrocioPossibile(player)) ((dur - pos).toFloat() / d).coerceIn(0f, 1f) else 1f
            f *= minOf(entrata, uscita).coerceAtLeast(0.05f)
        }
        return f
    }

    /** Il motore audio con il processore di Fonoteca (equalizzatore, volume uniforme, dissolvenze). */
    private fun renderersCon(p: it.fonoteca.player.audio.ProcessoreFonoteca) = object : androidx.media3.exoplayer.DefaultRenderersFactory(this) {
        override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
            androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(p))
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
    }

    private fun incrocioPossibile(player: Player) = audio.dissolvenzaSecondi > 0 && player.hasNextMediaItem() &&
        player.repeatMode != Player.REPEAT_MODE_ONE && !it.fonoteca.player.audio.TimerSpegnimento.aFineBrano &&
        player.duration > 0 && player.duration != C.TIME_UNSET && player.duration > audio.dissolvenzaSecondi * 3000L

    /**
     * Crossfade vero (compito 17). Un secondo player, senza focus audio e senza notifica, riprende il brano che sta
     * finendo dallo stesso punto; quando è pronto il player principale passa al successivo, che entra sfumando,
     * mentre quello di coda sfuma in uscita. Notifica, blocco schermo e Android Auto mostrano già il brano nuovo.
     */
    private fun incrocio(player: ExoPlayer) {
        val d = audio.dissolvenzaSecondi * 1000L
        val c = coda
        if (c != null) {
            if (!codaPronta) {
                // Appena il player di coda ha i dati: si allinea al punto giusto e il principale passa al successivo.
                if (c.playbackState == Player.STATE_READY) {
                    c.seekTo(player.currentPosition); c.volume = 1f; c.play()
                    codaPronta = true; codaInizio = System.currentTimeMillis()
                    player.seekToNextMediaItem()
                    android.util.Log.d("Servizio", "Crossfade: il brano che esce continua sul player di coda")
                } else if (player.duration - player.currentPosition < 400) chiudiCoda() // non pronto in tempo: passaggio normale
                return
            }
            val passati = System.currentTimeMillis() - codaInizio
            if (passati >= d || c.playbackState == Player.STATE_ENDED) chiudiCoda() else c.volume = 1f - passati.toFloat() / d
            return
        }
        if (d <= 0 || !player.isPlaying || !incrocioPossibile(player)) return
        // Un secondo e mezzo prima dell'incrocio si prepara il player di coda (per gli archiviati basta molto meno).
        if (player.duration - player.currentPosition > d + 1500) return
        val voce = player.currentMediaItem ?: return
        // Stesso equalizzatore e stesso volume del brano che esce: nessun salto di volume all'incrocio.
        val suono = it.fonoteca.player.audio.ProcessoreFonoteca().apply {
            eqAttivo = audio.eqAttivo; guadagni = audio.guadagni; compressione = audio.compressione
            guadagnoBranoDb = processore.guadagnoBranoDb
        }
        val nuovo = ExoPlayer.Builder(this, renderersCon(suono))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(fabbricaDati))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
            .build()
        nuovo.volume = 0f
        nuovo.setMediaItem(voce, player.currentPosition)
        nuovo.prepare()
        coda = nuovo; codaPronta = false
    }

    private fun chiudiCoda() {
        coda?.let { android.util.Log.d("Servizio", "Crossfade: player di coda chiuso dopo ${System.currentTimeMillis() - codaInizio} ms (pronto: $codaPronta)") }
        coda?.run { stop(); release() }
        coda = null; codaPronta = false
    }

    /** Semi già usati per la radio, per non chiedere due volte la stessa. */
    private val semiRadio = mutableSetOf<String>()

    /**
     * Radio a fine coda: arrivati al penultimo brano (senza "ripeti"), si aggiungono brani simili all'ultimo brano
     * di YouTube Music in coda, senza doppioni né altre versioni dello stesso brano, secondo la scelta fatta nella
     * Coda (stesso genere o stesso artista). La musica non si ferma.
     */
    private fun radioSeServe(player: Player, ripartiAllaFine: Boolean = false) {
        if (player.repeatMode != Player.REPEAT_MODE_OFF || player.mediaItemCount == 0) return
        if (player.currentMediaItemIndex < player.mediaItemCount - 2) return
        val voceSeme = (player.mediaItemCount - 1 downTo 0).map { player.getMediaItemAt(it) }.firstOrNull { it.mediaId.startsWith("yt:") } ?: return
        val seme = Riproducibile.brano(voceSeme) ?: return
        // A coda finita si riparte sempre, anche se questo brano ha già fatto da seme (altrimenti la musica si ferma).
        if (!semiRadio.add(seme.id) && !ripartiAllaFine) return
        val presenti = (0 until player.mediaItemCount).mapNotNull { Riproducibile.brano(player.getMediaItemAt(it)) }
        ambito.launch {
            val modo = it.fonoteca.dati.Preferenze(this@ServizioFonoteca).modoRadio.first()
            val nuovi = CostruttoreRadio.brani(seme, presenti, modo).map { b -> Riproducibile.voce(b, Riproducibile.Origine.RADIO) }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                if (nuovi.isEmpty()) {
                    // Nessuna risposta (rete, YouTube): si riproverà al prossimo cambio di brano o a fine coda.
                    semiRadio.remove(seme.id)
                    return@withContext
                }
                val primo = player.mediaItemCount
                player.addMediaItems(nuovi)
                // Se la coda era già finita, si riparte dal primo brano della radio.
                if (ripartiAllaFine || player.playbackState == Player.STATE_ENDED) {
                    player.seekTo(primo, 0); player.prepare(); player.play()
                }
            }
            android.util.Log.d("Servizio", "Radio (${modo.name}) da ${seme.id}: ${nuovi.size} brani aggiunti")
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
        chiudiCoda()
        chiudiAscolto(completato = false)
        sessione?.run { player.release(); release() }
        sessione = null
        ambito.cancel()
        super.onDestroy()
    }
}
