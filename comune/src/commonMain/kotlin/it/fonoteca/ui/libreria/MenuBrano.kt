package it.fonoteca.ui.libreria

import it.fonoteca.Marchio
import it.fonoteca.conNumero
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import it.fonoteca.LocalServizi
import it.fonoteca.dati.chiave
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.LocalGestiScrivania
import it.fonoteca.ui.LocalTestiPiattaforma
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.launch

/**
 * Ospita il menu ⋯ e le finestre delle playlist sopra tutta l'app. [alCambioLivello] dice quando se ne apre o chiude
 * uno (il PC lascia ai suoi tasti Spazio e Invio); il telefono non passa niente.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OspiteAzioniBrano(alCambioLivello: (Boolean) -> Unit = {}, contenuto: @Composable () -> Unit) {
    var menuPer by remember { mutableStateOf<Brano?>(null) }
    var perPlaylist by remember { mutableStateOf<List<Brano>?>(null) }
    val azioni = remember { AzioniBrano(apriMenu = { menuPer = it }, aggiungiAPlaylist = { perPlaylist = it }) }
    val aperto = menuPer != null || perPlaylist != null
    DisposableEffect(aperto) {
        alCambioLivello(aperto)
        onDispose { if (aperto) alCambioLivello(false) }
    }
    CompositionLocalProvider(LocalAzioniBrano provides azioni) {
        contenuto()
        menuPer?.let { b -> MenuBrano(b, chiudi = { menuPer = null }, aPlaylist = { menuPer = null; perPlaylist = listOf(b) }) }
        perPlaylist?.let { l -> SceltaPlaylist(l) { perPlaylist = null } }
    }
}

/** La larghezza del menu ⋯ sul PC. */
private val LARGHEZZA_MENU_PC = 420.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MenuBrano(b: Brano, chiudi: () -> Unit, aPlaylist: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val avvisi = LocalAvvisi.current
    val preferito by app.libreria.preferito(b).collectAsState(initial = false)
    val voceArchivio by remember(b.id) { app.db.catalogo().voceFlusso(b.chiave()) }.collectAsState(initial = null)
    val archiviato = voceArchivio?.takeIf { it.rimossoIl == null }
    val spiegaModo = LocalTestiPiattaforma.current.modoRadio
    // Sul telefono il modificatore di sempre (nessun gesto della scrivania); sul PC quello del guscio.
    // Sul PC più stretto (rifinitura dell'11/12): largo 640 come sul telefono sembrava un pannello, non un menu.
    val scrivania = LocalGestiScrivania.current
    ModalBottomSheet(onDismissRequest = chiudi, modifier = scrivania?.foglio ?: Modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = if (scrivania != null) LARGHEZZA_MENU_PC else androidx.compose.material3.BottomSheetDefaults.SheetMaxWidth,
        containerColor = tema.colori.fondo2, shape = tema.forme.pannello, dragHandle = null) {
        // Scorre: con il telefono in orizzontale le voci non stanno tutte nell'altezza (S4).
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Copertina(b.copertina, 52.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.titolo, style = tema.stileTesto(16.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(b.artisti.joinToString(", "), style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            fun avvisa(t: String) = avvisi.avvisa(t)
            VoceMenu(Icone.avanti, "Suona dopo") { r?.suonaDopo(b); avvisa("Suona dopo questo"); chiudi() }
            VoceMenu(Icone.coda, "Aggiungi in coda") { r?.aggiungiInCoda(b); avvisa("Aggiunto in coda"); chiudi() }
            VoceMenu(Icone.aggiungi, "Aggiungi a playlist", aPlaylist)
            // Radio da questo brano (26/11 sera, richiesta di Claudio): si sceglie come continuare, poi parte.
            var sceltaRadio by remember { mutableStateOf(false) }
            VoceMenu(Icone.audio, "Radio da questo brano") { sceltaRadio = !sceltaRadio }
            if (sceltaRadio) Column(Modifier.padding(start = 36.dp)) {
                it.fonoteca.sorgenti.ModoRadio.entries.filter { m -> m != it.fonoteca.sorgenti.ModoRadio.SPENTA }.forEach { m ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) {
                        r?.avviaRadio(b, m); avvisa("Radio: ${m.nome.lowercase()}"); chiudi()
                    }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(m.nome, style = tema.stileTesto(15.sp, FontWeight.SemiBold))
                            Text(spiegaModo(m), style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue))
                        }
                    }
                }
            }
            VoceMenu(if (preferito) Icone.cuorePieno else Icone.cuore, if (preferito) "Togli dai preferiti" else "Aggiungi ai preferiti") {
                app.libreria.cambiaPreferito(b, !preferito); chiudi()
            }
            // Dove non ci sono scaricamenti (il PC) le due voci non compaiono; sul telefono ci sono sempre.
            app.scaricamenti?.let { s ->
                if (archiviato == null) VoceMenu(Icone.scarica, "Scarica (resta tuo, anche senza rete)") {
                    s.archivia(listOf(b)); avvisa("Scaricamento avviato"); chiudi()
                } else VoceMenu(Icone.togli, "Togli dall'archivio · ${Marchio.numero(archiviato.fnt)}") {
                    s.togli(b.chiave()); avvisa("Tolto dall'archivio"); chiudi()
                }
            }
            b.albumId?.let { id -> VoceMenu(Icone.album, "Vai all'album") { nav.apri(Destinazione.DiAlbum(id)); chiudi() } }
            b.idArtisti.firstOrNull()?.let { id -> VoceMenu(Icone.artista, "Vai all'artista") { nav.apri(Destinazione.DiArtista(id, b.artisti.firstOrNull())); chiudi() } }
        }
    }
}

@Composable
internal fun VoceMenu(icona: ImageVector, testo: String, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().height(52.dp).clickable(role = Role.Button, onClick = alTocco), verticalAlignment = Alignment.CenterVertically) {
        Icon(icona, null, Modifier.size(20.dp), tint = tema.colori.testoTenue)
        Spacer(Modifier.width(16.dp))
        Text(testo, style = tema.stileTesto(16.sp))
    }
}

/** Scelta della playlist in cui aggiungere (o creazione di una nuova). */
@Composable
private fun SceltaPlaylist(brani: List<Brano>, chiudi: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val avvisi = LocalAvvisi.current
    val ambito = rememberCoroutineScope()
    val playlist by app.db.playlistViste().tutte().collectAsState(initial = emptyList())
    var nuova by remember { mutableStateOf(false) }
    if (nuova) {
        FinestraNome("Nuova playlist", "", "Crea") { nome ->
            nuova = false
            if (nome != null) ambito.launch {
                app.libreria.creaPlaylist(nome, brani)
                avvisi.avvisa("Playlist «$nome» creata"); chiudi()
            }
        }
        return
    }
    Dialog(onDismissRequest = chiudi) {
        Column(Modifier.clip(tema.forme.pannello).background(tema.colori.fondo2).border(1.dp, tema.colori.bordo, tema.forme.pannello).padding(16.dp)) {
            Text("Aggiungi a playlist", style = tema.stileTitolo(20.sp))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(52.dp).clickable { nuova = true }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icone.aggiungi, null, Modifier.size(20.dp), tint = tema.colori.accento)
                Spacer(Modifier.width(12.dp))
                Text("Nuova playlist", style = tema.stileTesto(16.sp, FontWeight.SemiBold, tema.colori.accento))
            }
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(playlist.filter { !it.seguita }, key = { it.id }) { p ->
                    Row(Modifier.fillMaxWidth().height(56.dp).clickable {
                        ambito.launch {
                            val n = app.libreria.aggiungiAPlaylist(p.id, brani)
                            avvisi.avvisa(if (n == 0) "Già presente in «${p.nome}»" else "Aggiunto a «${p.nome}»")
                            chiudi()
                        }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Copertina(p.copertina, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(p.nome, style = tema.stileTesto(15.sp, FontWeight.SemiBold), maxLines = 1)
                            Text(conNumero(p.brani, "brano", "brani"), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue))
                        }
                    }
                }
            }
        }
    }
}

/** Finestra con un campo di testo (nome di una playlist). [fatto] riceve null se si annulla. */
@Composable
fun FinestraNome(titolo: String, iniziale: String, conferma: String, fatto: (String?) -> Unit) {
    val tema = LocalTema.current
    var testo by remember { mutableStateOf(iniziale) }
    Dialog(onDismissRequest = { fatto(null) }) {
        Column(Modifier.clip(tema.forme.pannello).background(tema.colori.fondo2).border(1.dp, tema.colori.bordo, tema.forme.pannello).padding(18.dp)) {
            Text(titolo, style = tema.stileTitolo(20.sp))
            Spacer(Modifier.height(12.dp))
            BasicTextField(testo, { testo = it }, singleLine = true, textStyle = tema.stileTesto(17.sp), cursorBrush = SolidColor(tema.colori.accento),
                modifier = Modifier.fillMaxWidth().clip(tema.forme.piccola).background(tema.colori.pannello).border(1.dp, tema.colori.bordo, tema.forme.piccola).padding(12.dp))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text("Annulla", style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.testoTenue),
                    modifier = Modifier.clickable { fatto(null) }.padding(12.dp))
                Text(conferma, style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.accento),
                    modifier = Modifier.clickable(enabled = testo.isNotBlank()) { fatto(testo) }.padding(12.dp))
            }
        }
    }
}

/** Finestra dell'immagine di una playlist propria: sceglierne una dalla galleria o tornare a quella automatica. */
@Composable
fun FinestraImmaginePlaylist(sceltaAMano: Boolean, scegli: () -> Unit, automatica: () -> Unit, chiudi: () -> Unit) {
    val tema = LocalTema.current
    Dialog(onDismissRequest = chiudi) {
        Column(Modifier.clip(tema.forme.pannello).background(tema.colori.fondo2).border(1.dp, tema.colori.bordo, tema.forme.pannello).padding(16.dp)) {
            Text("Immagine della playlist", style = tema.stileTitolo(20.sp))
            Spacer(Modifier.height(8.dp))
            VoceMenu(Icone.modifica, "Cambia immagine") { chiudi(); scegli() }
            if (sceltaAMano) VoceMenu(Icone.togli, "Torna all'automatica") { chiudi(); automatica() }
        }
    }
}

/** Finestra Sì/No per le azioni che non si annullano (eliminare una playlist). */
@Composable
fun FinestraConferma(titolo: String, spiegazione: String, conferma: String, fatto: (Boolean) -> Unit) {
    val tema = LocalTema.current
    Dialog(onDismissRequest = { fatto(false) }) {
        Column(Modifier.clip(tema.forme.pannello).background(tema.colori.fondo2).border(1.dp, tema.colori.bordo, tema.forme.pannello).padding(18.dp)) {
            Text(titolo, style = tema.stileTitolo(20.sp))
            Spacer(Modifier.height(8.dp))
            Text(spiegazione, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                Text("Annulla", style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.testoTenue), modifier = Modifier.clickable { fatto(false) }.padding(12.dp))
                Text(conferma, style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.accento2), modifier = Modifier.clickable { fatto(true) }.padding(12.dp))
            }
        }
    }
}
