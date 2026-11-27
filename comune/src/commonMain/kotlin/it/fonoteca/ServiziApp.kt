package it.fonoteca

import androidx.compose.runtime.staticCompositionLocalOf
import it.fonoteca.archivio.Scaricamenti
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Libreria
import it.fonoteca.dati.Preferenze
import it.fonoteca.home.MotoreHome
import it.fonoteca.ui.tema.MotoreTemi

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
}

/** Lo fornisce la radice dell'interfaccia: se manca ci si ferma subito invece di tacere. */
val LocalServizi = staticCompositionLocalOf<ServiziApp> { error("ServiziApp non fornito") }
