package it.fonoteca.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.home.ProblemaHome
import it.fonoteca.home.Raccolta
import it.fonoteca.home.brano
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Scaffale
import it.fonoteca.ui.LocalMisureElenco
import it.fonoteca.ui.LocalTestiPiattaforma
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.Testata
import it.fonoteca.ui.FilaOrizzontale
import it.fonoteca.ui.elementiInColonne
import it.fonoteca.ui.manoDelPc
import it.fonoteca.ui.cartaDelPc
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.FilaAlbum
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.RigaBrano
import it.fonoteca.dati.brano as branoArchiviato
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.launch

/**
 * Le parti in più della Home sul PC (R2, Claudio il 10/12: "riempi un po' la home"), scritte nel jvmMain
 * (AggiunteHomePc) e fornite da SchermataHomePc. Sul telefono non ci sono ([LocalAggiunteHome] vale null) e la Home
 * resta quella di sempre.
 */
internal interface AggiunteHome {
    /** Il saluto grande in cima, al posto della testata "Home" e del saluto piccolo del telefono. */
    @Composable
    fun Saluto(saluto: String, apriAspetto: () -> Unit)

    /** Sotto il saluto. [vuota]: nessun ascolto ancora (il primo avvio). */
    fun LazyListScope.inCima(vuota: Boolean)

    /** Le raccolte della settimana, al posto della fila del telefono. */
    @Composable
    fun Raccolte(l: List<Raccolta>, apri: (Raccolta) -> Unit)

    /** Dopo i consigliati: le sezioni della libreria. */
    fun LazyListScope.libreria()

    /** Dopo brani e album di uno scaffale di YouTube Music: le sue playlist e i suoi artisti, che il telefono non mostra. */
    fun LazyListScope.scaffale(s: Scaffale)
}

internal val LocalAggiunteHome = staticCompositionLocalOf<AggiunteHome?> { null }

/** La Home (compiti 28-30): la prima scheda. Stile Spotify, calcolata sul telefono, funziona senza account. */
@Composable
fun SchermataHome(apriAspetto: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val aggiunte = LocalAggiunteHome.current
    val r = LocalRiproduzione.current
    val nav = LocalNavigazione.current
    val colonne = LocalMisureElenco.current.colonne
    val c by app.home.contenuto.collectAsState()
    val aggiornando by app.home.inAggiornamento.collectAsState()
    val problema by app.home.problema.collectAsState()
    val recenti by app.db.ascolti().recenti(20).collectAsState(initial = emptyList())
    val ambito = rememberCoroutineScope()
    LaunchedEffect(Unit) { app.home.apri() }
    // Tornata la rete, la Home si prepara da sola (oltre al tasto "Riprova").
    DisposableEffect(Unit) {
        val avviso = app.rete.allaRiconnessione {
            if (app.home.problema.value == ProblemaHome.RETE) ambito.launch { app.home.aggiorna() }
        }
        onDispose { avviso.close() }
    }
    val saluto = remember { when (java.time.LocalTime.now().hour) { in 5..12 -> "Buongiorno"; in 13..17 -> "Buon pomeriggio"; in 18..22 -> "Buonasera"; else -> "Buonanotte" } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        // Sul telefono il marchio del corvo apre la testata della Home, nel materiale del tema (dicembre 2026).
        item {
            if (aggiunte != null) aggiunte.Saluto(saluto, apriAspetto)
            else Testata(Scheda.HOME.nome, Scheda.HOME.pagina, apriAspetto,
                sinistra = { MarchioCorvo(Modifier.padding(start = 12.dp, end = 10.dp), dimensione = 30.dp) })
        }
        item {
            if (aggiunte == null) Text(saluto, style = tema.stileTesto(15.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 16.dp))
            if (c == null && aggiornando) Text("Preparo la tua Home…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(16.dp))
        }
        problema?.let { p -> item(key = "problema") {
            AvvisoSenzaRete(p, salvata = c?.let { it.consigliati.isNotEmpty() || it.novita.isNotEmpty() || it.scaffali.isNotEmpty() || it.raccolte.isNotEmpty() } == true,
                inCorso = aggiornando) { ambito.launch { app.home.aggiorna() } }
        } }
        aggiunte?.run { inCima(recenti.isEmpty()) }
        if (recenti.isNotEmpty()) {
            item { Titolo("Ascoltati di recente") }
            item {
                val brani = recenti.map { it.brano() }
                FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(brani, key = { _, b -> b.id }) { i, b -> CartaBrano(b) { r?.suona(brani, i) } }
                } }
            }
        }
        c?.raccolte?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Titolo("Le tue raccolte della settimana") }
            item {
                if (aggiunte != null) aggiunte.Raccolte(l) { nav.apri(Destinazione.DiRaccolta(it.titolo, it.sottotitolo, it.brani)) }
                else FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(l, key = { it.id }) { CartaRaccolta(it) { nav.apri(Destinazione.DiRaccolta(it.titolo, it.sottotitolo, it.brani)) } }
                } }
            }
        }
        c?.consigliati?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Titolo("Consigliati per te", "In base a ciò che ascolti") { r?.suona(l, 0) } }
            // Dove c'è spazio i consigliati stanno in più colonne (ognuna con i suoi 16 dp di margine, così fra l'una e l'altra ne restano 32).
            val consigliati = l.take(6).withIndex().toList()
            elementiInColonne(consigliati, colonne, { "c" + it.value.id }, spazio = 0.dp) { (i, b) ->
                Box(Modifier.padding(horizontal = 16.dp)) { RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b) { r?.suona(l, i) } }
            }
        }
        aggiunte?.run { libreria() }
        c?.novita?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Titolo("Novità", "Prima gli artisti che ascolti") }
            item { FilaAlbum(l, conArtista = true) { nav.apri(Destinazione.DiAlbum(it.id, it)) } }
        }
        c?.fuoriTema?.takeIf { it.isNotEmpty() }?.let { l ->
            item { Titolo("Fuori tema", "Lontano dai tuoi soliti ascolti: da provare") { r?.suona(l, 0) } }
            item {
                FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(l, key = { _, b -> "f" + b.id }) { i, b -> CartaBrano(b) { r?.suona(l, i) } }
                } }
            }
        }
        c?.scaffali?.forEach { s ->
            if (s.brani.isNotEmpty()) {
                item { Titolo(s.titolo, "Da YouTube Music") { r?.suona(s.brani, 0) } }
                item {
                    FilaOrizzontale { fila -> LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(s.brani, key = { _, b -> s.titolo + b.id }) { i, b -> CartaBrano(b) { r?.suona(s.brani, i) } }
                    } }
                }
            }
            if (s.album.isNotEmpty()) {
                item { Titolo(s.titolo, "Da YouTube Music") }
                item { FilaAlbum(s.album, conArtista = true) { nav.apri(Destinazione.DiAlbum(it.id, it)) } }
            }
            aggiunte?.run { scaffale(s) }
        }
        if (c != null && recenti.isEmpty()) item {
            Text("Più ascolti, più la Home diventa tua: consigli, scoperte e, ogni lunedì, le raccolte della settimana.",
                style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(16.dp))
        }
    }
}

/**
 * La Home quando YouTube non risponde (piano del 26/11, punto 5): perché, i brani scaricati da ascoltare subito e
 * "Riprova". Se c'è una Home salvata resta sotto, con una riga che dice che è quella dell'ultima volta.
 */
@Composable
private fun AvvisoSenzaRete(p: ProblemaHome, salvata: Boolean, inCorso: Boolean, riprova: () -> Unit) {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val testi = LocalTestiPiattaforma.current
    val scaricati by app.db.catalogo().archiviati().collectAsState(initial = emptyList())
    val brani = remember(scaricati) { scaricati.filter { it.file != null }.map { it.branoArchiviato() } }
    Pannello(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)) {
            Text(if (p == ProblemaHome.RETE) "SEI OFFLINE" else "YOUTUBE CHIEDE UNA PAUSA", style = tema.stileEtichetta(10.sp, tema.colori.accento))
            Text(
                when {
                    p == ProblemaHome.PAUSA -> "YouTube ha ricevuto troppe richieste da questa rete: la Home si aggiorna più tardi."
                    salvata -> "Qui sotto c'è la Home dell'ultima volta: si aggiorna appena torna la connessione."
                    else -> "La Home si prepara appena torna la connessione."
                },
                style = tema.stileTesto(14.sp), modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                if (brani.isEmpty()) testi.senzaReteSenzaScaricati
                else if (brani.size == 1) "Intanto puoi ascoltare il brano che hai scaricato."
                else "Intanto puoi ascoltare i ${brani.size} brani che hai scaricato.",
                style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(top = 4.dp),
            )
            Row(Modifier.offset(x = (-8).dp), verticalAlignment = Alignment.CenterVertically) {
                if (brani.isNotEmpty()) AzioneTesto("Ascolta gli scaricati") { r?.suona(brani.shuffled(), 0) }
                if (inCorso) Text("Riprovo…", style = tema.stileTesto(13.sp, FontWeight.SemiBold, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp))
                else AzioneTesto("Riprova", alTocco = riprova)
            }
        }
    }
}

@Composable
internal fun Titolo(testo: String, sotto: String? = null, suonaTutto: (() -> Unit)? = null) =
    IntestazioneSezione(testo, modifier = Modifier.padding(start = 16.dp, end = 8.dp), sotto = sotto,
        azione = suonaTutto?.let { { Pulsante("Riproduci", icona = Icone.play, alTocco = it) } })

@Composable
internal fun CartaBrano(b: Brano, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val lato = LocalMisureElenco.current.cartaBrano
    Column(Modifier.width(lato).cartaDelPc().clickable(onClickLabel = "Riproduci ${b.titolo}", onClick = alTocco).manoDelPc()) {
        Copertina(b.copertina, lato)
        Text(b.titolo, style = tema.stileTesto(13.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(b.artisti.joinToString(", "), style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Carta di una raccolta: mosaico di quattro copertine nella cornice del tema, con il titolo sopra. */
@Composable
internal fun CartaRaccolta(rc: Raccolta, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val lato = LocalMisureElenco.current.cartaRaccolta
    Column(Modifier.width(lato).cartaDelPc().clickable(onClickLabel = "Apri ${rc.titolo}", onClick = alTocco).manoDelPc()) {
        Box(Modifier.size(lato).clip(tema.forme.pannello).border(1.dp, Brush.linearGradient(tema.materiale), tema.forme.pannello)) {
            Column {
                rc.brani.take(4).chunked(2).forEach { riga -> Row { riga.forEach { Copertina(it.copertina, lato / 2, androidx.compose.ui.graphics.RectangleShape) } } }
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, tema.colori.fondo.copy(alpha = 0.85f)))))
            Text(rc.titolo, style = tema.stileTitolo(17.sp), maxLines = 2, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
        }
        // Sempre due righe di spazio (P5b): con caratteri più larghi o più stretti la frase va a capo in punti diversi,
        // e la sezione sotto saliva o scendeva cambiando tema.
        Text(rc.sottotitolo, style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 2, minLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Pagina di una raccolta: tutti i brani, riproducibili, archiviabili e salvabili come playlist. */
@Composable
fun PaginaRaccolta(titolo: String, sottotitolo: String, brani: List<Brano>) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val azioni = it.fonoteca.ui.libreria.LocalAzioniBrano.current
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
                it.fonoteca.ui.pagine.PulsanteScarica(brani)
            }
        }
        itemsIndexed(brani, key = { i, b -> "$i${b.id}" }) { i, b ->
            RigaBrano(null, b.titolo, b.artisti.joinToString(", "), b.durataSecondi, b.copertina, brano = b) { r?.suona(brani, i) }
        }
    }
}
