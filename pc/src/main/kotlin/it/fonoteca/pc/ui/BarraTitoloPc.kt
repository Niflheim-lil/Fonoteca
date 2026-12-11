package it.fonoteca.pc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import it.fonoteca.Registro
import it.fonoteca.ui.tema.LocalTema
import kotlin.math.roundToInt

/**
 * La barra del titolo di Windows nei colori del tema (11/12, Claudio: "la barra bianca in alto è inguardabile"). Resta
 * la barra vera di Windows, con lo snap, i tasti e il doppio clic, ma con il fondo, le scritte e il bordo del tema,
 * come il margine scuro sotto le isole. Su Windows 11 (22000 e dopo) prende il colore esatto; su Windows 10 solo il
 * modo scuro (nero), che è già meglio del bianco. Cambiando tema cambia anche la barra.
 */
@Composable
fun BarraTitoloDelTema(finestra: ComposeWindow) {
    val tema = LocalTema.current
    val fondo = coloreBarraTitolo(tema.colori.fondo)
    val testo = tema.colori.testo
    LaunchedEffect(finestra, fondo, testo) { BarraTitoloWindows.colora(finestra.windowHandle, fondo, testo) }
}

/** Il fondo della barra: quello del tema scurito come il margine fra le isole (nero al 38 % sopra il fondo). */
internal fun coloreBarraTitolo(fondo: Color): Color = lerp(fondo.copy(alpha = 1f), Color.Black, 0.38f)

object BarraTitoloWindows {
    /** Gli attributi di DwmSetWindowAttribute (dwmapi.h). */
    private const val MODO_SCURO = 20
    private const val MODO_SCURO_PRIMA_DEL_20H1 = 19
    private const val COLORE_BORDO = 34
    private const val COLORE_TITOLO = 35
    private const val COLORE_TESTO = 36

    private interface Dwm : StdCallLibrary {
        fun DwmSetWindowAttribute(hwnd: WinDef.HWND, attributo: Int, valore: IntByReference, misura: Int): Int
    }

    private val dwm: Dwm? by lazy {
        runCatching { Native.load("dwmapi", Dwm::class.java) }.onFailure { Registro.w("Finestra", "dwmapi non caricata", it) }.getOrNull()
    }

    /** Il COLORREF di Windows: 0x00BBGGRR. */
    fun colorref(c: Color): Int {
        fun canale(v: Float) = (v.coerceIn(0f, 1f) * 255).roundToInt()
        return (canale(c.blue) shl 16) or (canale(c.green) shl 8) or canale(c.red)
    }

    /** True se Windows ha preso il colore del titolo (Windows 11); il modo scuro si prova comunque. */
    fun colora(handle: Long, fondo: Color, testo: Color): Boolean {
        if (handle == 0L || !System.getProperty("os.name", "").startsWith("Windows")) return false
        val d = dwm ?: return false
        val hwnd = WinDef.HWND(Pointer(handle))
        fun imposta(attributo: Int, valore: Int) = d.DwmSetWindowAttribute(hwnd, attributo, IntByReference(valore), 4) == 0
        val scuro = if (fondo.luminance() < 0.5f) 1 else 0
        if (!imposta(MODO_SCURO, scuro)) imposta(MODO_SCURO_PRIMA_DEL_20H1, scuro)
        val colorato = imposta(COLORE_TITOLO, colorref(fondo))
        if (colorato) {
            imposta(COLORE_TESTO, colorref(testo))
            imposta(COLORE_BORDO, colorref(fondo))
        }
        Registro.i("Finestra", if (colorato) "barra del titolo nei colori del tema" else "barra del titolo: solo modo scuro (Windows 10)")
        return colorato
    }
}
