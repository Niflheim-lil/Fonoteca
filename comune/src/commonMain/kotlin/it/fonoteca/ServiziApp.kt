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
import it.fonoteca.playlist.FonteBraniPlaylist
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

    /** Le sorgenti della ricerca e dei consigli nella pagina di una playlist propria: le vere, finte nelle prove e nelle foto. */
    val braniPerPlaylist: FonteBraniPlaylist

    /** La cartella dei file dell'app (sul telefono filesDir): dentro, per esempio, i testi salvati in `testi`. */
    val cartellaDati: File

    /** La versione installata, per le Informazioni: il modulo comune non ha una versione sua (sul telefono quella dell'APK). */
    val versione: String
}

/** Lo fornisce la radice dell'interfaccia: se manca ci si ferma subito invece di tacere. */
val LocalServizi = staticCompositionLocalOf<ServiziApp> { error("ServiziApp non fornito") }
