package it.fonoteca.pc.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.dati.PlaylistRiassunto
import it.fonoteca.dati.brano
import it.fonoteca.home.ContenutoHome
import it.fonoteca.home.brano
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.StatoVuoto
import it.fonoteca.ui.schermate.Copertina
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Una proposta della Coda vuota: si suona con un clic. I [brani] ci sono già (consigliati, ascoltati, raccolte, scaffali
 * di YouTube Music); per una playlist della libreria c'è [playlist] e i brani si leggono al clic.
 */
data class PropostaCoda(val titolo: String, val sotto: String, val copertina: String?, val brani: List<Brano> = emptyList(), val playlist: Long? = null)

/** Quante proposte al massimo, e quante playlist della libreria fra loro. */
private const val PROPOSTE_MASSIME = 6
private const val PLAYLIST_PROPOSTE = 3

private fun quanti(n: Int) = if (n == 1) "1 brano" else "$n brani"

/**
 * Le proposte della Coda vuota (R2), da quello che il programma ha già, senza richieste: i consigliati della Home, gli
 * ascoltati di recente, le raccolte della settimana, le ultime playlist della libreria con dei brani e, con la libreria
 * vuota, gli scaffali di brani di YouTube Music. Al massimo [PROPOSTE_MASSIME].
 */
fun proposteCoda(home: ContenutoHome?, recenti: List<Brano>, playlist: List<PlaylistRiassunto>): List<PropostaCoda> = buildList {
    home?.consigliati?.takeIf { it.isNotEmpty() }?.let { add(PropostaCoda("Consigliati per te", "In base a ciò che ascolti", it.first().copertina, it)) }
    if (recenti.isNotEmpty()) add(PropostaCoda("Ascoltati di recente", quanti(recenti.size), recenti.first().copertina, recenti))
    home?.raccolte.orEmpty().filter { it.brani.isNotEmpty() }.forEach { add(PropostaCoda(it.titolo, "Raccolta della settimana", it.brani.first().copertina, it.brani)) }
    playlist.filter { it.brani > 0 }.take(PLAYLIST_PROPOSTE).forEach { add(PropostaCoda(it.nome, "Playlist · ${quanti(it.brani)}", it.copertina, playlist = it.id)) }
    home?.scaffali.orEmpty().filter { it.brani.isNotEmpty() }.forEach { add(PropostaCoda(it.titolo, "Da YouTube Music", it.brani.first().copertina, it.brani)) }
}.take(PROPOSTE_MASSIME)

/**
 * La linguetta Coda senza brano (R2): sotto il solito "Coda vuota", qualcosa da ascoltare subito ([proposteCoda]).
 * Senza proposte resta il solo stato vuoto di prima.
 */
@Composable
internal fun CodaVuotaPc() {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val r = LocalRiproduzione.current
    val ambito = rememberCoroutineScope()
    val home by app.home.contenuto.collectAsState()
    val recenti by app.db.ascolti().recenti(20).collectAsState(initial = emptyList())
    val playlist by app.db.playlistViste().tutte().collectAsState(initial = emptyList())
    val proposte = remember(home, recenti, playlist) { proposteCoda(home, recenti.map { it.brano() }, playlist) }
    LazyColumn(Modifier.fillMaxSize()) {
        item { StatoVuoto(Linguetta.CODA.titoloVuoto, Linguetta.CODA.spiegazioneVuota, icona = Linguetta.CODA.icona) }
        if (proposte.isNotEmpty()) item {
            Text("DA ASCOLTARE ADESSO", style = tema.stileEtichetta(10.sp, tema.colori.accento), modifier = Modifier.padding(start = 16.dp, bottom = 4.dp))
        }
        // Senza chiave: due scaffali di YouTube Music possono avere lo stesso titolo.
        items(proposte) { p ->
            Row(
                Modifier.fillMaxWidth().height(60.dp).clickable(onClickLabel = "Riproduci ${p.titolo}") {
                    val id = p.playlist
                    if (id == null) r?.suona(p.brani, 0)
                    else ambito.launch {
                        val brani = app.db.playlistViste().brani(id).first().map { it.brano() }
                        if (brani.isNotEmpty()) r?.suona(brani, 0)
                    }
                }.pointerHoverIcon(PointerIcon.Hand).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
            ) {
                Copertina(p.copertina, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.titolo, style = tema.stileTesto(14.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.sotto, style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icone.play, null, Modifier.size(18.dp), tint = tema.colori.accento)
            }
        }
    }
}
