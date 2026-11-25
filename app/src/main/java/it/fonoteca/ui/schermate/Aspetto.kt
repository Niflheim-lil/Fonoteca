package it.fonoteca.ui.schermate

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.ui.tema.*

/**
 * Impostazioni → Aspetto: tema fisso oppure a rotazione; nella rotazione si tolgono o rimettono i temi e si
 * sceglie il tipo (ogni giorno, a ogni apertura, secondo l'ora, a ogni brano, casuale).
 */
@Composable
fun SchermataAspetto(impostazioni: ImpostazioniAspetto, temaAttuale: IdTema, cambia: (ImpostazioniAspetto) -> Unit, chiudi: () -> Unit) {
    val tema = LocalTema.current
    BackHandler(onBack = chiudi)
    Box(Modifier.fillMaxSize().background(tema.colori.fondo)) {
        SfondoTema(tema, Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                TastoIcona(Icone.indietro, "Indietro", alTocco = chiudi)
                TitoloSchermata("Aspetto", pagina = "P900")
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                IntestazioneSezione("Come scegliere il tema")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SceltaModo("Tema fisso", impostazioni.modo == ModoAspetto.FISSO, Modifier.weight(1f)) { cambia(impostazioni.copy(modo = ModoAspetto.FISSO)) }
                    SceltaModo("A rotazione", impostazioni.modo == ModoAspetto.ROTAZIONE, Modifier.weight(1f)) { cambia(impostazioni.copy(modo = ModoAspetto.ROTAZIONE)) }
                }
                Spacer(Modifier.height(16.dp))
                IntestazioneSezione(if (impostazioni.modo == ModoAspetto.FISSO) "Scegli il tema" else "Temi in rotazione")
                IdTema.entries.forEach { id ->
                    val inRotazione = id in impostazioni.inRotazione
                    AnteprimaTema(
                        id = id, inUso = id == temaAttuale,
                        selezionato = if (impostazioni.modo == ModoAspetto.FISSO) id == impostazioni.temaFisso else inRotazione,
                        modoRotazione = impostazioni.modo == ModoAspetto.ROTAZIONE,
                    ) {
                        if (impostazioni.modo == ModoAspetto.FISSO) cambia(impostazioni.copy(temaFisso = id))
                        else cambia(impostazioni.copy(inRotazione = if (inRotazione) impostazioni.inRotazione - id else impostazioni.inRotazione + id))
                    }
                    Spacer(Modifier.height(10.dp))
                }
                AnimatedVisibility(impostazioni.modo == ModoAspetto.ROTAZIONE && impostazioni.attivi.size < 2) {
                    Text(
                        if (impostazioni.attivi.isEmpty()) "Nessun tema in rotazione: resta il tema fisso (${impostazioni.temaFisso.nome})."
                        else "Con un solo tema la rotazione equivale al tema fisso: rimetti almeno un altro tema.",
                        style = tema.stileTesto(13.sp, colore = tema.colori.accento2), modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                AnimatedVisibility(impostazioni.modo == ModoAspetto.ROTAZIONE) {
                    Column {
                        IntestazioneSezione("Tipo di rotazione")
                        TipoRotazione.entries.forEach { t ->
                            VoceScelta(t.nome, t.spiegazione, t == impostazioni.tipo) { cambia(impostazioni.copy(tipo = t)) }
                        }
                        AnimatedVisibility(impostazioni.tipo == TipoRotazione.ORARIA) {
                            Column(Modifier.padding(top = 8.dp)) {
                                IntestazioneSezione("Un tema per ogni momento")
                                Fascia.entries.forEach { f ->
                                    val scelto = impostazioni.perFascia.getValue(f)
                                    RigaFascia(f, scelto) {
                                        // Tocco: passa al tema successivo tra quelli in rotazione.
                                        val possibili = impostazioni.attivi.ifEmpty { IdTema.entries }
                                        val prossimo = possibili[(possibili.indexOf(scelto) + 1).mod(possibili.size)]
                                        cambia(impostazioni.copy(perFascia = impostazioni.perFascia + (f to prossimo)))
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                IntestazioneSezione("Movimento")
                Row(
                    Modifier.fillMaxWidth().toggleable(impostazioni.riduciAnimazioni, role = Role.Switch) { cambia(impostazioni.copy(riduciAnimazioni = it)) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Riduci animazioni", style = tema.stileTesto(16.sp, FontWeight.SemiBold))
                        Text("Fondo fermo e passaggi calmi, per risparmiare batteria. Vale per tutti i temi.",
                            style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
                    }
                    Spacer(Modifier.width(12.dp))
                    Interruttore(impostazioni.riduciAnimazioni)
                }
                Spacer(Modifier.height(16.dp))
                IntestazioneSezione("Musica a schermo spento")
                var guida by remember { mutableStateOf(false) }
                Text("Se la musica si ferma quando spegni lo schermo", style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.accento),
                    modifier = Modifier.clickable { guida = true }.padding(vertical = 12.dp))
                if (guida) it.fonoteca.ui.GuidaBatteria(forzata = true) { guida = false }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun SceltaModo(testo: String, scelto: Boolean, modifier: Modifier, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Box(
        modifier.height(48.dp).clip(tema.forme.pannello)
            .background(if (scelto) tema.colori.accento else tema.colori.pannello.copy(alpha = 0.8f))
            .border(1.dp, if (scelto) tema.colori.accento else tema.colori.bordo, tema.forme.pannello)
            .selectable(scelto, role = Role.RadioButton, onClick = alTocco),
        contentAlignment = Alignment.Center,
    ) { Text(testo, style = tema.stileTesto(15.sp, FontWeight.SemiBold, if (scelto) tema.colori.suChiaro else tema.colori.testo)) }
}

/** Anteprima viva di un tema, disegnata con il tema stesso (sfondo animato, titolo, colori, tasto play). */
@Composable
private fun AnteprimaTema(id: IdTema, inUso: Boolean, selezionato: Boolean, modoRotazione: Boolean, alTocco: () -> Unit) {
    val esterno = LocalTema.current
    val t = Temi.di(id)
    CompositionLocalProvider(LocalTema provides t) {
        Box(
            Modifier.fillMaxWidth().height(132.dp).clip(t.forme.pannello)
                .border(if (selezionato) 2.dp else 1.dp, if (selezionato) esterno.colori.accento else esterno.colori.bordo, t.forme.pannello)
                .then(if (modoRotazione) Modifier.toggleable(selezionato, role = Role.Checkbox) { alTocco() }
                    else Modifier.selectable(selezionato, role = Role.RadioButton, onClick = alTocco)),
        ) {
            SfondoTema(t, Modifier.matchParentSize())
            Column(Modifier.fillMaxSize().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TitoloSchermata(id.nome, pagina = "P042", corpo = 26.sp, modifier = Modifier.weight(1f))
                    if (modoRotazione) Interruttore(selezionato)
                    else if (selezionato) Etichetta("SCELTO")
                }
                Text(id.descrizione, style = t.stileTesto(13.sp, FontWeight.Normal, t.colori.testoTenue), maxLines = 2)
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    listOf(t.colori.testo, t.colori.accento, t.colori.accento2).forEach {
                        Box(Modifier.size(18.dp).clip(t.forme.piccola).background(it)); Spacer(Modifier.width(6.dp))
                    }
                    Box(Modifier.size(width = 40.dp, height = 18.dp).clip(t.forme.piccola).background(t.pennelloMateriale()))
                    Spacer(Modifier.weight(1f))
                    if (inUso) Etichetta("IN USO ORA")
                    Spacer(Modifier.width(8.dp))
                    TastoPlay(inRiproduzione = false, dimensione = 36.dp) { alTocco() }
                }
            }
        }
    }
}

@Composable
private fun Etichetta(testo: String) {
    val tema = LocalTema.current
    Text(testo, style = tema.stileEtichetta(10.sp, tema.colori.suChiaro),
        modifier = Modifier.clip(tema.forme.piccola).background(tema.colori.accento).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
private fun VoceScelta(titolo: String, spiegazione: String, scelta: Boolean, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Row(
        Modifier.fillMaxWidth().selectable(scelta, role = Role.RadioButton, onClick = alTocco).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Selettore squadrato: un quadrato con un quadrato pieno dentro.
        Box(Modifier.size(20.dp).border(2.dp, if (scelta) tema.colori.accento else tema.colori.testoTenue, tema.forme.piccola),
            contentAlignment = Alignment.Center) {
            if (scelta) Box(Modifier.size(10.dp).background(tema.colori.accento, tema.forme.piccola))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(titolo, style = tema.stileTesto(16.sp, FontWeight.SemiBold))
            Text(spiegazione, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
        }
    }
}

@Composable
private fun RigaFascia(fascia: Fascia, scelto: IdTema, alTocco: () -> Unit) {
    val tema = LocalTema.current
    val orario = when (fascia) { Fascia.MATTINA -> "dalle 6 alle 12"; Fascia.POMERIGGIO -> "dalle 12 alle 18"; Fascia.SERA -> "dalle 18 alle 22"; Fascia.NOTTE -> "dalle 22 alle 6" }
    Row(
        Modifier.fillMaxWidth().height(52.dp).clickable(role = Role.Button, onClickLabel = "Cambia tema per ${fascia.nome}", onClick = alTocco),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(fascia.nome, style = tema.stileTesto(16.sp, FontWeight.SemiBold), modifier = Modifier.width(120.dp))
        Text(orario, style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.weight(1f))
        val t = Temi.di(scelto)
        Text(scelto.nome, style = t.stileTesto(14.sp, FontWeight.SemiBold, t.colori.suChiaro),
            modifier = Modifier.clip(t.forme.piccola).background(t.colori.accento).padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

/** Interruttore squadrato (niente pillole): binario rettangolare, cursore quadrato che scorre. */
@Composable
fun Interruttore(acceso: Boolean) {
    val tema = LocalTema.current
    val x by animateDpAsState(if (acceso) 22.dp else 2.dp, label = "cursore")
    Box(Modifier.size(width = 46.dp, height = 26.dp).clip(tema.forme.piccola)
        .background(if (acceso) tema.colori.accento.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.08f))
        .border(1.dp, if (acceso) tema.colori.accento else tema.colori.bordo, tema.forme.piccola)) {
        Box(Modifier.offset(x = x, y = 3.dp).size(20.dp).clip(tema.forme.piccola)
            .background(if (acceso) tema.colori.accento else tema.colori.testoTenue))
    }
}
