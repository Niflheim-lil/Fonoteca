package it.fonoteca.ui.libreria

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.chiaveFissata
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.EsitoFissa
import it.fonoteca.dati.Fissata
import it.fonoteca.dati.OrdinePersonale
import it.fonoteca.dati.RegoleLibreria
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.LocalGestiScrivania
import it.fonoteca.ui.manoDelPc
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import kotlinx.coroutines.launch

// "Fissa in cima" e ordine dei preferiti (11/12/2026, richiesta di Claudio: "fissare 10 playlist/album in cima alla
// visualizzazione e ordinare i preferiti per data di inserimento e poter ordinare quelli già esistenti"), in comune
// fra la Libreria del telefono, la sua scheda sul PC e la libreria a sinistra del PC. Le regole stanno in RegoleLibreria.

/**
 * L'ordine della Libreria, nelle preferenze del dispositivo con il nome dell'elenco (R1): i nomi di prima (RECENTI,
 * TITOLO, ARTISTA) restano gli stessi, così un ordine già salvato si rilegge. [nome] nel menu di scelta, [breve] sul
 * tasto accanto alla ricerca. [PERSONALIZZATO] vale per i brani preferiti (si trascinano); album, playlist e artisti,
 * che non si trascinano, lì restano dal più recente.
 */
enum class OrdineLibreria(val nome: String, val breve: String) {
    RECENTI("Aggiunti di recente", "Recenti"),
    MENO_RECENTI("Aggiunti per primi", "Meno recenti"),
    TITOLO("Titolo", "Titolo"),
    ARTISTA("Artista", "Artista"),
    PERSONALIZZATO("Personalizzato", "Personalizzato"),
}

/**
 * [l] (dal più recente, come arriva dal database) nell'[ordine]: dal più recente, dal primo aggiunto, per titolo o per
 * artista. Il personalizzato, che qui non c'è, resta dal più recente.
 */
fun <T> ordinaElenco(l: List<T>, ordine: OrdineLibreria, titolo: (T) -> String, artista: (T) -> String?): List<T> = when (ordine) {
    OrdineLibreria.RECENTI, OrdineLibreria.PERSONALIZZATO -> l
    OrdineLibreria.MENO_RECENTI -> l.asReversed()
    OrdineLibreria.TITOLO -> l.sortedBy { titolo(it).lowercase() }
    OrdineLibreria.ARTISTA -> l.sortedBy { artista(it).orEmpty().lowercase() }
}

/** I brani preferiti nell'[ordine], con quello trascinato ([personale]) per il personalizzato. */
fun ordinaPreferiti(l: List<BranoEntita>, ordine: OrdineLibreria, quando: Map<String, Long>, personale: OrdinePersonale?): List<BranoEntita> =
    if (ordine == OrdineLibreria.PERSONALIZZATO) RegoleLibreria.ordinePersonale(l, { it.chiave }, quando, personale)
    else ordinaElenco(l, ordine, { it.titolo }, { it.artisti })

/** La chiave di fissata di una playlist della Libreria (null senza uid, che non succede dalla versione 5). */
fun chiaveFissataPlaylist(uid: String?): String? = uid?.let { chiaveFissata(TipoElemento.PLAYLIST, it) }

/** La chiave di fissata di un album preferito. */
fun chiaveFissataAlbum(id: String): String = chiaveFissata(TipoElemento.PREFERITO_ALBUM, id)

/** Le fissate lette dal database, null finché non arrivano (si aggiornano da sole). */
@Composable
fun fissateLette(): State<List<Fissata>?> {
    val app = LocalServizi.current
    return remember(app) { app.libreria.fissate() }.collectAsState(initial = null)
}

/**
 * Le chiavi delle fissate che valgono, nel loro ordine ([RegoleLibreria.fissateAttive]), date quelle lette, gli uid
 * delle playlist e gli id degli album preferiti che ci sono.
 */
fun fissateAttive(fissate: List<Fissata>, uidPlaylist: List<String?>, idAlbum: List<String>): List<String> =
    RegoleLibreria.fissateAttive(fissate, (uidPlaylist.mapNotNull(::chiaveFissataPlaylist) + idAlbum.map(::chiaveFissataAlbum)).toHashSet())

/**
 * "Fissa in cima" o "Togli da in cima" per l'elemento [chiave] chiamato [nome], con l'avviso: all'undicesima dice che
 * il massimo è dieci e non fissa niente.
 */
@Composable
fun azioneFissa(): (chiave: String, fissata: Boolean, nome: String) -> Unit {
    val app = LocalServizi.current
    val avvisi = LocalAvvisi.current
    val ambito = rememberCoroutineScope()
    return remember(app, avvisi, ambito) {
        { chiave, fissata, nome ->
            if (fissata) {
                app.libreria.togliDaInCima(chiave)
                avvisi.avvisa("«$nome» non è più in cima")
            } else ambito.launch {
                when (app.libreria.fissa(chiave)) {
                    EsitoFissa.FISSATA -> avvisi.avvisa("«$nome» è in cima alla Libreria")
                    EsitoFissa.GIA_FISSATA -> Unit
                    EsitoFissa.TROPPE -> avvisi.avvisa("Puoi fissare al massimo ${RegoleLibreria.MASSIMO_FISSATE} elementi: togline uno da in cima")
                }
            }
        }
    }
}

/** La puntina piena accanto a un elemento fissato in cima (nell'accento, come il verde di Spotify). */
@Composable
fun PuntinaFissata(lato: Dp = 12.dp) {
    Icon(Icone.puntinaPiena, "Fissato in cima", Modifier.padding(end = 5.dp).size(lato), tint = LocalTema.current.colori.accento)
}

/**
 * Tocco e menu di una riga della Libreria: [alTocco] al tocco (o clic), [menu] alla pressione lunga sul telefono e al
 * tasto destro sul PC. Senza [menu], un tocco e basta.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.toccoEMenu(etichetta: String, menu: (() -> Unit)?, alTocco: () -> Unit): Modifier {
    if (menu == null) return clickable(onClickLabel = etichetta, onClick = alTocco).manoDelPc()
    val apri by rememberUpdatedState(menu)
    return pointerInput(Unit) {
        // Il tasto destro, prima che lo veda il clic: apre il menu e il clic non parte.
        awaitEachGesture {
            val evento = awaitPointerEvent(PointerEventPass.Initial)
            if (evento.type == PointerEventType.Press && evento.buttons.isSecondaryPressed) {
                evento.changes.forEach { it.consume() }
                apri()
            }
        }
    }.combinedClickable(onClickLabel = etichetta, onLongClickLabel = "Altre azioni", onLongClick = { apri() }, onClick = alTocco).manoDelPc()
}

/** La larghezza del menu sul PC, come quello dei brani. */
private val LARGHEZZA_MENU_PC = 420.dp

/**
 * Il menu di una playlist o di un album della Libreria (pressione lunga, tasto destro): apri, "Fissa in cima" o "Togli
 * da in cima". In testa copertina, nome e tipo, come il menu ⋯ dei brani.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuElementoLibreria(nome: String, tipo: String, copertina: String?, chiave: String, fissata: Boolean, apri: () -> Unit, chiudi: () -> Unit) {
    val tema = LocalTema.current
    val fissa = azioneFissa()
    val scrivania = LocalGestiScrivania.current
    ModalBottomSheet(onDismissRequest = chiudi, modifier = scrivania?.foglio ?: Modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = if (scrivania != null) LARGHEZZA_MENU_PC else androidx.compose.material3.BottomSheetDefaults.SheetMaxWidth,
        containerColor = tema.colori.fondo2, shape = tema.forme.pannello, dragHandle = null) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Copertina(copertina, 52.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(nome, style = tema.stileTesto(16.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tipo, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            VoceMenu(Icone.play, "Apri") { chiudi(); apri() }
            VoceMenu(if (fissata) Icone.puntinaPiena else Icone.puntina, if (fissata) "Togli da in cima" else "Fissa in cima") {
                fissa(chiave, fissata, nome); chiudi()
            }
        }
    }
}

/** Quale elemento della Libreria ha il menu aperto: nome, tipo ("Playlist", "Album"), copertina, chiave e dove porta. */
class ElementoConMenu(val nome: String, val tipo: String, val copertina: String?, val chiave: String, val apri: () -> Unit)

/**
 * Il tasto dell'ordine accanto alla ricerca: il nome breve dell'ordine e la freccia; un tocco apre il menu con i
 * cinque ordini, quello scelto con la spunta (prima era un tocco che passava al successivo: con cinque è scomodo).
 */
@Composable
fun SceltaOrdine(ordine: OrdineLibreria, scegli: (OrdineLibreria) -> Unit) {
    val tema = LocalTema.current
    var aperto by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.clickable(role = Role.Button, onClickLabel = "Cambia ordine") { aperto = true }.manoDelPc()
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(ordine.breve, style = tema.stileTesto(13.sp, FontWeight.SemiBold, tema.colori.testo))
            Icon(Icone.giu, null, Modifier.padding(start = 4.dp).size(14.dp), tint = tema.colori.testoTenue)
        }
        DropdownMenu(aperto, onDismissRequest = { aperto = false }, containerColor = tema.colori.fondo2, shape = tema.forme.pannello,
            border = androidx.compose.foundation.BorderStroke(1.dp, tema.colori.bordo)) {
            Text("Ordina per", style = tema.stileEtichetta(10.sp, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            OrdineLibreria.entries.forEach { o ->
                val scelto = o == ordine
                Row(Modifier.widthIn(min = 220.dp).height(44.dp).semantics { selected = scelto }
                    .clickable(role = Role.RadioButton) { aperto = false; if (!scelto) scegli(o) }.manoDelPc().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(o.nome, style = tema.stileTesto(14.5.sp, if (scelto) FontWeight.SemiBold else FontWeight.Normal,
                        if (scelto) tema.colori.accento else tema.colori.testo), modifier = Modifier.weight(1f))
                    if (scelto) Icon(Icone.fatto, null, Modifier.padding(start = 12.dp).size(16.dp), tint = tema.colori.accento)
                }
            }
        }
    }
}
