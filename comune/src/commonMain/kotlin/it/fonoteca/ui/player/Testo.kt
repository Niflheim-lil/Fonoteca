package it.fonoteca.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.player.StatoPlayer
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Lrclib
import it.fonoteca.sorgenti.Testo
import it.fonoteca.ui.GestoIndietro
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.Testata
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Testi salvati sul telefono: un file per brano, così funzionano anche offline (compito 14). Stanno in `testi` dentro
 * la cartella dei dati dell'app (sul telefono filesDir), con gli stessi nomi di sempre: i testi già salvati restano.
 */
object CacheTesti {
    private fun file(cartellaDati: File, b: Brano, est: String) = File(File(cartellaDati, "testi").apply { mkdirs() }, "${b.fonte.name}_${b.id.hashCode()}.$est")

    suspend fun testo(cartellaDati: File, b: Brano): Testo? = withContext(Dispatchers.IO) {
        val lrc = file(cartellaDati, b, "lrc"); val txt = file(cartellaDati, b, "txt"); val nessuno = file(cartellaDati, b, "nessuno")
        when {
            lrc.exists() -> return@withContext Testo(Lrclib.leggiLrc(lrc.readText()), txt.takeIf { it.exists() }?.readText())
            txt.exists() -> return@withContext Testo(emptyList(), txt.readText())
            // Un "non trovato" recente evita di richiedere lo stesso testo di continuo (si riprova dopo 7 giorni).
            nessuno.exists() && System.currentTimeMillis() - nessuno.lastModified() < 7L * 86_400_000 -> return@withContext null
        }
        val artista = b.artisti.firstOrNull() ?: return@withContext null
        val t = runCatching { Lrclib.cerca(b.titolo, artista, b.album, b.durataSecondi) }.getOrElse { return@withContext null }
        if (t == null) { nessuno.writeText(""); return@withContext null }
        t.semplice?.let { txt.writeText(it) }
        if (t.sincronizzato) lrc.writeText(t.righe.joinToString("\n") { "[%02d:%02d.%02d] %s".format(it.inizioMs / 60000, it.inizioMs / 1000 % 60, it.inizioMs % 1000 / 10, it.testo) })
        t
    }
}

/** Il testo del brano in ascolto. `indietroAttivo` false lascia il gesto indietro a chi sta sopra (sul PC i pannelli). */
@Composable
fun SchermataTesto(chiudi: () -> Unit, indietroAttivo: Boolean = true) {
    val tema = LocalTema.current
    val cartellaDati = LocalServizi.current.cartellaDati
    val r = LocalRiproduzione.current
    val s by (r?.stato ?: remember { MutableStateFlow(StatoPlayer()) }).collectAsState()
    GestoIndietro(indietroAttivo, chiudi)
    val b = s.brano
    val testo by produceState<Result<Testo?>?>(null, b?.id) { value = b?.let { runCatching { CacheTesti.testo(cartellaDati, it) } } ?: Result.success(null) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Testata("Testo", "P500", apriAspetto = null, sinistra = { TastoIcona(Icone.giu, "Torna al player", alTocco = chiudi) })
        Text(listOfNotNull(b?.titolo, b?.artisti?.joinToString(", ")).joinToString(" · "), maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp))
        val t = testo?.getOrNull()
        when {
            b == null -> StatoVuoto("Niente in ascolto", "Fai partire un brano per vederne il testo.", icona = Icone.testo)
            testo == null -> Text("Cerco il testo…", style = tema.stileTesto(15.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(20.dp))
            t == null -> StatoVuoto("Testo non trovato", "Per questo brano non c'è un testo nell'archivio di lrclib.", icona = Icone.testo)
            t.sincronizzato -> TestoSincronizzato(t, s.posizioneMs) { r?.vaiA(it) }
            else -> Text(t.semplice.orEmpty(), style = tema.stileTesto(18.sp, FontWeight.Medium),
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp))
        }
    }
}

@Composable
private fun TestoSincronizzato(t: Testo, posizioneMs: Long, vai: (Long) -> Unit) {
    val tema = LocalTema.current
    val corrente = Lrclib.rigaCorrente(t.righe, posizioneMs + 300)
    val lista = rememberLazyListState()
    // La riga cantata resta nel terzo alto dell'area del testo.
    LaunchedEffect(corrente) {
        if (corrente >= 0) lista.animateScrollToItem(corrente, -(lista.layoutInfo.viewportSize.height / 3))
    }
    // Il testo sfuma in alto e in basso: le righe non passano più "sotto" il titolo (bug visto il 26/11).
    LazyColumn(
        Modifier.fillMaxSize().clipToBounds()
            .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to androidx.compose.ui.graphics.Color.Transparent, 0.08f to androidx.compose.ui.graphics.Color.Black,
                    0.9f to androidx.compose.ui.graphics.Color.Black, 1f to androidx.compose.ui.graphics.Color.Transparent,
                ), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
            },
        state = lista, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 32.dp),
    ) {
        itemsIndexed(t.righe) { i, riga ->
            val evidenza by animateFloatAsState(if (i == corrente) 1f else if (i < corrente) 0.45f else 0.6f, label = "riga")
            Text(riga.testo.ifBlank { "♪" },
                style = tema.stileTesto(if (i == corrente) 24.sp else 21.sp, FontWeight.SemiBold, if (i == corrente) tema.colori.accento else tema.colori.testo),
                modifier = Modifier.fillMaxWidth().alpha(evidenza).clickable { vai(riga.inizioMs) }.padding(vertical = 8.dp))
        }
    }
}
