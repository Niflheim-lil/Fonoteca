package it.fonoteca.pc.ui

import it.fonoteca.ui.schermate.SvuotaRicercaQuando
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.schermate.CampoRicerca
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.MarchioCorvo

/** L'altezza della barra in alto (fase 7): il tasto Home e il campo della ricerca stanno al centro. */
internal val ALTEZZA_BARRA_IN_ALTO: Dp = 56.dp

/** Il campo della ricerca nella barra in alto non si allarga oltre, come in Spotify. */
private val CAMPO_MASSIMO: Dp = 480.dp
/** Lo spazio che il gruppo Home e ricerca lascia ai lati, per non coprire il marchio. */
private val MARGINE_GRUPPO: Dp = 48.dp

/**
 * La barra in alto della finestra (fase 7, modello Spotify, richiesta di Claudio dell'11/12): il marchio del corvo a
 * sinistra, nel materiale del tema ([MarchioCorvo]), al centro il tasto Home e il campo della ricerca sempre in vista. Il campo è lo stesso della scheda Cerca (lo
 * stesso ViewModel della finestra), che con la barra non ha più il suo: toccarlo o scriverci porta in vista la scheda Cerca,
 * con i risultati o, a campo vuoto, gli ascoltati di recente. Ctrl+K porta qui il cursore ([StatoGuscioPc.fuocoRicerca]).
 * C'è dalla finestra con le icone in su; nella colonna restano le schede in alto e il campo dentro la scheda.
 */
@Composable
internal fun BarraInAlto(stato: StatoGuscioPc) {
    val tema = LocalTema.current
    val nav = stato.nav
    val inHome = nav.scheda == Scheda.HOME && nav.destinazione == null
    // Toccare il campo o scriverci porta alla scheda Cerca (svuotando la pila, come una scheda scelta); se è già lei in
    // vista non cambia niente.
    val vaiACerca = { if (nav.scheda != Scheda.CERCA || nav.destinazione != null || stato.inAscolto) stato.scegliScheda(Scheda.CERCA) }
    // Tornando alla Home il campo si svuota, come su Spotify (Claudio, 11/12): da qualunque strada ci si arrivi.
    SvuotaRicercaQuando(inHome)
    // Home e ricerca al centro della finestra (come Spotify), qualunque sia la larghezza; il marchio resta a sinistra e
    // il gruppo non le passa sopra (margine [MARGINE_GRUPPO] per lato).
    Box(Modifier.fillMaxWidth().height(ALTEZZA_BARRA_IN_ALTO).padding(horizontal = MisureFinestra.SPAZIO_ISOLE + 8.dp)) {
        MarchioCorvo(Modifier.align(Alignment.CenterStart), dimensione = 32.dp)
        val bordo = tema.colori.bordo.copy(alpha = tema.colori.bordo.alpha * 0.8f)
        Row(Modifier.align(Alignment.Center).padding(horizontal = MARGINE_GRUPPO), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(tema.colori.pannello.copy(alpha = 0.7f)).border(1.dp, bordo, CircleShape)
                    .semantics { selected = inHome }
                    .clickable(role = Role.Tab, onClickLabel = "Home") { stato.scegliScheda(Scheda.HOME) }.pointerHoverIcon(PointerIcon.Hand),
                contentAlignment = Alignment.Center,
            ) { Icon(Icone.home, "Home", Modifier.size(22.dp), tint = if (inHome) tema.colori.testo else tema.colori.testoTenue) }
            Spacer(Modifier.width(8.dp))
            CampoRicerca(
                stato.fuocoRicerca,
                Modifier.weight(1f, fill = false).widthIn(max = CAMPO_MASSIMO).fillMaxWidth().height(44.dp)
                    .onFocusChanged { if (it.hasFocus) vaiACerca() }
                    .pointerInput(stato) {
                        awaitPointerEventScope {
                            while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) vaiACerca()
                        }
                    },
                testoGuida = "Che cosa vuoi ascoltare?",
                dimensione = 15.sp,
                allaScrittura = vaiACerca,
            )
        }
    }
}
