package it.fonoteca.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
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
 * "Poi continua con": stesso genere, stesso artista o spenta (26/11), come selettore a tre segmenti (piano estetico:
 * prima era una riga di scritte schiacciata). Niente altre versioni dello stesso brano; cambiando, la radio già in
 * coda si rifà subito (o sparisce, se la si spegne).
 */
@Composable
private fun SceltaRadio() {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current ?: return
    val modo by r.modoRadio.collectAsState(initial = ModoRadio.GENERE)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text("Poi continua con", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(bottom = 6.dp))
        val forma = tema.forme.tasto
        Row(Modifier.fillMaxWidth().height(40.dp).clip(forma).background(tema.colori.pannello.copy(alpha = 0.92f)).border(1.dp, tema.colori.bordo, forma).padding(3.dp)) {
            ModoRadio.entries.forEach { m ->
                val scelto = m == modo
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(forma)
                        .background(if (scelto) tema.colori.accento else androidx.compose.ui.graphics.Color.Transparent)
                        .selectable(selected = scelto, role = Role.RadioButton) { if (!scelto) r.cambiaModoRadio(m) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(m.nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold, if (scelto) tema.colori.suChiaro else tema.colori.testo), maxLines = 1)
                }
            }
        }
    }
}

/** Le intestazioni dentro la lista: "In ascolto", "Prossimi", "Dalla radio" (con "Togli i suggerimenti"). */
@Composable
private fun TitoloCoda(testo: String, azione: (@Composable () -> Unit)? = null) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(testo, style = tema.stileTesto(14.sp, FontWeight.SemiBold, tema.colori.testoTenue), modifier = Modifier.weight(1f))
        azione?.invoke()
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
            AzioneTesto("Mescola", icona = Icone.casuale) { r?.mescolaIlResto() }
            AzioneTesto("Svuota", icona = Icone.chiudi) { r?.svuota() }
            azioniExtra(coda.brani)
        }
        SceltaRadio()
        // Dove mettere le intestazioni: sopra il brano in ascolto, sopra il primo dei prossimi scelti da te e sopra il
        // primo della radio.
        val primaDellaRadio = remember(coda, voci) {
            voci.indices.firstOrNull { it > coda.indice && coda.daRadio.getOrElse(it) { false } }?.let { voci[it].uid }
        }
        val primoDeiProssimi = remember(coda, voci) {
            voci.indices.firstOrNull { it > coda.indice && !coda.daRadio.getOrElse(it) { false } }?.let { voci[it].uid }
        }
        LazyColumn(Modifier.fillMaxSize(), state = statoLista, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            itemsIndexed(lista, key = { _, v -> v.uid }) { i, v ->
                ReorderableItem(riordino, key = v.uid) { trascinato ->
                    val inAscolto = voci.getOrNull(coda.indice)?.uid == v.uid
                    Column {
                    if (inizioTrascinamento < 0) when (v.uid) {
                        voci.firstOrNull()?.uid?.takeIf { coda.indice > 0 } -> TitoloCoda("Già ascoltati")
                        voci.getOrNull(coda.indice)?.uid -> TitoloCoda("In ascolto")
                        primoDeiProssimi -> TitoloCoda("Prossimi")
                        primaDellaRadio -> TitoloCoda("Dalla radio") { AzioneTesto("Togli i suggerimenti") { r?.togliSuggerimenti() } }
                    }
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
                        if (!inAscolto) TastoIcona(Icone.chiudi, "Togli ${v.brano.titolo} dalla coda", colore = tema.colori.testoTenue, dimensione = 16.dp) {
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

/** Azione secondaria: dal 26/11 un pulsante tonale (prima un link azzurro, che con tanti link faceva "mappazzone"). */
@Composable
fun AzioneTesto(testo: String, primaria: Boolean = false, icona: androidx.compose.ui.graphics.vector.ImageVector? = null, alTocco: () -> Unit) =
    Pulsante(testo, primario = primaria, icona = icona, alTocco = alTocco)
