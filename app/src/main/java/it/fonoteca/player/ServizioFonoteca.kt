package it.fonoteca.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import it.fonoteca.MainActivity
import it.fonoteca.R
import it.fonoteca.player.audio.Dissolvenza
import it.fonoteca.player.audio.TimerSpegnimento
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
 *
 * Due lettori (P4b, sovrapposizione vera fra i brani e precarica): [attivo] è quello della sessione, l'unico che app,
 * notifica, cuffie, Android Auto, coda, cronologia e radio vedono; [altro] prepara il brano dopo oppure suona gli ultimi
 * secondi del brano che finisce. Quando il brano dopo deve partire i ruoli si scambiano: il lettore che lo ha preparato
 * prende tutta la coda e diventa quello della sessione ([MediaSession.setPlayer]), mentre l'altro continua a suonare il
 * brano che esce, abbassandosi, fino alla sua fine. Nessun suono passa da un lettore all'altro (niente scatti da
 * riallineare): cambia solo chi comanda.
 */
class ServizioFonoteca : MediaLibraryService() {
    private var sessione: MediaLibrarySession? = null
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Brani già riprovati una volta dopo un errore (si svuota a ogni nuova coda). */
    private val riprovati = mutableSetOf<String>()
    @Volatile private var audio = it.fonoteca.dati.ImpostazioniAudio()
    private lateinit var fabbricaDati: androidx.media3.datasource.DataSource.Factory
    private val attributi = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

    /** Un lettore con il suo processore (equalizzatore, volume uniforme, compressione, entrata dopo un salto). */
    private inner class Canale {
        val processore = it.fonoteca.player.audio.ProcessoreFonoteca()
        val exo: ExoPlayer = ExoPlayer.Builder(this@ServizioFonoteca, renderersCon(processore))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this@ServizioFonoteca).setDataSourceFactory(fabbricaDati))
            // Focus audio (pausa con le chiamate e le altre app) solo per il lettore della sessione: vedi [scambia].
            .setAudioAttributes(attributi, false)
            // Cuffie staccate o Bluetooth che si spegne: pausa.
            .setHandleAudioBecomingNoisy(true)
            // Rete e processore restano svegli mentre suona a schermo spento.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        val perLaSessione = LettoreDellaSessione(this)
    }

    /** Che cosa fa il lettore che non è della sessione. */
    private enum class Ruolo { LIBERO, PRONTO, CODA }

    private lateinit var attivo: Canale
    private lateinit var altro: Canale
    private var ruolo = Ruolo.LIBERO
    /** Il brano che [altro] ha preparato: posizione nella coda dell'attivo e chiave, per riconoscerlo se la coda cambia. */
    private data class Pronto(val indice: Int, val chiave: String)
    private var pronto: Pronto? = null
    /** Durata dell'incrocio in corso: serve alla curva del brano che esce. */
    private var incrocioMs = 0L
    /** Brano la cui precarica non è riuscita: non si riprova e non ci si incrocia (passa come prima, dopo la fine). */
    private var scartato: String? = null
    private var prossimoControlloMs = 0L
    private var reteAConsumo = true
    private var reteLettaMs = 0L

    /** Durata dell'entrata del brano in ascolto: lunga dopo un passaggio da solo o un incrocio, breve dopo un cambio a mano. */
    private var entrataMs = 0L
    /** L'entrata in corso è quella di un incrocio (curva a potenza costante), non quella dopo il silenzio. */
    private var entrataIncrociata = false
    /** La radio riparte a coda finita: il brano che entra si alza piano come dopo un passaggio da solo. */
    private var entrataLungaAlProssimo = false
    /** I passaggi fra i brani nel registro (adb logcat -s Dissolvenza), nelle build di prova e di misura. */
    private val registro = RegistroDissolvenza(it.fonoteca.BuildConfig.DEBUG || it.fonoteca.BuildConfig.BUILD_TYPE == "misura") { attivo.processore.entrata.partitaNs }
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

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    override fun onCreate() {
        super.onCreate()
        Rete.inizializza()
        // Una fabbrica e una cache dei dati per i due lettori: il brano dopo non si scarica due volte (P4c).
        fabbricaDati = DatiFlussi.fabbrica(this, registro.attivo)
        attivo = Canale(); altro = Canale()
        attivo.exo.setAudioAttributes(attributi, true)
        altro.processore.misuraIlLivello = false
        attivo.exo.addListener(ascoltatore(attivo)); altro.exo.addListener(ascoltatore(altro))
        // Telefono e PC: mentre suona, il telefono si fa trovare dal PC abbinato anche a schermo spento.
        val musica = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) segnalaMusica()
            }
        }
        attivo.exo.addListener(musica); altro.exo.addListener(musica)
        val apriApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Android Auto (compito 22): l'albero da sfogliare, la ricerca e la ripresa dopo un riavvio.
        sessione = MediaLibrarySession.Builder(this, attivo.perLaSessione, AlberoAuto(application as it.fonoteca.FonotecaApp, ambito, ::tastoDaIgnorare))
            .setSessionActivity(apriApp)
            .build()
        // Impostazioni audio: valgono subito, anche a metà brano, su tutti e due i lettori.
        val app = application as it.fonoteca.FonotecaApp
        ambito.launch {
            app.preferenze.audio.collect { a ->
                audio = a
                for (p in listOf(attivo.processore, altro.processore)) {
                    p.eqAttivo = a.eqAttivo; p.guadagni = a.guadagni; p.compressione = a.compressione
                    if (!a.volumeUniforme) p.guadagnoBranoDb = 0f
                }
            }
        }
        // Dissolvenze, incroci, precarica e timer, 30 volte al secondo, sul volume dei lettori (allineato a quello che si sente).
        ambito.launch(Dispatchers.Main) {
            while (true) {
                kotlinx.coroutines.delay(33)
                giro()
            }
        }
        // Ogni 2 secondi si annota fin dove è arrivato l'ascolto (serve alla cronologia), dopo che il brano ha suonato.
        ambito.launch(Dispatchers.Main) {
            while (true) {
                kotlinx.coroutines.delay(RegolaAscolto.CAMPIONE_MS)
                ascolto.campiona(attivo.exo.currentMediaItem?.mediaId, attivo.exo.currentPosition)
            }
        }
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_notifica) })
        // In pausa il servizio resta in primo piano solo per poco, non i 10 minuti predefiniti di Media3: finché è in
        // primo piano la notifica non si può togliere (R1). Il margine copre le fermate di un attimo (scambio dei
        // lettori, nuovo tentativo dopo un errore), che altrimenti rimetterebbero in primo piano il servizio dallo sfondo.
        setForegroundServiceTimeoutMs(PRIMO_PIANO_IN_PAUSA_MS)
    }

    /** L'ultimo "suona" detto all'allineamento: si dice solo quando cambia. */
    private var musicaDetta = false

    /** Suona uno dei due lettori (anche la coda del brano che esce, anche mentre carica il brano dopo). */
    private fun segnalaMusica() {
        val suona = listOf(attivo, altro).any { it.exo.isPlaying || (it.exo.playWhenReady && it.exo.playbackState == Player.STATE_BUFFERING) }
        if (suona == musicaDetta) return
        musicaDetta = suona
        (application as it.fonoteca.FonotecaApp).allineamento.musica(suona)
    }

    /** Gli eventi di un lettore: quelli dell'attivo come sempre, quelli dell'altro solo per la precarica e la coda che esce. */
    private fun ascoltatore(c: Canale) = object : Player.Listener {
        override fun onIsPlayingChanged(suona: Boolean) {
            if (c !== attivo) return
            if (suona) { braniSaltatiDiFila = 0; registro.suona(); ascolto.suona() }
            avvioMs = if (suona) android.os.SystemClock.elapsedRealtime() else 0L
        }
        // Pausa dalla sessione (tasto, chiamata, cuffie staccate): la coda del brano che esce si ferma con lei. La coda
        // arrivata in fondo si mette in pausa da sola (pausa a fine brano) e il lettore torna libero.
        override fun onPlayWhenReadyChanged(suona: Boolean, motivo: Int) {
            if (!suona && (c === attivo || ruolo == Ruolo.CODA)) chiudiCoda()
        }
        // Coda finita senza radio (per esempio YouTube non ha risposto al momento giusto): la radio riparte da qui
        // e la musica continua invece di fermarsi (riscontro di Claudio sulla 0.6.0).
        override fun onPlaybackStateChanged(stato: Int) {
            if (c !== attivo) { if (stato == Player.STATE_READY && ruolo == Ruolo.PRONTO) registro.precaricaPronta(); return }
            if (stato == Player.STATE_ENDED && c.exo.repeatMode == Player.REPEAT_MODE_OFF) radioSeServe(ripartiAllaFine = true)
        }
        override fun onMediaItemTransition(voce: MediaItem?, motivo: Int) {
            // La coda che esce non passa mai al brano dopo (lo suona già l'attivo).
            if (c !== attivo) { if (ruolo == Ruolo.CODA) chiudiCoda(); return }
            // Coda nuova: si può ripartire con la radio anche da un brano già usato come seme.
            if (motivo == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) { riprovati.clear(); semiRadio.clear() }
            chiudiCoda()
            cambioDiBrano(voce, motivo)
        }
        // Spostarsi dentro lo stesso brano non rifà l'entrata (tornando all'inizio non si sente un calo); durante
        // l'entrata, per esempio riaprendo il brano dopo un errore, l'entrata continua invece di saltare al massimo.
        override fun onPositionDiscontinuity(vecchia: Player.PositionInfo, nuova: Player.PositionInfo, motivo: Int) {
            if (c !== attivo || motivo != Player.DISCONTINUITY_REASON_SEEK) return
            chiudiCoda()
            if (vecchia.mediaItemIndex == nuova.mediaItemIndex) {
                entrataMs = Dissolvenza.entrataDopoSpostamento(vecchia.positionMs, entrataMs)
                ascolto.salto(vecchia.positionMs, nuova.positionMs)
            }
        }
        override fun onPlayerError(errore: androidx.media3.common.PlaybackException) {
            if (c !== attivo) { erroreDellAltro(c, errore); return }
            val player = c.exo
            val voce = player.currentMediaItem ?: return
            voce.localConfiguration?.uri?.let(Risolutore::dimentica)
            // Il brano riaperto (o il successivo) riparte dal silenzio, non al massimo dopo il vuoto dell'errore.
            c.processore.entrata.arma()
            // Musica ferma (la coda ripristinata all'apertura, preparata ma non avviata): senza rete il brano non si apre,
            // e riprovare o passare al successivo la faceva partire da sola, saltando un brano dopo l'altro (11/12, prova
            // di aggiornamento senza rete). Si resta fermi sul brano: con Play il lettore si riprepara e riprova.
            if (!player.playWhenReady) {
                android.util.Log.w("Servizio", "Errore su ${voce.mediaId} a musica ferma: resto fermo", errore)
                return
            }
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
                // Come il tasto Successivo: se il brano dopo è già pronto nell'altro lettore si passa a quello.
                c.perLaSessione.seekToNextMediaItem(); attivo.exo.prepare(); attivo.exo.play()
            }
        }
    }

    /**
     * Il brano in ascolto è cambiato (da solo, a mano, con un incrocio): cronologia, entrata, volume uniforme, timer,
     * indirizzo del successivo e radio. [incrocio] > 0: il brano è entrato sovrapposto al precedente per tanti ms.
     */
    private fun cambioDiBrano(voce: MediaItem?, motivo: Int, incrocio: Long = 0L) {
        val player = attivo.exo
        scartato = null
        chiudiAscolto(completato = motivo == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        // Dissolvenza: dopo un passaggio da solo il brano nuovo si alza con lo stesso passo con cui il vecchio si è
        // abbassato, anche se la sua durata non è ancora nota. Dopo un cambio a mano parte subito, con un attimo di
        // entrata contro gli scatti fatto dal processore audio ([LettoreDellaSessione]).
        val lunga = entrataLungaAlProssimo.also { entrataLungaAlProssimo = false }
        val durata = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        entrataIncrociata = incrocio > 0
        entrataMs = when {
            incrocio > 0 -> incrocio
            lunga || motivo == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || motivo == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ->
                Dissolvenza.entrataAutomatica(audio.dissolvenzaSecondi, durata)
            else -> 0L
        }
        registro.cambio(motivo, durata, entrataMs, player.volume)
        // Compito 60: il volume di partenza si mette qui, insieme al cambio, senza aspettare il giro del volume
        // (che col tema "a ogni brano" ha tardato fino a 0,8 s).
        player.volume = volumeDissolvenza(player, fattoreTimer())
        volumeDelBrano(voce, attivo.processore)
        // Timer "a fine brano": il brano è finito, ci si ferma qui.
        if (TimerSpegnimento.aFineBrano && motivo == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            player.pause(); TimerSpegnimento.annulla()
        }
        apriAscolto(voce)
        preparaSuccessivo()
        radioSeServe()
    }

    // ---------------------------------------------------------------- Cronologia degli ascolti (compito 8b)

    /** Solo i secondi suonati davvero (W14, decisione di Claudio del 03/12): il punto salvato della coda non conta. */
    private val ascolto = AscoltoSuonato()

    /**
     * Il brano [voce] entra in ascolto. Se il lettore suona già (passaggio da solo, incrocio, brano dopo già pronto) è
     * partito dall'inizio; altrimenti si parte dal punto in cui è fermo (la coda ripristinata riparte dal punto salvato).
     */
    private fun apriAscolto(voce: MediaItem?) {
        val p = attivo.exo
        ascolto.apri(voce?.mediaId, voce?.let(Riproducibile::brano), p.currentPosition, staSuonando = p.isPlaying)
    }

    /** Registra l'ascolto appena finito. Saltato = lasciato prima di 30 s e prima di metà brano. Sotto i 5 s suonati non conta. */
    private fun chiudiAscolto(completato: Boolean) {
        val (brano, riga) = ascolto.chiudi(completato) ?: return
        val app = application as it.fonoteca.FonotecaApp
        app.ambito.launch(Dispatchers.IO) {
            runCatching {
                app.db.brani().inserisciSeMancano(listOf(brano.entita()))
                app.db.ascolti().registra(riga)
            }.onFailure { android.util.Log.w("Servizio", "Ascolto non registrato", it) }
        }
    }

    // ---------------------------------------------------------------- Audio (compiti 15-17)

    /** Volume uniforme: il volume percepito del brano (salvato se archiviato, o appena risolto) → guadagno di [processore]. */
    private fun volumeDelBrano(voce: MediaItem?, processore: it.fonoteca.player.audio.ProcessoreFonoteca) {
        val chiave = voce?.mediaId ?: return
        if (!audio.volumeUniforme) { processore.guadagnoBranoDb = 0f; return }
        val app = application as it.fonoteca.FonotecaApp
        ambito.launch {
            var loud = app.db.brani().trova(chiave)?.loudnessDb ?: Risolutore.loudness(chiave)
            if (loud == null) { kotlinx.coroutines.delay(2500); loud = Risolutore.loudness(chiave) }
            processore.guadagnoBranoDb = it.fonoteca.player.audio.guadagnoUniforme(loud)
        }
    }

    /** Il timer sfuma negli ultimi 10 secondi e poi mette in pausa: il fattore vale per tutti e due i lettori. */
    private fun fattoreTimer(): Float {
        val t = TimerSpegnimento
        if (t.scadenzaMs <= 0) return 1f
        val resta = t.scadenzaMs - System.currentTimeMillis()
        if (resta <= 0) { attivo.exo.pause(); t.annulla(); return 1f }
        return if (resta < 10_000) Dissolvenza.uscita(resta, 10_000) else 1f
    }

    /**
     * Volume del lettore della sessione per dissolvenza e timer: il brano che entra si alza dall'inizio (dopo un
     * incrocio con la curva a potenza costante); quello in ascolto si abbassa da solo negli ultimi secondi solo se il
     * successivo non gli si può sovrapporre (vedi [Dissolvenza]). Con "Senza pause" (0 secondi) i brani passano senza
     * dissolvenza e senza silenzi.
     */
    private fun volumeDissolvenza(player: Player, timer: Float): Float {
        var f = timer
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        val pos = player.currentPosition
        if (TimerSpegnimento.aFineBrano && dur > 0) f = minOf(f, Dissolvenza.uscita(dur - pos, 8000))
        if (dur > 0 && incrocio() == null) f *= Dissolvenza.uscita(dur - pos, Dissolvenza.durata(audio.dissolvenzaSecondi, dur))
        f *= if (entrataIncrociata) Dissolvenza.entrataIncrociata(pos, entrataMs) else Dissolvenza.entrata(pos, entrataMs)
        return f
    }

    /** Un giro del volume (30 al secondo): lettore della sessione, coda che esce, inizio degli incroci, precarica. */
    private fun giro() {
        // Prima gli scambi (inizio di un incrocio, precarica), poi i volumi dei lettori nei ruoli di adesso.
        controllaIncrocio()
        controllaPrecarica()
        val player = attivo.exo
        val timer = fattoreTimer()
        val v = volumeDissolvenza(player, timer)
        val primaDelGiro = player.volume
        if (kotlin.math.abs(primaDelGiro - v) > 0.0005f) player.volume = v
        var vCoda = 0f
        if (ruolo == Ruolo.CODA) {
            val t = altro.exo
            val dur = t.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            vCoda = if (dur > 0) timer * Dissolvenza.uscitaIncrociata(dur - t.currentPosition, incrocioMs) else 0f
            if (kotlin.math.abs(t.volume - vCoda) > 0.0005f) t.volume = vCoda
            if (!t.isPlaying) vCoda = 0f
        }
        if (registro.attivo) {
            val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            registro.giro(player.currentPosition, dur, v,
                if (dur > 0) Dissolvenza.uscita(dur - player.currentPosition, Dissolvenza.durata(audio.dissolvenzaSecondi, dur)) else 1f,
                primaDelGiro, player.isPlaying, vCoda, player.playWhenReady)
        }
        // In pausa il processore non lavora: il livello scende piano a zero (gli sfondi si calmano).
        if (!player.isPlaying) it.fonoteca.player.audio.LivelloAudio.valore *= 0.8f
    }

    // ---------------------------------------------------------------- Sovrapposizione e precarica (P4b)

    /** Il brano dopo e quanto dura l'incrocio con lui, se si può sovrapporre; null: dissolvenza in fila come prima. */
    private data class Incrocio(val indice: Int, val voce: MediaItem, val durataMs: Long, val restaMs: Long)

    private fun incrocio(): Incrocio? {
        val p = attivo.exo
        // Niente incrocio con "Senza pause", con il timer "a fine brano", se la coda del precedente suona ancora e con
        // "ripeti uno" (il brano dopo sarebbe un altro: nextMediaItemIndex ignora la ripetizione di uno).
        if (audio.dissolvenzaSecondi <= 0 || TimerSpegnimento.aFineBrano || ruolo == Ruolo.CODA) return null
        if (p.repeatMode == Player.REPEAT_MODE_ONE) return null
        val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return null
        val i = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: return null
        val voce = p.getMediaItemAt(i)
        if (voce.mediaId == scartato) return null
        val entrante = (voce.mediaMetadata.extras?.getInt("durata") ?: 0) * 1000L
        val d = Dissolvenza.durataIncrocio(audio.dissolvenzaSecondi, dur, entrante)
        return if (d > 0) Incrocio(i, voce, d, dur - p.currentPosition) else null
    }

    private fun altroHaPronto(indice: Int, voce: MediaItem) =
        ruolo == Ruolo.PRONTO && pronto?.indice == indice && pronto?.chiave == voce.mediaId

    /**
     * Gli ultimi secondi del brano: [ANTICIPO_MS] prima dell'incrocio il brano dopo si prepara nell'altro lettore (se la
     * precarica non l'ha già fatto), e all'inizio dell'incrocio parte da zero mentre questo comincia a scendere. Se il
     * brano dopo non è ancora pronto, questo resta pieno e si aspetta al massimo metà dell'incrocio, che poi si fa nel
     * tempo che resta: meglio un incrocio più corto che il brano vecchio già sparito e il nuovo che non parte.
     */
    private fun controllaIncrocio() {
        if (!attivo.exo.isPlaying) return
        val x = incrocio() ?: return
        if (x.restaMs > x.durataMs + ANTICIPO_MS) return
        if (!altroHaPronto(x.indice, x.voce)) {
            if (ruolo == Ruolo.PRONTO) liberaPronto()
            prepara(x.indice, x.voce)
            return
        }
        if (x.restaMs > x.durataMs) return
        if (altro.exo.playbackState == Player.STATE_READY || x.restaMs <= x.durataMs / 2) incrocia(x.copy(durataMs = minOf(x.durataMs, x.restaMs.coerceAtLeast(1))))
    }

    /** L'incrocio comincia: il brano dopo parte da zero e diventa quello della sessione; il precedente esce dall'altro. */
    private fun incrocia(x: Incrocio) {
        val nuovo = altro
        registro.incrocio(attivo.exo.currentPosition, attivo.exo.duration, x.durataMs, nuovo.exo.playbackState)
        nuovo.exo.volume = 0f
        nuovo.exo.play()
        val vecchio = scambia()
        ruolo = Ruolo.CODA; incrocioMs = x.durataMs
        // A fine brano la coda si ferma invece di passare al successivo (che sta già suonando nell'attivo).
        vecchio.exo.pauseAtEndOfMediaItems = true
        cambioDiBrano(nuovo.exo.currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, incrocio = x.durataMs)
    }

    /**
     * Successivo con il brano dopo già preparato nell'altro lettore: parte subito, senza sovrapporsi (come in P4,
     * l'entrata breve è armata nel processore dalla preparazione). false: il salto si fa nel lettore, come prima.
     */
    private fun saltaAlPronto(): Boolean {
        val p = attivo.exo
        val i = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: return false
        if (!altroHaPronto(i, p.getMediaItemAt(i))) return false
        val nuovo = altro
        registro.salto(precaricato = true, statoDelPronto = nuovo.exo.playbackState)
        // Prima si zittisce il brano lasciato (volume, non pausa: la sessione non deve vedere una pausa), poi parte il
        // nuovo: nessun istante con tutti e due.
        p.volume = 0f
        nuovo.exo.volume = 1f
        nuovo.exo.playWhenReady = p.playWhenReady
        if (nuovo.exo.isPlaying) registro.suona()
        val vecchio = scambia()
        libera(vecchio)
        cambioDiBrano(nuovo.exo.currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        return true
    }

    /**
     * Lo scambio dei ruoli: il lettore che ha preparato il brano dopo riceve il resto della coda attorno a quel brano
     * (stesso ordine, stesso ordine casuale, stessa ripetizione), prende il focus audio e diventa quello della sessione.
     * Aggiungere brani prima e dopo quello in corso non lo interrompe.
     */
    private fun scambia(): Canale {
        val vecchio = attivo; val nuovo = altro
        val inizioNs = System.nanoTime()
        val k = checkNotNull(pronto).indice
        val q = vecchio.exo
        nuovo.exo.addMediaItems(0, (0 until k).map(q::getMediaItemAt))
        nuovo.exo.addMediaItems((k + 1 until q.mediaItemCount).map(q::getMediaItemAt))
        nuovo.exo.setShuffleOrder(q.shuffleOrder)
        nuovo.exo.shuffleModeEnabled = q.shuffleModeEnabled
        nuovo.exo.repeatMode = q.repeatMode
        // Prima si lascia il focus e poi lo si prende: altrimenti il vecchio lo perderebbe e si fermerebbe.
        vecchio.exo.setAudioAttributes(attributi, false)
        vecchio.processore.misuraIlLivello = false
        attivo = nuovo; altro = vecchio; pronto = null; ruolo = Ruolo.LIBERO
        nuovo.exo.setAudioAttributes(attributi, true)
        nuovo.processore.misuraIlLivello = true
        val sessioneNs = System.nanoTime()
        sessione?.setPlayer(nuovo.perLaSessione)
        registro.scambio(sessioneNs - inizioNs, System.nanoTime() - sessioneNs)
        return vecchio
    }

    /** Prepara [voce] nell'altro lettore, fermo e muto: partirà dal silenzio (entrata breve sui campioni). */
    private fun prepara(indice: Int, voce: MediaItem) {
        val c = altro
        ruolo = Ruolo.PRONTO; pronto = Pronto(indice, voce.mediaId)
        registro.precarica(voce.mediaId)
        c.processore.entrata.arma()
        volumeDelBrano(voce, c.processore)
        c.exo.volume = 0f
        c.exo.playWhenReady = false
        c.exo.repeatMode = Player.REPEAT_MODE_OFF; c.exo.shuffleModeEnabled = false
        c.exo.setMediaItem(voce)
        c.exo.prepare()
    }

    private fun libera(c: Canale) {
        c.exo.pauseAtEndOfMediaItems = false
        c.exo.stop(); c.exo.clearMediaItems()
    }

    private fun liberaPronto() {
        if (ruolo != Ruolo.PRONTO) return
        ruolo = Ruolo.LIBERO; pronto = null
        libera(altro)
    }

    /** La coda del brano che esce si ferma (fine del brano, pausa, salto, spostamento nel brano nuovo). */
    private fun chiudiCoda() {
        if (ruolo != Ruolo.CODA) return
        ruolo = Ruolo.LIBERO
        registro.fineCoda(altro.exo.duration - altro.exo.currentPosition)
        altro.exo.volume = 0f
        libera(altro)
    }

    /** La precarica non riesce (rete, 403): quel brano passerà come prima, dopo la fine del precedente. */
    private fun erroreDellAltro(c: Canale, errore: androidx.media3.common.PlaybackException) {
        when (ruolo) {
            Ruolo.PRONTO -> {
                android.util.Log.w("Servizio", "Precarica non riuscita per ${pronto?.chiave}", errore)
                scartato = pronto?.chiave
                c.exo.currentMediaItem?.localConfiguration?.uri?.let(Risolutore::dimentica)
                liberaPronto()
            }
            Ruolo.CODA -> chiudiCoda()
            Ruolo.LIBERO -> Unit
        }
    }

    /**
     * Precarica (due volte al secondo): quando è permessa, il brano dopo si prepara nell'altro lettore appena quello in
     * ascolto ha caricato un po' di margine, così il salto con Successivo parte subito. Se la coda cambia o si sceglie
     * "Mai", il lettore si libera (salvo negli ultimi secondi, quando serve all'incrocio).
     */
    private fun controllaPrecarica() {
        val ora = android.os.SystemClock.elapsedRealtime()
        if (ora < prossimoControlloMs) return
        prossimoControlloMs = ora + 500
        val p = attivo.exo
        val i = p.nextMediaItemIndex
        val voce = if (i == C.INDEX_UNSET) null else p.getMediaItemAt(i)
        val perIncrocio = incrocio()?.let { it.restaMs <= it.durataMs + ANTICIPO_MS } == true
        if (ruolo == Ruolo.PRONTO) {
            // Se la rete passa ai dati il brano già caricato si tiene (rifarlo sul Wi-Fi costerebbe di nuovo); con "Mai" no.
            if (voce == null || !altroHaPronto(i, voce) || (!perIncrocio && audio.precarica == it.fonoteca.dati.Precarica.MAI)) liberaPronto()
            return
        }
        if (ruolo != Ruolo.LIBERO || voce == null || voce.mediaId == scartato || !p.isPlaying) return
        // Prima il brano in ascolto prende margine, poi si carica il successivo (all'inizio la rete non si divide).
        val dur = p.duration
        val caricatoTutto = dur != C.TIME_UNSET && p.bufferedPosition >= dur - 1000
        if (p.totalBufferedDuration < MARGINE_PRIMA_DI_PRECARICARE_MS && !caricatoTutto) return
        if (precaricaPermessa(ora)) prepara(i, voce)
    }

    /** La scelta delle Impostazioni con la rete di adesso (letta al massimo ogni 10 s: è una chiamata al sistema). */
    private fun precaricaPermessa(ora: Long): Boolean {
        val scelta = audio.precarica
        if (scelta != it.fonoteca.dati.Precarica.WIFI) return scelta.permessa(aConsumo = true)
        if (ora - reteLettaMs > 10_000 || reteLettaMs == 0L) {
            reteLettaMs = ora
            reteAConsumo = getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
        }
        return scelta.permessa(reteAConsumo)
    }

    /**
     * Il lettore come lo comandano app, notifica, cuffie e Android Auto (compito 60): prima di ogni comando che cambia
     * brano arma l'entrata breve nel processore audio, così il brano nuovo parte dal silenzio fin dal primo campione,
     * prima ancora che il servizio sappia del cambio. Spostarsi dentro lo stesso brano non la arma (come prima, niente
     * calo tornando all'inizio). Successivo con il brano dopo già precaricato passa all'altro lettore (P4b).
     */
    private inner class LettoreDellaSessione(private val c: Canale) : androidx.media3.common.ForwardingPlayer(c.exo) {
        private fun arma(cambiaBrano: Boolean) { if (cambiaBrano) { c.processore.entrata.arma(); registro.salto(precaricato = false) } }
        /** Il salto verso [indice] lo fa il lettore già pronto, se è il brano dopo. */
        private fun alPronto(indice: Int) = c === attivo && indice == nextMediaItemIndex && indice != currentMediaItemIndex && saltaAlPronto()
        override fun seekToNext() { if (hasNextMediaItem() && alPronto(nextMediaItemIndex)) return; arma(hasNextMediaItem()); super.seekToNext() }
        override fun seekToNextMediaItem() { if (hasNextMediaItem() && alPronto(nextMediaItemIndex)) return; arma(hasNextMediaItem()); super.seekToNextMediaItem() }
        override fun seekToPrevious() { arma(hasPreviousMediaItem() && currentPosition <= maxSeekToPreviousPosition); super.seekToPrevious() }
        override fun seekToPreviousMediaItem() { arma(hasPreviousMediaItem()); super.seekToPreviousMediaItem() }
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            if (positionMs == 0L && alPronto(mediaItemIndex)) return
            arma(mediaItemIndex != currentMediaItemIndex); super.seekTo(mediaItemIndex, positionMs)
        }
        override fun seekToDefaultPosition(mediaItemIndex: Int) {
            if (alPronto(mediaItemIndex)) return
            arma(mediaItemIndex != currentMediaItemIndex); super.seekToDefaultPosition(mediaItemIndex)
        }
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
     * Coda (stesso genere o stesso artista). La musica non si ferma. Sempre sul lettore della sessione.
     */
    private fun radioSeServe(ripartiAllaFine: Boolean = false) {
        val player = attivo.exo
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
            val modo = (application as it.fonoteca.FonotecaApp).preferenze.modoRadio.first()
            val nuovi = CostruttoreRadio.brani(seme, presenti, modo, (application as it.fonoteca.FonotecaApp).db).map { b -> Riproducibile.voce(b, Riproducibile.Origine.RADIO) }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                // Intanto i lettori possono essersi scambiati: si lavora su quello della sessione di adesso.
                val p = attivo.exo
                if (nuovi.isEmpty()) {
                    // Nessuna risposta (rete, YouTube): si riproverà al prossimo cambio di brano o a fine coda.
                    semiRadio.remove(seme.id)
                    return@withContext
                }
                // Intanto la coda si è allungata: la Coda ha rifatto la radio in un altro modo (compito 59) o si sono
                // aggiunti brani. Niente doppioni né brani di due modi; se la musica era finita, riparte dal successivo.
                val dopo = p.mediaItemCount - 1 - p.currentMediaItemIndex
                if (dopo >= 2 || (dopo >= 1 && p.playbackState == Player.STATE_ENDED)) {
                    if (p.playbackState == Player.STATE_ENDED) {
                        entrataLungaAlProssimo = true
                        p.seekTo(p.currentMediaItemIndex + 1, 0); p.prepare(); p.play()
                    }
                    return@withContext
                }
                val primo = p.mediaItemCount
                p.addMediaItems(nuovi)
                // Se la coda era già finita, si riparte dal primo brano della radio.
                if (ripartiAllaFine || p.playbackState == Player.STATE_ENDED) {
                    entrataLungaAlProssimo = true
                    p.seekTo(primo, 0); p.prepare(); p.play()
                }
            }
            android.util.Log.d("Servizio", "Radio (${modo.name}) da ${seme.id}: ${nuovi.size} brani aggiunti")
        }
    }

    /** Appena cambia brano si chiede già l'indirizzo del successivo: passaggio senza pause anche senza precarica. */
    private fun preparaSuccessivo() {
        val player = attivo.exo
        val i = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET } ?: return
        val uri = player.getMediaItemAt(i).localConfiguration?.uri ?: return
        ambito.launch { runCatching { Risolutore.indirizzo(uri) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = sessione

    /**
     * L'app chiusa dalle recenti: se suona, la musica continua con la sua notifica; in pausa o ferma il servizio si chiude
     * e la notifica sparisce (R1, prove di Claudio del 10/12). Un servizio di Media3 non si ferma finché un controller è
     * collegato (documentazione di MediaSessionService.onTaskRemoved), e quello dell'app resta collegato anche senza
     * attività: prima lo si stacca (salva la posizione; alla riapertura si ricollega e ritrova la coda), poi
     * pauseAllPlayersAndStopSelf toglie il primo piano e chiude il servizio.
     */
    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = sessione?.player
        if (p != null && p.playWhenReady && p.mediaItemCount > 0) return
        (application as it.fonoteca.FonotecaApp).riproduzione.stacca()
        pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        if (musicaDetta) (application as it.fonoteca.FonotecaApp).allineamento.musica(false)
        chiudiAscolto(completato = false)
        sessione?.run { player.release(); release() }
        sessione = null
        if (::altro.isInitialized) altro.exo.release()
        ambito.cancel()
        super.onDestroy()
        // Chiuso dalle recenti in pausa, dopo che il primo piano è già stato lasciato, il record della notifica può
        // restare nella tendina: la si toglie a mano (id predefinito di Media3), R1.
        androidx.core.app.NotificationManagerCompat.from(this).cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
    }

    private companion object {
        /** Quanto prima dell'incrocio si prepara il brano dopo, se la precarica non l'ha già fatto. */
        const val ANTICIPO_MS = 10_000L
        /** Margine caricato del brano in ascolto prima di precaricare il successivo. */
        const val MARGINE_PRIMA_DI_PRECARICARE_MS = 20_000L
        /** Quanto resta in primo piano (notifica fissa) il servizio dopo una pausa, una fine o un errore. */
        const val PRIMO_PIANO_IN_PAUSA_MS = 3_000L
    }
}
