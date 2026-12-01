package it.fonoteca.ui.importa

import it.fonoteca.Marchio
import it.fonoteca.conNumero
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
import it.fonoteca.dati.IncertoVista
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
    val lavoro = ImportaSpotify.daMostrare(lavori)
    val daControllare by remember { app.db.abbinamenti().daControllare() }.collectAsState(initial = emptyList())
    val nonTrovati by remember { app.db.abbinamenti().nonTrovati() }.collectAsState(initial = emptyList())
    val suSoundCloud by remember { app.db.abbinamenti().suSoundCloud() }.collectAsState(initial = emptyList())
    var errore by remember { mutableStateOf<String?>(null) }
    var mostraNonTrovati by remember { mutableStateOf(false) }
    var mostraSuSoundCloud by remember { mutableStateOf(false) }
    val inCorso = lavoro?.state == WorkInfo.State.RUNNING || lavoro?.state == WorkInfo.State.ENQUEUED
    val suona: (IncertoVista) -> Unit = { v ->
        ambito.launch { withContext(Dispatchers.IO) { app.db.brani().trova(v.chiaveBrano)?.brano() }?.let { r?.suona(listOf(it), 0) } }
    }
    val togli: (IncertoVista) -> Unit = { v ->
        ambito.launch(Dispatchers.IO) {
            app.db.abbinamenti().cambiaEsito(v.chiaveSpotify, "SCARTATO")
            app.db.preferiti().togliBrano(v.chiaveBrano)
            ImportaSpotify.riapplica(ctx) // rifà le playlist senza quel brano
        }
    }

    val sceltaFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ambito.launch {
            errore = null
            runCatching { ImportaSpotify.daZip(ctx, uri) }.onFailure { errore = "Non riesco a leggere il file: ${it.message}" }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item {
            Text("DA SPOTIFY A ${Marchio.NOME.uppercase()}", style = tema.stileEtichetta(10.sp, tema.colori.accento))
            Text("Importa da Spotify", style = tema.stileTitolo(26.sp))
            Spacer(Modifier.height(12.dp))
        }
        item { StatoLavoro(lavoro) }
        errore?.let { e -> item { Text(e, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.accento2), modifier = Modifier.padding(vertical = 8.dp)) } }
        item {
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
                        "4. Qui sopra tocca \"Scegli il file zip\": brani piaciuti, playlist, album salvati e brani più ascoltati arrivano in ${Marchio.NOME}.",
                    ).forEach { Text(it, style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 2.dp)) }
                    Spacer(Modifier.height(6.dp))
                    Text("Ogni brano si cerca su YouTube Music, con calma per non farsi bloccare da YouTube: con 2000 brani ci vuole circa mezz'ora. " +
                        "Quelli che non ci sono si cercano anche su SoundCloud. Si può chiudere l'app, il lavoro continua e riprende da dove era. " +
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
                RigaAbbinamento(v, suona, togli) {
                    AzioneTesto("Va bene") { ambito.launch(Dispatchers.IO) { app.db.abbinamenti().cambiaEsito(v.chiaveSpotify, "CERTO") } }
                }
            }
        }
        if (suSoundCloud.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().clickable { mostraSuSoundCloud = !mostraSuSoundCloud }) {
                    IntestazioneSezione("Trovati su SoundCloud", destra = "${suSoundCloud.size}")
                }
            }
            if (mostraSuSoundCloud) items(suSoundCloud, key = { "s" + it.chiaveSpotify }) { v -> RigaAbbinamento(v, suona, togli) {} }
            else item {
                Text("Non sono su YouTube Music: si ascoltano da SoundCloud. Tocca il titolo per vederli.",
                    style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
            }
        }
        if (nonTrovati.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().clickable { mostraNonTrovati = !mostraNonTrovati }) {
                    IntestazioneSezione("Non trovati", destra = "${nonTrovati.size}")
                }
            }
            if (!inCorso) item {
                AzioneTesto(if (nonTrovati.size == 1) "Ricontrolla il brano non trovato" else "Ricontrolla i ${nonTrovati.size} non trovati") {
                    errore = null
                    ImportaSpotify.ricontrolla(ctx)
                }
            }
            if (mostraNonTrovati) items(nonTrovati, key = { "n" + it.chiaveSpotify }) { v ->
                Text("${v.titolo} · ${v.artisti.replace(BranoEntita.SEPARATORE_ARTISTI, ", ")}",
                    style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 4.dp))
            } else item {
                Text("Tocca il titolo per vederli. Il ricontrollo li cerca di nuovo su YouTube Music in modo più semplice e, se lì non ci sono, su SoundCloud; " +
                    "con calma, come l'importazione (qualche centinaio di brani: una decina di minuti). Si possono anche cercare a mano dalla ricerca.",
                    style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Un brano di Spotify e quello abbinato (tocca per ascoltarlo); quelli di SoundCloud lo dicono. */
@Composable
private fun RigaAbbinamento(v: IncertoVista, suona: (IncertoVista) -> Unit, togli: (IncertoVista) -> Unit, altre: @Composable () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clickable { suona(v) }, verticalAlignment = Alignment.CenterVertically) {
        Copertina(v.copertina, 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("${v.titolo} · ${v.artisti.replace(BranoEntita.SEPARATORE_ARTISTI, ", ")}", style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val fonte = if (v.chiaveBrano.startsWith("sc:")) "SoundCloud: " else ""
            Text("→ $fonte${v.titoloYt} · ${v.artistiYt.replace(BranoEntita.SEPARATORE_ARTISTI, ", ")}", style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        altre()
        AzioneTesto("Togli") { togli(v) }
    }
}

/** L'esito del ricontrollo: "Trovati 37 su 120: 21 su YouTube Music, 16 su SoundCloud." */
internal fun testoRicontrollo(totale: Int, trovati: Int, suYtm: Int, suSc: Int): String = when {
    totale == 0 -> "Nessun brano da ricontrollare."
    trovati == 0 -> if (totale == 1) "Ricontrollato 1 brano: non trovato." else "Ricontrollati $totale brani: nessuno trovato."
    else -> "${if (trovati == 1) "Trovato" else "Trovati"} $trovati su $totale: $suYtm su YouTube Music, $suSc su SoundCloud."
}

@Composable
private fun StatoLavoro(l: WorkInfo?) {
    val tema = LocalTema.current
    if (l == null) return
    val p = if (l.state == WorkInfo.State.RUNNING) l.progress else l.outputData
    val fase = p.getString(ImportaSpotify.FASE)
    val fatti = p.getInt(ImportaSpotify.FATTI, 0)
    val totale = p.getInt(ImportaSpotify.TOTALE, 0)
    val ricontrollo = ImportaSpotify.RICONTROLLO in l.tags
    val testo = when (l.state) {
        WorkInfo.State.ENQUEUED -> when {
            l.runAttemptCount == 0 -> "In attesa della rete…"
            ricontrollo -> "In pausa: troppe ricerche di fila, riprendo da solo tra qualche minuto (i brani trovati restano)."
            else -> "In pausa: YouTube Music ha chiesto di rallentare, riprendo da solo tra qualche minuto (le ricerche fatte restano)."
        }
        WorkInfo.State.RUNNING -> when (fase) {
            "abbino" -> "Cerco i brani su YouTube Music: $fatti di $totale"
            "album" -> "Cerco gli album salvati: $fatti di $totale"
            "ricontrollo" -> "Ricontrollo i non trovati su YouTube Music e SoundCloud: $fatti di $totale"
            "salvo" -> "Salvo preferiti, playlist e cronologia…"
            "pausa" -> "${p.getString(ImportaSpotify.NOME) ?: "YouTube Music"} chiede di rallentare: un minuto di pausa, poi riprendo ($fatti di $totale)."
            else -> if (ricontrollo) "Preparo il ricontrollo…" else "Leggo il file di Spotify…"
        }
        WorkInfo.State.SUCCEEDED -> buildString {
            val nome = p.getString(ImportaSpotify.NOME)
            if (fase == "ricontrollato") append(testoRicontrollo(totale, p.getInt(ImportaSpotify.CERTI, 0), p.getInt(ImportaSpotify.SU_YTM, 0), p.getInt(ImportaSpotify.SU_SC, 0)))
            else if (nome != null) append("Playlist \"$nome\" importata: ${conNumero(p.getInt(ImportaSpotify.CERTI, 0), "brano trovato", "brani trovati")}")
            else {
                append("Fatto. ${p.getInt("preferiti", 0)} preferiti, ${p.getInt(ImportaSpotify.PLAYLIST, 0)} playlist, ${p.getInt(ImportaSpotify.ALBUM, 0)} album")
                p.getInt(ImportaSpotify.ASCOLTI, 0).takeIf { it > 0 }?.let { append(", $it ascolti nella cronologia") }
                append(". Trovati con certezza ${p.getInt(ImportaSpotify.CERTI, 0)}, da controllare ${p.getInt(ImportaSpotify.INCERTI, 0)}, non trovati ${p.getInt(ImportaSpotify.NESSUNO, 0)}.")
            }
        }
        WorkInfo.State.FAILED -> "${if (ricontrollo) "Ricontrollo non riuscito" else "Importazione non riuscita"}: ${p.getString(ImportaSpotify.NOME) ?: "riprova più tardi"}."
        WorkInfo.State.CANCELLED -> if (ricontrollo) "Ricontrollo interrotto. I brani trovati fin qui restano."
            else "Importazione interrotta. Le ricerche già fatte restano: riscegliendo il file si riparte da lì."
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
