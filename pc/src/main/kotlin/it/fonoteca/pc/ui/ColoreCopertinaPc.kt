package it.fonoteca.pc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.luminance
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Il colore d'ambiente delle pagine di album, artista e playlist sul PC: dalla copertina già caricata, una media dei
 * pixel che pesa di più quelli vivi (un fondo nero o grigio non spegne il colore del soggetto), poi portata a una
 * luminosità media e a una saturazione decisa, così la luce in testa al contenuto resta scura quanto basta per i testi
 * chiari dei tre temi.
 */
object ColoreCopertina {
    /** L'opacità del colore in cima alla luce d'ambiente (l'accento del tema ha 0,13: la copertina si vede di più). */
    const val OPACITA_LUCE = 0.32f

    /** Lato dell'immagine letta: bastano poche migliaia di punti per una media. */
    const val LATO = 48

    /** Punti letti al massimo: se Coil dà la copertina grande già in memoria, se ne prende uno ogni tanti. */
    private const val PUNTI_MASSIMI = 4096

    /** Luminosità (HSL) del colore finale: più scura il fondo sembra spento, più chiara i testi tenui non si leggono. */
    private const val LUCE_MINIMA = 0.28f
    private const val LUCE_MASSIMA = 0.40f

    /** Luminanza relativa (WCAG) massima del colore, e la luce HSL sotto cui non si scende per rispettarla. */
    private const val LUMINANZA_MASSIMA = 0.20f
    private const val LUCE_FONDO = 0.20f

    /** Sotto questa saturazione la copertina è grigia e resta grigia; sopra si porta almeno a [SATURAZIONE_MINIMA]. */
    private const val GRIGIO = 0.08f
    private const val SATURAZIONE_MINIMA = 0.45f
    private const val SATURAZIONE_MASSIMA = 0.85f

    /** I colori già calcolati, per indirizzo (gli ultimi [TENUTI]): tornando su una pagina il colore c'è subito. */
    private const val TENUTI = 200
    private val calcolati = object : LinkedHashMap<String, Color>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > TENUTI
    }

    /** Il colore d'ambiente dei [pixel] ARGB, o null se sono tutti trasparenti. */
    fun daPixel(pixel: IntArray): Color? {
        val passo = max(1, pixel.size / PUNTI_MASSIMI)
        var r = 0.0; var g = 0.0; var b = 0.0; var peso = 0.0
        var i = 0
        while (i < pixel.size) {
            val p = pixel[i]
            i += passo
            if ((p ushr 24) < 128) continue
            val rr = (p shr 16 and 0xFF) / 255f
            val gg = (p shr 8 and 0xFF) / 255f
            val bb = (p and 0xFF) / 255f
            val alto = max(rr, max(gg, bb))
            val basso = min(rr, min(gg, bb))
            val saturazione = if (alto == 0f) 0f else (alto - basso) / alto
            // I punti vivi e luminosi contano fino a venti volte quelli neri o grigi.
            val w = 0.05 + saturazione * saturazione * alto
            r += rr * w; g += gg * w; b += bb * w; peso += w
        }
        if (peso == 0.0) return null
        return leggibile(Color((r / peso).toFloat(), (g / peso).toFloat(), (b / peso).toFloat()))
    }

    /**
     * Il colore [c] con la luminosità fra 0,28 e 0,40 (più bassa, fino a 0,20, per i colori che restano troppo chiari) e,
     * se non è grigio, la saturazione fra 0,45 e 0,85.
     */
    fun leggibile(c: Color): Color {
        val alto = max(c.red, max(c.green, c.blue))
        val basso = min(c.red, min(c.green, c.blue))
        val luce = (alto + basso) / 2
        val delta = alto - basso
        val saturazione = if (delta == 0f) 0f else delta / (1 - abs(2 * luce - 1))
        val tinta = when {
            delta == 0f -> 0f
            alto == c.red -> 60 * (((c.green - c.blue) / delta).mod(6f))
            alto == c.green -> 60 * ((c.blue - c.red) / delta + 2)
            else -> 60 * ((c.red - c.green) / delta + 4)
        }
        val s = if (saturazione < GRIGIO) saturazione else saturazione.coerceIn(SATURAZIONE_MINIMA, SATURAZIONE_MASSIMA)
        // I gialli e gli azzurri a pari luminosità HSL sono molto più chiari dei blu: si scuriscono finché non lo sono troppo.
        var l = luce.coerceIn(LUCE_MINIMA, LUCE_MASSIMA)
        var colore = Color.hsl(tinta, s, l)
        while (colore.luminance() > LUMINANZA_MASSIMA && l > LUCE_FONDO) {
            l -= 0.02f
            colore = Color.hsl(tinta, s, l)
        }
        return colore
    }

    /** Il colore già calcolato per [indirizzo], se c'è. */
    fun calcolato(indirizzo: String): Color? = synchronized(calcolati) { calcolati[indirizzo] }

    /**
     * Il colore della copertina [indirizzo], calcolato una volta sola: [leggi] dà i pixel dell'immagine (null se non è
     * ancora pronta, e allora non si ricorda niente: si riprova più tardi).
     */
    suspend fun colore(indirizzo: String, leggi: suspend (String) -> IntArray? = ::pixelDaCoil): Color? {
        calcolato(indirizzo)?.let { return it }
        val pixel = leggi(indirizzo) ?: return null
        val c = withContext(Dispatchers.Default) { daPixel(pixel) } ?: return null
        synchronized(calcolati) { calcolati[indirizzo] = c }
        return c
    }

    /**
     * I pixel della copertina dalle copertine di Coil, piccola: dalla memoria o dalla cache su disco, mai dalla rete
     * (la copertina la scarica la pagina; finché non è arrivata il risultato è null e si riprova).
     */
    private suspend fun pixelDaCoil(indirizzo: String): IntArray? {
        val contesto = PlatformContext.INSTANCE
        val richiesta = ImageRequest.Builder(contesto).data(indirizzo).size(LATO).networkCachePolicy(CachePolicy.DISABLED).build()
        val immagine = (SingletonImageLoader.get(contesto).execute(richiesta) as? SuccessResult)?.image ?: return null
        return withContext(Dispatchers.Default) {
            val bitmap = immagine.toBitmap().asComposeImageBitmap()
            IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
        }
    }
}

/** Quanto aspettare fra un tentativo e l'altro mentre la copertina della pagina arriva (poi resta l'accento). */
private val ATTESE_MS = longArrayOf(0, 250, 500, 1_000, 2_000, 4_000)

/**
 * Il colore d'ambiente della copertina [indirizzo], o null finché non c'è (nessuna copertina, non ancora caricata o
 * illeggibile): chi lo usa resta allora sull'accento del tema.
 */
@Composable
fun coloreDellaCopertina(indirizzo: String?): Color? {
    val colore by produceState(indirizzo?.let(ColoreCopertina::calcolato), indirizzo) {
        value = indirizzo?.let(ColoreCopertina::calcolato)
        if (indirizzo == null || value != null) return@produceState
        for (attesa in ATTESE_MS) {
            delay(attesa)
            val c = runCatching { ColoreCopertina.colore(indirizzo) }.getOrNull()
            if (c != null) { value = c; return@produceState }
        }
    }
    return colore
}
