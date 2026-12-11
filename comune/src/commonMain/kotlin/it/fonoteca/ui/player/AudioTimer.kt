package it.fonoteca.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.dati.GruppiImpostazioni
import it.fonoteca.dati.ImpostazioniAudio
import it.fonoteca.player.audio.BANDE
import it.fonoteca.player.audio.Preset
import it.fonoteca.player.audio.TimerSpegnimento
import it.fonoteca.ui.GestoIndietro
import it.fonoteca.ui.LocalTestiPiattaforma
import it.fonoteca.ui.Testata
import it.fonoteca.ui.schermate.Interruttore
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Pagina Audio (compiti 15-17): equalizzatore, preset, volume uniforme, compressione, dissolvenza.
 * `indietroAttivo` false lascia il gesto indietro a chi sta sopra (sul PC i pannelli).
 */
@Composable
fun SchermataAudio(chiudi: () -> Unit, daImpostazioni: Boolean = false, indietroAttivo: Boolean = true) {
    val tema = LocalTema.current
    val preferenze = LocalServizi.current.preferenze
    val salvate by preferenze.audio.collectAsState(initial = null)
    var a by remember { mutableStateOf<ImpostazioniAudio?>(null) }
    LaunchedEffect(salvate) { if (a == null) a = salvate }
    // I valori condivisi arrivati dall'altro dispositivo (allineamento): senza, il prossimo interruttore li risalverebbe vecchi.
    LaunchedEffect(preferenze) {
        preferenze.allineati.collect { gruppo ->
            if (gruppo != GruppiImpostazioni.AUDIO) return@collect
            val nuove = preferenze.audio.first()
            a = a?.copy(volumeUniforme = nuove.volumeUniforme, compressione = nuove.compressione, dissolvenzaSecondi = nuove.dissolvenzaSecondi)
        }
    }
    val ambito = rememberCoroutineScope()
    fun cambia(n: ImpostazioniAudio) { a = n; ambito.launch { preferenze.salvaAudio(n) } }
    // Prima del return qui sotto, come sempre: il gesto indietro c'è anche mentre le impostazioni si caricano.
    GestoIndietro(indietroAttivo, chiudi)
    val s = a ?: return
    val testi = LocalTestiPiattaforma.current

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Testata("Audio", "P510", apriAspetto = null, sinistra = {
            if (daImpostazioni) TastoIcona(Icone.indietro, "Torna alle impostazioni", alTocco = chiudi)
            else TastoIcona(Icone.giu, "Torna al player", alTocco = chiudi)
        })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            RigaInterruttore("Equalizzatore", testi.equalizzatore, s.eqAttivo) { cambia(s.copy(eqAttivo = it)) }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.fillMaxWidth().alpha(if (s.eqAttivo) 1f else 0.5f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Preset.entries.forEach { p ->
                    val scelto = s.eqAttivo && s.preset == p.name
                    Text(p.nome, style = tema.stileTesto(13.sp, FontWeight.SemiBold, if (scelto) tema.colori.suChiaro else tema.colori.testo),
                        modifier = Modifier.clip(tema.forme.piccola).background(if (scelto) tema.colori.accento else tema.colori.pannello)
                            .clickable { cambia(s.copy(eqAttivo = true, preset = p.name, guadagni = p.guadagni.copyOf())) }
                            .padding(horizontal = 12.dp, vertical = 10.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().height(230.dp).then(if (s.eqAttivo) Modifier else Modifier.background(tema.colori.fondo.copy(alpha = 0.3f)))) {
                BANDE.forEachIndexed { i, f ->
                    CursoreBanda(s.guadagni[i], if (f >= 1000) "${(f / 1000).toInt()}k" else "${f.toInt()}", Modifier.weight(1f)) { g ->
                        val nuovi = s.guadagni.copyOf().also { it[i] = g }
                        cambia(s.copy(eqAttivo = true, preset = null, guadagni = nuovi))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            RigaInterruttore("Volume uniforme", "Porta tutti i brani allo stesso livello (dal volume dichiarato da YouTube)", s.volumeUniforme) { cambia(s.copy(volumeUniforme = it)) }
            RigaInterruttore("Compressione leggera", testi.compressioneAudio, s.compressione) { cambia(s.copy(compressione = it)) }
            IntestazioneSezione("Passaggio tra i brani")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 2, 4, 6, 8, 10).forEach { sec ->
                    val scelto = s.dissolvenzaSecondi == sec
                    Text(if (sec == 0) "Senza pause" else "$sec s", style = tema.stileTesto(13.sp, FontWeight.SemiBold, if (scelto) tema.colori.suChiaro else tema.colori.testo),
                        modifier = Modifier.clip(tema.forme.piccola).background(if (scelto) tema.colori.accento else tema.colori.pannello)
                            .clickable { cambia(s.copy(dissolvenzaSecondi = sec)) }.padding(horizontal = 12.dp, vertical = 10.dp))
                }
            }
            Text("Dissolvenza: negli ultimi secondi il brano che finisce si abbassa piano mentre il successivo parte e si alza: per quei secondi si sentono insieme. \"Senza pause\" passa da un brano all'altro senza silenzi.",
                style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 8.dp))
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RigaInterruttore(titolo: String, spiegazione: String, acceso: Boolean, cambia: (Boolean) -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().toggleable(acceso, role = Role.Switch, onValueChange = cambia).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titolo, style = tema.stileTesto(16.sp, FontWeight.SemiBold))
            Text(spiegazione, style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue))
        }
        Spacer(Modifier.width(12.dp))
        Interruttore(acceso)
    }
}

/**
 * Cursore verticale di una banda (-12..+12 dB): si trascina o si tocca; doppio tocco = 0. I gesti partono una volta sola
 * (pointerInput(Unit)) e chiamano sempre il [cambia] di adesso: quello della prima composizione ripartiva dalle bande di
 * allora, così ogni banda mossa rimetteva le altre come prima (11/12, "l'equalizzatore non si modifica a mano").
 */
@Composable
private fun CursoreBanda(valore: Float, etichetta: String, modifier: Modifier, cambia: (Float) -> Unit) {
    val tema = LocalTema.current
    val cambiaOra by rememberUpdatedState(cambia)
    var trascinando by remember { mutableStateOf<Float?>(null) }
    val v = trascinando ?: valore
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text((if (v > 0) "+" else "") + v.toInt(), style = tema.stileNumeri(11.sp), textAlign = TextAlign.Center)
        Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp)
            .semantics { contentDescription = "Banda $etichetta hertz, ${v.toInt()} decibel" }
            .pointerInput(Unit) {
                fun daY(y: Float) = (12f - 24f * (y / size.height)).coerceIn(-12f, 12f).let { (it * 2).toInt() / 2f }
                detectTapGestures(onDoubleTap = { cambiaOra(0f) }, onTap = { cambiaOra(daY(it.y)) })
            }
            .pointerInput(Unit) {
                fun daY(y: Float) = (12f - 24f * (y / size.height)).coerceIn(-12f, 12f).let { (it * 2).toInt() / 2f }
                detectVerticalDragGestures(onDragEnd = { trascinando?.let(cambiaOra); trascinando = null }, onDragCancel = { trascinando = null }) { c, _ -> trascinando = daY(c.position.y) }
            }) {
            val x = size.width / 2; val y0 = size.height / 2; val y = size.height * (12f - v) / 24f
            drawRect(tema.colori.bordo, Offset(x - 1.5f, 0f), Size(3f, size.height))
            drawRect(tema.colori.testoTenue.copy(alpha = 0.4f), Offset(x - 8f, y0 - 0.75f), Size(16f, 1.5f))
            drawRect(tema.colori.accento, Offset(x - 1.5f, minOf(y, y0)), Size(3f, kotlin.math.abs(y - y0)))
            val r = 9.dp.toPx()
            if (tema.id == IdTema.SEGNALE) drawRect(tema.colori.accento, Offset(x - r, y - r * 0.6f), Size(r * 2, r * 1.2f))
            else drawPath(Path().apply { moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close() }, tema.colori.testo)
        }
        Text(etichetta, style = tema.stileNumeri(10.sp))
    }
}

/** Timer di spegnimento (compito 16): la musica sfuma e si ferma. `indietroAttivo` come nella pagina Audio. */
@Composable
fun SchermataTimer(chiudi: () -> Unit, indietroAttivo: Boolean = true) {
    val tema = LocalTema.current
    GestoIndietro(indietroAttivo, chiudi)
    var adesso by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); adesso = System.currentTimeMillis() } }
    val t = TimerSpegnimento
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Testata("Timer", "P520", apriAspetto = null, sinistra = { TastoIcona(Icone.giu, "Torna al player", alTocco = chiudi) })
        // Scorre: con il telefono in orizzontale le sei scelte non stanno tutte nell'altezza (S4).
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val stato = when {
                t.scadenzaMs > adesso -> { val s = (t.scadenzaMs - adesso) / 1000; "La musica si ferma tra %d:%02d".format(s / 60, s % 60) }
                t.aFineBrano -> "La musica si ferma alla fine di questo brano"
                else -> "Nessun timer attivo"
            }
            // Stato in un pannello, con "Annulla" accanto (piano estetico del 26/11).
            Pannello(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stato, style = tema.stileTesto(15.sp, FontWeight.SemiBold, if (t.attivo) tema.colori.testo else tema.colori.testoTenue), modifier = Modifier.weight(1f))
                    if (t.attivo) Pulsante("Annulla") { t.annulla(); adesso = System.currentTimeMillis() }
                }
            }
            @Composable
            fun Scelta(testo: String, scelta: Boolean, alTocco: () -> Unit) {
                Row(Modifier.fillMaxWidth().height(52.dp).selectable(scelta, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = alTocco),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(testo, style = tema.stileTesto(16.sp, if (scelta) FontWeight.SemiBold else FontWeight.Normal, if (scelta) tema.colori.accento else tema.colori.testo), modifier = Modifier.weight(1f))
                    if (scelta) Text("✓", style = tema.stileTesto(16.sp, FontWeight.Bold, tema.colori.accento))
                }
            }
            listOf(15, 30, 45, 60, 90).forEach { m ->
                Scelta("$m minuti", t.scadenzaMs > adesso && t.minuti == m) { t.imposta(m); adesso = System.currentTimeMillis() }
            }
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(tema.colori.bordo))
            Scelta("Alla fine del brano", t.aFineBrano) { t.fineBrano(); adesso = System.currentTimeMillis() }
            Text("Negli ultimi secondi la musica sfuma, poi si mette in pausa.", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue),
                modifier = Modifier.padding(top = 8.dp))
        }
    }
}
