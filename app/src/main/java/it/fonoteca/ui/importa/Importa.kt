package it.fonoteca.ui.importa

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.WorkInfo
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.brano
import it.fonoteca.importa.ImportaSpotify
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.IntestazioneSezione
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.Pannello
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Importazione da Spotify (compito 20): istruzioni, scelta dello zip, avanzamento, brani da controllare. */
@Composable
fun SchermataImporta() {
    val tema = LocalTema.current
    val ctx = LocalContext.current
    val app = ctx.applicationContext as FonotecaApp
    val r = LocalRiproduzione.current
    val ambito = rememberCoroutineScope()
    val lavori by remember { ImportaSpotify.stato(ctx) }.collectAsState(initial = emptyList())
    val lavoro = lavori.lastOrNull()
    val daControllare by remember { app.db.abbinamenti().daControllare() }.collectAsState(initial = emptyList())
    val nonTrovati by remember { app.db.abbinamenti().nonTrovati() }.collectAsState(initial = emptyList())
    var errore by remember { mutableStateOf<String?>(null) }
    var mostraNonTrovati by remember { mutableStateOf(false) }

    val sceltaFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ambito.launch {
            errore = null
            runCatching { ImportaSpotify.daZip(ctx, uri) }.onFailure { errore = "Non riesco a leggere il file: ${it.message}" }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item {
            Text("DA SPOTIFY A FONOTECA", style = tema.stileEtichetta(10.sp, tema.colori.accento))
            Text("Importa da Spotify", style = tema.stileTitolo(26.sp))
            Spacer(Modifier.height(12.dp))
        }
        item { StatoLavoro(lavoro) }
        errore?.let { e -> item { Text(e, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.accento2), modifier = Modifier.padding(vertical = 8.dp)) } }
        item {
            val inCorso = lavoro?.state == WorkInfo.State.RUNNING || lavoro?.state == WorkInfo.State.ENQUEUED
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!inCorso) AzioneTesto("Scegli il file zip di Spotify") { sceltaFile.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
                else AzioneTesto("Interrompi") { ImportaSpotify.annulla(ctx) }
            }
        }
        item {
            Pannello(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Come avere il file", style = tema.stileTesto(15.sp, FontWeight.SemiBold))
                    Spacer(Modifier.height(6.dp))
                    listOf(
                        "1. Su spotify.com entra nel tuo account e apri Privacy, poi \"Scarica i tuoi dati\".",
                        "2. Spunta \"Dati dell'account\" e chiedi i dati: Spotify manda un'email di conferma.",
                        "3. In pochi giorni arriva un'altra email con il file zip: scaricalo sul telefono.",
                        "4. Qui sopra tocca \"Scegli il file zip\": brani piaciuti, playlist, album salvati e brani più ascoltati arrivano in Fonoteca.",
                    ).forEach { Text(it, style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 2.dp)) }
                    Spacer(Modifier.height(6.dp))
                    Text("Ogni brano si cerca su YouTube Music, con calma per non farsi bloccare da YouTube: con 2000 brani ci vuole circa mezz'ora. Si può chiudere l'app, il lavoro continua e riprende da dove era. " +
                        "Per una sola playlist basta incollare il suo link nella ricerca.",
                        style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
                }
            }
        }
        if (daControllare.isNotEmpty()) {
            item { IntestazioneSezione("Da controllare", destra = "${daControllare.size}") }
            item {
                Text("Abbinamenti non sicuri: sono già nei preferiti e nelle playlist. Tocca per ascoltare, \"Togli\" se è il brano sbagliato.",
                    style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(bottom = 6.dp))
            }
            items(daControllare, key = { it.chiaveSpotify }) { v ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clickable {
                    ambito.launch { withContext(Dispatchers.IO) { app.db.brani().trova(v.chiaveBrano)?.brano() }?.let { r?.suona(listOf(it), 0) } }
                }, verticalAlignment = Alignment.CenterVertically) {
                    Copertina(v.copertina, 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${v.titolo} · ${v.artisti.replace(BranoEntita.SEPARATORE_ARTISTI, ", ")}", style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("→ ${v.titoloYt} · ${v.artistiYt.replace(BranoEntita.SEPARATORE_ARTISTI, ", ")}", style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AzioneTesto("Va bene") { ambito.launch(Dispatchers.IO) { app.db.abbinamenti().cambiaEsito(v.chiaveSpotify, "CERTO") } }
                    AzioneTesto("Togli") {
                        ambito.launch(Dispatchers.IO) {
                            app.db.abbinamenti().cambiaEsito(v.chiaveSpotify, "SCARTATO")
                            app.db.preferiti().togliBrano(v.chiaveBrano)
                            ImportaSpotify.riapplica(ctx) // rifà le playlist senza quel brano
                        }
                    }
                }
            }
        }
        if (nonTrovati.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().clickable { mostraNonTrovati = !mostraNonTrovati }) {
                    IntestazioneSezione("Non trovati su YouTube Music", destra = "${nonTrovati.size}")
                }
            }
            if (mostraNonTrovati) items(nonTrovati, key = { "n" + it.chiaveSpotify }) { v ->
                Text("${v.titolo} · ${v.artisti.replace(BranoEntita.SEPARATORE_ARTISTI, ", ")}",
                    style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 4.dp))
            } else item {
                Text("Tocca il titolo per vederli. Si possono cercare a mano dalla ricerca.", style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun StatoLavoro(l: WorkInfo?) {
    val tema = LocalTema.current
    if (l == null) return
    val p = if (l.state == WorkInfo.State.RUNNING) l.progress else l.outputData
    val fase = p.getString(ImportaSpotify.FASE)
    val fatti = p.getInt(ImportaSpotify.FATTI, 0)
    val totale = p.getInt(ImportaSpotify.TOTALE, 0)
    val testo = when (l.state) {
        WorkInfo.State.ENQUEUED -> if (l.runAttemptCount > 0) "In pausa: YouTube Music ha chiesto di rallentare, riprendo da solo tra qualche minuto (le ricerche fatte restano)." else "In attesa della rete…"
        WorkInfo.State.RUNNING -> when (fase) {
            "abbino" -> "Cerco i brani su YouTube Music: $fatti di $totale"
            "album" -> "Cerco gli album salvati: $fatti di $totale"
            "salvo" -> "Salvo preferiti, playlist e cronologia…"
            "pausa" -> "YouTube Music chiede di rallentare: un minuto di pausa, poi riprendo ($fatti di $totale)."
            else -> "Leggo il file di Spotify…"
        }
        WorkInfo.State.SUCCEEDED -> buildString {
            val nome = p.getString(ImportaSpotify.NOME)
            if (nome != null) append("Playlist \"$nome\" importata: ${p.getInt(ImportaSpotify.CERTI, 0)} brani trovati")
            else {
                append("Fatto. ${p.getInt("preferiti", 0)} preferiti, ${p.getInt(ImportaSpotify.PLAYLIST, 0)} playlist, ${p.getInt(ImportaSpotify.ALBUM, 0)} album")
                p.getInt(ImportaSpotify.ASCOLTI, 0).takeIf { it > 0 }?.let { append(", $it ascolti nella cronologia") }
                append(". Trovati con certezza ${p.getInt(ImportaSpotify.CERTI, 0)}, da controllare ${p.getInt(ImportaSpotify.INCERTI, 0)}, non trovati ${p.getInt(ImportaSpotify.NESSUNO, 0)}.")
            }
        }
        WorkInfo.State.FAILED -> "Importazione non riuscita: ${p.getString(ImportaSpotify.NOME) ?: "riprova più tardi"}."
        WorkInfo.State.CANCELLED -> "Importazione interrotta. Le ricerche già fatte restano: riscegliendo il file si riparte da lì."
        WorkInfo.State.BLOCKED -> "In coda dopo un'altra importazione."
    }
    Pannello(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(testo, style = tema.stileTesto(14.sp, FontWeight.Medium))
            if (l.state == WorkInfo.State.RUNNING && totale > 0) {
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(tema.forme.piccola).background(tema.colori.bordo)) {
                    Box(Modifier.fillMaxWidth(fatti.toFloat() / totale).fillMaxHeight().background(tema.colori.accento))
                }
            }
        }
    }
}
