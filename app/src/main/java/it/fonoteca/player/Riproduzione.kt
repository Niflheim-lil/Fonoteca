package it.fonoteca.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import it.fonoteca.sorgenti.ModoRadio
import androidx.media3.session.SessionToken
import it.fonoteca.Registro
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

/**
 * Il collegamento tra l'interfaccia e il servizio di riproduzione (MediaController di Media3): il [Lettore] del telefono.
 * Si collega una volta sola per tutta l'app. Salva coda e posizione, e le ritrova alla riapertura (compito 7).
 */
class Riproduzione(
    private val context: Context,
    private val ambito: CoroutineScope,
    private val db: FonotecaDb,
    private val preferenze: Preferenze,
) : Lettore {
    private var controller: MediaController? = null
    private val _stato = MutableStateFlow(StatoPlayer())
    override val stato: StateFlow<StatoPlayer> = _stato.asStateFlow()
    private val _coda = MutableStateFlow(StatoCoda())
    override val coda: StateFlow<StatoCoda> = _coda.asStateFlow()

    /** La chiave ("yt:…", "sc:…") del brano in ascolto, per evidenziarlo nelle liste; cambia solo quando cambia brano. */
    private val _inAscolto = MutableStateFlow<String?>(null)
    override val inAscolto: StateFlow<String?> = _inAscolto.asStateFlow()

    /** Chiamata a ogni cambio di brano (rotazione dei temi "a ogni brano", cronologia degli ascolti). */
    override val alCambioBrano = mutableListOf<(Brano?) -> Unit>()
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
            giroPosizione = ambito.launch(Dispatchers.Main) {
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

    private var giroPosizione: Job? = null

    /**
     * Stacca il controller dal servizio, che lo chiede quando l'app viene chiusa dalle recenti senza musica (R1): finché
     * resta collegato il servizio non si chiude e la notifica non sparisce. Prima salva la posizione; la riapertura
     * (o il primo comando) si ricollega e, se il servizio è ripartito da zero, ritrova la coda salvata.
     */
    fun stacca() {
        val c = controller ?: return
        salvaPosizione(c)
        giroPosizione?.cancel(); giroPosizione = null
        controller = null
        c.release()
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
        val daRadio = voci.map { Riproducibile.origine(it) == Riproducibile.Origine.RADIO }
        _coda.value = StatoCoda(voci.mapNotNull(Riproducibile::brano), p.currentMediaItemIndex, daRadio)
        if (CodaRadio.daTogliere(p.currentMediaItemIndex, daRadio).isNotEmpty()) guida.radioArrivata()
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
    override fun suona(brani: List<Brano>, indice: Int) = conController { c ->
        if (brani.isEmpty()) return@conController
        val i = indice.coerceIn(0, brani.size - 1)
        // Toccare di nuovo il brano che sta già suonando non lo fa ripartire da capo (26/11, riscontro di Claudio:
        // non si capiva che il brano era partito, lo si toccava ancora e ricominciava, cambiando anche tema).
        val giaInAscolto = c.currentMediaItem?.mediaId == Riproducibile.voce(brani[i]).mediaId &&
            c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED
        if (giaInAscolto) { if (!c.isPlaying) c.play(); return@conController }
        guida.ferma()
        c.setMediaItems(brani.map(Riproducibile::voce), i, 0L)
        c.prepare(); c.play()
    }

    override fun playPausa() = conController { c -> if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() } }
    override fun successivo() = conController { it.seekToNextMediaItem() }
    override fun precedente() = conController { it.seekToPrevious() }
    override fun vaiA(ms: Long) = conController { it.seekTo(ms) }
    override fun vaiAlBrano(indice: Int) = conController { c -> c.seekTo(indice, 0); if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
    override fun suonaDopo(b: Brano) = conController { c -> c.addMediaItem((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), Riproducibile.voce(b)) }
    override fun aggiungiInCoda(b: Brano) = aggiungiInCoda(listOf(b))

    /**
     * "In coda" (menu, trascinamento a destra, tasto degli album): subito dopo il brano in ascolto e dopo quelli già
     * messi in coda a mano, prima della radio. Con la coda vuota i brani diventano la coda.
     */
    override fun aggiungiInCoda(brani: List<Brano>) = conController { c ->
        if (brani.isEmpty()) return@conController
        val voci = brani.map { Riproducibile.voce(it, Riproducibile.Origine.A_MANO) }
        val aMano = (0 until c.mediaItemCount).map { Riproducibile.origine(c.getMediaItemAt(it)) == Riproducibile.Origine.A_MANO }
        c.addMediaItems(it.fonoteca.sorgenti.Radio.posizioneInCoda(c.currentMediaItemIndex, aMano), voci)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
    }

    /** Come continua la musica a fine coda: stesso genere, stesso artista o spenta (scelta nella Coda). */
    override val modoRadio = preferenze.modoRadio

    /**
     * "Radio da questo brano" (menu ⋯, richiesta di Claudio del 26/11): parte [b] e la radio continua nel modo [m],
     * che diventa anche la scelta della Coda.
     */
    override fun avviaRadio(b: Brano, m: ModoRadio) {
        ambito.launch { preferenze.salvaModoRadio(m) }
        ambito.launch(Dispatchers.Main) { suona(listOf(b)) }
    }

    /** Toglie dalla coda i brani aggiunti dalla radio dopo quello in ascolto; restano quelli messi a mano. */
    override fun togliSuggerimenti() = conController { c -> guida.ferma(); togliRadioDopoIlCorrente(c) }

    private fun togliRadioDopoIlCorrente(c: MediaController) {
        val daRadio = (0 until c.mediaItemCount).map { Riproducibile.origine(c.getMediaItemAt(it)) == Riproducibile.Origine.RADIO }
        CodaRadio.daTogliere(c.currentMediaItemIndex, daRadio).forEach { c.removeMediaItem(it) }
    }

    /** Le ricostruzioni della radio dopo un cambio di modo: una sola valida alla volta (compito 59). */
    private val guida = GuidaRadio()
    override val ricercaRadio = guida.stato
    private var lavoroRadio: Job? = null

    /**
     * Cambia la scelta e rifà subito i brani della radio dal brano in ascolto (compito 59, Claudio: "la coda quando
     * cambi sezione deve aggiornarsi, sennò è inutile"), anche se dopo non ce n'erano: prima succedeva solo se c'erano
     * già brani della radio da togliere. I brani scelti dall'utente restano sopra. Mentre si cercano la Coda lo dice;
     * un cambio nuovo, la radio spenta o una coda nuova annullano la ricostruzione in corso ([GuidaRadio]).
     */
    override fun cambiaModoRadio(m: ModoRadio) {
        ambito.launch { preferenze.salvaModoRadio(m) }
        conController { c ->
            lavoroRadio?.cancel()
            togliRadioDopoIlCorrente(c)
            val seme = c.currentMediaItem?.let(Riproducibile::brano)
            if (m == ModoRadio.SPENTA || seme == null) { guida.ferma(); return@conController }
            val turno = guida.inizia(m, seme)
            val presenti = (0 until c.mediaItemCount).mapNotNull { Riproducibile.brano(c.getMediaItemAt(it)) }
            lavoroRadio = ambito.launch {
                val nuovi = try { CostruttoreRadio.brani(seme, presenti, m, db) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { Registro.w("Radio", "Radio non rifatta: ${e.message}"); emptyList() }
                withContext(Dispatchers.Main) {
                    if (!guida.arrivati(turno, nuovi.size)) return@withContext
                    conController { c2 ->
                        // Intanto la radio a fine coda può averne aggiunti altri (ServizioFonoteca): si tengono solo questi.
                        togliRadioDopoIlCorrente(c2)
                        val gia = (0 until c2.mediaItemCount).map { c2.getMediaItemAt(it).mediaId }.toSet()
                        val voci = nuovi.map { Riproducibile.voce(it, Riproducibile.Origine.RADIO) }.filter { it.mediaId !in gia }
                        // La riga dell'attesa sparisce quando la coda li mostra (aggiornaCoda); se erano già tutti in coda, subito.
                        if (voci.isEmpty()) guida.ferma() else c2.addMediaItems(voci)
                    }
                }
            }
        }
    }
    override fun togli(indice: Int) = conController { c -> if (indice in 0 until c.mediaItemCount) c.removeMediaItem(indice) }
    override fun sposta(da: Int, a: Int) = conController { c -> if (da != a && da in 0 until c.mediaItemCount && a in 0 until c.mediaItemCount) c.moveMediaItem(da, a) }
    override fun casuale() = conController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    override fun cambiaRipeti() = conController { c ->
        c.repeatMode = when (c.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
    }

    /** Mescola i brani dopo quello in ascolto (quelli già sentiti restano dove sono). */
    override fun mescolaIlResto() = conController { c ->
        val da = c.currentMediaItemIndex + 1
        val n = c.mediaItemCount
        if (n - da < 2) return@conController
        val resto = (da until n).map { c.getMediaItemAt(it) }
        val ordine = CodaRadio.mescola(resto.map { Riproducibile.origine(it) == Riproducibile.Origine.RADIO })
        c.replaceMediaItems(da, n, ordine.map { resto[it] })
    }

    /** Svuota la coda tranne il brano in ascolto. */
    override fun svuota() = conController { c ->
        guida.ferma()
        val i = c.currentMediaItemIndex
        if (c.mediaItemCount == 0) return@conController
        if (i + 1 < c.mediaItemCount) c.removeMediaItems(i + 1, c.mediaItemCount)
        if (i > 0) c.removeMediaItems(0, i)
    }
}
