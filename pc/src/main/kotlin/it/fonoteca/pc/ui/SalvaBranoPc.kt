package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import it.fonoteca.LocalServizi
import it.fonoteca.dati.chiave
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.libreria.CopertinaPreferiti
import it.fonoteca.ui.libreria.FinestraNome
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import kotlinx.coroutines.launch

/**
 * Il + accanto al brano nella barra del lettore del PC, al posto del cuore (11/12, Claudio, come Spotify). Brano non
 * salvato: un clic lo mette nei Preferiti. Salvato (nei Preferiti o in una playlist): diventa ✓ nell'accento e un clic
 * apre il menu "Salva in" sopra la barra, con Preferiti e le playlist proprie da spuntare e togliere, e "Nuova playlist".
 */
@Composable
fun TastoSalvaBrano(b: Brano) {
    val tema = LocalTema.current
    val libreria = LocalServizi.current.libreria
    val avvisi = LocalAvvisi.current
    val chiave = b.chiave()
    val preferito by remember(chiave) { libreria.preferito(b) }.collectAsState(initial = false)
    val inPlaylist by remember(chiave) { libreria.playlistCon(b) }.collectAsState(initial = emptySet())
    var menu by remember(chiave) { mutableStateOf(false) }
    val salvato = preferito || inPlaylist.isNotEmpty()
    Box {
        Box(Modifier.size(40.dp).clip(tema.forme.piccola)
            .clickable(role = Role.Button, onClickLabel = if (salvato) "Scegli dove salvare" else "Aggiungi ai Preferiti") {
                if (salvato) menu = true else { libreria.cambiaPreferito(b, true); avvisi.avvisa("Aggiunto ai Preferiti") }
            }.pointerHoverIcon(PointerIcon.Hand), contentAlignment = Alignment.Center) {
            if (salvato) Box(Modifier.size(22.dp).clip(androidx.compose.foundation.shape.CircleShape).background(tema.colori.accento), contentAlignment = Alignment.Center) {
                Icon(Icone.fatto, "Salvato", Modifier.size(14.dp), tint = tema.colori.suChiaro)
            } else Box(Modifier.size(22.dp).border(1.5.dp, tema.colori.testoTenue, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icone.aggiungi, "Aggiungi ai Preferiti", Modifier.size(14.dp), tint = tema.colori.testoTenue)
            }
        }
        if (menu) {
            val su = with(LocalDensity.current) { 48.dp.roundToPx() }
            Popup(alignment = Alignment.BottomStart, offset = IntOffset(0, -su), onDismissRequest = { menu = false },
                properties = PopupProperties(focusable = true)) {
                MenuSalvaIn(b, preferito, inPlaylist) { menu = false }
            }
        }
    }
}

@Composable
private fun MenuSalvaIn(b: Brano, preferito: Boolean, inPlaylist: Set<Long>, chiudi: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val avvisi = LocalAvvisi.current
    val ambito = rememberCoroutineScope()
    val playlist by app.db.playlistViste().tutte().collectAsState(initial = emptyList())
    var nuova by remember { mutableStateOf(false) }
    if (nuova) FinestraNome("Nuova playlist", "", "Crea") { nome ->
        nuova = false
        if (nome != null) ambito.launch {
            app.libreria.creaPlaylist(nome, listOf(b))
            avvisi.avvisa("Playlist «$nome» creata")
            chiudi()
        }
    }
    Column(Modifier.width(300.dp).clip(tema.forme.pannello).background(tema.colori.fondo2)
        .border(1.dp, tema.colori.bordo, tema.forme.pannello).padding(vertical = 8.dp)) {
        Text("Salva in", style = tema.stileTesto(13.sp, FontWeight.SemiBold, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
        VoceSalva({ CopertinaPreferiti(36.dp) }, "Preferiti", preferito) {
            app.libreria.cambiaPreferito(b, !preferito)
            avvisi.avvisa(if (preferito) "Tolto dai Preferiti" else "Aggiunto ai Preferiti")
        }
        LazyColumn(Modifier.heightIn(max = 300.dp)) {
            items(playlist.filter { !it.seguita }, key = { it.id }) { p ->
                val dentro = p.id in inPlaylist
                VoceSalva({ Copertina(p.copertina, 36.dp) }, p.nome, dentro) {
                    if (dentro) {
                        app.libreria.togliBrano(p.id, b)
                        avvisi.avvisa("Tolto da «${p.nome}»")
                    } else ambito.launch {
                        app.libreria.aggiungiAPlaylist(p.id, listOf(b))
                        avvisi.avvisa("Aggiunto a «${p.nome}»")
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(44.dp).clickable(role = Role.Button) { nuova = true }.pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icone.aggiungi, null, Modifier.size(18.dp), tint = tema.colori.accento)
            Spacer(Modifier.width(10.dp))
            Text("Nuova playlist", style = tema.stileTesto(14.sp, FontWeight.SemiBold, tema.colori.accento))
        }
    }
}

/** Una voce del menu "Salva in": copertina, nome e la spunta (piena se il brano c'è). Un clic aggiunge o toglie. */
@Composable
private fun VoceSalva(copertina: @Composable () -> Unit, nome: String, dentro: Boolean, cambia: () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().height(48.dp).clickable(role = Role.Checkbox, onClickLabel = if (dentro) "Togli da $nome" else "Aggiungi a $nome", onClick = cambia)
        .pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        copertina()
        Spacer(Modifier.width(12.dp))
        Text(nome, style = tema.stileTesto(14.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        if (dentro) Box(Modifier.size(20.dp).clip(androidx.compose.foundation.shape.CircleShape).background(tema.colori.accento), contentAlignment = Alignment.Center) {
            Icon(Icone.fatto, "Presente", Modifier.size(12.dp), tint = tema.colori.suChiaro)
        } else Box(Modifier.size(20.dp).border(1.5.dp, tema.colori.testoTenue, androidx.compose.foundation.shape.CircleShape))
    }
}
