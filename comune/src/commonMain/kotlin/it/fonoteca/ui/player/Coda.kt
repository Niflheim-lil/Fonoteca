package it.fonoteca.ui.player

import it.fonoteca.conNumero
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.dati.chiave
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.player.RicercaRadio
import it.fonoteca.player.StatoCoda
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.GestoIndietro
import it.fonoteca.ui.LocalGestiScrivania
import it.fonoteca.ui.LocalTestiPiattaforma
import it.fonoteca.ui.PlayRiga
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.Testata
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.schermate.CopertinaConPlay
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.flow.MutableStateFlow
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * "Poi continua con": stesso genere, stesso artista o spenta (26/11), come selettore a tre segmenti (piano estetico:
 * prima era una riga di scritte schiacciata). Niente altre versioni dello stesso brano; cambiando, i brani della radio
 * dopo quello in ascolto si rifanno subito nel modo scelto (o spariscono, se la si spegne: compito 59). Con [aCapo] le
 * linguette vanno a capo invece di scorrere.
 */
@Composable
private fun SceltaRadio(aCapo: Boolean) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current ?: return
    val modo by r.modoRadio.collectAsState(initial = ModoRadio.GENERE)
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("Poi continua con", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(start = 16.dp))
        // Cinque modi (26/11 sera): linguette scorrevoli, sotto la spiegazione di quello scelto.
        it.fonoteca.ui.schermate.SelettoreSezioni(ModoRadio.entries, modo, { m -> m.nome }, aCapo) { m -> if (m != modo) r.cambiaModoRadio(m) }
        Text(LocalTestiPiattaforma.current.modoRadio(modo), style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 16.dp))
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

/** Le voci della coda con il loro uid (`chiave#n`, n = quante volte la chiave è già comparsa). */
private fun vociDi(brani: List<Brano>): List<VoceVista> {
    val visti = HashMap<String, Int>()
    return brani.map { b -> val k = b.chiave(); val n = visti.merge(k, 1, Int::plus)!!; VoceVista("$k#$n", b) }
}

/**
 * Lo spostamento da dare al lettore per la voce [uid] lasciata nell'ordine [mostrato] (gli uid della lista trascinata):
 * da dove sta nella coda [viva] a subito dopo la voce che nel [mostrato] le sta sopra (in cima se non ne ha). Gli indici
 * si contano sulla coda viva e non sulla lista mostrata, perché le due possono non coincidere: mentre la radio si rifà
 * la lista ne nasconde dei brani, e durante il gesto la coda può cambiare (brano successivo, radio che aggiunge). Null
 * se la voce non c'è più o resta dov'era.
 */
internal fun spostamentoNellaCoda(viva: List<String>, mostrato: List<String>, uid: String): Pair<Int, Int>? {
    val da = viva.indexOf(uid)
    val qui = mostrato.indexOf(uid)
    if (da < 0 || qui < 0) return null
    val sopra = mostrato.subList(0, qui).lastOrNull { it in viva }
    val a = sopra?.let { viva.indexOf(it).let { p -> if (p < da) p + 1 else p } } ?: 0
    return (da to a).takeIf { da != a }
}

/**
 * La coda (compito 7): brano in ascolto evidenziato, tocco per saltare, maniglia per riordinare, togli, mescola, svuota.
 * `indietroAttivo` false lascia il gesto indietro a chi sta sopra (sul PC i pannelli). Con `aCapo` (il pannello del PC,
 * largo 340 dp) il numero dei brani non va mai a capo, le azioni accanto e le linguette di "Poi continua con" sì,
 * invece di uscire dal bordo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SchermataCoda(chiudi: () -> Unit, indietroAttivo: Boolean = true, aCapo: Boolean = false, azioniExtra: @Composable RowScope.(List<Brano>) -> Unit = {}) {
    val tema = LocalTema.current
    val misure = it.fonoteca.ui.LocalMisureElenco.current
    val r = LocalRiproduzione.current
    val coda by (r?.coda ?: remember { MutableStateFlow(StatoCoda()) }).collectAsState()
    val ricercaRadio by (r?.ricercaRadio ?: remember { MutableStateFlow<RicercaRadio?>(null) }).collectAsState()
    val gesti = LocalGestiScrivania.current
    val azioniPc = if (gesti != null) it.fonoteca.ui.libreria.LocalAzioniBrano.current else null
    GestoIndietro(indietroAttivo, chiudi)

    val voci = remember(coda) { vociDi(coda.brani) }
    // Mentre la radio si rifà, i suoi brani dopo quello in ascolto non si mostrano: la ricerca parte prima che la coda
    // del lettore arrivi senza quelli vecchi, e per un attimo si vedevano i brani tolti, due "Dalla radio" e la riga
    // "Cerco…" insieme. Così la riga prende subito il loro posto, e i brani nuovi compaiono insieme alla sua uscita
    // ([it.fonoteca.player.GuidaRadio]); quelli aggiunti nel frattempo dalla radio a fine coda si tolgono comunque.
    val cercando = ricercaRadio?.inCorso == true
    val mostrate = remember(coda, voci, cercando) {
        if (!cercando) voci else voci.filterIndexed { i, _ -> i <= coda.indice || !coda.daRadio.getOrElse(i) { false } }
    }
    // L'ordine del trascinamento (null: quello della coda) e la voce trascinata stanno in stati che non si ricreano quando
    // la coda cambia, e la maniglia legge la coda viva: la libreria del riordino tiene il gesto con le lambda della
    // composizione in cui la maniglia è nata, che con `remember(mostrate)` e gli indici di `voci` guardavano una lista
    // vecchia (brano non spostato, o un altro brano spostato al suo posto).
    var ordine by remember { mutableStateOf<List<VoceVista>?>(null) }
    var trascinata by remember { mutableStateOf<String?>(null) }
    val mostrateVive by rememberUpdatedState(mostrate)
    val lista = ordine ?: mostrate
    // L'ordine del gesto resta finché la coda del lettore non arriva con lo spostamento (niente salto indietro).
    LaunchedEffect(mostrate) { if (trascinata == null) ordine = null }
    val statoLista = rememberLazyListState()
    val riordino = rememberReorderableLazyListState(statoLista) { da, a ->
        ordine = (ordine ?: mostrateVive).toMutableList().apply { add(a.index, removeAt(da.index)) }
    }
    // Apertura: la coda si posiziona sul brano in ascolto.
    LaunchedEffect(Unit) { if (coda.indice > 2) statoLista.scrollToItem(coda.indice - 2) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Testata("Coda", "P400", apriAspetto = null, sinistra = { TastoIcona(Icone.indietro, "Chiudi la coda", alTocco = chiudi) })
        if (lista.isEmpty()) {
            StatoVuoto("La coda è vuota", LocalTestiPiattaforma.current.codaVuota, icona = Icone.coda)
            return@Column
        }
        // Nel pannello stretto del PC il numero dei brani sopra e i tasti sotto, da sinistra: con il numero accanto ai
        // tasti a capo il numero finiva a metà fra le due righe e "Salva" da solo a destra (11/12).
        if (aCapo) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(conNumero(lista.size, "brano", "brani"), style = tema.stileTesto(13.sp, colore = tema.colori.testoTenue), maxLines = 1, softWrap = false)
            Spacer(Modifier.height(4.dp))
            FlowRow(Modifier.fillMaxWidth()) {
                AzioneTesto("Mescola", icona = Icone.casuale) { r?.mescolaIlResto() }
                AzioneTesto("Svuota", icona = Icone.chiudi) { r?.svuota() }
                azioniExtra(coda.brani)
            }
        }
        else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(conNumero(lista.size, "brano", "brani"), style = tema.stileTesto(13.sp, colore = tema.colori.testoTenue), modifier = Modifier.weight(1f))
            AzioneTesto("Mescola", icona = Icone.casuale) { r?.mescolaIlResto() }
            AzioneTesto("Svuota", icona = Icone.chiudi) { r?.svuota() }
            azioniExtra(coda.brani)
        }
        SceltaRadio(aCapo)
        // Dove mettere le intestazioni: sopra il brano in ascolto, sopra il primo dei prossimi scelti da te e sopra il
        // primo della radio fra quelli mostrati (con quelli nascosti la riga dell'attesa ha la sua intestazione).
        val primaDellaRadio = remember(coda, voci, mostrate) {
            val visibili = mostrate.mapTo(HashSet()) { it.uid }
            voci.indices.firstOrNull { it > coda.indice && coda.daRadio.getOrElse(it) { false } && voci[it].uid in visibili }?.let { voci[it].uid }
        }
        val primoDeiProssimi = remember(coda, voci) {
            voci.indices.firstOrNull { it > coda.indice && !coda.daRadio.getOrElse(it) { false } }?.let { voci[it].uid }
        }
        LazyColumn(Modifier.fillMaxSize(), state = statoLista, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            itemsIndexed(lista, key = { _, v -> v.uid }) { i, v ->
                // Niente dissolvenza in uscita e, mentre la radio si rifà, niente scivolamento: al cambio di linguetta le
                // voci tolte restavano visibili e le altre partivano dal posto vecchio, sovrapposte ai brani nuovi.
                ReorderableItem(riordino, key = v.uid, animateItemModifier = Modifier.animateItem(
                    fadeOutSpec = null,
                    placementSpec = if (cercando) null else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, IntOffset.VisibilityThreshold),
                )) { trascinato ->
                    val inAscolto = voci.getOrNull(coda.indice)?.uid == v.uid
                    // Sul PC: clic seleziona, doppio clic suona, tasto destro apre il menu del brano, Alt+su e giù spostano.
                    // Le azioni della riga selezionata sopravvivono alla riga (uscita dalla vista, pannello chiuso): Invio e
                    // Alt+su/giù cercano quindi il brano nella coda viva di quel momento, e se non c'è più non fanno niente.
                    val posizioneViva = { r?.coda?.value?.let { c -> vociDi(c.brani).indexOfFirst { it.uid == v.uid } } ?: -1 }
                    val pc = gesti?.riga(v.brano, { posizioneViva().takeIf { it >= 0 }?.let { r?.vaiAlBrano(it) } }, { azioniPc?.apriMenu(v.brano) }, { passo ->
                        val da = posizioneViva()
                        val quanti = r?.coda?.value?.brani?.size ?: 0
                        if (da >= 0 && da + passo in 0 until quanti) r?.sposta(da, da + passo)
                    }, false)
                    Column {
                    // Durante il trascinamento le intestazioni non si vedono ma tengono il loro posto: se sparivano le righe
                    // salivano sotto il brano tenuto fermo dal gesto, che finiva una o due righe più in là del punto lasciato.
                    Box(Modifier.alpha(if (trascinata == null) 1f else 0f)) {
                        when (v.uid) {
                            voci.firstOrNull()?.uid?.takeIf { coda.indice > 0 } -> TitoloCoda("Già ascoltati")
                            voci.getOrNull(coda.indice)?.uid -> TitoloCoda("In ascolto")
                            primoDeiProssimi -> TitoloCoda("Prossimi")
                            primaDellaRadio -> TitoloCoda("Dalla radio") { AzioneTesto("Togli i suggerimenti") { r?.togliSuggerimenti() } }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().height(misure.altezzaRiga)
                            .then(if (trascinato) Modifier.shadow(8.dp, tema.forme.pannello) else Modifier)
                            .background(when { trascinato -> tema.colori.pannello; inAscolto -> tema.colori.accento.copy(alpha = 0.08f); else -> androidx.compose.ui.graphics.Color.Transparent }, tema.forme.piccola)
                            .then(if (pc != null) pc.modificatore else Modifier.clickable(onClickLabel = "Suona ${v.brano.titolo}") { r?.vaiAlBrano(voci.indexOfFirst { it.uid == v.uid }) })
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (inAscolto) Box(Modifier.width(3.dp).height(40.dp).background(tema.colori.accento)) else Spacer(Modifier.width(3.dp))
                        Spacer(Modifier.width(8.dp))
                        if (pc?.play == PlayRiga.SOPRA && !inAscolto) CopertinaConPlay(v.brano.copertina, misure.copertinaCoda, v.brano.titolo) { r?.vaiAlBrano(voci.indexOfFirst { it.uid == v.uid }) }
                        else Copertina(v.brano.copertina, misure.copertinaCoda)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(v.brano.titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold, if (inAscolto) tema.colori.accento else tema.colori.testo),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(v.brano.artisti.joinToString(", "), style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (pc?.play == PlayRiga.IN_FONDO && !inAscolto) TastoIcona(Icone.play, "Riproduci ${v.brano.titolo}", colore = tema.colori.accento, dimensione = 16.dp) {
                            r?.vaiAlBrano(voci.indexOfFirst { it.uid == v.uid })
                        }
                        if (!inAscolto) TastoIcona(Icone.chiudi, "Togli ${v.brano.titolo} dalla coda", colore = tema.colori.testoTenue, dimensione = 16.dp) {
                            r?.togli(voci.indexOfFirst { it.uid == v.uid })
                        }
                        Box(
                            Modifier.size(48.dp).draggableHandle(
                                onDragStarted = { ordine = ordine ?: mostrateVive; trascinata = v.uid },
                                onDragStopped = {
                                    val viva = r?.coda?.value?.let { c -> vociDi(c.brani).map { it.uid } }.orEmpty()
                                    val mossa = spostamentoNellaCoda(viva, (ordine ?: mostrateVive).map { it.uid }, v.uid)
                                    trascinata = null
                                    if (mossa != null) r?.sposta(mossa.first, mossa.second) else ordine = null
                                },
                            ),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icone.trascina, "Trascina per riordinare", Modifier.size(20.dp), tint = tema.colori.testoTenue) }
                    }
                    }
                }
            }
            // Radio che si rifà dopo un cambio di modo (compito 59): al posto dei brani in arrivo, cosa sta succedendo.
            ricercaRadio?.let { rr ->
                item(key = "ricercaRadio") {
                    Column {
                        if (primaDellaRadio == null) TitoloCoda("Dalla radio")
                        Text(rr.testo, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue),
                            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 16.dp))
                    }
                }
            }
        }
    }
}
