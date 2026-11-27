package it.fonoteca

import androidx.compose.runtime.staticCompositionLocalOf
import it.fonoteca.account.ServizioAccount
import it.fonoteca.account.ServizioSoundCloud
import it.fonoteca.archivio.Scaricamenti
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Libreria
import it.fonoteca.dati.Preferenze
import it.fonoteca.home.MotoreHome
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.importa.ImportatoreSpotify
import it.fonoteca.ui.tema.MotoreTemi
import java.io.File

/**
 * I servizi dell'app come li vedono le schermate comuni, senza Context: sul telefono li dà FonotecaApp. Nessun membro
 * ha un valore predefinito, così ogni piattaforma deve dichiararli tutti e nessuna funzione sparisce in silenzio.
 */
interface ServiziApp {
    val db: FonotecaDb
    val preferenze: Preferenze
    val temi: MotoreTemi
    val libreria: Libreria
    val home: MotoreHome

    /** null dove gli scaricamenti non ci sono (il PC): Scarica, l'avanzamento e Togli dall'archivio non compaiono. */
    val scaricamenti: Scaricamenti?
    val account: ServizioAccount
    val soundCloud: ServizioSoundCloud
    val rete: OsservatoreRete

    /** null dove l'importazione da un link di Spotify non c'è: nella ricerca il tasto Importa tutta come playlist non compare. */
    val importatoreSpotify: ImportatoreSpotify?

    /** La cartella dei file dell'app (sul telefono filesDir): dentro, per esempio, i testi salvati in `testi`. */
    val cartellaDati: File

    /** false dove manca la pagina di accesso a YouTube Music (il browser interno del telefono): Collega e Ricollega non compaiono. */
    val accessoYtmDisponibile: Boolean

    /** false dove manca l'importazione da Spotify del telefono: il tasto Importa da Spotify non compare. */
    val importaSpotifyDisponibile: Boolean
}

/** Lo fornisce la radice dell'interfaccia: se manca ci si ferma subito invece di tacere. */
val LocalServizi = staticCompositionLocalOf<ServiziApp> { error("ServiziApp non fornito") }
