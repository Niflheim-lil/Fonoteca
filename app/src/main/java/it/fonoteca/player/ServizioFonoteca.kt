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
import it.fonoteca.player.audio.Dissolvenza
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
    /** Durata dell'entrata del brano in ascolto (dissolvenza): lunga dopo un passaggio da solo, breve dopo un cambio a mano. */
    private var entrataMs = 0L
    /** La radio riparte a coda finita: il brano che entra si alza piano come dopo un passaggio da solo. */
    private var entrataLungaAlProssimo = false
    /** I passaggi fra i brani nel registro (adb logcat -s Dissolvenza), nelle build di prova e di misura. */
    private val registro = RegistroDissolvenza(it.fonoteca.BuildConfig.DEBUG || it.fonoteca.BuildConfig.BUILD_TYPE == "misura") { processore.entrata.partitaNs }
    /** Brani saltati di fila perché non si aprono: al terzo ci si ferma. */
    private var braniSaltatiDiFila = 0
    /** Quando il lettore ha iniziato a suonare (elapsedRealtime), 0 se è fermo: per [ScudoCuffie]. */
    private var avvioMs = 0L

    /** Le cuffie che mandano "pausa" appena il brano parte (compito 58): quel tasto si ignora. */
    private fun tastoDaIgnorare(controller: MediaSession.ControllerInfo, intent: Intent): Boolean {
        val tasto = androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
            ?: return false
        val msDallAvvio = if (avvioMs > 0) android.os.SystemClock.elapsedRealtime() - avvioMs else -1
        if (tasto.action == android.view.KeyEvent.ACTION_DOWN) android.util.Log.d("Servizio",
            "Tasto ${android.view.KeyEvent.keyCodeToString(tasto.keyCode)} da ${controller.packageName} (uid ${controller.uid}), $msDallAvvio ms dopo l'avvio")
        val ignora = ScudoCuffie.ignora(tasto.keyCode, controller.packageName == packageName, msDallAvvio)
        if (ignora && tasto.action == android.view.KeyEvent.ACTION_DOWN) android.util.Log.i("Servizio",
            "Pausa da ${controller.packageName} ignorata: arrivata $msDallAvvio ms dopo l'avvio (cuffie che rimandano pausa)")
        return ignora
    }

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
                avvioMs = if (suona) android.os.SystemClock.elapsedRealtime() else 0L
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
                // Dissolvenza: dopo un passaggio da solo il brano nuovo si alza con lo stesso passo con cui il vecchio
                // si è abbassato, anche se la sua durata non è ancora nota. Dopo un cambio a mano parte subito, con un
                // attimo di entrata contro gli scatti fatto dal processore audio ([LettoreDellaSessione]).
                val lunga = entrataLungaAlProssimo.also { entrataLungaAlProssimo = false }
                val durata = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
                entrataMs = when {
                    lunga || motivo == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || motivo == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ->
                        Dissolvenza.entrataAutomatica(audio.dissolvenzaSecondi, durata)
                    else -> 0L
                }
                registro.cambio(motivo, durata, entrataMs, player.volume)
                // Compito 60: il volume di partenza si mette qui, insieme al cambio, senza aspettare il giro del volume
                // (che col tema "a ogni brano" ha tardato fino a 0,8 s).
                player.volume = volumeDissolvenza(player)
                volumeDelBrano(voce)
                // Timer "a fine brano": il brano è finito, ci si ferma qui.
                if (it.fonoteca.player.audio.TimerSpegnimento.aFineBrano && motivo == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    player.pause(); it.fonoteca.player.audio.TimerSpegnimento.annulla()
                }
                apriAscolto(voce)
                preparaSuccessivo(player)
                radioSeServe(player)
            }
            // Spostarsi dentro lo stesso brano non rifà l'entrata (tornando all'inizio non si sente un calo); durante
            // l'entrata, per esempio riaprendo il brano dopo un errore, l'entrata continua invece di saltare al massimo.
            override fun onPositionDiscontinuity(vecchia: Player.PositionInfo, nuova: Player.PositionInfo, motivo: Int) {
                if (motivo == Player.DISCONTINUITY_REASON_SEEK && vecchia.mediaItemIndex == nuova.mediaItemIndex)
                    entrataMs = Dissolvenza.entrataDopoSpostamento(vecchia.positionMs, entrataMs)
            }
            override fun onPlayerError(errore: androidx.media3.common.PlaybackException) {
                val voce = player.currentMediaItem ?: return
                voce.localConfiguration?.uri?.let(Risolutore::dimentica)
                // Il brano riaperto (o il successivo) riparte dal silenzio, non al massimo dopo il vuoto dell'errore.
                processore.entrata.arma()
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
        sessione = MediaLibrarySession.Builder(this, LettoreDellaSessione(player), AlberoAuto(application as it.fonoteca.FonotecaApp, ambito, ::tastoDaIgnorare))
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
        // Dissolvenze e timer, 30 volte al secondo, sul volume del lettore (allineato a quello che si sente).
        ambito.launch(Dispatchers.Main) {
            while (true) {
                kotlinx.coroutines.delay(33)
                val v = volumeDissolvenza(player)
                val primaDelGiro = player.volume
                if (kotlin.math.abs(primaDelGiro - v) > 0.0005f) player.volume = v
                if (registro.attivo) {
                    val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
                    registro.giro(player.currentPosition, dur, v,
                        if (dur > 0) Dissolvenza.uscita(dur - player.currentPosition, Dissolvenza.durata(audio.dissolvenzaSecondi, dur)) else 1f,
                        primaDelGiro, player.isPlaying)
                }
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

    /**
     * Volume del lettore per dissolvenza e timer: il brano che finisce si abbassa negli ultimi secondi, quello che
     * entra si alza dall'inizio (vedi [Dissolvenza]); il timer sfuma negli ultimi 10 secondi e poi mette in pausa.
     * Con "Senza pause" (0 secondi) i brani passano senza dissolvenza e senza silenzi.
     */
    private fun volumeDissolvenza(player: Player): Float {
        val t = it.fonoteca.player.audio.TimerSpegnimento
        var f = 1f
        if (t.scadenzaMs > 0) {
            val resta = t.scadenzaMs - System.currentTimeMillis()
            if (resta <= 0) { player.pause(); t.annulla() } else if (resta < 10_000) f = Dissolvenza.uscita(resta, 10_000)
        }
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val pos = player.currentPosition
        if (t.aFineBrano && dur > 0) f = minOf(f, Dissolvenza.uscita(dur - pos, 8000))
        if (dur > 0) f *= Dissolvenza.uscita(dur - pos, Dissolvenza.durata(audio.dissolvenzaSecondi, dur))
        f *= Dissolvenza.entrata(pos, entrataMs)
        return f
    }

    /**
     * Il lettore come lo comandano app, notifica, cuffie e Android Auto (compito 60): prima di ogni comando che cambia
     * brano arma l'entrata breve nel processore audio, così il brano nuovo parte dal silenzio fin dal primo campione,
     * prima ancora che il servizio sappia del cambio. Spostarsi dentro lo stesso brano non la arma (come prima, niente
     * calo tornando all'inizio).
     */
    private inner class LettoreDellaSessione(p: ExoPlayer) : androidx.media3.common.ForwardingPlayer(p) {
        private fun arma(cambiaBrano: Boolean) { if (cambiaBrano) processore.entrata.arma() }
        override fun seekToNext() { arma(hasNextMediaItem()); super.seekToNext() }
        override fun seekToNextMediaItem() { arma(hasNextMediaItem()); super.seekToNextMediaItem() }
        override fun seekToPrevious() { arma(hasPreviousMediaItem() && currentPosition <= maxSeekToPreviousPosition); super.seekToPrevious() }
        override fun seekToPreviousMediaItem() { arma(hasPreviousMediaItem()); super.seekToPreviousMediaItem() }
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) { arma(mediaItemIndex != currentMediaItemIndex); super.seekTo(mediaItemIndex, positionMs) }
        override fun seekToDefaultPosition(mediaItemIndex: Int) { arma(mediaItemIndex != currentMediaItemIndex); super.seekToDefaultPosition(mediaItemIndex) }
        override fun setMediaItems(voci: MutableList<MediaItem>) { arma(true); super.setMediaItems(voci) }
        override fun setMediaItems(voci: MutableList<MediaItem>, azzera: Boolean) { arma(true); super.setMediaItems(voci, azzera) }
        override fun setMediaItems(voci: MutableList<MediaItem>, indice: Int, posizioneMs: Long) { arma(true); super.setMediaItems(voci, indice, posizioneMs) }
        override fun setMediaItem(voce: MediaItem) { arma(true); super.setMediaItem(voce) }
        override fun setMediaItem(voce: MediaItem, posizioneMs: Long) { arma(true); super.setMediaItem(voce, posizioneMs) }
        override fun setMediaItem(voce: MediaItem, azzera: Boolean) { arma(true); super.setMediaItem(voce, azzera) }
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
        // Seme: l'ultimo brano di YouTube Music in coda; per "Dai preferiti" (che non usa la rete) va bene anche l'ultimo.
        val voci = (player.mediaItemCount - 1 downTo 0).map { player.getMediaItemAt(it) }
        val voceSeme = voci.firstOrNull { it.mediaId.startsWith("yt:") } ?: voci.firstOrNull() ?: return
        val seme = Riproducibile.brano(voceSeme) ?: return
        // A coda finita si riparte sempre, anche se questo brano ha già fatto da seme (altrimenti la musica si ferma).
        if (!semiRadio.add(seme.id) && !ripartiAllaFine) return
        val presenti = (0 until player.mediaItemCount).mapNotNull { Riproducibile.brano(player.getMediaItemAt(it)) }
        ambito.launch {
            val modo = it.fonoteca.dati.Preferenze(this@ServizioFonoteca).modoRadio.first()
            val nuovi = CostruttoreRadio.brani(seme, presenti, modo, (application as it.fonoteca.FonotecaApp).db).map { b -> Riproducibile.voce(b, Riproducibile.Origine.RADIO) }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                if (nuovi.isEmpty()) {
                    // Nessuna risposta (rete, YouTube): si riproverà al prossimo cambio di brano o a fine coda.
                    semiRadio.remove(seme.id)
                    return@withContext
                }
                // Intanto la coda si è allungata: la Coda ha rifatto la radio in un altro modo (compito 59) o si sono
                // aggiunti brani. Niente doppioni né brani di due modi; se la musica era finita, riparte dal successivo.
                val dopo = player.mediaItemCount - 1 - player.currentMediaItemIndex
                if (dopo >= 2 || (dopo >= 1 && player.playbackState == Player.STATE_ENDED)) {
                    if (player.playbackState == Player.STATE_ENDED) {
                        entrataLungaAlProssimo = true
                        player.seekTo(player.currentMediaItemIndex + 1, 0); player.prepare(); player.play()
                    }
                    return@withContext
                }
                val primo = player.mediaItemCount
                player.addMediaItems(nuovi)
                // Se la coda era già finita, si riparte dal primo brano della radio.
                if (ripartiAllaFine || player.playbackState == Player.STATE_ENDED) {
                    entrataLungaAlProssimo = true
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
        chiudiAscolto(completato = false)
        sessione?.run { player.release(); release() }
        sessione = null
        ambito.cancel()
        super.onDestroy()
    }
}
