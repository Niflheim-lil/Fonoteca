package it.fonoteca

import android.util.Log

/** Come le chiamate a Log di prima del modulo comune: Log.w(etichetta, testo) senza errore, con l'errore la traccia. */
internal actual fun scriviRegistro(livello: LivelloRegistro, etichetta: String, testo: String, errore: Throwable?) {
    when (livello) {
        LivelloRegistro.AVVISO -> if (errore == null) Log.w(etichetta, testo) else Log.w(etichetta, testo, errore)
        LivelloRegistro.INFORMAZIONE -> Log.i(etichetta, testo)
        LivelloRegistro.DEBUG -> Log.d(etichetta, testo)
    }
}
