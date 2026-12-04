package it.fonoteca.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.SingletonImageLoader
import it.fonoteca.Marchio
import it.fonoteca.Registro
import it.fonoteca.dati.brano
import it.fonoteca.pc.lettore.BraniDiProva
import it.fonoteca.pc.lettore.MemoriaLettore
import it.fonoteca.pc.lettore.RadioPc
import it.fonoteca.pc.lettore.SuonoPc
import it.fonoteca.pc.suono.Motore
import it.fonoteca.pc.suono.RisolutoreAudio
import it.fonoteca.pc.suono.RisolutorePc
import it.fonoteca.pc.ui.AvvisiFinestra
import it.fonoteca.pc.ui.AzioniFinestraPc
import it.fonoteca.pc.ui.ContatoreFotogrammi
import it.fonoteca.pc.ui.CopiaFinestra
import it.fonoteca.pc.ui.GuscioPc
import it.fonoteca.pc.ui.RadicePc
import it.fonoteca.pc.ui.StatoGuscioPc
import it.fonoteca.pc.ui.TastieraPc
import it.fonoteca.pc.ui.finestraFerma
import it.fonoteca.sorgenti.Rete
import java.io.File
import java.util.Timer
import kotlin.concurrent.schedule
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Brotify per Windows. Prima della finestra, come FonotecaApp.onCreate sul telefono: blocco di istanza singola (un
 * secondo avvio porta avanti la finestra della prima ed esce), cartella dei dati (-Dbrotify.dati, predefinita
 * %APPDATA%\Brotify-prova), registro su file, NewPipe con il Vigile, servizi, copertine e suono. -Dbrotify.esciDopo=<secondi>
 * chiude da sola l'app (prova di fumo). All'uscita, comunque avvenga, la coda si salva, il suono si chiude e una riga
 * dice le richieste a YouTube di questa sessione.
 */
fun main() {
    val cartella = cartellaDati().apply { mkdirs() }
    val istanza = IstanzaSingola.prova(cartella) ?: exitProcess(IstanzaSingola.avvioSecondario(cartella))
    RegistroSuFile.apri(File(cartella, "registro.txt"))
    Registro.i("Brotify", "${Marchio.NOME} $VERSIONE_PC, dati in ${cartella.absolutePath}")
    Rete.vigile.traccia = { Registro.d("Vigile", it) }
    Rete.inizializza()
    val servizi = ServiziPc(cartella).also { it.avvia() }
    SingletonImageLoader.setSafe { caricatoreCopertine(it, cartellaCopertine(cartella)) }
    val avvisi = AvvisiFinestra()
    // Nelle cartelle di prova anche i file del PC e i brani serviti da un file, per SUONA dal socket.
    val risolutoreDiProva = if (eCartellaVera(cartella)) null else BraniDiProva.conFileLocali(RisolutorePc())
    val suono = suonoDellaFinestra(cartella, servizi, avvisi, risolutoreDiProva ?: RisolutorePc())
    // Una sola copia di sicurezza per la sezione delle Impostazioni e per il socket.
    val copia = CopiaFinestra(CopiaPc(servizi), avvisi)
    val guscio = StatoGuscioPc()
    val fotogrammi = ContatoreFotogrammi()
    val azioni = AzioniFinestraPc(guscio, copia, suono, risolutoreDiProva, fotogrammi) { chiave -> servizi.db.brani().trova(chiave)?.brano() }
    val tastiera = TastieraPc(guscio, { suono.finestra.lettore }, { suono.finestra.volume }, allarga = azioni::allarga)
    try {
        istanza.ascolta(Comandi(azioni, cartella))
        Registro.i("Brotify", "istanza principale: socket in ${IstanzaSingola.fileSocket(cartella).absolutePath}")
    } catch (e: Exception) {
        Registro.w("Brotify", "istanza principale senza socket: un secondo avvio non potra' portare avanti la finestra", e)
    }
    esciDopoSecondi()?.let { secondi ->
        Registro.i("Brotify", "uscita automatica fra $secondi s (brotify.esciDopo)")
        Timer("Brotify-esciDopo", true).schedule(secondi * 1000) { azioni.esci() }
    }

    try {
        application(exitProcessOnExit = false) {
            val stato = rememberWindowState(size = DpSize(1280.dp, 800.dp))
            SideEffect { azioni.stato = stato }
            LaunchedEffect(azioni.uscitaRichiesta) { if (azioni.uscitaRichiesta) exitApplication() }
            // La misura da rimettere quando dalla striscia si chiede la Coda o il Testo.
            LaunchedEffect(stato) {
                snapshotFlow { stato.size }.collect { if (it.height >= MISURA_GRANDE_MINIMA) azioni.misuraGrande = it }
            }
            // Le scorciatoie (Spazio, Ctrl+frecce, Ctrl+K, F11...) arrivano prima di chiunque, anche senza un elemento con
            // il fuoco; mentre si scrive in un campo Spazio, frecce e Invio restano al campo.
            Window(onCloseRequest = ::exitApplication, title = Marchio.NOME, state = stato, onPreviewKeyEvent = tastiera::premuto) {
                SideEffect { azioni.finestra = window }
                // Ridotta a icona o nascosta: sfondi e animazioni fermi, niente disegni in sottofondo.
                val ferma = finestraFerma(stato, window)
                SideEffect { azioni.ferma = ferma }
                Box(Modifier.fillMaxSize().then(fotogrammi.modificatore)) {
                    RadicePc(servizi, avvisi, copia, suono.finestra, ferma) { GuscioPc(guscio, avvisi, allarga = azioni::allarga) }
                }
            }
        }
    } finally {
        istanza.smettiDiAscoltare()
        // Prima il suono (coda e punto salvati, ascolto in corso nella cronologia, FFmpeg, thread audio, linea), poi i
        // servizi con il database: dopo l'uscita non resta niente di vivo.
        suono.close()
        Registro.i("Vigile", "Richieste a YouTube in questa sessione: ${Rete.vigile.passate}")
        servizi.close()
        istanza.close()
    }
    exitProcess(0)
}

/** Sotto questa altezza esterna la finestra è (o sta per diventare) la striscia: non è la misura "grande" da rimettere. */
private val MISURA_GRANDE_MINIMA = 400.dp

/**
 * Il suono della finestra: il Motore vero con il [risolutore], le casse nella cartella vera e l'uscita finta nelle altre
 * (aperte al primo play), eventi e stato sul thread di Swing, il volume salvato, i temi "a ogni brano", la coda salvata
 * e la cronologia sul database e sul DataStore del PC, la radio con la scelta e le impostazioni Audio (equalizzatore,
 * compressione, volume uniforme, dissolvenza) nelle Preferenze del PC. La coda di prima
 * torna ferma: nessuna richiesta finché non si preme play.
 */
private fun suonoDellaFinestra(cartella: File, servizi: ServiziPc, avvisi: AvvisiFinestra, risolutore: RisolutoreAudio): SuonoPc {
    val vere = SuonoPc.casseVere(cartella)
    Registro.i("Suono", "uscita: ${if (vere) "casse di Windows (si apre al primo play)" else "finta (senza casse)"}")
    val motore = Motore(SuonoPc.uscita(vere), risolutore, Rete.USER_AGENT_BROWSER, Dispatchers.Main, diario = { Registro.d("Motore", it) })
    val volume = runBlocking { servizi.impostazioniPc.volume() }
    val memoria = MemoriaLettore({ servizi.db }, servizi.preferenze, Dispatchers.Main, diario = { Registro.d("Memoria", "salvato: $it") })
    val radio = RadioPc.delPc({ servizi.db }, servizi.preferenze)
    return SuonoPc(motore, Dispatchers.Main, volume, servizi.impostazioniPc::salvaVolume, avvisi, memoria = memoria, radio = radio,
        audio = servizi.preferenze.audio)
        .also { it.collegaTemi(servizi.temi) }
}
