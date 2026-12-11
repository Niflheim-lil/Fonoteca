package it.fonoteca.pc.scatti

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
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
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.TimeZone
import kotlin.system.exitProcess

/**
 * Le misure della finestra (dp) del piano, una per layout e due per le icone (senza e con il pannello accanto):
 * striscia, colonna, icone, icone con pannello apribile, barra laterale, schermo largo a 1600 e a 1920. In più una
 * finestra bassa (sotto i 520 dp della vista In ascolto, sopra la striscia).
 */
private val MISURE = listOf(400 to 300, 560 to 800, 760 to 700, 1000 to 750, 1000 to 460, 1280 to 800, 1600 to 900, 1920 to 1080)
    .map { (l, a) -> MisuraScatto(l, a) }

/**
 * Una foto con il contenuto largo [l] x [a] dp; [finestra], se c'è, è la misura esterna della finestra di Windows intorno
 * (pannello accanto e tabella si decidono su quella, come nel programma vero). [nome] finisce nel nome del file.
 */
private data class MisuraScatto(val l: Int, val a: Int, val finestra: DpSize? = null) {
    val nome: String get() = finestra?.let { "finestra ${it.width.value.toInt()}x${it.height.value.toInt()}" } ?: "${l}x$a"
}

/** I bordi della finestra di Windows 11 al 100 % (dp): da 880 x 800 esterni il contenuto è 866 x 761. */
private const val BORDI_LARGHEZZA = 14
private const val BORDI_ALTEZZA = 39

/**
 * Una misura del filtro: "LxA" è il contenuto, anche fuori da [MISURE]; "FLxA" è una finestra di Windows di quella misura
 * esterna, con il contenuto più piccolo dei bordi (W15b: le foto vicino alla soglia del pannello e della tabella).
 */
private fun misuraDaFiltro(testo: String): MisuraScatto {
    val finestra = testo.startsWith("F", ignoreCase = true)
    val (l, a) = testo.drop(if (finestra) 1 else 0).split('x').map { it.trim().toInt() }
    return if (finestra) MisuraScatto(l - BORDI_LARGHEZZA, a - BORDI_ALTEZZA, DpSize(l.dp, a.dp)) else MisuraScatto(l, a)
}

/** L'ora del giorno delle foto: il saluto della Home è sempre "Buongiorno". */
private const val ORA_DELLE_FOTO = 10

/**
 * Il saluto della Home dipende dall'ora (Buongiorno, Buon pomeriggio, Buonasera): perché le foto non cambino fra mattina e
 * pomeriggio, lo strumento sposta il proprio fuso in modo che qui siano le [ORA_DELLE_FOTO] (i minuti restano quelli veri).
 * Solo nello strumento, il programma non ne sa niente; le ore fisse delle scene della fase 5 sono scritte nello stesso
 * fuso e si leggono uguali.
 */
private fun oraFissaDelleFoto() {
    val oraUtc = ZonedDateTime.now(ZoneOffset.UTC).hour
    val scarto = Math.floorMod(ORA_DELLE_FOTO - oraUtc, 24).let { if (it > 12) it - 24 else it }
    TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.ofHours(scarto)))
}

/** Lo zoom di Windows al 100, 125 e 150 %. */
private val DENSITA = listOf(1f, 1.25f, 1.5f)

/**
 * Foto della finestra senza schermo (`gradlew :pc:scatti -Pfoto=<cartella>`): per ogni tema, misura, densità e
 * schermata un PNG in `<cartella>\<Tema>\<L>x<A>@<densità> <schermata>.png`, con servizi su dati di prova, copertine
 * fisse, "Riduci animazioni" acceso e nessuna rete; il lettore è quello vero sopra un Motore che non suona.
 * Argomenti dopo la cartella: temi=, misure=, densita=, schermate= (valori separati da virgole) per farne solo una parte;
 * misure= vale anche per misure fuori elenco e, con "F" davanti (F880x800), per una finestra di Windows di quella misura.
 */
@OptIn(coil3.annotation.DelicateCoilApi::class)
fun main(args: Array<String>) {
    ReteBloccata.installa()
    oraFissaDelleFoto()
    val uscita = File(requireNotNull(args.firstOrNull()) { "Manca la cartella delle foto" })
    val filtri = args.drop(1).associate { a -> a.substringBefore('=') to a.substringAfter('=').split(',').map { it.trim() }.filter { it.isNotEmpty() } }
    val temi = IdTema.entries.filter { t -> filtri["temi"]?.any { it.equals(t.nome, true) || it.equals(t.name, true) } ?: true }
    val misure = filtri["misure"]?.map(::misuraDaFiltro) ?: MISURE
    val densita = DENSITA.filter { d -> filtri["densita"]?.any { it.toFloat() == d } ?: true }
    val schermate = SchermataScatto.entries.filter { s -> filtri["schermate"]?.any { it.equals(s.nome, true) || it.equals(s.name, true) } ?: true }
    require(temi.isNotEmpty() && misure.isNotEmpty() && densita.isNotEmpty() && schermate.isNotEmpty()) { "I filtri non lasciano nessuna foto: $filtri" }

    SingletonImageLoader.setUnsafe(copertineFinte())
    val cartella = Files.createTempDirectory("brotify-scatti").toFile()
    val servizi = serviziDiProva(cartella)
    // R2: la Home del primo avvio ha i suoi servizi, con la libreria vuota; si aprono solo se servono.
    val vuoti = if (schermate.any { it.libreriaVuota }) serviziVuoti(File(cartella, "vuota")) else null
    val avvisi = AvvisiFinestra()
    // La copia di sicurezza senza la finestra di scelta: le foto salvano in un file nella cartella temporanea.
    val copia = CopiaFinestra(CopiaPc(servizi), avvisi)
    val inizio = System.nanoTime()
    var fatte = 0
    try {
        for (tema in temi) {
            runBlocking { servizi.preparaTema(tema); vuoti?.preparaTema(tema) }
            for (m in misure) for (d in densita) for (s in schermate) {
                val file = File(uscita, "${tema.nome}/${m.nome}@${testoDensita(d)} ${s.nome}.png")
                val contenuto = s.contenuto(avvisi, misuraFinestra = m.finestra)
                val sv = if (s.libreriaVuota) checkNotNull(vuoti) else servizi
                sv.soundCloudDiProva(s.soundCloudCollegato)
                sv.accountDiProva(s.account)
                runBlocking { sv.fissateDiProva(s.conFissate, s.ordine) }
                SuonoDiScena(cartella, s.conBrano).use { suono ->
                    val finestra = s.finestraPc()
                    val tasti = s.tasti()
                    val aggiornatore = s.aggiornatore(servizi.versione)
                    // Solo le scene della fase 5 hanno la regia dell'allineamento: le altre restano come prima.
                    val regia = AllineamentoDiScena.prepara(s, servizi.versione)
                    ScenaSenzaSchermo(m.l, m.a, d) {
                        RadicePc(sv, avvisi, copia, suono.finestra, finestra = finestra, tasti = tasti, aggiornatore = aggiornatore, regia = regia, contenuto = contenuto)
                    }.use { scena ->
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
        ImportaDiScena.chiudi()
        AccessoDiScena.chiudi()
        AllineamentoDiScena.chiudi()
        servizi.close()
        vuoti?.close()
        cartella.deleteRecursively()
    }
    // Il blocco della rete annota ogni tentativo: le foto non devono averne fatti.
    val tentativi = ReteBloccata.tentativi.toList()
    println("Foto in ${uscita.absolutePath}: $fatte. Richieste tentate: ${tentativi.size}, passate dal Vigile: ${Rete.vigile.passate}.")
    tentativi.distinct().forEach { println("  tentata: $it") }
    exitProcess(if (tentativi.isEmpty()) 0 else 1)
}

private fun testoDensita(d: Float) = if (d == d.toInt().toFloat()) d.toInt().toString() else d.toString()
