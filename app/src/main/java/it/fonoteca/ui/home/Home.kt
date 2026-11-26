package it.fonoteca.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.FonotecaApp
import it.fonoteca.home.Raccolta
import it.fonoteca.home.brano
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.Testata
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.FilaAlbum
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.RigaBrano
import it.fonoteca.ui.tema.*

/** La Home (compiti 28-30): la prima scheda. Stile Spotify, calcolata sul telefono, funziona senza account. */
@Composable
fun SchermataHome(apriAspetto: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalContext.current.applicationContext as FonotecaApp
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val c by app.home.contenuto.collectAsState()
    val aggiornando by app.home.inAggiornamento.collectAsState()
    val recenti by app.db.ascolti().recenti(20).collectAsState(initial = emptyList())
    LaunchedEffect(Unit) { app.home.apri() }
    val saluto = remember { when (java.time.LocalTime.now().hour) { in 5..12 -> "Buongiorno"; in 13..17 -> "Buon pomeriggio"; in 18..22 -> "Buonasera"; else -> "Buonanotte" } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Testata(Scheda.HOME, apriAspetto) }
        item {
            Text(saluto, style = tema.stileTesto(15.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 16.dp))
            if (c == null && aggiornando) Text("Preparo la tua Home…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(16.dp))
        }
        if (recenti.isNotEmpty()) {
            item { Titolo("Ascoltati di recente") }
            item {
                val brani = recenti.map { it.brano() }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(brani, key = { _, b -> b.id }) { i, b -> CartaBrano(b) { r?.suona(brani, i) } }
                }
            }
        }
        c?.raccolte?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Titolo("Le tue raccolte della settimana") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(l, key = { it.id }) { CartaRaccolta(it) { nav.apri(Destinazione.DiRaccolta(it.titolo, it.sottotitolo, it.brani)) } }
                }
            }
        }
        c?.consigliati?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Titolo("Consigliati per te", "In base a ciò che ascolti") { r?.suona(l, 0) } }
            itemsIndexed(l.take(6), key = { _, b -> "c" + b.id }) { i, b ->
                Box(Modifier.padding(horizontal = 16.dp)) { RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b) { r?.suona(l, i) } }
            }
        }
        c?.novita?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Titolo("Novità", "Prima gli artisti che ascolti") }
            item { FilaAlbum(l, conArtista = true) { nav.apri(Destinazione.DiAlbum(it.id, it)) } }
        }
        c?.fuoriTema?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Titolo("Fuori tema", "Lontano dai tuoi soliti ascolti: da provare") { r?.suona(l, 0) } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(l, key = { _, b -> "f" + b.id }) { i, b -> CartaBrano(b) { r?.suona(l, i) } }
                }
            }
        }
        c?.scaffali?.forEach { s ->
            if (s.brani.isNotEmpty()) {
                item { Titolo(s.titolo, "Da YouTube Music") { r?.suona(s.brani, 0) } }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(s.brani, key = { _, b -> s.titolo + b.id }) { i, b -> CartaBrano(b) { r?.suona(s.brani, i) } }
                    }
                }
            }
            if (s.album.isNotEmpty()) {
                item { Titolo(s.titolo, "Da YouTube Music") }
                item { FilaAlbum(s.album, conArtista = true) { nav.apri(Destinazione.DiAlbum(it.id, it)) } }
            }
        }
        if (c != null && recenti.isEmpty()) item {
            Text("Più ascolti, più la Home diventa tua: consigli, scoperte e, ogni lunedì, le raccolte della settimana.",
                style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun Titolo(testo: String, sotto: String? = null, suonaTutto: (() -> Unit)? = null) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(testo, style = tema.stileTitolo(21.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            sotto?.let { Text(it, style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue)) }
        }
        suonaTutto?.let { AzioneTesto("Riproduci", it) }
    }
}

@Composable
private fun CartaBrano(b: Brano, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Column(Modifier.width(128.dp).clickable(onClickLabel = "Riproduci ${b.titolo}", onClick = alTocco)) {
        Copertina(b.copertina, 128.dp)
        Text(b.titolo, style = tema.stileTesto(13.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(b.artisti.joinToString(", "), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Carta di una raccolta: mosaico di quattro copertine nella cornice del tema, con il titolo sopra. */
@Composable
private fun CartaRaccolta(rc: Raccolta, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Column(Modifier.width(164.dp).clickable(onClickLabel = "Apri ${rc.titolo}", onClick = alTocco)) {
        Box(Modifier.size(164.dp).clip(tema.forme.pannello).border(1.dp, Brush.linearGradient(tema.materiale), tema.forme.pannello)) {
            Column {
                rc.brani.take(4).chunked(2).forEach { riga -> Row { riga.forEach { Copertina(it.copertina, 82.dp, androidx.compose.ui.graphics.RectangleShape) } } }
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, tema.colori.fondo.copy(alpha = 0.85f)))))
            Text(rc.titolo, style = tema.stileTitolo(17.sp), maxLines = 2, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
        }
        Text(rc.sottotitolo, style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 2, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Pagina di una raccolta: tutti i brani, riproducibili, archiviabili e salvabili come playlist. */
@Composable
fun PaginaRaccolta(titolo: String, sottotitolo: String, brani: List<Brano>) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("RACCOLTA DELLA SETTIMANA", style = tema.stileEtichetta(10.sp, tema.colori.accento))
                    Text(titolo, style = tema.stileTitolo(24.sp))
                    Text(sottotitolo, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
                }
                TastoPlay(false, 52.dp) { r?.suona(brani, 0) }
            }
            Row {
                AzioneTesto("Casuale") { r?.suona(brani.shuffled(), 0) }
                AzioneTesto("Salva come playlist") { azioni.aggiungiAPlaylist(brani) }
                AzioneTesto("Archivia") { it.fonoteca.archivio.Archivio.archivia(ctx, brani) }
            }
        }
        itemsIndexed(brani, key = { i, b -> "$i${b.id}" }) { i, b ->
            RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b) { r?.suona(brani, i) }
        }
    }
}
