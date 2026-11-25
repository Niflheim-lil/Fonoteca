package it.fonoteca.player

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import it.fonoteca.sorgenti.Brano
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class StatoPlayer(
    val brano: Brano? = null,
    val inRiproduzione: Boolean = false,
    val inCaricamento: Boolean = false,
    val posizioneMs: Long = 0,
    val durataMs: Long = 0,
    val haSuccessivo: Boolean = false,
    val haPrecedente: Boolean = false,
)

/**
 * Il collegamento tra l'interfaccia e il servizio di riproduzione (MediaController di Media3).
 * Si collega una volta sola per tutta l'app; lo stato arriva come flusso da mostrare nel mini player e nel player.
 */
class Riproduzione(private val context: Context, private val ambito: CoroutineScope) {
    private var controller: MediaController? = null
    private val _stato = MutableStateFlow(StatoPlayer())
    val stato: StateFlow<StatoPlayer> = _stato.asStateFlow()
    /** Chiamata a ogni cambio di brano (per la rotazione dei temi "a ogni brano" e, più avanti, la cronologia). */
    var alCambioBrano: ((Brano?) -> Unit)? = null
    private val inAttesa = mutableListOf<(MediaController) -> Unit>()

    fun collega() {
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, ServizioFonoteca::class.java))
        val futuro = MediaController.Builder(context, token).buildAsync()
        futuro.addListener({
            val c = futuro.get()
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = aggiorna(player)
                override fun onMediaItemTransition(voce: MediaItem?, motivo: Int) {
                    alCambioBrano?.invoke(voce?.let(Riproducibile::brano))
                }
            })
            aggiorna(c)
            inAttesa.forEach { it(c) }; inAttesa.clear()
            // La posizione cambia di continuo: la si legge 4 volte al secondo solo mentre suona.
            ambito.launch(Dispatchers.Main) {
                while (isActive) {
                    if (c.isPlaying) _stato.value = _stato.value.copy(posizioneMs = c.currentPosition, durataMs = c.duration.coerceAtLeast(0))
                    delay(250)
                }
            }
        }, context.mainExecutor)
    }

    private fun conController(azione: (MediaController) -> Unit) {
        controller?.let(azione) ?: run { inAttesa += azione; collega() }
    }

    private fun aggiorna(p: Player) {
        _stato.value = StatoPlayer(
            brano = p.currentMediaItem?.let(Riproducibile::brano),
            inRiproduzione = p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING),
            inCaricamento = p.playbackState == Player.STATE_BUFFERING,
            posizioneMs = p.currentPosition, durataMs = p.duration.coerceAtLeast(0),
            haSuccessivo = p.hasNextMediaItem(), haPrecedente = p.hasPreviousMediaItem() || p.currentPosition > 3000,
        )
    }

    /** Suona [brani] partendo da [indice]: i brani dopo diventano la coda. */
    fun suona(brani: List<Brano>, indice: Int = 0) = conController { c ->
        c.setMediaItems(brani.map(Riproducibile::voce), indice.coerceIn(0, (brani.size - 1).coerceAtLeast(0)), 0L)
        c.prepare(); c.play()
    }

    fun playPausa() = conController { c -> if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() } }
    fun successivo() = conController { it.seekToNextMediaItem() }
    fun precedente() = conController { it.seekToPrevious() }
    fun vaiA(ms: Long) = conController { it.seekTo(ms) }
    fun suonaDopo(b: Brano) = conController { c -> c.addMediaItem((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), Riproducibile.voce(b)) }
    fun aggiungiInCoda(b: Brano) = conController { c -> c.addMediaItem(Riproducibile.voce(b)) }
}

val LocalRiproduzione = staticCompositionLocalOf<Riproduzione?> { null }
