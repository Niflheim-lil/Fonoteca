package it.fonoteca

/**
 * Nome e sigla che si vedono nell'app. Dal 26/11/2026 l'app si chiama Brotify (prima Fonoteca) e il numero di
 * catalogo dei brani archiviati si scrive BTY 0001 (prima FNT 0001; nel codice e nel database il numero resta `fnt`).
 * Il nome interno `it.fonoteca` NON cambia: con un altro nome interno Android la vedrebbe come un'app diversa,
 * senza aggiornamenti e senza i dati di chi la usa già.
 */
object Marchio {
    const val NOME = "Brotify"
    /** Sigla del numero di catalogo: BTY 0001. */
    const val SIGLA = "BTY"
    fun numero(n: Int) = "$SIGLA %04d".format(n)
}
