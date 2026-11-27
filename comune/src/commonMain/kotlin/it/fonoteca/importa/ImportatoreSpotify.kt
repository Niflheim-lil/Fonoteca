package it.fonoteca.importa

/**
 * L'importazione in sottofondo di una playlist o di un album di Spotify da un link, come la vede la ricerca: sul
 * telefono è il lavoro WorkManager di ImportaSpotify, dove non c'è (il PC) ServiziApp.importatoreSpotify è null e il
 * tasto Importa tutta come playlist non compare.
 */
fun interface ImportatoreSpotify {
    /** [tipo] e [id] come nel link di Spotify (playlist o album): diventa una playlist seguita. */
    fun daLink(tipo: String, id: String)
}
