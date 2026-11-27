package it.fonoteca.aggiornamenti

/** Errori di rete ripetuti (ricerca, riproduzione): se c'è un aggiornamento, l'avviso dice che probabilmente risolve (compito 26). */
object Diagnostica {
    @Volatile var erroriRecenti = 0
    fun errore() { erroriRecenti++ }
    fun tuttoBene() { erroriRecenti = 0 }
}
