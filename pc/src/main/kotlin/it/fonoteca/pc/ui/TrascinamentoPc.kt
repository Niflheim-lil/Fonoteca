package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import kotlin.math.roundToInt

/**
 * Un brano trascinato col mouse verso la Coda (il pannello Coda o un tasto Coda): dove si trova il puntatore, in
 * coordinate della finestra, e dove si può lasciare. Le aree dei bersagli le annotano i bersagli stessi
 * ([bersaglioCoda]) a ogni misura; non sono uno stato di Compose, si leggono quando il puntatore si muove.
 */
@Stable
class TrascinamentoPc {
    var brano by mutableStateOf<Brano?>(null)
        private set
    var punto by mutableStateOf(Offset.Zero)
        private set

    private val bersagli = HashMap<Any, Rect>()

    val inCorso: Boolean get() = brano != null

    /** Il puntatore sta sopra un bersaglio: lasciando adesso il brano va in coda. */
    val sopraLaCoda: Boolean get() = inCorso && cadeSu(punto, bersagli.values)

    /** L'area di un bersaglio, o null quando sparisce. */
    fun bersaglio(chiave: Any, area: Rect?) {
        if (area == null) bersagli.remove(chiave) else bersagli[chiave] = area
    }

    fun inizia(b: Brano, p: Offset) {
        punto = p
        brano = b
    }

    fun muovi(p: Offset) { punto = p }

    /** Il mouse lasciato: il brano da accodare se è caduto sulla Coda, altrimenti null. Il trascinamento finisce. */
    fun lascia(): Brano? = brano.takeIf { sopraLaCoda }.also { brano = null }

    fun annulla() { brano = null }
}

/** [punto] cade dentro una delle [aree]? */
fun cadeSu(punto: Offset, aree: Collection<Rect>): Boolean = aree.any { it.contains(punto) }

/** Il trascinamento della finestra, per i bersagli che stanno fuori dal guscio (la barra del lettore); null nelle prove che non lo usano. */
val LocalTrascinamentoPc = staticCompositionLocalOf<TrascinamentoPc?> { null }

/**
 * Un bersaglio dei brani trascinati: il pannello Coda o un tasto Coda. Durante un trascinamento lo dice un bordo, pieno
 * quando il puntatore ci sta sopra.
 */
@Composable
fun Modifier.bersaglioCoda(): Modifier {
    val t = LocalTrascinamentoPc.current ?: return this
    val chiave = remember { Any() }
    DisposableEffect(t, chiave) { onDispose { t.bersaglio(chiave, null) } }
    val tema = LocalTema.current
    val bordo = if (t.inCorso) Modifier.border(2.dp, tema.colori.accento.copy(alpha = if (t.sopraLaCoda) 0.95f else 0.35f), tema.forme.piccola) else Modifier
    return onGloballyPositioned { t.bersaglio(chiave, it.boundsInRoot()) }.then(bordo)
}

/** Il brano che segue il puntatore durante il trascinamento: un'etichetta con l'icona della coda e il titolo. */
@Composable
fun FantasmaTrascinamento(t: TrascinamentoPc) {
    val b = t.brano ?: return
    val tema = LocalTema.current
    val pronto = t.sopraLaCoda
    Row(
        Modifier.layout { misurabile, vincoli ->
            // Vicino ai bordi l'etichetta resta dentro la finestra invece di uscirne tagliata.
            val m = misurabile.measure(vincoli.copy(minWidth = 0, minHeight = 0))
            layout(vincoli.maxWidth, vincoli.maxHeight) {
                m.place(
                    (t.punto.x.roundToInt() + 14).coerceAtMost(vincoli.maxWidth - m.width).coerceAtLeast(0),
                    (t.punto.y.roundToInt() + 10).coerceAtMost(vincoli.maxHeight - m.height).coerceAtLeast(0),
                )
            }
        }
            .widthIn(max = 280.dp).clip(tema.forme.piccola).background(tema.colori.pannello)
            .border(1.dp, if (pronto) tema.colori.accento else tema.colori.bordo, tema.forme.piccola)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icone.coda, null, Modifier.size(18.dp), tint = tema.colori.accento)
        Spacer(Modifier.width(8.dp))
        Text(b.titolo, style = tema.stileTesto(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
