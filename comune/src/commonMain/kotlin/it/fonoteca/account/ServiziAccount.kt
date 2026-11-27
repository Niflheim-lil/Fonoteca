package it.fonoteca.account

import kotlinx.coroutines.flow.StateFlow

data class StatoAccount(val collegato: Boolean = false, val nome: String? = null, val daRicollegare: Boolean = false)

/** Lo stato del collegamento a SoundCloud, per le Impostazioni e la Libreria. */
data class StatoSoundCloud(
    val nome: String? = null,
    val link: String? = null,
    val miPiace: Int = 0,
    val playlist: Int = 0,
    val inCorso: String? = null,
    val errore: String? = null,
) { val collegato get() = link != null }

/**
 * L'account di YouTube Music come lo vedono le schermate comuni: chi è collegato, il diario dell'ultimo accesso e
 * l'uscita. Il collegamento passa dalla pagina di accesso della piattaforma (sul telefono il browser interno).
 */
interface ServizioAccount {
    val stato: StateFlow<StatoAccount>
    val diario: StateFlow<String?>
    fun esci()
}

/** SoundCloud collegato dal profilo pubblico: stato, collegamento con il nome o il link, nuova lettura, scollegamento. */
interface ServizioSoundCloud {
    val stato: StateFlow<StatoSoundCloud>
    fun collega(testo: String)
    fun aggiorna()
    fun scollega()
}
