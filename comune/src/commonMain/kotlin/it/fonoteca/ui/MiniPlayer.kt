package it.fonoteca.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.ui.tema.*

/** Cuore nel player: aggiunge o toglie il brano in ascolto dai Preferiti. */
@Composable
fun CuorePlayer() {
    val tema = LocalTema.current
    val libreria = LocalServizi.current.libreria
    val r = it.fonoteca.player.LocalRiproduzione.current ?: return
    val stato by r.stato.collectAsState()
    val b = stato.brano ?: return
    val preferito by remember(b.id) { libreria.preferito(b) }.collectAsState(initial = false)
    TastoIcona(if (preferito) Icone.cuorePieno else Icone.cuore, if (preferito) "Togli dai preferiti" else "Aggiungi ai preferiti",
        colore = if (preferito) tema.colori.accento2 else tema.colori.testoTenue, dimensione = 26.dp) { libreria.cambiaPreferito(b, !preferito) }
}

/**
 * Mini player (piano estetico del 26/11): c'è solo quando un brano è caricato (anche in pausa); copertina, titolo,
 * artista, successivo e play, avanzamento sottile sul bordo alto. Tocco: si apre il player (la coda è lì).
 */
@Composable
fun MiniPlayerVuoto(apriCoda: () -> Unit, apriPlayer: () -> Unit) {
    val tema = LocalTema.current
    val riproduzione = it.fonoteca.player.LocalRiproduzione.current
    val stato by (riproduzione?.stato ?: remember { kotlinx.coroutines.flow.MutableStateFlow(it.fonoteca.player.StatoPlayer()) })
        .collectAsState()
    val brano = stato.brano ?: return
    Pannello(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(64.dp)
        .clickable(onClickLabel = "Apri il player", onClick = apriPlayer)) {
        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            it.fonoteca.ui.schermate.Copertina(brano.copertina, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(brano.titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(brano.artisti.joinToString(", "), style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (stato.haSuccessivo) TastoIcona(Icone.avanti, "Brano successivo", colore = tema.colori.testo, dimensione = 18.dp) { riproduzione?.successivo() }
            TastoPlay(inRiproduzione = stato.inRiproduzione, dimensione = 44.dp) { riproduzione?.playPausa() }
        }
        // Avanzamento: una linea sottile sul bordo alto, nel colore d'accento.
        if (stato.durataMs > 0) Box(Modifier.align(Alignment.TopStart).fillMaxWidth((stato.posizioneMs.toFloat() / stato.durataMs).coerceIn(0f, 1f))
            .height(2.dp).background(tema.colori.accento))
    }
}
