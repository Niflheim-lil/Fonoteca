package it.fonoteca.ui

import it.fonoteca.Marchio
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.ui.schermate.SchermataCerca
import it.fonoteca.ui.player.SchermataCoda
import it.fonoteca.ui.player.SchermataPlayer
import it.fonoteca.ui.player.orizzontaleBasso
import it.fonoteca.ui.home.SchermataHome
import it.fonoteca.ui.libreria.SchermataLibreria
import it.fonoteca.ui.libreria.OspiteAzioniBrano
import it.fonoteca.ui.libreria.LocalAzioniBrano
import it.fonoteca.ui.tema.*
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.PaginaDestinazione
import it.fonoteca.ui.pagine.StatoNavigazione
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Lo scheletro comune ai tre temi: sfondo vivo, contenuto della scheda, mini player, barra delle schede.
 * [apriTelefonoPc] diventa vero a ogni tocco sulla notifica del freno (Z8b): chiude il player, apre le Impostazioni e lo
 * rimette falso, così una ricomposizione del guscio non le riapre.
 */
@Composable
fun Guscio(apriTelefonoPc: MutableStateFlow<Boolean>? = null) {
    val tema = LocalTema.current
    // Scheda, player e pagine aperte sopra la scheda (album, artisti, playlist) con le regole del comune, le stesse del
    // PC (W14). La rotazione non ricrea l'attività (configChanges nel manifest, S4): resta tutto, pila compresa. A una
    // ricreazione vera (lingua, dimensione dei caratteri di sistema) scheda e player sopravvivono, la pila riparte vuota.
    val nav = rememberSaveable(saver = StatoNavigazione.SALVATAGGIO) { StatoNavigazione() }
    // L'ingranaggio in alto apre le Impostazioni (una pagina sola, decisione di Claudio del 26/11).
    val apriAspetto = nav.apriImpostazioni
    // Nell'ordine di prima: il gesto della pila, registrato dopo, vince su quello verso Home.
    BackHandler(enabled = nav.indietroAllaHome) { nav.tornaAllaHome() }
    BackHandler(enabled = nav.indietroNellaPila) { nav.togliUltima() }
    // Con la tastiera aperta mini player e schede spariscono: lo spazio va a ciò che si sta scrivendo.
    val tastieraAperta = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    if (apriTelefonoPc != null) LaunchedEffect(apriTelefonoPc) {
        apriTelefonoPc.collect { richiesta ->
            if (richiesta) {
                apriTelefonoPc.value = false
                nav.pagina = Pagina.NESSUNA
                // Sopra le Impostazioni una loro sotto-pagina (Aspetto, Audio...): si torna a loro, senza una seconda copia.
                if (Destinazione.Impostazioni in nav.pila) {
                    while (nav.destinazione != Destinazione.Impostazioni) nav.togliUltima()
                } else nav.apriImpostazioni()
            }
        }
    }

    // Le schede e le pagine tengono il loro stato salvabile (sezione, ordine, punto di scorrimento) anche quando escono
    // dalla composizione: aprendo la Coda o il player, o un'altra pagina, e tornando si ritrova la lista dov'era (R1,
    // richiesta di Claudio del 10/12). Lo stato delle pagine chiuse si butta: riaperte ripartono da capo.
    val custode = rememberSaveableStateHolder()
    val pagineVive = nav.pila.mapIndexed { i, d -> VistaScheda(nav.scheda, d, i).chiave }
    val pagineNote = remember { mutableSetOf<String>() }
    LaunchedEffect(pagineVive) {
        (pagineNote - pagineVive.toSet()).forEach(custode::removeState)
        pagineNote.clear()
        pagineNote += pagineVive
    }

    CompositionLocalProvider(LocalNavigazione provides nav.navigazione) { OspiteAzioniBrano {
    Box(Modifier.fillMaxSize().background(tema.colori.fondo)) {
        SfondoTema(tema, Modifier.matchParentSize())
        // Velo sulle onde dove si legge (piano estetico del 26/11, deciso con ChatGPT): restano al 15% dietro liste,
        // titoli e controlli; nel player, dove c'è spazio libero, tornano piene.
        val velo by androidx.compose.animation.core.animateFloatAsState(if (nav.pagina == Pagina.PLAYER) 0f else 0.85f, label = "velo")
        Box(Modifier.matchParentSize().background(tema.colori.fondo.copy(alpha = velo)))
        AnimatedContent(nav.pagina, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "pagina") { p ->
            when (p) {
                Pagina.PLAYER -> SchermataPlayer(
                    chiudi = { nav.pagina = Pagina.NESSUNA }, apriCoda = { nav.pagina = Pagina.CODA },
                    apriTesto = { nav.pagina = Pagina.TESTO }, apriAudio = { nav.pagina = Pagina.AUDIO }, apriTimer = { nav.pagina = Pagina.TIMER },
                    cuore = { CuorePlayer() },
                    azioniExtra = { TarghettaFnt() },
                )
                Pagina.CODA -> {
                    val azioni = LocalAzioniBrano.current
                    SchermataCoda(chiudi = { nav.pagina = Pagina.PLAYER }) { brani -> it.fonoteca.ui.player.AzioneTesto("Salva") { azioni.aggiungiAPlaylist(brani) } }
                }
                Pagina.TESTO -> it.fonoteca.ui.player.SchermataTesto(chiudi = { nav.pagina = Pagina.PLAYER })
                Pagina.AUDIO -> it.fonoteca.ui.player.SchermataAudio(chiudi = { nav.pagina = Pagina.PLAYER })
                Pagina.TIMER -> it.fonoteca.ui.player.SchermataTimer(chiudi = { nav.pagina = Pagina.PLAYER })
                // In orizzontale (S4) le schede passano in una colonna a sinistra: l'altezza resta alle pagine.
                Pagina.NESSUNA -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    val conColonnaSchede = orizzontaleBasso(maxWidth, maxHeight)
                    Row(Modifier.fillMaxSize().safeDrawingPadding()) {
                        if (conColonnaSchede && !tastieraAperta) ColonnaSchede(nav.scheda) { nav.scegliScheda(it) }
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            AnimatedContent(
                                targetState = VistaScheda(nav.scheda, nav.destinazione, nav.pila.lastIndex), modifier = Modifier.weight(1f),
                                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "scheda",
                            ) { v ->
                                custode.SaveableStateProvider(v.chiave) {
                                    if (v.destinazione != null) PaginaDestinazione(v.destinazione) else when (v.scheda) {
                                        Scheda.HOME -> SchermataHome(apriAspetto)
                                        Scheda.CERCA -> SchermataCerca(apriAspetto)
                                        Scheda.LIBRERIA -> SchermataLibreria(apriAspetto)
                                    }
                                }
                            }
                            if (!tastieraAperta) {
                                MiniPlayerVuoto(apriCoda = { nav.pagina = Pagina.CODA }, apriPlayer = { nav.pagina = Pagina.PLAYER })
                                if (!conColonnaSchede) BarraSchede(nav.scheda) { nav.scegliScheda(it) }
                            }
                        }
                    }
                }
            }
        }
    }
    } }
}

/**
 * Ciò che si vede sopra le schede: la scheda, o la pagina in cima alla pila con la sua posizione. La [chiave] dello stato
 * salvato è un testo perché finisce nel Bundle dell'attività (Destinazione non ci entra).
 */
private data class VistaScheda(val scheda: Scheda, val destinazione: Destinazione?, val indice: Int) {
    val chiave: String get() = if (destinazione == null) "scheda ${scheda.name}" else "pagina ${scheda.name} $indice ${destinazione.hashCode()}"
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
            // Un bagliore dell'aurora che sale dal bordo della barra, morbido, sotto la scheda scelta.
            IdTema.AURORA -> Box(
                Modifier.offset(x = x + larghezza * 0.14f).size(larghezza * 0.72f, 62.dp)
                    .background(Brush.verticalGradient(listOf(tema.colori.accento.copy(alpha = 0.16f), Color.Transparent))),
            ) { Box(Modifier.align(Alignment.TopCenter).size(larghezza * 0.36f, 2.dp).clip(RoundedCornerShape(1.dp)).background(tema.pennelloMateriale())) }
        }
        Row(Modifier.fillMaxSize()) {
            Scheda.entries.forEach { s -> VoceScheda(s, s == attiva, Modifier.weight(1f).fillMaxHeight(), scegli) }
        }
    }
}

/**
 * Le schede con il telefono in orizzontale (S4): una colonna stretta a sinistra, con le voci e i segni dei temi della
 * barra in basso girati di lato, così le pagine tengono tutta l'altezza.
 */
@Composable
private fun ColonnaSchede(attiva: Scheda, scegli: (Scheda) -> Unit) {
    val tema = LocalTema.current
    val larga = 84.dp
    val alta = 64.dp
    Box(Modifier.fillMaxHeight().width(larga)) {
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(1.dp).background(tema.colori.bordo.copy(alpha = tema.colori.bordo.alpha * 0.6f)))
        Box(Modifier.align(Alignment.Center).size(larga, alta * Scheda.entries.size)) {
            val y by animateDpAsState(alta * attiva.ordinal, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow), label = "indicatore")
            when (tema.id) {
                IdTema.CROMO -> Box(
                    Modifier.offset(x = larga * 0.2f, y = y + 9.dp).size(larga * 0.6f, 28.dp)
                        .clip(tema.forme.schedaAttiva).background(Color.White.copy(alpha = 0.10f))
                        .border(1.dp, Brush.linearGradient(tema.materiale.map { it.copy(alpha = 0.45f) }), tema.forme.schedaAttiva),
                )
                IdTema.SEGNALE -> Box(Modifier.offset(y = y + alta * 0.12f).size(larga, alta * 0.76f)
                    .background(Brush.horizontalGradient(listOf(tema.colori.accento.copy(alpha = 0.14f), Color.Transparent)))) {
                    Box(Modifier.fillMaxHeight().width(1.5.dp).background(tema.colori.accento.copy(alpha = 0.7f)))
                }
                IdTema.FREQUENZA -> Box(
                    Modifier.offset(y = y + alta * 0.34f).size(2.dp, alta * 0.32f).background(tema.pennelloMateriale()),
                )
                IdTema.AURORA -> Box(
                    Modifier.offset(y = y + alta * 0.12f).size(larga, alta * 0.76f)
                        .background(Brush.horizontalGradient(listOf(tema.colori.accento.copy(alpha = 0.16f), Color.Transparent))),
                ) { Box(Modifier.align(Alignment.CenterStart).size(2.dp, alta * 0.36f).clip(RoundedCornerShape(1.dp)).background(tema.pennelloMateriale())) }
            }
            Column(Modifier.fillMaxSize()) {
                Scheda.entries.forEach { s -> VoceScheda(s, s == attiva, Modifier.fillMaxWidth().height(alta), scegli) }
            }
        }
    }
}

/** Una scheda della barra o della colonna: icona ed etichetta, il colore del tema solo sulla scelta. */
@Composable
private fun VoceScheda(s: Scheda, scelta: Boolean, modifier: Modifier, scegli: (Scheda) -> Unit) {
    val tema = LocalTema.current
    val colore = when {
        !scelta -> tema.colori.testoTenue.copy(alpha = 0.85f)
        tema.id == IdTema.SEGNALE -> tema.colori.accento
        else -> tema.colori.testo
    }
    Column(
        modifier
            .semantics { selected = scelta }
            .clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(s.icona, null, Modifier.size(21.dp), tint = colore)
        // Stessa distanza nei tre temi (P5b): le etichette non saltano cambiando tema.
        Spacer(Modifier.height(6.dp))
        Text(
            if (tema.id == IdTema.CROMO) s.nome else s.nome.uppercase(), maxLines = 1, overflow = TextOverflow.Clip,
            style = tema.stileEtichetta(10.sp, colore),
        )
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
    if (v == null) TastoIcona(Icone.scarica, "Scarica il brano", colore = tema.colori.testoTenue) { it.fonoteca.archivio.Archivio.archivia(ctx, listOf(b)) }
    else {
        val ridotte = it.fonoteca.ui.tema.LocalAnimazioniRidotte.current
        // In Cromo le cifre del numero FNT ruotano come un contatore quando cambia brano (compito 4c).
        androidx.compose.animation.AnimatedContent(
            Marchio.numero(v.fnt) + if (v.file == null) " …" else "",
            transitionSpec = {
                if (tema.id == IdTema.CROMO && !ridotte)
                    (androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn()) togetherWith
                        (androidx.compose.animation.slideOutVertically { -it } + androidx.compose.animation.fadeOut())
                else androidx.compose.animation.fadeIn() togetherWith androidx.compose.animation.fadeOut()
            },
            label = "fnt",
            modifier = Modifier.padding(end = 12.dp),
        ) { testo -> Text(testo, style = tema.stileNumeri(12.sp, tema.colori.testoTenue)) }
    }
}
