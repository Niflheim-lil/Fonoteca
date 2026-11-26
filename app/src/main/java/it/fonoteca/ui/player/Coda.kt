package it.fonoteca.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.dati.chiave
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.player.StatoCoda
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.Testata
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.flow.MutableStateFlow
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * "Poi continua con": stesso genere, stesso artista o spenta (26/11). Niente altre versioni dello stesso brano;
 * cambiando, la radio già in coda si rifà subito (o sparisce, se la si spegne).
 */
@Composable
private fun SceltaRadio() {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current ?: return
    val modo by r.modoRadio.collectAsState(initial = ModoRadio.GENERE)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("POI CONTINUA CON", style = tema.stileEtichetta(10.sp), modifier = Modifier.weight(1f))
        ModoRadio.entries.forEach { m ->
            val scelto = m == modo
            Text(
                m.nome,
                style = tema.stileTesto(13.sp, if (scelto) FontWeight.SemiBold else FontWeight.Normal, if (scelto) tema.colori.accento else tema.colori.testoTenue),
                modifier = Modifier
                    .selectable(selected = scelto, role = Role.RadioButton) { if (!scelto) r.cambiaModoRadio(m) }
                    .padding(horizontal = 7.dp, vertical = 10.dp),
            )
        }
    }
}

/** Dove cominciano i brani aggiunti dalla radio: si riconoscono e si tolgono tutti insieme. */
@Composable
private fun InizioRadio(togli: () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("DALLA RADIO", style = tema.stileEtichetta(10.sp, tema.colori.accento), modifier = Modifier.weight(1f))
        Text("Togli i suggerimenti", style = tema.stileTesto(13.sp, FontWeight.SemiBold, tema.colori.testoTenue),
            modifier = Modifier.clickable(role = Role.Button, onClick = togli).padding(horizontal = 8.dp, vertical = 10.dp))
    }
}

/** Una voce della coda con un'identità stabile anche se lo stesso brano compare due volte. */
private data class VoceVista(val uid: String, val brano: Brano)

/** La coda (compito 7): brano in ascolto evidenziato, tocco per saltare, maniglia per riordinare, togli, mescola, svuota. */
@Composable
fun SchermataCoda(chiudi: () -> Unit, azioniExtra: @Composable RowScope.(List<Brano>) -> Unit = {}) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val coda by (r?.coda ?: remember { MutableStateFlow(StatoCoda()) }).collectAsState()
    BackHandler(onBack = chiudi)

    val voci = remember(coda) {
        val visti = HashMap<String, Int>()
        coda.brani.map { b -> val k = b.chiave(); val n = visti.merge(k, 1, Int::plus)!!; VoceVista("$k#$n", b) }
    }
    var lista by remember(voci) { mutableStateOf(voci) }
    var inizioTrascinamento by remember { mutableIntStateOf(-1) }
    val statoLista = rememberLazyListState()
    val riordino = rememberReorderableLazyListState(statoLista) { da, a ->
        lista = lista.toMutableList().apply { add(a.index, removeAt(da.index)) }
    }
    // Apertura: la coda si posiziona sul brano in ascolto.
    LaunchedEffect(Unit) { if (coda.indice > 2) statoLista.scrollToItem(coda.indice - 2) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Testata("Coda", "P400", apriAspetto = null, sinistra = { TastoIcona(Icone.indietro, "Chiudi la coda", alTocco = chiudi) })
        if (lista.isEmpty()) {
            StatoVuoto("La coda è vuota", "Tocca un brano per farlo partire: quelli dopo diventano la coda.")
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${lista.size} brani", style = tema.stileTesto(13.sp, colore = tema.colori.testoTenue), modifier = Modifier.weight(1f))
            AzioneTesto("Mescola il resto") { r?.mescolaIlResto() }
            AzioneTesto("Svuota") { r?.svuota() }
            azioniExtra(coda.brani)
        }
        SceltaRadio()
        // La prima voce della radio dopo quella in ascolto: lì sopra la riga "Dalla radio".
        val primaDellaRadio = remember(coda, voci) {
            voci.indices.firstOrNull { it > coda.indice && coda.daRadio.getOrElse(it) { false } }?.let { voci[it].uid }
        }
        LazyColumn(Modifier.fillMaxSize(), state = statoLista, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            itemsIndexed(lista, key = { _, v -> v.uid }) { i, v ->
                ReorderableItem(riordino, key = v.uid) { trascinato ->
                    val inAscolto = voci.getOrNull(coda.indice)?.uid == v.uid
                    Column {
                    if (v.uid == primaDellaRadio && inizioTrascinamento < 0) InizioRadio { r?.togliSuggerimenti() }
                    Row(
                        Modifier.fillMaxWidth().height(64.dp)
                            .then(if (trascinato) Modifier.shadow(8.dp, tema.forme.pannello) else Modifier)
                            .background(when { trascinato -> tema.colori.pannello; inAscolto -> tema.colori.accento.copy(alpha = 0.08f); else -> androidx.compose.ui.graphics.Color.Transparent }, tema.forme.piccola)
                            .clickable(onClickLabel = "Suona ${v.brano.titolo}") { r?.vaiAlBrano(voci.indexOfFirst { it.uid == v.uid }) }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (inAscolto) Box(Modifier.width(3.dp).height(40.dp).background(tema.colori.accento)) else Spacer(Modifier.width(3.dp))
                        Spacer(Modifier.width(8.dp))
                        Copertina(v.brano.copertina, 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(v.brano.titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold, if (inAscolto) tema.colori.accento else tema.colori.testo),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(v.brano.artisti.joinToString(", "), style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!inAscolto) TastoIcona(Icone.togli, "Togli ${v.brano.titolo} dalla coda", colore = tema.colori.testoTenue, dimensione = 18.dp) {
                            r?.togli(voci.indexOfFirst { it.uid == v.uid })
                        }
                        Box(
                            Modifier.size(48.dp).draggableHandle(
                                onDragStarted = { inizioTrascinamento = voci.indexOfFirst { it.uid == v.uid } },
                                onDragStopped = {
                                    val fine = lista.indexOfFirst { it.uid == v.uid }
                                    if (inizioTrascinamento >= 0 && fine >= 0 && fine != inizioTrascinamento) r?.sposta(inizioTrascinamento, fine)
                                    inizioTrascinamento = -1
                                },
                            ),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icone.trascina, "Trascina per riordinare", Modifier.size(20.dp), tint = tema.colori.testoTenue) }
                    }
                    }
                }
            }
        }
    }
}

@Composable
fun AzioneTesto(testo: String, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Text(testo, style = tema.stileTesto(13.sp, FontWeight.SemiBold, tema.colori.accento),
        modifier = Modifier.clickable(role = Role.Button, onClick = alTocco).padding(horizontal = 8.dp, vertical = 14.dp))
}
