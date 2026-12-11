package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.CuorePlayer
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.player.CopertinaPlayer
import it.fonoteca.ui.player.SchermataAudio
import it.fonoteca.ui.player.SchermataPlayer
import it.fonoteca.ui.player.SchermataTimer
import it.fonoteca.ui.player.copertinaAlta
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.SfondoTema

/**
 * La vista In ascolto sopra tutta la finestra (layout del 26/11): il player del comune su tutto lo sfondo del tema, con
 * la forma decisa dall'altezza ([formaInAscolto]): sopra 520 dp in colonna con la copertina grande o ridotta, sotto con
 * la copertina accanto ai comandi (o senza, nella finestra stretta). Si chiude con la freccia giù del player, con Esc (il
 * gesto indietro del player, registrato quando la vista nasce: vince su pannello e pila) e con F11.
 *
 * Il player del comune ha il suo velo in basso, largo quanto lui: ai lati della sua colonna si mette lo stesso velo
 * ([VeloInBasso]), nella stessa riga così i bordi combaciano, altrimenti la colonna sembrerebbe una scheda.
 */
@Composable
fun VistaInAscolto(stato: StatoGuscioPc, modifier: Modifier = Modifier) {
    val tema = LocalTema.current
    // Il fuoco che stava nel contenuto (la Cerca) si toglie: i tasti premuti con la vista aperta non devono finire nel campo nascosto.
    val fuoco = LocalFocusManager.current
    LaunchedEffect(Unit) { fuoco.clearFocus() }
    // Copre il contenuto anche per il mouse: un clic o la rotella in un punto vuoto non arrivano alla scheda sotto.
    BoxWithConstraints(modifier.background(tema.colori.fondo).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
        SfondoTema(tema, Modifier.matchParentSize())
        val f = stato.formaInAscolto(maxWidth.value, maxHeight.value)
        // Sotto la riga Testo, Audio, Coda, Timer un po' d'aria (decisione del 03/12): tutta la riga (player e veli ai lati) finisce
        // più in alto, così i tre veli hanno la stessa altezza; la striscia che resta ha lo stesso velo in fondo, senza stacchi.
        Box(Modifier.fillMaxWidth().height(MisureFinestra.MARGINE_SOTTO_IN_ASCOLTO).align(Alignment.BottomCenter)
            .background(tema.colori.fondo.copy(alpha = VELO_IN_FONDO)))
        Row(Modifier.fillMaxSize().padding(bottom = MisureFinestra.MARGINE_SOTTO_IN_ASCOLTO)) {
            VeloInBasso(Modifier.weight(1f))
            if (f.affiancata) {
                val b = LocalRiproduzione.current?.stato?.collectAsState()?.value?.brano
                Box(Modifier.width(f.copertina + MisureFinestra.SPAZIO_COPERTINA_PLAYER).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    VeloInBasso(Modifier.fillMaxWidth())
                    CopertinaPlayer(copertinaAlta(b?.copertina), Modifier.size(f.copertina), chiave = b?.id)
                }
            }
            Box(Modifier.width(f.larghezzaPlayer).fillMaxHeight()) {
                PlayerScorrevole(if (f.affiancata) 0.dp else f.copertina, Modifier.fillMaxSize()) {
                    PlayerDelPc(stato, chiudi = stato::chiudiInAscolto, copertina = if (f.affiancata) 0.dp else f.copertina, indietroAttivo = true)
                }
            }
            VeloInBasso(Modifier.weight(1f))
        }
    }
}

/** L'opacità del velo in fondo al player del comune (l'ultima tappa del suo gradiente). */
private const val VELO_IN_FONDO = 0.9f

/** Lo stesso velo in basso di SchermataPlayer (55 % dell'altezza, dal trasparente al fondo), largo quanto [modifier]. */
@Composable
private fun VeloInBasso(modifier: Modifier) {
    val fondo = LocalTema.current.colori.fondo
    Box(modifier.fillMaxHeight()) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.55f).align(Alignment.BottomCenter)
            .background(Brush.verticalGradient(listOf(Color.Transparent, fondo.copy(alpha = 0.82f), fondo.copy(alpha = VELO_IN_FONDO)))))
    }
}

/**
 * Il player del comune con i comandi del PC, nella vista e nella linguetta: Coda e Testo aprono la loro linguetta (e
 * chiudono la vista), Audio e Timer aprono la loro pagina del comune al posto del player, come sul telefono (la freccia
 * torna al player; dal 11/12 anche Audio, che prima si apriva nel contenuto dietro la vista). [copertina] è il lato massimo della
 * copertina (0 = senza).
 */
@Composable
internal fun PlayerDelPc(
    stato: StatoGuscioPc,
    chiudi: () -> Unit,
    copertina: Dp,
    indietroAttivo: Boolean,
    azioniExtra: @Composable RowScope.() -> Unit = {},
) {
    if (stato.timer) { SchermataTimer(chiudi = stato::chiudiTimer, indietroAttivo = indietroAttivo); return }
    if (stato.audio) { SchermataAudio(chiudi = stato::chiudiAudio, indietroAttivo = indietroAttivo); return }
    // Album e artisti si aprono nel contenuto, che torna in vista sopra il pannello (aprire una pagina chiude la vista).
    val apriPagina: (Destinazione) -> Unit = { stato.navigazione.apri(it); stato.pannello.usato(Parte.CONTENUTO) }
    SchermataPlayer(
        chiudi = chiudi,
        apriCoda = { stato.chiudiInAscolto(); stato.pannello.scegli(Linguetta.CODA) },
        apriTesto = { stato.chiudiInAscolto(); stato.pannello.scegli(Linguetta.TESTO) },
        apriAudio = stato::apriAudio,
        apriTimer = stato::apriTimer,
        indietroAttivo = indietroAttivo,
        copertinaMassima = copertina,
        cuore = { CuorePlayer() },
        azioniExtra = azioniExtra,
        // Titolo e artisti collegati ad album e artisti, come nella barra del lettore.
        titoli = { b, stileTitolo, stileSotto -> TitoliInAscolto(b, stileTitolo, stileSotto, apriPagina) },
    )
}

/**
 * Il player alto quanto lo spazio che ha, ma mai meno della [copertina] più il player senza copertina: in una finestra
 * troppo bassa scorre invece di schiacciarsi.
 */
@Composable
internal fun PlayerScorrevole(copertina: Dp, modifier: Modifier, contenuto: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        val alto = maxOf(maxHeight, copertina + MisureFinestra.PLAYER_SENZA_COPERTINA)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(alto)) { contenuto() }
        }
    }
}

/** Il tasto della linguetta In ascolto che apre la vista grande: quattro angoli verso fuori. */
internal val ICONA_ALLARGA = iconaPc("allarga", "M4 9V4h5", "M15 4h5v5", "M20 15v5h-5", "M9 20H4v-5")
