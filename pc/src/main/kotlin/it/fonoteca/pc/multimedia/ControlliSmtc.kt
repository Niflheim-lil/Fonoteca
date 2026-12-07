package it.fonoteca.pc.multimedia

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.WString
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * I controlli multimediali di Windows (SMTC) con SMTCAdapter.dll (il sorgente di JMTC 0.0.3 ricompilato per Brotify,
 * [DllSmtc]): la DLL crea un MediaPlayer di WinRT e ne usa i controlli, così Windows mostra Brotify nel riquadro del
 * volume e le manda i tasti multimediali quando è l'ultima app che ha suonato, senza toglierli alle altre.
 * Tutte le chiamate alla DLL passano da un thread solo (brotify-smtc), che non ha COM già inizializzato in un altro
 * modo (la DLL lo vuole multi-thread); [mostra] lascia lì solo l'ultimo stato, così i 4 aggiornamenti al secondo del
 * lettore non fanno coda.
 */
class ControlliSmtc internal constructor(
    private val esecutore: ExecutorService,
    private val dll: AdattatoreSmtc,
    private val diario: (String) -> Unit,
) : ControlliMultimediali {
    override val attivi = true
    private val inAttesa = AtomicReference<InfoMultimediali?>(null)
    private var mostrata: InfoMultimediali? = null
    private var linea: InfoMultimediali? = null
    private var lineaAlle = 0L

    override fun mostra(info: InfoMultimediali) {
        if (inAttesa.getAndSet(info) != null) return
        runCatching { esecutore.execute { inAttesa.getAndSet(null)?.let(::applica) } }
    }

    private fun applica(i: InfoMultimediali) = try {
        val prima = mostrata
        if (prima == null || prima.chiave != i.chiave || prima.titolo != i.titolo || prima.artista != i.artista ||
            prima.album != i.album || prima.copertina != i.copertina) {
            // Prima si svuota tutto (album e copertina del brano di prima compresi), poi si scrive il brano nuovo.
            dll.reset()
            if (i.riproduzione != Riproduzione.NIENTE) {
                dll.setMediaType(MUSICA)
                dll.setMusicTitle(WString(i.titolo))
                dll.setMusicArtist(WString(i.artista))
                if (i.album.isNotEmpty()) dll.setMusicAlbumTitle(WString(i.album))
                i.copertina?.let { if (!copertina(it)) diario("copertina non letta da Windows: ${it.name}") }
            }
            dll.update()
        }
        if (prima == null || prima.riproduzione != i.riproduzione || prima.successivo != i.successivo) {
            val c = i.riproduzione != Riproduzione.NIENTE
            dll.setPlayEnabled(c); dll.setPauseEnabled(c); dll.setStopEnabled(c); dll.setPreviousEnabled(c)
            dll.setNextEnabled(c && i.successivo)
            dll.setPlaybackState(when (i.riproduzione) { Riproduzione.SUONA -> SUONA; Riproduzione.PAUSA -> IN_PAUSA; Riproduzione.NIENTE -> CHIUSA })
        }
        val adesso = System.nanoTime() / 1_000_000
        if (i.riproduzione != Riproduzione.NIENTE && lineaDaAggiornare(linea, i, adesso - lineaAlle)) {
            // Il brano non si scorre dal riquadro di Windows (non c'è un setOnSeek): niente barra trascinabile.
            dll.setTimelineProperties(0L, i.durataMs, 0L, 0L)
            dll.setPosition(i.posizioneMs.coerceIn(0L, i.durataMs.coerceAtLeast(0L)))
            linea = i; lineaAlle = adesso
        }
        mostrata = i
    } catch (e: Exception) {
        diario("controlli di Windows non aggiornati: $e")
    }

    /**
     * La copertina dal file [f]: la DLL la apre con StorageFile.GetFileFromPathAsync, che vuole un percorso (JMTC le
     * passava un indirizzo file:/ e poi aspettava senza fine). true se Windows l'ha letta entro 2 secondi.
     */
    private fun copertina(f: File): Boolean {
        dll.setThumbnail(WString(f.absolutePath))
        val fine = System.nanoTime() + 2_000_000_000L
        while (System.nanoTime() < fine) {
            if (dll.thumbnailLoaded().toInt() != 0) return true
            Thread.sleep(5)
        }
        return false
    }

    override fun close() {
        inAttesa.set(null)
        runCatching {
            esecutore.submit { dll.setPlaybackState(CHIUSA); dll.reset(); dll.update(); dll.setEnabled(false) }.get(2, TimeUnit.SECONDS)
        }.onFailure { diario("sessione di Windows non chiusa: $it") }
        esecutore.shutdownNow()
        esecutore.awaitTermination(2, TimeUnit.SECONDS)
    }

    companion object {
        // MediaPlaybackStatus e MediaPlaybackType come li numera la DLL.
        private const val CHIUSA = 0
        private const val IN_PAUSA = 1
        private const val SUONA = 3
        private const val MUSICA = 0

        /** I pulsanti tenuti vivi finché c'è il processo: la DLL li chiama da un thread di Windows. */
        private val pulsanti = mutableListOf<Pulsante>()

        /**
         * I controlli di Windows con i pulsanti mandati a [premuto]; [ControlliVuoti] fuori da Windows, se la DLL non si
         * carica o se il suo init non riesce (in quel caso lo dice il [diario] e Brotify va avanti senza). Si apre una
         * volta per processo. [carica] e [windows] servono alle prove (DLL finta).
         */
        internal fun apri(
            premuto: (TastoMedia) -> Unit,
            diario: (String) -> Unit = {},
            carica: () -> AdattatoreSmtc = ::caricaDll,
            windows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows"),
        ): ControlliMultimediali {
            if (!windows) return ControlliVuoti
            val esecutore = Executors.newSingleThreadExecutor { Thread(it, "brotify-smtc").apply { isDaemon = true } }
            return try {
                val dll = esecutore.submit(Callable { prepara(premuto, carica) }).get(5, TimeUnit.SECONDS)
                ControlliSmtc(esecutore, dll, diario)
            } catch (e: Throwable) {
                diario("controlli multimediali di Windows non disponibili: ${e.cause ?: e}")
                esecutore.shutdownNow()
                ControlliVuoti
            }
        }

        /** La DLL delle risorse, estratta e controllata da [DllSmtc], caricata dal suo percorso. */
        private fun caricaDll(): AdattatoreSmtc = Native.load(DllSmtc.estrai().absolutePath, AdattatoreSmtc::class.java)

        /** Carica la DLL, crea la sessione (init, che dice se è riuscito) e collega i pulsanti. */
        private fun prepara(premuto: (TastoMedia) -> Unit, carica: () -> AdattatoreSmtc): AdattatoreSmtc {
            val dll = carica()
            val esito = dll.init()
            check(esito == 0) { "init della DLL non riuscito (HRESULT 0x%08X)".format(esito) }
            // Una classe vera per ogni pulsante (non una lambda): JNA ne legge il metodo con la riflessione.
            fun pulsante(t: TastoMedia): Pulsante = object : Pulsante { override fun invoke() = premuto(t) }
                .also { synchronized(pulsanti) { pulsanti += it } }
            dll.setOnPlay(pulsante(TastoMedia.PLAY))
            dll.setOnPause(pulsante(TastoMedia.PAUSA))
            dll.setOnStop(pulsante(TastoMedia.STOP))
            dll.setOnNext(pulsante(TastoMedia.SUCCESSIVO))
            dll.setOnPrevious(pulsante(TastoMedia.PRECEDENTE))
            dll.setEnabled(true)
            dll.setPlayEnabled(false); dll.setPauseEnabled(false)
            return dll
        }
    }
}

/** Un pulsante premuto nei controlli di Windows (void (*)() della DLL). */
interface Pulsante : Callback {
    fun invoke()
}

/**
 * Le funzioni di SMTCAdapter.dll che usa Brotify (pc/nativo/smtc/SMTCAdapter.h). Un bool C++ di ritorno è un byte;
 * init restituisce 0 se riuscito, altrimenti il codice HRESULT dell'errore.
 */
internal interface AdattatoreSmtc : Library {
    fun init(): Int
    fun setOnPlay(c: Pulsante)
    fun setOnPause(c: Pulsante)
    fun setOnStop(c: Pulsante)
    fun setOnNext(c: Pulsante)
    fun setOnPrevious(c: Pulsante)
    fun setEnabled(acceso: Boolean)
    fun setPlayEnabled(acceso: Boolean)
    fun setPauseEnabled(acceso: Boolean)
    fun setStopEnabled(acceso: Boolean)
    fun setNextEnabled(acceso: Boolean)
    fun setPreviousEnabled(acceso: Boolean)
    fun setPlaybackState(stato: Int)
    fun setTimelineProperties(inizio: Long, fine: Long, cercaDa: Long, cercaFino: Long)
    fun setPosition(ms: Long)
    fun update()
    fun reset()
    fun setMediaType(tipo: Int)
    fun setThumbnail(percorso: WString)
    fun thumbnailLoaded(): Byte
    fun setMusicTitle(titolo: WString)
    fun setMusicArtist(artista: WString)
    fun setMusicAlbumTitle(album: WString)
}
