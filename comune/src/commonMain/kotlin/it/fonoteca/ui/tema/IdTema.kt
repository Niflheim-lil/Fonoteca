package it.fonoteca.ui.tema

/**
 * I quattro temi dell'app. I nomi delle costanti sono salvati nelle impostazioni e l'ordine decide le rotazioni (a giorno,
 * ad apertura, a brano): non cambiarli.
 */
enum class IdTema(val nome: String, val descrizione: String) {
    CROMO("Cromo", "Un lettore di CD del Duemila in metallo fresato"),
    SEGNALE("Segnale", "Un monitor a tubo che trasmette la tua musica"),
    FREQUENZA("Frequenza", "La musica come una frequenza che si sintonizza"),
    AURORA("Aurora", "Un'aurora boreale che danza sulla notte polare"),
}
