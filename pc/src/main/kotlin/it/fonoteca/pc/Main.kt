package it.fonoteca.pc

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.SingletonImageLoader
import it.fonoteca.Marchio
import it.fonoteca.Registro
import it.fonoteca.pc.ui.AvvisiFinestra
import it.fonoteca.pc.ui.AzioniFinestraPc
import it.fonoteca.pc.ui.CopiaFinestra
import it.fonoteca.pc.ui.GuscioPc
import it.fonoteca.pc.ui.RadicePc
import it.fonoteca.pc.ui.StatoGuscioPc
import it.fonoteca.sorgenti.Rete
import java.io.File
import java.util.Timer
import kotlin.concurrent.schedule
import kotlin.system.exitProcess

/**
 * Brotify per Windows. Prima della finestra, come FonotecaApp.onCreate sul telefono: blocco di istanza singola (un
 * secondo avvio porta avanti la finestra della prima ed esce), cartella dei dati (-Dbrotify.dati, predefinita
 * %APPDATA%\Brotify-prova), registro su file, NewPipe con il Vigile, servizi e copertine. -Dbrotify.esciDopo=<secondi>
 * chiude da sola l'app (prova di fumo). All'uscita, comunque avvenga, una riga con le richieste a YouTube di questa
 * sessione.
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
    // Una sola copia di sicurezza per la sezione delle Impostazioni e per il socket.
    val copia = CopiaFinestra(CopiaPc(servizi), avvisi)
    val guscio = StatoGuscioPc()
    val azioni = AzioniFinestraPc(guscio, copia)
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
            Window(onCloseRequest = ::exitApplication, title = Marchio.NOME, state = stato) {
                SideEffect { azioni.finestra = window }
                RadicePc(servizi, avvisi, copia) { GuscioPc(guscio, avvisi) }
            }
        }
    } finally {
        istanza.smettiDiAscoltare()
        Registro.i("Vigile", "Richieste a YouTube in questa sessione: ${Rete.vigile.passate}")
        servizi.close()
        istanza.close()
    }
    exitProcess(0)
}
