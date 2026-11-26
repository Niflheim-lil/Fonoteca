package it.fonoteca.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.ui.schermate.SchermataCerca
import it.fonoteca.ui.player.SchermataCoda
import it.fonoteca.ui.player.SchermataPlayer
import it.fonoteca.ui.home.SchermataHome
import it.fonoteca.ui.libreria.SchermataLibreria
import it.fonoteca.ui.libreria.OspiteAzioniBrano
import it.fonoteca.ui.libreria.LocalAzioniBrano
import it.fonoteca.ui.tema.*
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.pagine.Navigazione
import it.fonoteca.ui.pagine.PaginaDestinazione

/** Tre schede (decisione di Claudio del 25/11): Home, Cerca, Libreria. La Coda si apre dal mini player. */
enum class Scheda(val nome: String, val pagina: String, val icona: ImageVector) {
    HOME("Home", "P100", Icone.home),
    CERCA("Cerca", "P200", Icone.cerca),
    LIBRERIA("Libreria", "P300", Icone.fonoteca),
}

/** Pagine che si aprono sopra le schede: il player a schermo intero e le sue sotto-pagine. */
enum class Pagina { NESSUNA, PLAYER, CODA, TESTO, AUDIO, TIMER }

/** Lo scheletro comune ai tre temi: sfondo vivo, contenuto della scheda, mini player, barra delle schede. */
@Composable
fun Guscio(apriAspetto: () -> Unit) {
    val tema = LocalTema.current
    var scheda by rememberSaveable { mutableStateOf(Scheda.HOME) }
    var pagina by rememberSaveable { mutableStateOf(Pagina.NESSUNA) }
    // Pagine aperte sopra la scheda (album, artisti, playlist): indietro le chiude una alla volta.
    val pila = remember { mutableStateListOf<Destinazione>() }
    val navigazione = remember { Navigazione(apri = { pila.add(it); pagina = Pagina.NESSUNA }, indietro = { if (pila.isNotEmpty()) pila.removeAt(pila.lastIndex) }) }
    BackHandler(enabled = pagina == Pagina.NESSUNA && scheda != Scheda.HOME) { scheda = Scheda.HOME }
    BackHandler(enabled = pagina == Pagina.NESSUNA && pila.isNotEmpty()) { pila.removeAt(pila.lastIndex) }
    // Con la tastiera aperta mini player e schede spariscono: lo spazio va a ciò che si sta scrivendo.
    val tastieraAperta = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    CompositionLocalProvider(LocalNavigazione provides navigazione) { OspiteAzioniBrano {
    Box(Modifier.fillMaxSize().background(tema.colori.fondo)) {
        SfondoTema(tema, Modifier.matchParentSize())
        AnimatedContent(pagina, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "pagina") { p ->
            when (p) {
                Pagina.PLAYER -> SchermataPlayer(
                    chiudi = { pagina = Pagina.NESSUNA }, apriCoda = { pagina = Pagina.CODA },
                    apriTesto = { pagina = Pagina.TESTO }, apriAudio = { pagina = Pagina.AUDIO }, apriTimer = { pagina = Pagina.TIMER },
                    cuore = { CuorePlayer() },
                    azioniExtra = { TarghettaFnt() },
                )
                Pagina.CODA -> {
                    val azioni = LocalAzioniBrano.current
                    SchermataCoda(chiudi = { pagina = Pagina.PLAYER }) { brani -> it.fonoteca.ui.player.AzioneTesto("Salva") { azioni.aggiungiAPlaylist(brani) } }
                }
                Pagina.TESTO -> it.fonoteca.ui.player.SchermataTesto(chiudi = { pagina = Pagina.PLAYER })
                Pagina.AUDIO -> it.fonoteca.ui.player.SchermataAudio(chiudi = { pagina = Pagina.PLAYER })
                Pagina.TIMER -> it.fonoteca.ui.player.SchermataTimer(chiudi = { pagina = Pagina.PLAYER })
                Pagina.NESSUNA -> Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    AnimatedContent(
                        targetState = scheda to pila.lastOrNull(), modifier = Modifier.weight(1f),
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "scheda",
                    ) { (s, d) ->
                        if (d != null) PaginaDestinazione(d) else when (s) {
                            Scheda.HOME -> SchermataHome(apriAspetto)
                            Scheda.CERCA -> SchermataCerca(apriAspetto)
                            Scheda.LIBRERIA -> SchermataLibreria(apriAspetto)
                        }
                    }
                    if (!tastieraAperta) {
                        MiniPlayerVuoto(apriCoda = { pagina = Pagina.CODA }, apriPlayer = { pagina = Pagina.PLAYER })
                        BarraSchede(scheda) { scheda = it; pila.clear() }
                    }
                }
            }
        }
    }
    } }
}

/** Cuore nel player: aggiunge o toglie il brano in ascolto dai Preferiti. */
@Composable
private fun CuorePlayer() {
    val tema = LocalTema.current
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as it.fonoteca.FonotecaApp
    val r = it.fonoteca.player.LocalRiproduzione.current ?: return
    val stato by r.stato.collectAsState()
    val b = stato.brano ?: return
    val preferito by remember(b.id) { app.libreria.preferito(b) }.collectAsState(initial = false)
    TastoIcona(if (preferito) Icone.cuorePieno else Icone.cuore, if (preferito) "Togli dai preferiti" else "Aggiungi ai preferiti",
        colore = if (preferito) tema.colori.accento2 else tema.colori.testoTenue, dimensione = 26.dp) { app.libreria.cambiaPreferito(b, !preferito) }
}

/** Mini player: il brano in ascolto, l'avanzamento, la Coda e play/pausa. */
@Composable
private fun MiniPlayerVuoto(apriCoda: () -> Unit, apriPlayer: () -> Unit) {
    val tema = LocalTema.current
    val riproduzione = it.fonoteca.player.LocalRiproduzione.current
    val stato by (riproduzione?.stato ?: remember { kotlinx.coroutines.flow.MutableStateFlow(it.fonoteca.player.StatoPlayer()) })
        .collectAsState()
    val brano = stato.brano
    Pannello(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(60.dp)
        .clickable(enabled = brano != null, onClickLabel = "Apri il player", onClick = apriPlayer)) {
        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            it.fonoteca.ui.schermate.Copertina(brano?.copertina, 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(brano?.titolo ?: "Niente in ascolto", style = tema.stileTesto(15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(brano?.artisti?.joinToString(", ")?.ifEmpty { null } ?: if (brano == null) "Cerca un brano per iniziare" else "",
                    style = tema.stileTesto(12.sp, colore = tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TastoIcona(Icone.coda, "Apri la coda", colore = tema.colori.testoTenue, alTocco = apriCoda)
            if (brano != null && stato.haSuccessivo) TastoIcona(Icone.avanti, "Brano successivo", colore = tema.colori.testoTenue, dimensione = 18.dp) { riproduzione?.successivo() }
            TastoPlay(inRiproduzione = stato.inRiproduzione, dimensione = 42.dp) { riproduzione?.playPausa() }
        }
        // Avanzamento: una linea sottile sul bordo basso, nel materiale del tema.
        if (stato.durataMs > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((stato.posizioneMs.toFloat() / stato.durataMs).coerceIn(0f, 1f))
            .height(2.dp).background(if (tema.id == IdTema.SEGNALE) Brush.linearGradient(listOf(tema.colori.accento, tema.colori.accento)) else tema.pennelloMateriale()))
    }
}

/**
 * Barra delle schede. Richiesta di Claudio (25/11, foto dal Redmi): barre morbide e poco marcate, "docili".
 * Niente blocchi pieni: un velo leggero o una lineetta sottile, il colore del tema solo su icona ed etichetta.
 */
@Composable
private fun BarraSchede(attiva: Scheda, scegli: (Scheda) -> Unit) {
    val tema = LocalTema.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(62.dp)) {
        val larghezza = maxWidth / Scheda.entries.size
        val x by animateDpAsState(larghezza * attiva.ordinal, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow), label = "indicatore")
        Box(Modifier.fillMaxWidth().height(1.dp).background(tema.colori.bordo.copy(alpha = tema.colori.bordo.alpha * 0.6f)))
        when (tema.id) {
            // Placca esagonale traslucida: si intuisce il metallo senza abbagliare.
            IdTema.CROMO -> Box(
                Modifier.offset(x = x + larghezza * 0.22f, y = 7.dp).size(larghezza * 0.56f, 28.dp)
                    .clip(tema.forme.schedaAttiva).background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Brush.linearGradient(tema.materiale.map { it.copy(alpha = 0.45f) }), tema.forme.schedaAttiva),
            )
            // Velo di fosforo e una linea di luce sottile, al posto del blocco ciano pieno.
            IdTema.SEGNALE -> Box(Modifier.offset(x = x + larghezza * 0.12f).size(larghezza * 0.76f, 62.dp)
                .background(Brush.verticalGradient(listOf(tema.colori.accento.copy(alpha = 0.14f), Color.Transparent)))) {
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(tema.colori.accento.copy(alpha = 0.7f)))
            }
            IdTema.FREQUENZA -> Box(
                Modifier.offset(x = x + larghezza * 0.34f).size(larghezza * 0.32f, 2.dp).background(tema.pennelloMateriale()),
            )
        }
        Row(Modifier.fillMaxSize()) {
            Scheda.entries.forEach { s ->
                val scelta = s == attiva
                val colore = when {
                    !scelta -> tema.colori.testoTenue.copy(alpha = 0.85f)
                    tema.id == IdTema.SEGNALE -> tema.colori.accento
                    else -> tema.colori.testo
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .semantics { selected = scelta }
                        .clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(s.icona, null, Modifier.size(21.dp), tint = colore)
                    Spacer(Modifier.height(if (tema.id == IdTema.CROMO) 9.dp else 4.dp))
                    Text(
                        if (tema.id == IdTema.CROMO) s.nome else s.nome.uppercase(), maxLines = 1, overflow = TextOverflow.Clip,
                        style = tema.stileEtichetta(10.sp, colore),
                    )
                }
            }
        }
    }
}

/** Testata di ogni schermata: titolo del tema (con pagina televideo in Segnale) e accesso alle impostazioni. */
@Composable
fun Testata(titolo: String, pagina: String, apriAspetto: (() -> Unit)?, modifier: Modifier = Modifier, sinistra: (@Composable () -> Unit)? = null) {
    val tema = LocalTema.current
    Row(modifier.fillMaxWidth().padding(start = if (sinistra == null) 16.dp else 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        sinistra?.invoke()
        TitoloSchermata(titolo, pagina = pagina, modifier = Modifier.weight(1f))
        if (apriAspetto != null) TastoIcona(Icone.impostazioni, "Impostazioni e aspetto", colore = tema.colori.testoTenue, alTocco = apriAspetto)
        else Spacer(Modifier.height(48.dp))
    }
}

@Composable
fun Testata(scheda: Scheda, apriAspetto: () -> Unit, modifier: Modifier = Modifier) =
    Testata(scheda.nome, scheda.pagina, apriAspetto, modifier)

/** Stato vuoto comune: una riga di titolo e una di spiegazione, nello stile del tema. */
@Composable
fun StatoVuoto(titolo: String, spiegazione: String, modifier: Modifier = Modifier) {
    val tema = LocalTema.current
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(tema.forme.pannello).border(1.dp, tema.colori.bordo, tema.forme.pannello)
            .background(Brush.linearGradient(tema.materiale.map { it.copy(alpha = 0.18f) })))
        Spacer(Modifier.height(16.dp))
        Text(titolo, style = tema.stileTesto(17.sp, FontWeight.SemiBold), textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(spiegazione, style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), textAlign = TextAlign.Center)
    }
}

/** Nel player: la targhetta FNT del brano archiviato (la firma dell'app), oppure il tasto per archiviarlo. */
@Composable
private fun TarghettaFnt() {
    val tema = LocalTema.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val app = ctx.applicationContext as it.fonoteca.FonotecaApp
    val r = it.fonoteca.player.LocalRiproduzione.current ?: return
    val stato by r.stato.collectAsState()
    val b = stato.brano ?: return
    val chiave = if (b.fonte == it.fonoteca.sorgenti.Fonte.SOUNDCLOUD) "sc:${b.id}" else "yt:${b.id}"
    val voce by remember(chiave) { app.db.catalogo().voceFlusso(chiave) }.collectAsState(initial = null)
    val v = voce?.takeIf { it.rimossoIl == null }
    if (v == null) TastoIcona(Icone.archivia, "Archivia il brano", colore = tema.colori.testoTenue) { it.fonoteca.archivio.Archivio.archivia(ctx, listOf(b)) }
    else {
        val ridotte = it.fonoteca.ui.tema.LocalAnimazioniRidotte.current
        // In Cromo le cifre del numero FNT ruotano come un contatore quando cambia brano (compito 4c).
        androidx.compose.animation.AnimatedContent(
            "FNT %04d".format(v.fnt) + if (v.file == null) " …" else "",
            transitionSpec = {
                if (tema.id == IdTema.CROMO && !ridotte)
                    (androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn()) togetherWith
                        (androidx.compose.animation.slideOutVertically { -it } + androidx.compose.animation.fadeOut())
                else androidx.compose.animation.fadeIn() togetherWith androidx.compose.animation.fadeOut()
            },
            label = "fnt",
            modifier = Modifier.padding(end = 8.dp).clip(tema.forme.piccola)
                .background(if (tema.id == IdTema.SEGNALE) Brush.linearGradient(listOf(tema.colori.accento, tema.colori.accento)) else tema.pennelloMateriale())
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) { testo -> Text(testo, style = tema.stileNumeri(13.sp, tema.colori.suChiaro)) }
    }
}
