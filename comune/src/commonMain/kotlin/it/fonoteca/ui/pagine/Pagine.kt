package it.fonoteca.ui.pagine

import it.fonoteca.conNumero
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.dati.chiave
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.*
import it.fonoteca.ui.IntestazioneTabella
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.FilaOrizzontale
import it.fonoteca.ui.LocalMisureElenco
import it.fonoteca.ui.manoDelPc
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.CopertinaArtista
import it.fonoteca.ui.schermate.RigaBrano
import it.fonoteca.ui.tema.*

@Composable
private fun Intestazione(copertina: String?, rotonda: Boolean, tipo: String, titolo: String, dettagli: String?, alPlay: (() -> Unit)?) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rotonda) CopertinaArtista(copertina, 120.dp) else Copertina(copertina, 120.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(tipo.uppercase(), style = tema.stileEtichetta(10.sp, tema.colori.testoTenue))
            Text(titolo, style = tema.stileTitolo(24.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            dettagli?.let { Text(it, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 2) }
        }
        alPlay?.let { TastoPlay(false, 56.dp, alTocco = it) }
    }
}

@Composable
internal fun PaginaAlbumVista(p: PaginaAlbum) {
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val tabella = LocalMisureElenco.current.tabella
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Intestazione(p.album.copertina, false, p.album.tipo ?: "Album", p.album.titolo,
            listOfNotNull(p.album.artista, p.album.anno, p.dettagli).joinToString(" · "), alPlay = { r?.suona(p.brani, 0) }) }
        item { AzioniAlbum(p) }
        item { AvanzamentoScaricamento(p.brani) }
        item { Spacer(Modifier.height(8.dp)) }
        // In tabella l'album è lo stesso per tutte le righe: niente colonna Album.
        if (tabella) item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneTabella(conAlbum = false) } }
        itemsIndexed(p.brani, key = { i, b -> "$i${b.id}" }) { i, b ->
            Box(Modifier.padding(horizontal = 16.dp)) {
                RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, copertina = null, numero = i + 1, brano = b, inTabella = tabella) { r?.suona(p.brani, i) }
            }
        }
        p.album.idArtista?.let { id -> item {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Pulsante("Altro di ${p.album.artista ?: "questo artista"}", icona = Icone.fonoteca) { nav.apri(Destinazione.DiArtista(id, p.album.artista)) }
            }
        } }
    }
}

@Composable
internal fun PaginaArtistaVista(p: PaginaArtista) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Intestazione(p.artista.copertina, true, "Artista", p.artista.nome, null, alPlay = if (p.braniTop.isNotEmpty()) { { r?.suona(p.braniTop, 0) } } else null) }
        if (p.braniTop.isNotEmpty()) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneSezione("Brani più ascoltati") } }
            itemsIndexed(p.braniTop, key = { i, b -> "t$i${b.id}" }) { i, b ->
                Box(Modifier.padding(horizontal = 16.dp)) { RigaBrano(null, b.titolo, b.album?.let { "album $it" } ?: "", b.durataSecondi, b.copertina, brano = b) { r?.suona(p.braniTop, i) } }
            }
        }
        listOf("Album" to p.album, "Singoli ed EP" to p.singoli).filter { it.second.isNotEmpty() }.forEach { (titolo, l) ->
            item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneSezione(titolo) } }
            item { FilaAlbum(l) { nav.apri(Destinazione.DiAlbum(it.id, it)) } }
        }
        if (p.simili.isNotEmpty()) {
            item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneSezione("Ai fan potrebbe anche piacere") } }
            item {
                FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(p.simili, key = { it.id }) { a ->
                        Column(Modifier.width(104.dp).clickable { nav.apri(Destinazione.DiArtista(a.id, a.nome)) }.manoDelPc(), horizontalAlignment = Alignment.CenterHorizontally) {
                            CopertinaArtista(a.copertina, 96.dp)
                            Text(a.nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                } }
            }
        }
        p.descrizione?.takeIf { it.isNotBlank() }?.let { item {
            Column(Modifier.padding(16.dp)) {
                IntestazioneSezione("Biografia")
                Text(it, style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
        } }
    }
}

@Composable
fun FilaAlbum(l: List<Album>, conArtista: Boolean = false, apri: (Album) -> Unit) {
    val tema = LocalTema.current
    val lato = LocalMisureElenco.current.cartaAlbum
    FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(l, key = { it.id }) { a ->
            Column(Modifier.width(lato).clickable(onClickLabel = "Apri ${a.titolo}") { apri(a) }.manoDelPc()) {
                Copertina(a.copertina, lato)
                Text(a.titolo, style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text((if (conArtista) listOfNotNull(a.artista, a.tipo) else listOfNotNull(a.tipo, a.anno)).filter { it.isNotBlank() }.joinToString(" · "), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
            }
        }
    } }
}

/** Una playlist di YouTube Music: in testa la sua miniatura, se arriva da un elenco che la conosce (compito 62). */
@Composable
internal fun PaginaPlaylistVista(titolo: String?, brani: List<Brano>, copertina: String?) {
    val r = LocalRiproduzione.current
    val tabella = LocalMisureElenco.current.tabella
    val conAlbum = LocalMisureElenco.current.colonnaAlbum
    if (brani.isEmpty()) { StatoVuoto("Playlist vuota", "Questa playlist non ha brani o non è pubblica."); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Intestazione(copertina ?: brani.first().copertina, false, "Playlist", titolo ?: "Playlist", conNumero(brani.size, "brano", "brani"), alPlay = { r?.suona(brani, 0) }) }
        item {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Pulsante("Casuale", icona = Icone.casuale) { r?.suona(brani.shuffled(), 0) }
                PulsanteScarica(brani, "Scarica")
                Pulsante("In coda", icona = Icone.coda) { r?.aggiungiInCoda(brani) }
            }
        }
        item { AvanzamentoScaricamento(brani) }
        if (tabella) item { Box(Modifier.padding(horizontal = 16.dp)) { IntestazioneTabella(conAlbum = conAlbum, conCopertina = true) } }
        itemsIndexed(brani, key = { i, b -> "$i${b.id}" }) { i, b ->
            Box(Modifier.padding(horizontal = 16.dp)) {
                RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b,
                    numero = if (tabella) i + 1 else null, album = if (tabella && conAlbum) b.album.orEmpty() else null, inTabella = tabella) { r?.suona(brani, i) }
            }
        }
    }
}

/** Cuore dell'album (Album preferiti), tutto l'album in coda o in una playlist, archiviazione (compito 11). */
@Composable
private fun AzioniAlbum(p: PaginaAlbum) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
    val preferito by app.libreria.albumPreferito(p.album.id).collectAsState(initial = false)
    // Una riga di azioni uguale in album, playlist e raccolte: cuore, Casuale, Scarica, In coda, In una playlist.
    Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        TastoIcona(if (preferito) Icone.cuorePieno else Icone.cuore, if (preferito) "Togli dagli album preferiti" else "Aggiungi agli album preferiti",
            colore = if (preferito) tema.colori.accento2 else tema.colori.testo) { app.libreria.cambiaAlbumPreferito(p.album, !preferito) }
        Pulsante("Casuale", icona = Icone.casuale) { r?.suona(p.brani.shuffled(), 0) }
        PulsanteScarica(p.brani, "Scarica")
        Pulsante("In coda", icona = Icone.coda) { r?.aggiungiInCoda(p.brani) }
        Pulsante("In una playlist", icona = Icone.aggiungi) { azioni.aggiungiAPlaylist(p.brani) }
    }
}

/**
 * Quanti brani di questo album (o playlist) sono scaricati, mentre si scaricano e dopo (piano del 26/11, punto 9):
 * "Scarico… 12 di 17", "in attesa del Wi-Fi", oppure i mancanti con "Riprova i mancanti". Non compare finché non si
 * è chiesto di scaricare almeno un brano della lista. Dove non ci sono scaricamenti (il PC) non compare mai.
 */
@Composable
fun AvanzamentoScaricamento(brani: List<Brano>) {
    val app = LocalServizi.current
    val scaricamenti = app.scaricamenti ?: return
    val tema = LocalTema.current
    val chiavi = remember(brani) { brani.map { it.chiave() }.distinct().take(900) }
    val voci by remember(chiavi) { app.db.catalogo().vociAttive(chiavi) }.collectAsState(initial = emptyList())
    val lavoro by remember { scaricamenti.stato() }.collectAsState(initial = it.fonoteca.archivio.StatoLavoro.FERMO)
    val soloWifi by app.preferenze.soloWifi.collectAsState(initial = false)
    if (voci.isEmpty()) return
    val fatti = voci.count { it.file != null }
    val totale = voci.size
    val mancanti = totale - fatti
    val mb = voci.sumOf { it.byte } / 1_000_000.0
    val testo = when {
        mancanti == 0 -> if (totale == chiavi.size) "Tutto scaricato: ${conNumero(totale, "brano", "brani")}, %.0f MB".format(mb)
            else "${if (totale == 1) "Scaricato" else "Scaricati"} ${conNumero(totale, "brano", "brani")} su ${chiavi.size}, %.0f MB".format(mb)
        lavoro == it.fonoteca.archivio.StatoLavoro.IN_CORSO -> "Scarico… $fatti di $totale"
        lavoro == it.fonoteca.archivio.StatoLavoro.IN_ATTESA && soloWifi -> "$fatti di $totale scaricati · in attesa del Wi-Fi"
        lavoro == it.fonoteca.archivio.StatoLavoro.IN_ATTESA -> "$fatti di $totale scaricati · in attesa della rete o del prossimo tentativo"
        else -> "$fatti di $totale scaricati · $mancanti non ancora"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(testo, style = tema.stileTesto(13.sp, FontWeight.Normal, if (mancanti == 0) tema.colori.accento else tema.colori.testoTenue), modifier = Modifier.weight(1f))
            // "Riprova" serve se il lavoro è fermo o aspetta il prossimo tentativo; non se aspetta solo il Wi-Fi.
            val aspettaWifi = soloWifi && lavoro == it.fonoteca.archivio.StatoLavoro.IN_ATTESA
            if (mancanti > 0 && lavoro != it.fonoteca.archivio.StatoLavoro.IN_CORSO && !aspettaWifi)
                it.fonoteca.ui.player.AzioneTesto("Riprova i mancanti") { scaricamenti.riprovaMancanti() }
        }
        if (mancanti > 0) Box(Modifier.padding(top = 2.dp, bottom = 6.dp).fillMaxWidth().height(3.dp).background(tema.colori.bordo)) {
            Box(Modifier.fillMaxWidth(fatti.toFloat() / totale).fillMaxHeight().background(tema.pennelloMateriale()))
        }
    }
}

/**
 * Scarica tutti i brani insieme (album, playlist, preferiti; 26/11, richiesta di Claudio): ognuno riceve subito il suo
 * numero FNT e si scaricano in sottofondo, tre alla volta, anche ad app chiusa. Si ascoltano poi senza rete. Dove non
 * ci sono scaricamenti (il PC) il pulsante non compare.
 */
@Composable
fun PulsanteScarica(brani: List<Brano>, testo: String = "Scarica tutto") {
    val scaricamenti = LocalServizi.current.scaricamenti ?: return
    val avvisi = LocalAvvisi.current
    Pulsante(testo, icona = Icone.scarica) {
        if (brani.isNotEmpty()) {
            scaricamenti.archivia(brani)
            avvisi.avvisa("Scarico ${conNumero(brani.size, "brano", "brani")} in sottofondo")
        }
    }
}
