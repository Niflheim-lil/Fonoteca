package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.Marchio
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.IncertoVista
import it.fonoteca.dati.brano
import it.fonoteca.pc.importa.ImportazionePc
import it.fonoteca.pc.importa.StatoImportazionePc
import it.fonoteca.pc.importa.TestiImportaPc
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.IntestazioneSezione
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.Pannello
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * La pagina Importa da Spotify del PC, aperta dalle schermate comuni (Libreria, Impostazioni): sul PC l'importatore dei
 * servizi è sempre il lavoro del PC (ServiziPc.importazione).
 */
@Composable
fun SchermataImportaPc() {
    val servizi = LocalServizi.current
    val importazione = servizi.importatoreSpotify as? ImportazionePc ?: return
    PaginaImportaPc(importazione, servizi.db)
}

/**
 * Importazione da Spotify sul PC, con la stessa struttura della pagina del telefono (ui/importa/Importa.kt): stato del
 * lavoro, "Scegli il file zip" o Interrompi, come avere il file, poi gli abbinamenti da controllare (Va bene, Togli),
 * quelli trovati su SoundCloud e i non trovati con Ricontrolla. Lo zip si sceglie con la finestra di Windows
 * ([scegliZip]); un clic su una riga fa ascoltare il brano abbinato. Le foto passano un lavoro e un database loro.
 */
@Composable
fun PaginaImportaPc(importazione: ImportazionePc, db: FonotecaDb, scegliZip: () -> File? = DialogoFileWindows::zipDiSpotify) {
    val tema = LocalTema.current
    val r = LocalRiproduzione.current
    val ambito = rememberCoroutineScope()
    val stato by importazione.stato.collectAsState()
    val daControllare by remember(db) { db.abbinamenti().daControllare() }.collectAsState(initial = emptyList())
    val nonTrovati by remember(db) { db.abbinamenti().nonTrovati() }.collectAsState(initial = emptyList())
    val suSoundCloud by remember(db) { db.abbinamenti().suSoundCloud() }.collectAsState(initial = emptyList())
    var errore by remember { mutableStateOf<String?>(null) }
    var mostraNonTrovati by remember { mutableStateOf(false) }
    var mostraSuSoundCloud by remember { mutableStateOf(false) }
    val tenue = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue)
    val suona: (IncertoVista) -> Unit = { v ->
        ambito.launch { withContext(Dispatchers.IO) { db.brani().trova(v.chiaveBrano)?.brano() }?.let { r?.suona(listOf(it), 0) } }
    }
    val togli: (IncertoVista) -> Unit = { v ->
        ambito.launch(Dispatchers.IO) {
            db.abbinamenti().cambiaEsito(v.chiaveSpotify, "SCARTATO")
            db.preferiti().togliBrano(v.chiaveBrano)
            importazione.riapplica() // rifà le playlist senza quel brano
        }
    }
    val scegli = {
        scegliZip()?.let { file ->
            ambito.launch {
                errore = null
                runCatching { importazione.daZip(file) }.onFailure { errore = TestiImportaPc.fileNonLeggibile(it.message) }
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item {
            Text("DA SPOTIFY A ${Marchio.NOME.uppercase()}", style = tema.stileEtichetta(10.sp, tema.colori.accento))
            Text("Importa da Spotify", style = tema.stileTitolo(26.sp))
            Spacer(Modifier.height(12.dp))
        }
        item { StatoLavoroPc(stato) }
        errore?.let { e -> item { Text(e, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.accento2), modifier = Modifier.padding(vertical = 8.dp)) } }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!stato.inCorso) AzioneTesto(TestiImportaPc.SCEGLI) { scegli() }
                else AzioneTesto(TestiImportaPc.INTERROMPI) { importazione.annulla() }
            }
        }
        item {
            Pannello(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(TestiImportaPc.COME_AVERE, style = tema.stileTesto(15.sp, FontWeight.SemiBold))
                    Spacer(Modifier.height(6.dp))
                    TestiImportaPc.PASSI.forEach { Text(it, style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 2.dp)) }
                    Spacer(Modifier.height(6.dp))
                    Text(TestiImportaPc.CON_CALMA, style = tenue)
                    Spacer(Modifier.height(6.dp))
                    Text(TestiImportaPc.UNA_ALLA_VOLTA, style = tema.stileTesto(13.sp, FontWeight.Medium, tema.colori.accento))
                }
            }
        }
        if (daControllare.isNotEmpty()) {
            item { IntestazioneSezione("Da controllare", destra = "${daControllare.size}") }
            item { Text(TestiImportaPc.DA_CONTROLLARE, style = tenue, modifier = Modifier.padding(bottom = 6.dp)) }
            items(daControllare, key = { it.chiaveSpotify }) { v ->
                RigaAbbinamentoPc(v, suona, togli) {
                    AzioneTesto("Va bene") { ambito.launch(Dispatchers.IO) { db.abbinamenti().cambiaEsito(v.chiaveSpotify, "CERTO") } }
                }
            }
        }
        if (suSoundCloud.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().clickable { mostraSuSoundCloud = !mostraSuSoundCloud }) {
                    IntestazioneSezione("Trovati su SoundCloud", destra = "${suSoundCloud.size}")
                }
            }
            if (mostraSuSoundCloud) items(suSoundCloud, key = { "s" + it.chiaveSpotify }) { v -> RigaAbbinamentoPc(v, suona, togli) {} }
            else item { Text(TestiImportaPc.SU_SOUNDCLOUD, style = tenue) }
        }
        if (nonTrovati.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().clickable { mostraNonTrovati = !mostraNonTrovati }) {
                    IntestazioneSezione("Non trovati", destra = "${nonTrovati.size}")
                }
            }
            if (!stato.inCorso) item {
                AzioneTesto(TestiImportaPc.ricontrolla(nonTrovati.size)) {
                    errore = null
                    importazione.ricontrolla()
                }
            }
            if (mostraNonTrovati) items(nonTrovati, key = { "n" + it.chiaveSpotify }) { v ->
                Text("${v.titolo} · ${v.artisti.replace(BranoEntita.SEPARATORE_ARTISTI, ", ")}",
                    style = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 4.dp))
            } else item { Text(TestiImportaPc.NON_TROVATI, style = tenue) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Un brano di Spotify e quello abbinato (clic per ascoltarlo); quelli di SoundCloud lo dicono. */
@Composable
private fun RigaAbbinamentoPc(v: IncertoVista, suona: (IncertoVista) -> Unit, togli: (IncertoVista) -> Unit, altre: @Composable () -> Unit) {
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

/** Il riquadro dello stato del lavoro, con la barra mentre cerca: come StatoLavoro del telefono. */
@Composable
private fun StatoLavoroPc(s: StatoImportazionePc) {
    val tema = LocalTema.current
    val testo = TestiImportaPc.stato(s) ?: return
    val frazione = TestiImportaPc.frazione(s)
    Pannello(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(testo, style = tema.stileTesto(14.sp, FontWeight.Medium))
            if (frazione != null) {
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(tema.forme.piccola).background(tema.colori.bordo)) {
                    Box(Modifier.fillMaxWidth(frazione).fillMaxHeight().background(tema.colori.accento))
                }
            }
        }
    }
}
