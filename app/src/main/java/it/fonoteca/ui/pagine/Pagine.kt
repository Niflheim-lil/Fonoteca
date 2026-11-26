package it.fonoteca.ui.pagine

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.*
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.CopertinaArtista
import it.fonoteca.ui.schermate.RigaBrano
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Una pagina aperta sopra la scheda: album, artista o playlist (compito 8). */
sealed interface Destinazione {
    data class DiAlbum(val id: String, val anteprima: Album? = null) : Destinazione
    data class DiArtista(val id: String, val nome: String? = null) : Destinazione
    data class DiPlaylist(val id: String, val titolo: String? = null) : Destinazione
    data class DiPlaylistLocale(val id: Long) : Destinazione
    data class DiAlbumScaricato(val titolo: String, val artista: String?) : Destinazione
    data class DiRaccolta(val titolo: String, val sottotitolo: String, val brani: List<Brano>) : Destinazione
    data object ImportaSpotify : Destinazione
    data object AccessoYtm : Destinazione
}

class Navigazione(val apri: (Destinazione) -> Unit, val indietro: () -> Unit)
val LocalNavigazione = staticCompositionLocalOf { Navigazione({}, {}) }

/** Carica in sottofondo, con stato di attesa ed errore (con Riprova). */
@Composable
private fun <T> Caricamento(chiave: Any, carica: suspend () -> T, contenuto: @Composable (T) -> Unit) {
    val tema = LocalTema.current
    var tentativo by remember { mutableIntStateOf(0) }
    val esito by produceState<Result<T>?>(null, chiave, tentativo) { value = runCatching { withContext(Dispatchers.IO) { carica() } } }
    when {
        esito == null -> Text("Carico…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(20.dp))
        esito!!.isFailure -> Column(Modifier.padding(20.dp)) {
            Text("Non riesco a caricare la pagina. Controlla la connessione.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
            Text("Riprova", style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.accento),
                modifier = Modifier.clickable { tentativo++ }.padding(vertical = 12.dp))
        }
        else -> contenuto(esito!!.getOrThrow())
    }
}

@Composable
fun PaginaDestinazione(d: Destinazione) {
    val ytm = remember { YouTubeMusic() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TastoIcona(Icone.indietro, "Indietro", alTocco = LocalNavigazione.current.indietro)
        }
        when (d) {
            is Destinazione.DiAlbum -> Caricamento(d.id, { ytm.paginaAlbum(d.id) }) { PaginaAlbumVista(it) }
            is Destinazione.DiArtista -> Caricamento(d.id, { ytm.paginaArtista(d.id) }) { PaginaArtistaVista(it) }
            is Destinazione.DiPlaylist -> Caricamento(d.id, { ytm.braniPlaylist(d.id) }) { PaginaPlaylistVista(d.titolo, it) }
            is Destinazione.DiPlaylistLocale -> it.fonoteca.ui.libreria.PaginaPlaylistLocale(d.id)
            is Destinazione.DiAlbumScaricato -> it.fonoteca.ui.libreria.PaginaAlbumScaricato(d.titolo, d.artista)
            is Destinazione.DiRaccolta -> it.fonoteca.ui.home.PaginaRaccolta(d.titolo, d.sottotitolo, d.brani)
            Destinazione.ImportaSpotify -> it.fonoteca.ui.importa.SchermataImporta()
            Destinazione.AccessoYtm -> it.fonoteca.ui.account.SchermataAccesso()
        }
    }
}

@Composable
private fun Intestazione(copertina: String?, rotonda: Boolean, tipo: String, titolo: String, dettagli: String?, alPlay: (() -> Unit)?) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (rotonda) CopertinaArtista(copertina, 120.dp) else Copertina(copertina, 120.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(tipo.uppercase(), style = tema.stileEtichetta(10.sp, tema.colori.accento))
            Text(titolo, style = tema.stileTitolo(24.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            dettagli?.let { Text(it, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 2) }
        }
        alPlay?.let { TastoPlay(false, 56.dp, alTocco = it) }
    }
}

@Composable
private fun PaginaAlbumVista(p: PaginaAlbum) {
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Intestazione(p.album.copertina, false, p.album.tipo ?: "Album", p.album.titolo,
            listOfNotNull(p.album.artista, p.album.anno, p.dettagli).joinToString(" · "), alPlay = { r?.suona(p.brani, 0) }) }
        item { AzioniAlbum(p) }
        p.album.idArtista?.let { id -> item {
            Text("Vai a ${p.album.artista ?: "artista"}", style = LocalTema.current.stileTesto(14.sp, FontWeight.SemiBold, LocalTema.current.colori.accento),
                modifier = Modifier.clickable { nav.apri(Destinazione.DiArtista(id, p.album.artista)) }.padding(horizontal = 16.dp, vertical = 10.dp))
        } }
        itemsIndexed(p.brani, key = { i, b -> "$i${b.id}" }) { i, b ->
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("%02d".format(i + 1), style = LocalTema.current.stileNumeri(13.sp), modifier = Modifier.width(32.dp))
                RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b) { r?.suona(p.brani, i) }
            }
        }
    }
}

@Composable
private fun PaginaArtistaVista(p: PaginaArtista) {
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
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(p.simili, key = { it.id }) { a ->
                        Column(Modifier.width(104.dp).clickable { nav.apri(Destinazione.DiArtista(a.id, a.nome)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            CopertinaArtista(a.copertina, 96.dp)
                            Text(a.nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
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
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(l, key = { it.id }) { a ->
            Column(Modifier.width(132.dp).clickable(onClickLabel = "Apri ${a.titolo}") { apri(a) }) {
                Copertina(a.copertina, 132.dp)
                Text(a.titolo, style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text((if (conArtista) listOfNotNull(a.artista, a.tipo) else listOfNotNull(a.tipo, a.anno)).filter { it.isNotBlank() }.joinToString(" · "), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
            }
        }
    }
}

@Composable
private fun PaginaPlaylistVista(titolo: String?, brani: List<Brano>) {
    val r = LocalRiproduzione.current
    if (brani.isEmpty()) { StatoVuoto("Playlist vuota", "Questa playlist non ha brani o non è pubblica."); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Intestazione(brani.first().copertina, false, "Playlist", titolo ?: "Playlist", "${brani.size} brani", alPlay = { r?.suona(brani, 0) }) }
        item {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PulsanteScarica(brani)
                it.fonoteca.ui.player.AzioneTesto("In coda") { r?.aggiungiInCoda(brani) }
            }
        }
        itemsIndexed(brani, key = { i, b -> "$i${b.id}" }) { i, b ->
            Box(Modifier.padding(horizontal = 16.dp)) { RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b) { r?.suona(brani, i) } }
        }
    }
}

/** Cuore dell'album (Album preferiti), tutto l'album in coda o in una playlist, archiviazione (compito 11). */
@Composable
private fun AzioniAlbum(p: PaginaAlbum) {
    val tema = LocalTema.current
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as it.fonoteca.FonotecaApp
    val r = LocalRiproduzione.current
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
    val preferito by app.libreria.albumPreferito(p.album.id).collectAsState(initial = false)
    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TastoIcona(if (preferito) Icone.cuorePieno else Icone.cuore, if (preferito) "Togli dagli album preferiti" else "Aggiungi agli album preferiti",
            colore = if (preferito) tema.colori.accento2 else tema.colori.testoTenue) { app.libreria.cambiaAlbumPreferito(p.album, !preferito) }
        PulsanteScarica(p.brani, "Scarica l'album")
        it.fonoteca.ui.player.AzioneTesto("In coda") { r?.aggiungiInCoda(p.brani) }
        it.fonoteca.ui.player.AzioneTesto("In una playlist") { azioni.aggiungiAPlaylist(p.brani) }
    }
}

/**
 * Scarica tutti i brani insieme (album, playlist, preferiti; 26/11, richiesta di Claudio): ognuno riceve subito il suo
 * numero FNT e si scaricano in sottofondo, tre alla volta, anche ad app chiusa. Si ascoltano poi senza rete.
 */
@Composable
fun PulsanteScarica(brani: List<Brano>, testo: String = "Scarica tutto") {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tema = LocalTema.current
    Row(
        Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = testo) {
            if (brani.isEmpty()) return@clickable
            it.fonoteca.archivio.Archivio.archivia(ctx, brani)
            android.widget.Toast.makeText(ctx, "Scarico ${brani.size} brani in sottofondo", android.widget.Toast.LENGTH_SHORT).show()
        }.padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(Icone.scarica, contentDescription = null, tint = tema.colori.accento, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(testo, style = tema.stileTesto(13.sp, androidx.compose.ui.text.font.FontWeight.SemiBold, tema.colori.accento))
    }
}
