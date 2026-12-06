package it.fonoteca.pc.multimedia

import com.sun.jna.LastErrorException
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** I tasti multimediali di Windows (codici VK_MEDIA_*) e il tasto di Brotify per ognuno. */
val TASTI_DI_WINDOWS: Map<Int, TastoMedia> = mapOf(
    0xB3 to TastoMedia.PLAY_PAUSA,
    0xB0 to TastoMedia.SUCCESSIVO,
    0xB1 to TastoMedia.PRECEDENTE,
    0xB2 to TastoMedia.STOP,
)

/** Il numero con cui si registra il tasto [vk] (fra 1 e 0xBFFF, come chiede RegisterHotKey per un'applicazione). */
fun numeroDelTasto(vk: Int): Int = TASTI_DI_WINDOWS.keys.indexOf(vk) + 1

/** Il tasto che Windows ha mandato con il numero [numero] di WM_HOTKEY, o null se non è uno dei nostri. */
fun tastoDelNumero(numero: Int): TastoMedia? = TASTI_DI_WINDOWS.values.elementAtOrNull(numero - 1)

/**
 * Il ripiego senza i controlli di Windows: i tasti multimediali presi con RegisterHotKey (MOD_NOREPEAT, niente
 * ripetizioni tenendo premuto). Finché Brotify è aperto Windows li manda solo a lei: le altre app (browser, Spotify)
 * non li ricevono più. Un tasto già preso da un'altra app non si può prendere: lo dice [esito]. La registrazione, il
 * ciclo dei messaggi e la restituzione dei tasti stanno su un thread solo (brotify-tasti), come vuole Windows; [close]
 * lo ferma con WM_QUIT e lo aspetta.
 */
class TastiPresi private constructor(
    private val premuto: (TastoMedia) -> Unit,
    private val esito: (EsitoTasti) -> Unit,
    private val diario: (String) -> Unit,
) : AutoCloseable {
    private val pronto = CountDownLatch(1)
    @Volatile private var idFilo = 0
    private val filo = Thread(::ciclo, "brotify-tasti").apply { isDaemon = true }

    private fun ciclo() {
        val presi = mutableListOf<Int>()
        val nonPresi = mutableListOf<Int>()
        try {
            try {
                idFilo = KERNEL32.GetCurrentThreadId()
                // Una prima occhiata ai messaggi crea la coda del thread: senza, un WM_QUIT mandato da close() prima del
                // primo GetMessageW andrebbe perso.
                USER32.PeekMessageW(MessaggioWindows(), null, 0, 0, PM_NOREMOVE)
                TASTI_DI_WINDOWS.keys.forEach { vk ->
                    val errore = registra(vk, numeroDelTasto(vk))
                    if (errore == null) presi += vk
                    else { nonPresi += vk; diario("tasto ${TASTI_DI_WINDOWS[vk]?.parola} non preso: errore $errore") }
                }
            } finally {
                pronto.countDown()
            }
            esito(EsitoTasti(presi.map(TASTI_DI_WINDOWS::getValue), nonPresi.map(TASTI_DI_WINDOWS::getValue)))
            val msg = MessaggioWindows()
            while (USER32.GetMessageW(msg, null, 0, 0) > 0) {
                if (msg.message == WM_HOTKEY) tastoDelNumero(msg.wParam.toInt())?.let(premuto)
            }
        } catch (e: Throwable) {
            diario("tasti multimediali non presi: $e")
            if (presi.isEmpty()) esito(EsitoTasti(emptyList(), TASTI_DI_WINDOWS.values.toList()))
        } finally {
            presi.forEach { USER32.UnregisterHotKey(null, numeroDelTasto(it)) }
        }
    }

    override fun close() {
        pronto.await(2, TimeUnit.SECONDS)
        if (idFilo != 0) USER32.PostThreadMessageW(idFilo, WM_QUIT, 0L, 0L)
        filo.join(2_000)
        if (filo.isAlive) diario("il thread dei tasti presi non si è fermato")
    }

    companion object {
        /** Prende i tasti; fuori da Windows o se JNA non va, non prende niente e lo dice in [esito]. */
        fun prendi(premuto: (TastoMedia) -> Unit, esito: (EsitoTasti) -> Unit, diario: (String) -> Unit = {}): AutoCloseable {
            val nessuno = EsitoTasti(emptyList(), TASTI_DI_WINDOWS.values.toList())
            if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) { esito(nessuno); return AutoCloseable {} }
            return try {
                TastiPresi(premuto, esito, diario).also { it.filo.start() }
            } catch (e: Throwable) {
                diario("tasti multimediali non presi: $e")
                esito(nessuno)
                AutoCloseable {}
            }
        }

        /**
         * Registra il tasto [vk] col [numero] per questo thread: null se è preso, altrimenti il codice di errore di Windows (1409 se
         * lo ha già un'altra app). JNA salva l'ultimo errore solo per le funzioni che dichiarano LastErrorException.
         */
        internal fun registra(vk: Int, numero: Int): Int? = try {
            USER32.RegisterHotKey(null, numero, MOD_NOREPEAT, vk)
            null
        } catch (e: LastErrorException) {
            e.errorCode
        }

        internal fun lascia(numero: Int) { USER32.UnregisterHotKey(null, numero) }

        private const val PM_NOREMOVE = 0
        private const val MOD_NOREPEAT = 0x4000
        private const val WM_HOTKEY = 0x0312
        private const val WM_QUIT = 0x0012
        private val USER32 by lazy { Native.load("user32", User32Tasti::class.java) }
        private val KERNEL32 by lazy { Native.load("kernel32", Kernel32Tasti::class.java) }
    }
}

/** Le funzioni di user32 che servono ai tasti presi (Windows a 64 bit: WPARAM e LPARAM sono di 8 byte). */
@Suppress("FunctionName")
internal interface User32Tasti : Library {
    @Throws(LastErrorException::class)
    fun RegisterHotKey(hWnd: Pointer?, id: Int, fsModifiers: Int, vk: Int): Boolean
    fun UnregisterHotKey(hWnd: Pointer?, id: Int): Boolean
    fun GetMessageW(msg: MessaggioWindows, hWnd: Pointer?, min: Int, max: Int): Int
    fun PeekMessageW(msg: MessaggioWindows, hWnd: Pointer?, min: Int, max: Int, rimuovi: Int): Boolean
    fun PostThreadMessageW(idThread: Int, msg: Int, wParam: Long, lParam: Long): Boolean
}

@Suppress("FunctionName")
internal interface Kernel32Tasti : Library {
    fun GetCurrentThreadId(): Int
}

/** MSG di Windows, letto da GetMessageW. */
@Structure.FieldOrder("hwnd", "message", "wParam", "lParam", "time", "x", "y", "lPrivate")
class MessaggioWindows : Structure() {
    @JvmField var hwnd: Pointer? = null
    @JvmField var message: Int = 0
    @JvmField var wParam: Long = 0
    @JvmField var lParam: Long = 0
    @JvmField var time: Int = 0
    @JvmField var x: Int = 0
    @JvmField var y: Int = 0
    @JvmField var lPrivate: Int = 0
}
