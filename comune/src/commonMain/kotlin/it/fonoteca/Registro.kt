package it.fonoteca

/**
 * Il registro dei messaggi per capire i problemi, dal codice comune. Su Android scrive con android.util.Log e le
 * stesse etichette di prima (Copia, Libreria...), così `adb logcat -s <etichetta>` continua a funzionare; sul PC
 * scrive su System.err. Una funzione expect e non un expect object, che in Kotlin è ancora Beta.
 */
object Registro {
    fun w(etichetta: String, testo: String, errore: Throwable? = null) = scriviRegistro(LivelloRegistro.AVVISO, etichetta, testo, errore)
    fun i(etichetta: String, testo: String) = scriviRegistro(LivelloRegistro.INFORMAZIONE, etichetta, testo, null)
    fun d(etichetta: String, testo: String) = scriviRegistro(LivelloRegistro.DEBUG, etichetta, testo, null)
}

internal enum class LivelloRegistro { AVVISO, INFORMAZIONE, DEBUG }

internal expect fun scriviRegistro(livello: LivelloRegistro, etichetta: String, testo: String, errore: Throwable?)
