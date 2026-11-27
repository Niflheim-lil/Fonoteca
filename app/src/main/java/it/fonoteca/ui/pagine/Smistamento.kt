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
import it.fonoteca.sorgenti.YouTubeMusic
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Lo smistamento delle pagine resta nel telefono finché tutte le destinazioni non sono comuni (fetta F12 del piano):
// Impostazioni, Aspetto, Audio, Importa e Accesso sono ancora qui. Le pagine di album, artista e playlist, la raccolta,
// la playlist propria e l'album scaricato sono comuni.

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
        Destinazione.Impostazioni -> { it.fonoteca.ui.impostazioni.SchermataImpostazioni(); return }
        Destinazione.Audio -> { it.fonoteca.ui.player.SchermataAudio(chiudi = nav.indietro, daImpostazioni = true); return }
        Destinazione.Aspetto -> {
            val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as it.fonoteca.FonotecaApp
            val imp by app.temi.impostazioni.collectAsState()
            val idTema by app.temi.tema.collectAsState()
            it.fonoteca.ui.schermate.SchermataAspetto(imp, idTema, app.temi::aggiorna, nav.indietro)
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
            is Destinazione.DiPlaylist -> Caricamento(d.id, { ytm.braniPlaylist(d.id) }) { PaginaPlaylistVista(d.titolo, it) }
            is Destinazione.DiPlaylistLocale -> it.fonoteca.ui.libreria.PaginaPlaylistLocale(d.id)
            is Destinazione.DiAlbumScaricato -> it.fonoteca.ui.libreria.PaginaAlbumScaricato(d.titolo, d.artista)
            is Destinazione.DiRaccolta -> it.fonoteca.ui.home.PaginaRaccolta(d.titolo, d.sottotitolo, d.brani)
            Destinazione.ImportaSpotify -> it.fonoteca.ui.importa.SchermataImporta()
            Destinazione.AccessoYtm -> it.fonoteca.ui.account.SchermataAccesso()
            Destinazione.Impostazioni, Destinazione.Aspetto, Destinazione.Audio -> {}
        }
    }
}
