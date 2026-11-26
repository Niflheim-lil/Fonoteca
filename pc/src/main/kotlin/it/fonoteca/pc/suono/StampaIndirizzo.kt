package it.fonoteca.pc.suono

import it.fonoteca.sorgenti.Flussi
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.YouTubeMusic
import java.io.File

/** Solo per le diagnosi: scrive in un file l'indirizzo audio di un brano (scade in poche ore). */
fun main(args: Array<String>) {
    Rete.inizializza()
    val testo = args.getOrElse(0) { "Ho paura di uscire" }
    val (b, f) = if (testo.startsWith("sc:")) {
        val b = it.fonoteca.sorgenti.SoundCloud().cercaBrani(testo.removePrefix("sc:"), 10).first { (it.durataSecondi ?: 0) in 100..400 }
        b to Flussi.soundcloud(b.id, preferisciHls = true)
    } else YouTubeMusic(conAccount = false).cercaBrani(testo).first().let { it to Flussi.youtube(it.id) }
    File(args.getOrElse(1) { "indirizzo.txt" }).writeText(f.url)
    println("${b.titolo}: ${f.formato}")
    System.exit(0)
}
