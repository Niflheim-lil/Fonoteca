package it.fonoteca.pc

import it.fonoteca.pc.ui.MisureFinestra

/**
 * Un rettangolo in dp. Sul PC sono i pixel logici di AWT, che seguono lo zoom di Windows come le misure di Compose:
 * gli schermi letti da AWT e la finestra si confrontano nella stessa unità.
 */
data class Riquadro(val x: Int, val y: Int, val larghezza: Int, val altezza: Int) {
    /** La parte comune con [altro], o null se non si toccano. */
    fun incontro(altro: Riquadro): Riquadro? {
        val sinistra = maxOf(x, altro.x)
        val alto = maxOf(y, altro.y)
        val destra = minOf(x + larghezza, altro.x + altro.larghezza)
        val basso = minOf(y + altezza, altro.y + altro.altezza)
        return if (destra > sinistra && basso > alto) Riquadro(sinistra, alto, destra - sinistra, basso - alto) else null
    }
}

/**
 * Il motore grafico di Skiko ([proprieta] è il valore di `skiko.renderApi`, null = la scelta di Skiko: Direct3D su
 * Windows, poi OpenGL e il software). Si cambia dalle Impostazioni del PC e vale dal prossimo avvio: Skiko lo legge
 * quando crea la finestra.
 */
enum class MotoreGrafico(val proprieta: String?) {
    AUTOMATICO(null), OPENGL("OPENGL"), SOFTWARE("SOFTWARE_FAST");

    companion object {
        fun da(nome: String?): MotoreGrafico = entries.firstOrNull { it.name == nome } ?: AUTOMATICO
    }
}

/**
 * Quello che la finestra ricorda fra un avvio e l'altro, nelle impostazioni del PC: [riquadro] è misura e posizione
 * della finestra libera (non ingrandita: ingrandendo e tornando indietro si ritrova quella), null la prima volta;
 * [massimizzata] se era ingrandita (lo schermo intero non si ricorda: si riapre com'era prima); scheda, pannello
 * (aperto o chiuso a mano, null = decide il layout; la linguetta) e Testo staccato del guscio; le scelte della finestra.
 * Dalla W12a anche [prendiTasti]: i tasti multimediali presi alle altre app (spenta all'inizio).
 */
data class FinestraSalvata(
    val riquadro: Riquadro? = null,
    val massimizzata: Boolean = false,
    val scheda: String? = null,
    val pannelloAperto: Boolean? = null,
    val linguetta: String? = null,
    val testoStaccato: Boolean = false,
    val sempreInPrimoPiano: Boolean = false,
    val chiudiNelVassoio: Boolean = false,
    val motoreGrafico: MotoreGrafico = MotoreGrafico.AUTOMATICO,
    val prendiTasti: Boolean = false,
)

/**
 * La finestra non si stringe oltre (misura esterna, dp) su nessuno schermo: la striscia del lettore in una riga e la
 * colonna stretta. Sugli schermi grandi la larghezza minima è più grande ([larghezzaMinima]); [ALTEZZA_MINIMA] è il
 * minimo che Windows applica, quello della barretta della striscia ([MinimiFinestra]).
 */
const val LARGHEZZA_MINIMA = 360
const val ALTEZZA_MINIMA = 150

/**
 * La larghezza minima più grande, su qualunque schermo: sotto la soglia da cui le icone tornano alla colonna stretta
 * (640 - 12 dp). È la misura esterna e il contenuto è ancora più stretto (i bordi), così la colonna, con la sua puntina,
 * resta raggiungibile anche sugli schermi molto larghi, dove un quinto la toglierebbe.
 */
val LARGHEZZA_MINIMA_MASSIMA = (MisureFinestra.LARGHEZZA_ICONE - MisureFinestra.ISTERESI_PER_LATO).toInt() - 1

/**
 * La larghezza minima della finestra su uno schermo con quest'area utile: un quinto, mai sotto [LARGHEZZA_MINIMA] e
 * mai sopra [LARGHEZZA_MINIMA_MASSIMA].
 */
fun larghezzaMinima(areaUtile: Riquadro): Int = (areaUtile.larghezza / 5).coerceIn(LARGHEZZA_MINIMA, LARGHEZZA_MINIMA_MASSIMA)

/** La misura della prima apertura (dp), se lo schermo la contiene. */
val MISURA_PREDEFINITA = 1280 to 800

/** La barra del titolo che deve restare a portata del mouse su uno schermo, per prendere la finestra e spostarla. */
private const val BARRA_DEL_TITOLO = 32
private const val VISIBILE_IN_LARGHEZZA = 120
private const val VISIBILE_IN_ALTEZZA = 16

/**
 * Dove e quanto grande riaprire la finestra. La posizione [salvata] resta se la sua barra del titolo cade su uno degli
 * [schermi] attaccati (almeno 120 x 16 dp, per poterla prendere col mouse); altrimenti (schermo staccato, risoluzione
 * cambiata, prima volta) la finestra torna centrata su [principale] con la sua misura, non più grande dello schermo.
 * Gli schermi sono le aree utili, senza la barra delle applicazioni. La misura non scende mai sotto la minima, e la
 * larghezza non sotto quella dello schermo scelto ([larghezzaMinima]).
 */
fun posizioneDiPartenza(salvata: Riquadro?, schermi: List<Riquadro>, principale: Riquadro): Riquadro {
    val misura = salvata?.let { it.larghezza to it.altezza } ?: MISURA_PREDEFINITA
    val larghezza = misura.first.coerceAtLeast(LARGHEZZA_MINIMA)
    val altezza = misura.second.coerceAtLeast(ALTEZZA_MINIMA)
    if (salvata != null) {
        val barra = Riquadro(salvata.x, salvata.y, larghezza, BARRA_DEL_TITOLO)
        val schermo = schermi.firstOrNull { s ->
            barra.incontro(s)?.let { it.larghezza >= VISIBILE_IN_LARGHEZZA && it.altezza >= VISIBILE_IN_ALTEZZA } == true
        }
        if (schermo != null) {
            // Più grande dello schermo (zoom di Windows o risoluzione cambiati): si restringe e si riporta dentro.
            val l = larghezza.coerceAtMost(schermo.larghezza).coerceAtLeast(larghezzaMinima(schermo))
            val a = altezza.coerceAtMost(schermo.altezza).coerceAtLeast(ALTEZZA_MINIMA)
            val x = if (l < larghezza) salvata.x.coerceIn(schermo.x, maxOf(schermo.x, schermo.x + schermo.larghezza - l)) else salvata.x
            val y = if (a < altezza) salvata.y.coerceIn(schermo.y, maxOf(schermo.y, schermo.y + schermo.altezza - a)) else salvata.y
            return Riquadro(x, y, l, a)
        }
    }
    val l = larghezza.coerceAtMost(principale.larghezza).coerceAtLeast(larghezzaMinima(principale))
    val a = altezza.coerceAtMost(principale.altezza).coerceAtLeast(ALTEZZA_MINIMA)
    return Riquadro(principale.x + (principale.larghezza - l) / 2, principale.y + (principale.altezza - a) / 2, l, a)
}

/**
 * Le proprietà di Skiko da impostare prima della finestra, senza toccare quelle già date sulla riga di comando
 * ([attuale] le legge): il [motore] scelto nelle Impostazioni e il ridimensionamento sincrono di Direct3D, che toglie le
 * strisce bianche mentre si allarga la finestra (problema noto dell'anteprima 1; Compose 1.13 lo offre come scelta, il
 * contenuto deve riempire tutta la finestra, come fa il guscio).
 */
fun proprietaGrafiche(motore: MotoreGrafico, attuale: (String) -> String? = System::getProperty): Map<String, String> = buildMap {
    motore.proprieta?.let { if (attuale(RENDER_API) == null) put(RENDER_API, it) }
    if (attuale(RIDIMENSIONAMENTO_SINCRONO) == null) put(RIDIMENSIONAMENTO_SINCRONO, "true")
}

const val RENDER_API = "skiko.renderApi"
const val RIDIMENSIONAMENTO_SINCRONO = "skiko.rendering.windows.direct3DSynchronousLiveResize"
