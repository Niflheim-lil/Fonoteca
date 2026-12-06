package it.fonoteca.pc.scatti

import coil3.SingletonImageLoader
import it.fonoteca.pc.CopiaPc
import it.fonoteca.pc.ui.AvvisiFinestra
import it.fonoteca.pc.ui.CopiaFinestra
import it.fonoteca.pc.ui.RadicePc
import it.fonoteca.player.audio.TimerSpegnimento
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.tema.IdTema
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

/**
 * Le misure della finestra (dp) del piano, una per layout e due per le icone (senza e con il pannello accanto):
 * striscia, colonna, icone, icone con pannello apribile, barra laterale, schermo largo a 1600 e a 1920. In più una
 * finestra bassa (sotto i 520 dp della vista In ascolto, sopra la striscia).
 */
private val MISURE = listOf(400 to 300, 560 to 800, 760 to 700, 1000 to 750, 1000 to 460, 1280 to 800, 1600 to 900, 1920 to 1080)

/** Lo zoom di Windows al 100, 125 e 150 %. */
private val DENSITA = listOf(1f, 1.25f, 1.5f)

/**
 * Foto della finestra senza schermo (`gradlew :pc:scatti -Pfoto=<cartella>`): per ogni tema, misura, densità e
 * schermata un PNG in `<cartella>\<Tema>\<L>x<A>@<densità> <schermata>.png`, con servizi su dati di prova, copertine
 * fisse, "Riduci animazioni" acceso e nessuna rete; il lettore è quello vero sopra un Motore che non suona.
 * Argomenti dopo la cartella: temi=, misure=, densita=, schermate= (valori separati da virgole) per farne solo una parte.
 */
@OptIn(coil3.annotation.DelicateCoilApi::class)
fun main(args: Array<String>) {
    ReteBloccata.installa()
    val uscita = File(requireNotNull(args.firstOrNull()) { "Manca la cartella delle foto" })
    val filtri = args.drop(1).associate { a -> a.substringBefore('=') to a.substringAfter('=').split(',').map { it.trim() }.filter { it.isNotEmpty() } }
    val temi = IdTema.entries.filter { t -> filtri["temi"]?.any { it.equals(t.nome, true) || it.equals(t.name, true) } ?: true }
    val misure = MISURE.filter { (l, a) -> filtri["misure"]?.contains("${l}x$a") ?: true }
    val densita = DENSITA.filter { d -> filtri["densita"]?.any { it.toFloat() == d } ?: true }
    val schermate = SchermataScatto.entries.filter { s -> filtri["schermate"]?.any { it.equals(s.nome, true) || it.equals(s.name, true) } ?: true }
    require(temi.isNotEmpty() && misure.isNotEmpty() && densita.isNotEmpty() && schermate.isNotEmpty()) { "I filtri non lasciano nessuna foto: $filtri" }

    SingletonImageLoader.setUnsafe(copertineFinte())
    val cartella = Files.createTempDirectory("brotify-scatti").toFile()
    val servizi = serviziDiProva(cartella)
    val avvisi = AvvisiFinestra()
    // La copia di sicurezza senza la finestra di scelta: le foto salvano in un file nella cartella temporanea.
    val copia = CopiaFinestra(CopiaPc(servizi), avvisi)
    val inizio = System.nanoTime()
    var fatte = 0
    try {
        for (tema in temi) {
            runBlocking { servizi.preparaTema(tema) }
            for ((l, a) in misure) for (d in densita) for (s in schermate) {
                val file = File(uscita, "${tema.nome}/${l}x$a@${testoDensita(d)} ${s.nome}.png")
                val contenuto = s.contenuto(avvisi)
                servizi.soundCloudDiProva(s.soundCloudCollegato)
                SuonoDiScena(cartella, s.conBrano).use { suono ->
                    val finestra = s.finestraPc()
                    val tasti = s.tasti()
                    ScenaSenzaSchermo(l, a, d) { RadicePc(servizi, avvisi, copia, suono.finestra, finestra = finestra, tasti = tasti, contenuto = contenuto) }.use { scena ->
                        s.prepara(scena, copia, cartella)
                        scena.fotogrammaAssestato().use { it.salvaPng(file) }
                    }
                }
                // L'avviso della copia non deve finire nella foto dopo.
                suSwing { avvisi.attuale?.let(avvisi::chiudi) }
                // Il timer è di tutto il programma: la foto dopo non deve trovarlo acceso.
                TimerSpegnimento.annulla()
                fatte++
            }
            println("${tema.nome}: fatto (${fatte} foto, ${(System.nanoTime() - inizio) / 1_000_000_000} s)")
        }
    } finally {
        servizi.close()
        cartella.deleteRecursively()
    }
    // Il blocco della rete annota ogni tentativo: le foto non devono averne fatti.
    val tentativi = ReteBloccata.tentativi.toList()
    println("Foto in ${uscita.absolutePath}: $fatte. Richieste tentate: ${tentativi.size}, passate dal Vigile: ${Rete.vigile.passate}.")
    tentativi.distinct().forEach { println("  tentata: $it") }
    exitProcess(if (tentativi.isEmpty()) 0 else 1)
}

private fun testoDensita(d: Float) = if (d == d.toInt().toFloat()) d.toInt().toString() else d.toString()
