package it.fonoteca.pc.scatti

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import kotlin.math.roundToInt

/**
 * Quello che la finestra dà da sé e la scena senza schermo no: ciclo di vita (attivo), ViewModel (vivono quanto la
 * scena, come nella finestra) e il gesto indietro, con un ingresso diretto al posto del tasto Esc della finestra.
 */
class ProprietariFinti : LifecycleOwner, ViewModelStoreOwner, NavigationEventDispatcherOwner {
    private val registro = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    override val lifecycle: Lifecycle get() = registro
    override val viewModelStore = ViewModelStore()
    val indietro = DirectNavigationEventInput()
    override val navigationEventDispatcher = NavigationEventDispatcher().apply { addInput(indietro) }

    fun chiudi() {
        registro.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
        navigationEventDispatcher.dispose()
    }
}

/**
 * Una finestra di [larghezzaDp] x [altezzaDp] dp alla [densita] data, resa in memoria con ImageComposeScene. Tutto gira
 * sul thread di Swing, come nella finestra vera: composizione, effetti, ViewModel e Coil stanno sullo stesso filo.
 */
class ScenaSenzaSchermo(larghezzaDp: Int, altezzaDp: Int, densita: Float, contenuto: @Composable () -> Unit) : AutoCloseable {
    val proprietari = ProprietariFinti()
    private val altezzaPx = (altezzaDp * densita).roundToInt()
    private var tempoNs = 0L
    private val scena: ImageComposeScene = suSwing {
        ImageComposeScene((larghezzaDp * densita).roundToInt(), (altezzaDp * densita).roundToInt(), Density(densita), Dispatchers.Main) {
            CompositionLocalProvider(
                LocalLifecycleOwner provides proprietari,
                LocalViewModelStoreOwner provides proprietari,
                LocalNavigationEventDispatcherOwner provides proprietari,
                content = contenuto,
            )
        }
    }

    /**
     * Rende fotogrammi finché la scena non chiede più di ridisegnare per [quieteMs] di tempo vero (il lavoro in
     * sottofondo, database e copertine, ha il tempo di arrivare); il tempo delle animazioni avanza di [passoMs] a
     * fotogramma, fino a [tettoMs] di tempo virtuale. Per le prove, che guardano i testi e non l'immagine.
     */
    fun assesta(tettoMs: Long = 4_000, passoMs: Long = 50, quieteMs: Long = 300) = fotogrammaAssestato(tettoMs, passoMs, quieteMs).close()

    /**
     * Come [assesta], e restituisce l'ultimo fotogramma. Ogni fotogramma vive nella memoria nativa di Skia, che il
     * garbage collector libera di rado: quelli scartati si chiudono subito, l'ultimo lo chiude chi lo riceve.
     */
    fun fotogrammaAssestato(tettoMs: Long = 4_000, passoMs: Long = 50, quieteMs: Long = 300): Image {
        var immagine = rendi()
        val fine = tempoNs + tettoMs * 1_000_000
        var quieto = 0L
        while (tempoNs < fine && quieto < quieteMs) {
            Thread.sleep(PAUSA_MS)
            val daRifare = suSwing { Snapshot.sendApplyNotifications(); scena.hasInvalidations() }
            if (daRifare) {
                quieto = 0
                tempoNs += passoMs * 1_000_000
                val nuova = rendi()
                immagine.close()
                immagine = nuova
            } else quieto += PAUSA_MS
        }
        return immagine
    }

    private fun rendi(): Image = suSwing { scena.render(tempoNs) }

    /**
     * Un tasto premuto e lasciato. Esc che nessuno prende diventa "indietro", come nella finestra. Il costruttore degli
     * eventi da tastiera è un'API interna di Compose: va bene per uno strumento di prova legato alla stessa versione.
     */
    @OptIn(InternalComposeUiApi::class)
    fun premi(tasto: Key): Boolean = suSwing {
        val preso = scena.sendKeyEvent(KeyEvent(tasto, KeyEventType.KeyDown))
        scena.sendKeyEvent(KeyEvent(tasto, KeyEventType.KeyUp))
        if (!preso && tasto == Key.Escape) proprietari.indietro.backCompleted()
        preso
    }

    /** Clic sinistro al centro del primo nodo che mostra [testo] o che ha [testo] come descrizione (i tasti a icona). */
    @OptIn(ExperimentalComposeUiApi::class)
    fun clicSu(testo: String) = suSwing {
        val nodo = nodi().first { testo in testiDi(it) || testo in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        val centro = nodo.boundsInRoot.center
        scena.sendPointerEvent(PointerEventType.Move, centro)
        scena.sendPointerEvent(PointerEventType.Press, centro)
        scena.sendPointerEvent(PointerEventType.Release, centro)
    }

    /**
     * Un tasto premuto e lasciato con i modificatori, passato prima a [finestra] come fa onPreviewKeyEvent della finestra
     * vera: se lei lo prende non arriva a chi ha il fuoco. True se qualcuno l'ha preso.
     */
    @OptIn(InternalComposeUiApi::class)
    fun premi(tasto: Key, ctrl: Boolean = false, maiusc: Boolean = false, alt: Boolean = false, finestra: (KeyEvent) -> Boolean): Boolean = suSwing {
        val giu = KeyEvent(tasto, KeyEventType.KeyDown, isCtrlPressed = ctrl, isAltPressed = alt, isShiftPressed = maiusc)
        val su = KeyEvent(tasto, KeyEventType.KeyUp, isCtrlPressed = ctrl, isAltPressed = alt, isShiftPressed = maiusc)
        val preso = finestra(giu) || scena.sendKeyEvent(giu)
        if (!finestra(su)) scena.sendKeyEvent(su)
        preso
    }

    /** Il centro del primo nodo che mostra [testo] o che lo ha come descrizione. */
    fun centroDi(testo: String): Offset = suSwing {
        nodi().first { testo in testiDi(it) || testo in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }.boundsInRoot.center
    }

    /** I riquadri di tutti i testi uguali a [testo], nell'ordine della composizione (quello sopra gli altri è l'ultimo). */
    fun riquadriDi(testo: String): List<Rect> = suSwing { nodi().filter { testo in testiDi(it) }.map { it.boundsInRoot } }

    /** Il mouse si sposta sopra [testo] senza premere (il passaggio del mouse). */
    @OptIn(ExperimentalComposeUiApi::class)
    fun passaSopra(testo: String) {
        val punto = centroDi(testo)
        suSwing { scena.sendPointerEvent(PointerEventType.Move, punto) }
    }

    /** Un clic sinistro in [punto] all'istante [ms] (per i doppi clic, due clic vicini nel tempo). */
    @OptIn(ExperimentalComposeUiApi::class)
    fun clicIn(punto: Offset, ms: Long = System.currentTimeMillis()) = suSwing {
        val premuto = PointerButtons(isPrimaryPressed = true)
        scena.sendPointerEvent(PointerEventType.Move, punto, timeMillis = ms)
        scena.sendPointerEvent(PointerEventType.Press, punto, timeMillis = ms, buttons = premuto, button = PointerButton.Primary)
        scena.sendPointerEvent(PointerEventType.Release, punto, timeMillis = ms + 40, buttons = PointerButtons(), button = PointerButton.Primary)
    }

    /** Doppio clic sinistro al centro di [testo]. */
    fun doppioClicSu(testo: String) {
        val punto = centroDi(testo)
        val ora = System.currentTimeMillis()
        clicIn(punto, ora)
        clicIn(punto, ora + 120)
    }

    /** Clic destro al centro di [testo]. */
    @OptIn(ExperimentalComposeUiApi::class)
    fun clicDestroSu(testo: String) {
        val punto = centroDi(testo)
        suSwing {
            scena.sendPointerEvent(PointerEventType.Move, punto)
            scena.sendPointerEvent(PointerEventType.Press, punto, buttons = PointerButtons(isSecondaryPressed = true), button = PointerButton.Secondary)
            scena.sendPointerEvent(PointerEventType.Release, punto, buttons = PointerButtons(), button = PointerButton.Secondary)
        }
    }

    /**
     * Trascina col tasto sinistro dal centro di [da] fino a [a], in [passi] movimenti; con [lascia] falso il mouse resta
     * premuto (le foto del trascinamento in corso). Con [premi] falso continua un trascinamento lasciato premuto.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    fun trascina(da: Offset, a: Offset, passi: Int = 8, lascia: Boolean = true, premi: Boolean = true) {
        val premuto = PointerButtons(isPrimaryPressed = true)
        if (premi) suSwing {
            scena.sendPointerEvent(PointerEventType.Move, da)
            scena.sendPointerEvent(PointerEventType.Press, da, buttons = premuto, button = PointerButton.Primary)
        }
        for (i in 1..passi) {
            val p = da + (a - da) * (i / passi.toFloat())
            suSwing { scena.sendPointerEvent(PointerEventType.Move, p, buttons = premuto) }
            assesta(tettoMs = 200)
        }
        if (lascia) rilascia(a)
    }

    /** Il tasto sinistro lasciato in [punto] (la fine di un trascinamento). */
    @OptIn(ExperimentalComposeUiApi::class)
    fun rilascia(punto: Offset) = suSwing {
        scena.sendPointerEvent(PointerEventType.Release, punto, buttons = PointerButtons(), button = PointerButton.Primary)
    }

    /** Uno scatto di rotella in [punto] con lo spostamento [delta] (Maiusc+rotella arriva da Compose come delta orizzontale). */
    @OptIn(ExperimentalComposeUiApi::class)
    fun rotella(punto: Offset, delta: Offset) = suSwing {
        scena.sendPointerEvent(PointerEventType.Move, punto)
        scena.sendPointerEvent(PointerEventType.Scroll, punto, scrollDelta = delta)
    }

    /**
     * Scorre con la rotella del mouse (quattro scatti alla volta), sopra il primo nodo che mostra [testo], finché quel
     * nodo non sta nel terzo alto della scena. Si ferma anche quando la rotella non lo sposta più (fine della pagina, o
     * contenuto a misura zero come nella striscia) o dopo [volte] giri.
     */
    fun scorriFinoA(testo: String, volte: Int = 40) {
        assesta()
        var prima = Float.NaN
        repeat(volte) {
            // La posizione senza ritagli: un nodo fuori dalla parte visibile ha bordi visibili vuoti.
            val (x, alto) = suSwing { nodi().first { testo in testiDi(it) }.let { it.positionInRoot.x + it.size.width / 2f to it.positionInRoot.y } }
            if (alto < altezzaPx / 3f || alto == prima) return
            prima = alto
            val punto = Offset(x, altezzaPx / 2f)
            suSwing {
                scena.sendPointerEvent(PointerEventType.Move, punto)
                scena.sendPointerEvent(PointerEventType.Scroll, punto, scrollDelta = Offset(0f, 4f))
            }
            assesta()
        }
    }

    /**
     * Scrive [testo] nel campo di testo con il fuoco o, se nessuno ce l'ha, nel primo della scena, come se lo si battesse
     * (l'azione di accessibilità del campo, che chiama lo stesso onValueChange della tastiera). Il fuoco prima: dalla fase 7
     * il campo della ricerca nella barra in alto c'è sempre. False se non c'è nessun campo.
     */
    fun scriviNelCampo(testo: String): Boolean = suSwing {
        val campi = nodi().filter { it.config.getOrNull(SemanticsActions.SetText) != null }
        val campo = campi.firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true } ?: campi.firstOrNull() ?: return@suSwing false
        campo.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(testo)) ?: false
    }

    /** Le descrizioni delle icone in vista (i tasti a icona), per le prove. */
    fun descrizioni(): List<String> = suSwing { nodi().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() } }

    /** I testi che si vedono (anche quelli dei campi di testo), per le prove. */
    fun testi(): List<String> = suSwing { nodi().flatMap(::testiDi) }

    private fun nodi(): List<SemanticsNode> = scena.semanticsOwners.flatMap { tutti(it.unmergedRootSemanticsNode) }

    private fun tutti(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::tutti)

    private fun testiDi(n: SemanticsNode): List<String> =
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            listOfNotNull(n.config.getOrNull(SemanticsProperties.EditableText)?.text)

    override fun close() = suSwing { scena.close(); proprietari.chiudi() }

    companion object { private const val PAUSA_MS = 25L }
}

/** Salva l'immagine in PNG, creando le cartelle. */
fun Image.salvaPng(file: File) {
    file.parentFile.mkdirs()
    requireNotNull(encodeToData(EncodedImageFormat.PNG)) { "PNG non riuscito" }.use { file.writeBytes(it.bytes) }
}

/** Esegue [blocco] sul thread di Swing e ne aspetta il risultato. */
fun <T> suSwing(blocco: () -> T): T = runBlocking(Dispatchers.Main) { blocco() }
