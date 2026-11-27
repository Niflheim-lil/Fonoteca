package it.fonoteca.player

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import it.fonoteca.sorgenti.ModoRadio
import androidx.media3.session.SessionToken
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.brano
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.sorgenti.Brano
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Ripeti { NO, TUTTO, UNO }

data class StatoPlayer(
    val brano: Brano? = null,
    val inRiproduzione: Boolean = false,
    val inCaricamento: Boolean = false,
    val posizioneMs: Long = 0,
    val durataMs: Long = 0,
    val haSuccessivo: Boolean = false,
    val haPrecedente: Boolean = false,
    val casuale: Boolean = false,
    val ripeti: Ripeti = Ripeti.NO,
)

/** La coda come la vede l'interfaccia: i brani nell'ordine della lista e quale suona. */
/** La coda vista dall'interfaccia; [daRadio] dice, voce per voce, se l'ha aggiunta la radio. */
data class StatoCoda(val brani: List<Brano> = emptyList(), val indice: Int = -1, val daRadio: List<Boolean> = emptyList())

/**
 * Il collegamento tra l'interfaccia e il servizio di riproduzione (MediaController di Media3).
 * Si collega una volta sola per tutta l'app. Salva coda e posizione, e le ritrova alla riapertura (compito 7).
 */
class Riproduzione(
    private val context: Context,
    private val ambito: CoroutineScope,
    private val db: FonotecaDb,
    private val preferenze: Preferenze,
) {
    private var controller: MediaController? = null
    private val _stato = MutableStateFlow(StatoPlayer())
    val stato: StateFlow<StatoPlayer> = _stato.asStateFlow()
    private val _coda = MutableStateFlow(StatoCoda())
    val coda: StateFlow<StatoCoda> = _coda.asStateFlow()

    /** La chiave ("yt:…", "sc:…") del brano in ascolto, per evidenziarlo nelle liste; cambia solo quando cambia brano. */
    private val _inAscolto = MutableStateFlow<String?>(null)
    val inAscolto: StateFlow<String?> = _inAscolto.asStateFlow()

    /** Chiamata a ogni cambio di brano (rotazione dei temi "a ogni brano", cronologia degli ascolti). */
    val alCambioBrano = mutableListOf<(Brano?) -> Unit>()
    private val inAttesa = mutableListOf<(MediaController) -> Unit>()
    private var salvataggio: Job? = null

    fun collega() {
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, ServizioFonoteca::class.java))
        val futuro = MediaController.Builder(context, token).buildAsync()
        futuro.addListener({
            val c = futuro.get()
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    aggiorna(player)
                    if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) aggiornaCoda(player)
                }
                override fun onMediaItemTransition(voce: MediaItem?, motivo: Int) {
                    val b = voce?.let(Riproducibile::brano)
                    alCambioBrano.forEach { it(b) }
                }
                override fun onTimelineChanged(timeline: Timeline, motivo: Int) = salvaCoda(c)
            })
            aggiorna(c); aggiornaCoda(c)
            if (c.mediaItemCount == 0) ripristinaCoda(c)
            inAttesa.forEach { it(c) }; inAttesa.clear()
            // La posizione cambia di continuo: la si legge 4 volte al secondo solo mentre suona; ogni 10 s la si salva.
            ambito.launch(Dispatchers.Main) {
                var n = 0
                while (isActive) {
                    if (c.isPlaying) {
                        _stato.value = _stato.value.copy(posizioneMs = c.currentPosition, durataMs = c.duration.coerceAtLeast(0))
                        if (++n % 40 == 0) salvaPosizione(c)
                    }
                    delay(250)
                }
            }
        }, ContextCompat.getMainExecutor(context))   // context.mainExecutor esiste solo da Android 9: su Android 8 l'app non si apriva
    }

    private fun conController(azione: (MediaController) -> Unit) {
        controller?.let(azione) ?: run { inAttesa += azione; collega() }
    }

    private fun aggiorna(p: Player) {
        _inAscolto.value = p.currentMediaItem?.mediaId
        _stato.value = StatoPlayer(
            brano = p.currentMediaItem?.let(Riproducibile::brano),
            inRiproduzione = p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING),
            inCaricamento = p.playbackState == Player.STATE_BUFFERING,
            posizioneMs = p.currentPosition, durataMs = p.duration.coerceAtLeast(0),
            haSuccessivo = p.hasNextMediaItem(), haPrecedente = p.hasPreviousMediaItem() || p.currentPosition > 3000,
            casuale = p.shuffleModeEnabled,
            ripeti = when (p.repeatMode) { Player.REPEAT_MODE_ALL -> Ripeti.TUTTO; Player.REPEAT_MODE_ONE -> Ripeti.UNO; else -> Ripeti.NO },
        )
    }

    private fun aggiornaCoda(p: Player) {
        val voci = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }.filter { Riproducibile.brano(it) != null }
        _coda.value = StatoCoda(voci.mapNotNull(Riproducibile::brano), p.currentMediaItemIndex,
            voci.map { Riproducibile.origine(it) == Riproducibile.Origine.RADIO })
    }

    // ---------------------------------------------------------------- Coda salvata

    private fun salvaCoda(p: Player) {
        val brani = (0 until p.mediaItemCount).mapNotNull { Riproducibile.brano(p.getMediaItemAt(it)) }
        val indice = p.currentMediaItemIndex; val pos = p.currentPosition
        salvataggio?.cancel()
        salvataggio = ambito.launch(Dispatchers.IO) {
            delay(500) // più cambi ravvicinati (riordino, aggiunte) = un solo salvataggio
            db.brani().inserisciSeMancano(brani.distinctBy { it.chiave() }.map { it.entita() })
            db.coda().sostituisci(brani.map { it.chiave() })
            preferenze.salvaPosizioneCoda(indice, pos)
        }
    }

    private fun salvaPosizione(p: Player) {
        val indice = p.currentMediaItemIndex; val pos = p.currentPosition
        ambito.launch(Dispatchers.IO) { preferenze.salvaPosizioneCoda(indice, pos) }
    }

    /** Alla riapertura: la coda di prima, ferma sul brano e sul punto in cui era (non parte da sola). */
    private fun ripristinaCoda(c: MediaController) = ambito.launch {
        val brani = withContext(Dispatchers.IO) {
            db.coda().voci().mapNotNull { v -> db.brani().trova(v.chiaveBrano)?.brano() }
        }
        if (brani.isEmpty()) return@launch
        val (indice, pos) = withContext(Dispatchers.IO) { preferenze.posizioneCoda() }
        withContext(Dispatchers.Main) {
            if (c.mediaItemCount > 0) return@withContext
            c.setMediaItems(brani.map(Riproducibile::voce), indice.coerceIn(0, brani.size - 1), pos.coerceAtLeast(0))
            c.prepare()
        }
    }

    // ---------------------------------------------------------------- Comandi

    /** Suona [brani] partendo da [indice]: i brani dopo diventano la coda. */
    fun suona(brani: List<Brano>, indice: Int = 0) = conController { c ->
        if (brani.isEmpty()) return@conController
        val i = indice.coerceIn(0, brani.size - 1)
        // Toccare di nuovo il brano che sta già suonando non lo fa ripartire da capo (26/11, riscontro di Claudio:
        // non si capiva che il brano era partito, lo si toccava ancora e ricominciava, cambiando anche tema).
        val giaInAscolto = c.currentMediaItem?.mediaId == Riproducibile.voce(brani[i]).mediaId &&
            c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED
        if (giaInAscolto) { if (!c.isPlaying) c.play(); return@conController }
        c.setMediaItems(brani.map(Riproducibile::voce), i, 0L)
        c.prepare(); c.play()
    }

    fun playPausa() = conController { c -> if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() } }
    fun successivo() = conController { it.seekToNextMediaItem() }
    fun precedente() = conController { it.seekToPrevious() }
    fun vaiA(ms: Long) = conController { it.seekTo(ms) }
    fun vaiAlBrano(indice: Int) = conController { c -> c.seekTo(indice, 0); if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
    fun suonaDopo(b: Brano) = conController { c -> c.addMediaItem((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), Riproducibile.voce(b)) }
    fun aggiungiInCoda(b: Brano) = aggiungiInCoda(listOf(b))

    /**
     * "In coda" (menu, trascinamento a destra, tasto degli album): subito dopo il brano in ascolto e dopo quelli già
     * messi in coda a mano, prima della radio. Con la coda vuota i brani diventano la coda.
     */
    fun aggiungiInCoda(brani: List<Brano>) = conController { c ->
        if (brani.isEmpty()) return@conController
        val voci = brani.map { Riproducibile.voce(it, Riproducibile.Origine.A_MANO) }
        val aMano = (0 until c.mediaItemCount).map { Riproducibile.origine(c.getMediaItemAt(it)) == Riproducibile.Origine.A_MANO }
        c.addMediaItems(it.fonoteca.sorgenti.Radio.posizioneInCoda(c.currentMediaItemIndex, aMano), voci)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
    }

    /** Come continua la musica a fine coda: stesso genere, stesso artista o spenta (scelta nella Coda). */
    val modoRadio = preferenze.modoRadio

    /**
     * "Radio da questo brano" (menu ⋯, richiesta di Claudio del 26/11): parte [b] e la radio continua nel modo [m],
     * che diventa anche la scelta della Coda.
     */
    fun avviaRadio(b: Brano, m: ModoRadio) {
        ambito.launch {
            preferenze.salvaModoRadio(m)
            withContext(Dispatchers.Main) { suona(listOf(b)) }
        }
    }

    /** Toglie dalla coda i brani aggiunti dalla radio dopo quello in ascolto; restano quelli messi a mano. */
    fun togliSuggerimenti() = conController { c -> togliRadioDopoIlCorrente(c) }

    private fun togliRadioDopoIlCorrente(c: MediaController): Boolean {
        val i = c.currentMediaItemIndex
        val radio = (c.mediaItemCount - 1 downTo i + 1).filter { Riproducibile.origine(c.getMediaItemAt(it)) == Riproducibile.Origine.RADIO }
        radio.forEach { c.removeMediaItem(it) }
        return radio.isNotEmpty()
    }

    /** Cambia la scelta e, se la radio sta già suonando, la rifà subito dal brano in ascolto (o la toglie, se spenta). */
    fun cambiaModoRadio(m: ModoRadio) {
        ambito.launch { preferenze.salvaModoRadio(m) }
        conController { c ->
            if (!togliRadioDopoIlCorrente(c) || m == ModoRadio.SPENTA) return@conController
            val seme = c.currentMediaItem?.let(Riproducibile::brano) ?: return@conController
            val presenti = (0 until c.mediaItemCount).mapNotNull { Riproducibile.brano(c.getMediaItemAt(it)) }
            ambito.launch {
                val nuovi = CostruttoreRadio.brani(seme, presenti, m, context.applicationContext as it.fonoteca.FonotecaApp).map { Riproducibile.voce(it, Riproducibile.Origine.RADIO) }
                if (nuovi.isNotEmpty()) withContext(Dispatchers.Main) { conController { it.addMediaItems(nuovi) } }
            }
        }
    }
    fun togli(indice: Int) = conController { c -> if (indice in 0 until c.mediaItemCount) c.removeMediaItem(indice) }
    fun sposta(da: Int, a: Int) = conController { c -> if (da != a && da in 0 until c.mediaItemCount && a in 0 until c.mediaItemCount) c.moveMediaItem(da, a) }
    fun casuale() = conController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cambiaRipeti() = conController { c ->
        c.repeatMode = when (c.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
    }

    /** Mescola i brani dopo quello in ascolto (quelli già sentiti restano dove sono). */
    fun mescolaIlResto() = conController { c ->
        val da = c.currentMediaItemIndex + 1
        val n = c.mediaItemCount
        if (n - da < 2) return@conController
        val resto = (da until n).map { c.getMediaItemAt(it) }.shuffled()
        c.replaceMediaItems(da, n, resto)
    }

    /** Svuota la coda tranne il brano in ascolto. */
    fun svuota() = conController { c ->
        val i = c.currentMediaItemIndex
        if (c.mediaItemCount == 0) return@conController
        if (i + 1 < c.mediaItemCount) c.removeMediaItems(i + 1, c.mediaItemCount)
        if (i > 0) c.removeMediaItems(0, i)
    }
}

val LocalRiproduzione = staticCompositionLocalOf<Riproduzione?> { null }
