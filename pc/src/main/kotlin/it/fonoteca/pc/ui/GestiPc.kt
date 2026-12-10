package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.GestiRiga
import it.fonoteca.ui.GestiScrivania
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.PlayRiga
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalAnimazioniRidotte
import it.fonoteca.ui.tema.LocalTema
import kotlinx.coroutines.launch

/** Di quanto la carta sale e di quanto il suo fondo chiaro sborda intorno, col mouse sopra. */
private val SOLLEVAMENTO_CARTA: Dp = 3.dp
private val BORDO_CARTA: Dp = 6.dp

/**
 * L'evidenza di una carta (copertina con il titolo sotto) col mouse sopra (Claudio: sul PC già "troppi tasti uguali",
 * quindi niente play in più): la carta sale di poco su un fondo appena più chiaro che sborda intorno, e un velo chiaro
 * annulla l'ombra che il clic di Compose stende al passaggio, così la copertina si schiarisce invece di scurirsi.
 * Va messo prima del clic, per disegnare sopra di lui. Con "Riduci animazioni" il cambio è immediato.
 */
private fun Modifier.evidenzaCarta(): Modifier = composed {
    val tema = LocalTema.current
    val passaggio = remember { MutableInteractionSource() }
    val sopra by passaggio.collectIsHoveredAsState()
    val ridotte = LocalAnimazioniRidotte.current
    val v by animateFloatAsState(if (sopra) 1f else 0f, if (ridotte) snap() else tween(140))
    val fondo = tema.colori.testo
    val forma = tema.forme.piccola
    hoverable(passaggio)
        .graphicsLayer { translationY = -SOLLEVAMENTO_CARTA.toPx() * v }
        .drawBehind {
            if (v == 0f) return@drawBehind
            val bordo = BORDO_CARTA.toPx()
            val contorno = forma.createOutline(Size(size.width + 2 * bordo, size.height + 2 * bordo), layoutDirection, this)
            translate(-bordo, -bordo) { drawOutline(contorno, fondo.copy(alpha = 0.07f * v)) }
        }
        .drawWithContent {
            drawContent()
            if (v > 0f) drawRect(Color.White.copy(alpha = 0.10f * v))
        }
}

/** Quanto resta in vista della pagina di prima quando le frecce di una fila scorrono di una pagina. */
private val MARGINE_FILA: Dp = 64.dp

/**
 * Lo scorrimento di una freccia di una fila larga [vista] px: una pagina meno [margine] px, così la carta tagliata a
 * destra torna intera a sinistra; mai meno di mezza pagina.
 */
fun passoFila(vista: Int, margine: Float): Float = maxOf(vista - margine, vista / 2f)

/**
 * Mouse e tastiera delle schermate comuni sul PC (layout del 26/11): un clic alla pressione seleziona la riga (una
 * sola selezionata, evidenziata), doppio clic suona, il play compare al passaggio del mouse (sempre, a fine riga, nella
 * colonna [stretta]), il tasto destro apre il menu ⋯, e trascinando una riga sulla Coda il brano va in coda. Le frecce
 * delle file orizzontali compaiono al passaggio del mouse. Puntatore a mano su ciò che si clicca.
 */
@Stable
class GestiPc(private val guscio: StatoGuscioPc, private val stretta: Boolean) : GestiScrivania {
    override val cliccabile: Modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)

    /** Il menu di un brano non tocca il bordo basso della finestra: un margine come intorno alle carte. */
    override val foglio: Modifier = Modifier.padding(bottom = 16.dp)

    /** Le carte al passaggio del mouse: solo evidenza ([evidenzaCarta]), nessun tasto in più. */
    override val carta: Modifier = Modifier.evidenzaCarta()

    @Composable
    override fun riga(brano: Brano, suona: (() -> Unit)?, menu: () -> Unit, sposta: ((Int) -> Unit)?, accodabile: Boolean): GestiRiga {
        val selezione = guscio.selezione
        val trascinamento = guscio.trascinamento
        val numero = rememberSaveable { SelezionePc.nuovaRiga() }
        val azioni = AzioniRiga(suona, menu, sposta)
        SideEffect { selezione.rinnova(numero, azioni) }
        val attuali = rememberUpdatedState(azioni)
        val passaggio = remember { MutableInteractionSource() }
        val sopra by passaggio.collectIsHoveredAsState()
        val tema = LocalTema.current
        val fuoco = LocalFocusManager.current
        val lettore = LocalRiproduzione.current
        val avvisi = LocalAvvisi.current
        val posizione = remember { Posizione() }
        val sfondo = when {
            selezione.riga == numero -> tema.colori.accento.copy(alpha = 0.16f)
            sopra -> tema.colori.accento.copy(alpha = 0.06f)
            else -> null
        }
        val trascina = if (!accodabile) null else Trascina(
            inizia = { p -> posizione.coordinate?.let { trascinamento.inizia(brano, it.localToRoot(p)) } },
            muovi = { p -> posizione.coordinate?.let { trascinamento.muovi(it.localToRoot(p)) } },
            fine = { lasciato ->
                val b = if (lasciato) trascinamento.lascia() else { trascinamento.annulla(); null }
                if (b != null && lettore != null) {
                    lettore.aggiungiInCoda(b)
                    avvisi.avvisa("In coda: ${b.titolo}")
                }
            },
        )
        // Il gesto in corso non riparte se arriva un Brano aggiornato o un lettore nuovo: guarda sempre quelli di adesso.
        val trascinaAttuale = rememberUpdatedState(trascina)
        val modificatore = Modifier
            .then(if (sfondo != null) Modifier.background(sfondo, tema.forme.piccola) else Modifier)
            .hoverable(passaggio)
            .then(cliccabile)
            .onGloballyPositioned { posizione.coordinate = it }
            .pointerInput(numero, accodabile) {
                mouseSullaRiga(
                    seleziona = { fuoco.clearFocus(); selezione.seleziona(numero, attuali.value) },
                    azioni = { attuali.value },
                    trascina = { trascinaAttuale.value },
                )
            }
        val play = when {
            suona == null -> PlayRiga.NASCOSTO
            stretta -> PlayRiga.IN_FONDO
            sopra -> PlayRiga.SOPRA
            else -> PlayRiga.NASCOSTO
        }
        return GestiRiga(modificatore, play)
    }

    @Composable
    override fun Fila(stato: LazyListState, contenuto: @Composable () -> Unit) {
        val passaggio = remember { MutableInteractionSource() }
        val sopra by passaggio.collectIsHoveredAsState()
        val ambito = rememberCoroutineScope()
        val ridotte = LocalAnimazioniRidotte.current
        val margine = with(LocalDensity.current) { MARGINE_FILA.toPx() }
        val scorri: (Int) -> Unit = { verso ->
            ambito.launch {
                val passo = verso * passoFila(stato.layoutInfo.viewportSize.width, margine)
                if (ridotte) stato.scrollBy(passo) else stato.animateScrollBy(passo)
            }
        }
        Box(Modifier.hoverable(passaggio)) {
            contenuto()
            if (sopra && stato.canScrollBackward) FrecciaFila(avanti = false, Modifier.align(Alignment.CenterStart)) { scorri(-1) }
            if (sopra && stato.canScrollForward) FrecciaFila(avanti = true, Modifier.align(Alignment.CenterEnd)) { scorri(1) }
        }
    }

    /** Dov'è la riga nella finestra: serve a portare il punto del trascinamento in coordinate della finestra. */
    private class Posizione { var coordinate: LayoutCoordinates? = null }

    /** Il trascinamento di una riga verso la Coda: inizio e movimento in coordinate della riga, poi lasciato o annullato. */
    private class Trascina(val inizia: (Offset) -> Unit, val muovi: (Offset) -> Unit, val fine: (Boolean) -> Unit)

    /**
     * I gesti del mouse su una riga. Tasto destro: seleziona e apre il menu. Tasto sinistro: seleziona alla pressione
     * (subito, senza aspettare un eventuale secondo clic); la seconda pressione vicina suona. Oltre la soglia di
     * trascinamento, se la riga si può accodare, parte il trascinamento verso la Coda. Le pressioni già prese da un
     * tasto della riga (menu ⋯, play, togli) restano a lui.
     */
    private suspend fun PointerInputScope.mouseSullaRiga(seleziona: () -> Unit, azioni: () -> AzioniRiga, trascina: () -> Trascina?) {
        var ultima = 0L
        var punto = Offset.Zero
        awaitEachGesture {
            // Non awaitFirstDown: col mouse aspetta solo il tasto sinistro, e qui serve anche il destro.
            val pressione = awaitPointerEvent()
            val giu = pressione.changes.firstOrNull { it.changedToDown() }
            if (pressione.type != PointerEventType.Press || giu == null) return@awaitEachGesture
            val pulsanti = pressione.buttons
            if (pulsanti.isSecondaryPressed) {
                giu.consume()
                ultima = 0
                seleziona()
                azioni().menu()
                return@awaitEachGesture
            }
            // Il tasto centrale (e i laterali) non selezionano e non suonano.
            if (!pulsanti.isPrimaryPressed && (pulsanti.isTertiaryPressed || pulsanti.isBackPressed || pulsanti.isForwardPressed)) return@awaitEachGesture
            seleziona()
            val doppio = eDoppioClic(ultima, giu.uptimeMillis, (giu.position - punto).getDistance(), viewConfiguration.doubleTapTimeoutMillis, viewConfiguration.touchSlop)
            if (doppio) {
                ultima = 0
                giu.consume()
                azioni().suona?.invoke()
                return@awaitEachGesture
            }
            ultima = giu.uptimeMillis
            punto = giu.position
            val vaCoda = trascina() ?: return@awaitEachGesture
            val oltre = awaitTouchSlopOrCancellation(giu.id) { cambio, _ -> cambio.consume() } ?: return@awaitEachGesture
            ultima = 0
            vaCoda.inizia(oltre.position)
            // Se il gesto viene annullato a metà (la riga esce dalla lista, la scheda cambia) il trascinamento finisce lo
            // stesso: altrimenti l'etichetta resterebbe a schermo e la disposizione della finestra bloccata.
            var chiuso = false
            try {
                val lasciato = drag(oltre.id) { cambio -> vaCoda.muovi(cambio.position); cambio.consume() }
                chiuso = true
                vaCoda.fine(lasciato)
            } finally {
                if (!chiuso) vaCoda.fine(false)
            }
        }
    }
}

/** Una freccia ‹ o › sopra una fila orizzontale: scorre di una pagina. */
@Composable
private fun FrecciaFila(avanti: Boolean, modifier: Modifier, alClic: () -> Unit) {
    val tema = LocalTema.current
    val descrizione = if (avanti) "Scorri avanti" else "Scorri indietro"
    Box(
        modifier.padding(horizontal = 6.dp).offset(y = (-18).dp).size(40.dp).clip(tema.forme.play)
            .background(tema.colori.pannello).border(1.dp, tema.colori.bordo, tema.forme.play)
            .clickable(role = Role.Button, onClickLabel = descrizione, onClick = alClic).pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icone.indietro, descrizione, Modifier.size(20.dp).graphicsLayer { if (avanti) scaleX = -1f }, tint = tema.colori.testo)
    }
}
