package it.fonoteca.pc.scatti

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.fonoteca.pc.ui.AvvisiFinestra
import it.fonoteca.pc.ui.GuscioProvvisorio
import it.fonoteca.pc.ui.NavigazionePc
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Artista
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Elemento
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.PaginaAlbum
import it.fonoteca.sorgenti.PlaylistTrovata
import it.fonoteca.sorgenti.Rilevanza
import it.fonoteca.sorgenti.RisultatiRicerca
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.pagine.PaginaAlbumVista
import it.fonoteca.ui.pagine.PaginaDestinazione
import it.fonoteca.ui.schermate.CercaViewModel
import it.fonoteca.ui.schermate.StatoCerca
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.TastoIcona
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Le schermate fotografate: ognuna prepara la sua navigazione e, se serve, i dati finti prima della prima
 * composizione. [nome] finisce nel nome del file.
 */
enum class SchermataScatto(val nome: String) {
    HOME("home"), CERCA("cerca"), CERCA_RISULTATI("cerca risultati"), LIBRERIA("libreria"), ALBUM("album"), IMPOSTAZIONI("impostazioni");

    /** Il contenuto della radice per questa schermata: il guscio della finestra con la sua navigazione. */
    fun contenuto(avvisi: AvvisiFinestra): @Composable () -> Unit {
        val nav = when (this) {
            HOME -> NavigazionePc(Scheda.HOME)
            CERCA, CERCA_RISULTATI -> NavigazionePc(Scheda.CERCA)
            LIBRERIA -> NavigazionePc(Scheda.LIBRERIA)
            ALBUM -> NavigazionePc(Scheda.HOME).apply { navigazione.apri(ALBUM_FINTO) }
            IMPOSTAZIONI -> NavigazionePc(Scheda.HOME).apply { apriImpostazioni() }
        }
        return { GuscioProvvisorio(nav, avvisi, pagina = { d -> if (d == ALBUM_FINTO) PaginaAlbumFinta() else PaginaDestinazione(d) }) }
    }

    /** Prima della composizione: per i risultati della ricerca, il ViewModel di Cerca con una ricerca già fatta. */
    fun prepara(scena: ScenaSenzaSchermo) {
        if (this == CERCA_RISULTATI) statoDi(cercaViewModel(scena.proprietari)).value = RICERCA_FINTA
    }
}

/**
 * Lo stesso ViewModel che SchermataCerca prende con viewModel { CercaViewModel() } (stessa chiave predefinita), creato
 * prima così le prove e le foto possono metterci dentro una ricerca.
 */
fun cercaViewModel(proprietari: ProprietariFinti): CercaViewModel =
    ViewModelProvider.create(proprietari.viewModelStore, viewModelFactory { initializer { CercaViewModel() } })[CercaViewModel::class]

/**
 * Lo stato della ricerca, che CercaViewModel tiene privato: solo per le foto e le prove, che non vanno in rete e non
 * possono fare una ricerca vera. Se il campo cambia nome, lo strumento si ferma con un errore chiaro.
 */
@Suppress("UNCHECKED_CAST")
fun statoDi(vm: CercaViewModel): MutableStateFlow<StatoCerca> =
    CercaViewModel::class.java.getDeclaredField("_stato").apply { isAccessible = true }.get(vm) as MutableStateFlow<StatoCerca>

private fun branoFinto(n: Int, titolo: String, artista: String, album: String) = Brano(
    Fonte.YOUTUBE_MUSIC, "finto$n", titolo, listOf(artista), album, 180 + n * 7, "finto://copertina/$n",
    idArtisti = listOf("UCfinto1"), albumId = "MPREbfinto1",
)

private val ALBUM = Album("MPREbfinto1", "Onde corte", "I Segnali Lontani", "2024", "finto://copertina/album", "Album", "UCfinto1")
private val BRANI_ALBUM = listOf("Accensione", "Onde corte", "Frequenza notturna", "Cromo e ruggine", "Statico", "Ultima trasmissione", "Rumore bianco", "Ritorno")
    .mapIndexed { i, t -> branoFinto(i + 1, t, "I Segnali Lontani", "Onde corte") }

val ALBUM_FINTO = Destinazione.DiAlbum(ALBUM.id, ALBUM)

/** La pagina di un album come PaginaDestinazione la mostra dopo averla caricata, con dati finti e senza rete. */
@Composable
private fun PaginaAlbumFinta() {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TastoIcona(Icone.indietro, "Indietro", alTocco = LocalNavigazione.current.indietro)
        }
        PaginaAlbumVista(PaginaAlbum(ALBUM, BRANI_ALBUM, "8 brani · 31 min"))
    }
}

/** Una ricerca già fatta: un artista in cima, i suoi brani, album e una playlist. */
val RICERCA_FINTA: StatoCerca = run {
    val testo = "segnali lontani"
    val artista = Artista("UCfinto1", "I Segnali Lontani", "finto://copertina/artista", "1,2 Mln ascoltatori")
    val album = listOf(ALBUM, Album("MPREbfinto2", "Lontano dal centro", "I Segnali Lontani", "2021", "finto://copertina/album2", "EP", "UCfinto1"))
    val playlist = PlaylistTrovata("VLfinto1", "Segnali per la notte", "Brotify", "finto://copertina/playlist", "12 brani")
    val r = RisultatiRicerca(
        brani = BRANI_ALBUM.take(5), album = album, artisti = listOf(artista), playlist = listOf(playlist),
        principaleYtm = Elemento.DiArtista(artista), correlatiPrincipale = BRANI_ALBUM.take(4),
        misti = listOf(Elemento.DiArtista(artista)) + BRANI_ALBUM.take(5).map { Elemento.DiBrano(it) } + album.map { Elemento.DiAlbum(it) } + Elemento.DiPlaylist(playlist),
    )
    StatoCerca(testo = testo, risultati = r, generale = Rilevanza.generale(r, testo))
}
