package it.fonoteca.pc

import java.io.File
import kotlin.system.exitProcess

/**
 * Strumento da riga di comando per la prova di fumo (Python su Windows non ha i socket Unix): manda un comando al
 * socket dell'istanza principale e stampa la risposta. Uso: `java -cp pc.jar it.fonoteca.pc.ComandoSocketKt <cartella
 * dei dati> <comando...>`. Esce con 0 se arriva una risposta che non comincia con ERRORE, con 1 altrimenti.
 */
fun main(args: Array<String>) {
    if (args.size < 2) {
        System.err.println("Uso: ComandoSocketKt <cartella dei dati> <comando...>")
        exitProcess(2)
    }
    val risposta = IstanzaSingola.invia(File(args[0]), args.drop(1).joinToString(" "), attesaMs = 5_000)
    println(risposta ?: "ERRORE nessuna risposta dal socket")
    exitProcess(if (risposta != null && !risposta.startsWith("ERRORE")) 0 else 1)
}
