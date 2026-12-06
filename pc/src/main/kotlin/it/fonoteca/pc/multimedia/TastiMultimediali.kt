package it.fonoteca.pc.multimedia

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import it.fonoteca.player.Lettore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import javax.swing.SwingUtilities

/**
 * I tasti multimediali come li conosce Brotify. Windows distingue Play e Pausa (il tasto Play/Pausa della tastiera
 * arriva come l'uno o l'altro secondo lo stato mostrato), RegisterHotKey dà solo Play/Pausa. [parola] è quella del
 * socket (TASTO_MEDIA) e di STATO.
 */
enum class TastoMedia(val parola: String) {
    PLAY("play"), PAUSA("pausa"), PLAY_PAUSA("playpausa"), SUCCESSIVO("successivo"), PRECEDENTE("precedente"), STOP("stop");

    companion object {
        fun da(parola: String): TastoMedia? = entries.firstOrNull { it.parola.equals(parola.trim(), ignoreCase = true) }
    }
}

/** Da dove è arrivato un tasto: i controlli di Windows, i tasti presi con RegisterHotKey o il socket delle prove. */
enum class Provenienza(val parola: String) { WINDOWS("windows"), TASTI_PRESI("tasti presi"), SOCKET("socket") }

/**
 * Il tasto [t] sul lettore: la stessa strada del menu dell'area di notifica (Play/Pausa e Successivo lo chiamano
 * anche da lì). Play e Pausa non invertono: un Play mentre suona non mette in pausa. Brotify non ha un vero "fermo":
 * Stop mette in pausa e lascia il brano e il punto dove sono (come il telefono dopo una pausa lunga).
 */
fun Lettore.premi(t: TastoMedia) {
    val s = stato.value
    when (t) {
        TastoMedia.PLAY -> if (s.brano != null && !s.inRiproduzione) playPausa()
        TastoMedia.PAUSA, TastoMedia.STOP -> if (s.inRiproduzione) playPausa()
        TastoMedia.PLAY_PAUSA -> playPausa()
        TastoMedia.SUCCESSIVO -> successivo()
        TastoMedia.PRECEDENTE -> precedente()
    }
}

/** Com'è andata la presa dei tasti con RegisterHotKey: [nonPresi] li ha già registrati un'altra app. */
data class EsitoTasti(val presi: List<TastoMedia>, val nonPresi: List<TastoMedia>)

/**
 * I tasti multimediali di Brotify sul PC, fuori dal lettore (nel guscio, come l'area di notifica): i controlli
 * multimediali di Windows ([apriControlli], SMTC), accesi da [avvia], e, solo se la scelta del PC è accesa, i tasti
 * presi a tutte le altre app ([prendiTasti], RegisterHotKey). Ogni tasto, vero o del socket, passa da [ricevi]: si
 * annota e va al lettore sul thread dell'interfaccia ([suInterfaccia]). [smtcAttivo] ed [esitoTasti] li mostrano le
 * Impostazioni; nelle foto e nelle prove si danno a mano.
 */
@Stable
class TastiMultimediali(
    private val lettore: () -> Lettore? = { null },
    private val apriControlli: ((TastoMedia) -> Unit) -> ControlliMultimediali = { ControlliVuoti },
    private val apriPresa: (ricevi: (TastoMedia) -> Unit, esito: (EsitoTasti) -> Unit) -> AutoCloseable = { _, _ -> AutoCloseable {} },
    /** Il file della copertina da dare a Windows, o null (nessuna o non scaricabile). */
    private val copertina: suspend (String) -> java.io.File? = { null },
    private val suInterfaccia: (() -> Unit) -> Unit = { SwingUtilities.invokeLater(it) },
    private val diario: (String) -> Unit = {},
    smtcAttivo: Boolean = false,
    esitoTasti: EsitoTasti? = null,
) : AutoCloseable {
    /** Windows ha la sessione multimediale di Brotify (riquadro del volume, tasti instradati da Windows). */
    var smtcAttivo by mutableStateOf(smtcAttivo)
        private set

    /** null finché la scelta "Prendi i tasti" è spenta o la presa non ha ancora risposto. */
    var esitoTasti by mutableStateOf(esitoTasti)
        private set

    /** L'ultimo tasto ricevuto e da dove ("successivo (windows)"), per STATO. */
    @Volatile var ultimo: String? = null
        private set

    private var controlli: ControlliMultimediali = ControlliVuoti
    private var presa: AutoCloseable? = null
    private var generazionePresa = 0
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun ricevi(t: TastoMedia, da: Provenienza) {
        ultimo = "${t.parola} (${da.parola})"
        diario("tasto ${t.parola} da ${da.parola}")
        suInterfaccia { lettore()?.premi(t) }
    }

    /**
     * Apre i controlli di Windows e li tiene allineati al lettore: brano, stato e posizione a ogni cambio, la copertina
     * appena il suo file è pronto. Una volta sola, prima che la finestra si apra (Main) o dal thread dell'interfaccia.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun avvia() {
        val l = lettore() ?: return
        val inizio = System.nanoTime()
        controlli = apriControlli { ricevi(it, Provenienza.WINDOWS) }
        smtcAttivo = controlli.attivi
        val ms = (System.nanoTime() - inizio) / 1_000_000
        diario(if (controlli.attivi) "controlli multimediali di Windows attivi ($ms ms)" else "controlli multimediali di Windows non disponibili")
        if (!controlli.attivi) return
        val copertine = l.stato.map { it.brano?.copertina }.distinctUntilChanged()
            .mapLatest { url -> url to url?.let { runCatching { copertina(it) }.getOrNull() } }
            .onStart { emit(null to null) }
        ambito.launch {
            l.stato.combine(copertine) { s, (url, file) -> infoMultimediali(s, file.takeIf { url == s.brano?.copertina }) }
                .distinctUntilChanged()
                .collect { controlli.mostra(it) }
        }
    }

    /** Accende o spegne la presa dei tasti (la scelta delle Impostazioni); l'esito arriva sul thread dell'interfaccia. */
    fun prendiTasti(acceso: Boolean) {
        if (acceso == (presa != null)) return
        if (!acceso) {
            presa?.close(); presa = null; esitoTasti = null; generazionePresa++
            diario("tasti multimediali lasciati alle altre app")
            return
        }
        val mia = ++generazionePresa
        presa = apriPresa({ ricevi(it, Provenienza.TASTI_PRESI) }) { e ->
            fun elenco(t: List<TastoMedia>) = t.joinToString { it.parola }.ifEmpty { "nessuno" }
            diario("tasti presi: ${elenco(e.presi)}; non presi: ${elenco(e.nonPresi)}")
            suInterfaccia { if (presa != null && mia == generazionePresa) esitoTasti = e }
        }
    }

    /** All'uscita: la sessione di Windows si chiude, i tasti tornano alle altre app, i thread finiscono. */
    override fun close() {
        ambito.cancel()
        presa?.close(); presa = null
        controlli.close()
    }
}
