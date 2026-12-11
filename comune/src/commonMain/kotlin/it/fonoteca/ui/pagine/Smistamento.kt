package it.fonoteca.ui.pagine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.sorgenti.YouTubeMusic
import it.fonoteca.ui.LocalPartiPiattaforma
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Lo smistamento delle pagine aperte sopra le schede. Le pagine di una sola piattaforma (sul telefono Importa da
// Spotify e l'accesso a YouTube Music) arrivano dalle parti di piattaforma, sotto la stessa riga Indietro delle altre.

/** Carica in sottofondo, con stato di attesa ed errore (con Riprova). */
@Composable
private fun <T> Caricamento(chiave: Any, carica: suspend () -> T, contenuto: @Composable (T) -> Unit) {
    val tema = LocalTema.current
    var tentativo by remember { mutableIntStateOf(0) }
    val esito by produceState<Result<T>?>(null, chiave, tentativo) { value = runCatching { withContext(Dispatchers.IO) { carica() } } }
    when {
        esito == null -> Text("Carico…", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(20.dp))
        esito!!.isFailure -> Column(Modifier.padding(20.dp)) {
            Text("Non riesco a caricare la pagina. Controlla la connessione.", style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
            Text("Riprova", style = tema.stileTesto(15.sp, FontWeight.SemiBold, tema.colori.accento),
                modifier = Modifier.clickable { tentativo++ }.padding(vertical = 12.dp))
        }
        else -> contenuto(esito!!.getOrThrow())
    }
}

@Composable
fun PaginaDestinazione(d: Destinazione) {
    // Impostazioni, Aspetto e Audio hanno già la loro intestazione con "indietro".
    val nav = LocalNavigazione.current
    when (d) {
        // Il PC disegna le Impostazioni da CorpoGuscio (GuscioPc.kt), con la richiesta di SoundCloud: cambiandole qui,
        // guardare anche là.
        Destinazione.Impostazioni -> { it.fonoteca.ui.impostazioni.SchermataImpostazioni(); return }
        Destinazione.Audio -> { it.fonoteca.ui.player.SchermataAudio(chiudi = nav.indietro, daImpostazioni = true); return }
        Destinazione.Aspetto -> {
            val temi = LocalServizi.current.temi
            val imp by temi.impostazioni.collectAsState()
            val idTema by temi.tema.collectAsState()
            it.fonoteca.ui.schermate.SchermataAspetto(imp, idTema, temi::aggiorna, nav.indietro)
            return
        }
        else -> {}
    }
    val ytm = remember { YouTubeMusic() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TastoIcona(Icone.indietro, "Indietro", alTocco = LocalNavigazione.current.indietro)
        }
        when (d) {
            is Destinazione.DiAlbum -> Caricamento(d.id, { ytm.paginaAlbum(d.id) }) { PaginaAlbumVista(it) }
            is Destinazione.DiArtista -> Caricamento(d.id, { ytm.paginaArtista(d.id) }) { PaginaArtistaVista(it) }
            is Destinazione.DiPlaylist -> Caricamento(d.id, { ytm.braniPlaylist(d.id) }) { PaginaPlaylistEsterna(d, it) }
            is Destinazione.DiPlaylistLocale -> it.fonoteca.ui.libreria.PaginaPlaylistLocale(d.id)
            is Destinazione.DiAlbumScaricato -> it.fonoteca.ui.libreria.PaginaAlbumScaricato(d.titolo, d.artista)
            is Destinazione.DiRaccolta -> it.fonoteca.ui.home.PaginaRaccolta(d.titolo, d.sottotitolo, d.brani)
            Destinazione.Preferiti -> it.fonoteca.ui.libreria.PaginaPreferiti()
            Destinazione.ImportaSpotify -> LocalPartiPiattaforma.current.importaSpotify?.invoke()
            Destinazione.AccessoYtm -> LocalPartiPiattaforma.current.accessoYtm?.invoke()
            Destinazione.Impostazioni, Destinazione.Aspetto, Destinazione.Audio -> {}
        }
    }
}
