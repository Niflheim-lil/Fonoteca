package it.fonoteca

/** Sul PC una riga su System.err (W/Copia: testo), con la traccia dell'errore se c'è. */
internal actual fun scriviRegistro(livello: LivelloRegistro, etichetta: String, testo: String, errore: Throwable?) {
    val lettera = when (livello) {
        LivelloRegistro.AVVISO -> "W"
        LivelloRegistro.INFORMAZIONE -> "I"
        LivelloRegistro.DEBUG -> "D"
    }
    System.err.println("$lettera/$etichetta: $testo")
    errore?.printStackTrace()
}
