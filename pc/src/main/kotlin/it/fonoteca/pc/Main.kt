package it.fonoteca.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberWindowState
import coil3.SingletonImageLoader
import it.fonoteca.Marchio
import it.fonoteca.Registro
import it.fonoteca.dati.brano
import it.fonoteca.pc.accesso.ARGOMENTO_FINESTRA_ACCESSO
import it.fonoteca.pc.accesso.finestraDiAccesso
import it.fonoteca.pc.aggiornamenti.aggiornatoreDelPc
import it.fonoteca.pc.lettore.BraniDiProva
import it.fonoteca.pc.lettore.MemoriaLettore
import it.fonoteca.pc.lettore.RadioPc
import it.fonoteca.pc.lettore.SuonoPc
import it.fonoteca.pc.multimedia.ControlliSmtc
import it.fonoteca.pc.multimedia.CopertinePerWindows
import it.fonoteca.pc.multimedia.TastiMultimediali
import it.fonoteca.pc.multimedia.TastiPresi
import it.fonoteca.pc.suono.Ffmpeg
import it.fonoteca.pc.suono.Motore
import it.fonoteca.pc.suono.RisolutoreAudio
import it.fonoteca.pc.suono.RisolutorePc
import it.fonoteca.pc.ui.AvvisiFinestra
import it.fonoteca.pc.ui.AzioniFinestraPc
import it.fonoteca.pc.ui.AzioniVassoio
import it.fonoteca.pc.ui.ContatoreFotogrammi
import it.fonoteca.pc.ui.CopiaFinestra
import it.fonoteca.pc.ui.FinestraPc
import it.fonoteca.pc.ui.BarraTitoloDelTema
import it.fonoteca.pc.ui.GuscioPc
import it.fonoteca.pc.ui.IconaBrotify
import it.fonoteca.pc.ui.RadicePc
import it.fonoteca.pc.ui.StatoGuscioPc
import it.fonoteca.pc.ui.TastieraPc
import it.fonoteca.pc.ui.VassoioBrotify
import it.fonoteca.pc.ui.finestraFerma
import it.fonoteca.pc.ui.ripristina
import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.sorgenti.Rete
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.GraphicsConfiguration
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.beans.PropertyChangeListener
import java.io.File
import java.util.Timer
import kotlin.concurrent.schedule
import kotlin.math.roundToInt
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Brotify per Windows. Prima della finestra, come FonotecaApp.onCreate sul telefono: blocco di istanza singola (un
 * secondo avvio porta avanti la finestra della prima ed esce), cartella dei dati (-Dbrotify.dati, predefinita
 * %APPDATA%\Brotify-prova, %APPDATA%\Brotify per Brotify.exe installato), registro su file, NewPipe con il Vigile,
 * servizi, copertine e suono. -Dbrotify.esciDopo=<secondi> chiude da sola l'app (prova di fumo). Dalla fase 4 gli
 * [argomenti] --dati=, --esci-dopo=, --motore-grafico= e --aggiornamenti-prova= valgono come le proprietà (Brotify.exe
 * non passa le -D).
 * All'uscita, comunque avvenga, la coda si salva, il suono si chiude e una riga dice le richieste a YouTube di questa
 * sessione. Dalla W11 la finestra riparte com'era (misura e posizione, se lo
 * schermo c'è ancora; scheda, pannello, Testo staccato, puntina), con il motore grafico scelto e l'icona nell'area di
 * notifica (Apri, Play/Pausa, Successivo, Esci); Esci chiude come la X, la X può invece nascondere la finestra.
 * Dalla W12a i tasti multimediali: i controlli di Windows (riquadro del volume) e, se scelto, i tasti presi alle altre app.
 * Dalla fase 4 gli aggiornamenti da GitHub, solo nel programma installato (brotify.installato), e come prima cosa
 * l'AppUserModelID di Brotify (sempre, anche nelle anteprime: il riquadro del volume non dice più java.exe).
 * Dalla fase 3 (X3) `--finestra-accesso <profilo>` apre soltanto la finestra di accesso a YouTube Music, nel processo a
 * parte che la pagina di accesso avvia quando Edge e Chrome non si aprono (FinestraWebView2.kt).
 */
fun main(argomenti: Array<String>) {
    val identita = impostaIdentitaWindows()
    // Il processo a parte della finestra di accesso a YouTube Music (strada B, fase 3): nel pacchetto è Brotify.exe stesso.
    if (argomenti.firstOrNull() == ARGOMENTO_FINESTRA_ACCESSO) finestraDiAccesso(argomenti.drop(1))
    val exe = ArgomentiExe.leggi(argomenti)
    if (exe.rifiutati.isNotEmpty()) {
        System.err.println("Brotify: argomenti non validi ${exe.rifiutati} (usare --dati=<cartella> con la cartella scritta)")
        exitProcess(2)
    }
    exe.proprieta.forEach { (nome, valore) -> System.setProperty(nome, valore) }
    val cartella = cartellaDati().apply { mkdirs() }
    val istanza = IstanzaSingola.prova(cartella) ?: exitProcess(IstanzaSingola.avvioSecondario(cartella))
    RegistroSuFile.apri(File(cartella, "registro.txt"))
    Registro.i("Brotify", "${Marchio.NOME} $VERSIONE_PC, dati in ${cartella.absolutePath}")
    if (exe.sconosciuti.isNotEmpty()) Registro.w("Brotify", "argomenti non riconosciuti: ${exe.sconosciuti}")
    identita?.let { Registro.w("Brotify", "AppUserModelID $ID_APP_WINDOWS non impostato: $it") }
    // Le cartelle di FFmpeg delle versioni di prima (dopo un aggiornamento sarebbero 70 MB in più), senza fermare l'avvio.
    Thread({
        runCatching { Ffmpeg.togliVersioniVecchie() }
            .onSuccess { if (it.isNotEmpty()) Registro.i("Suono", "FFmpeg: tolte le cartelle delle versioni vecchie $it") }
            .onFailure { Registro.w("Suono", "FFmpeg: cartelle delle versioni vecchie non controllate", it) }
    }, "Brotify-ffmpeg-vecchi").apply { isDaemon = true }.start()
    Rete.vigile.traccia = { Registro.d("Vigile", it) }
    Rete.inizializza()
    val servizi = ServiziPc(cartella).also { it.avvia() }
    // L'account di YouTube Music prima di qualunque richiesta a YouTube (Home compresa), come Account.inizializza sul
    // telefono: le richieste portano la sua chiave, e un rifiuto di YouTube lo segna da ricollegare.
    AccountYtm.cookie = servizi.account::cookie
    AccountYtm.alRifiuto = servizi.account::alRifiuto
    // La finestra di prima e il motore grafico, prima che Skiko crei la finestra.
    val salvata = runBlocking { servizi.impostazioniPc.finestra() }
    proprietaGrafiche(salvata.motoreGrafico).forEach { (nome, valore) -> System.setProperty(nome, valore) }
    Registro.i("Brotify", "motore grafico: ${System.getProperty(RENDER_API) ?: "scelto da Skiko"}")
    SingletonImageLoader.setSafe { caricatoreCopertine(it, cartellaCopertine(cartella)) }
    val avvisi = AvvisiFinestra()
    // Nelle cartelle di prova anche i file del PC e i brani serviti da un file, per SUONA dal socket.
    val risolutoreDiProva = if (eCartellaVera(cartella)) null else BraniDiProva.conFileLocali(RisolutorePc())
    val suono = suonoDellaFinestra(cartella, servizi, avvisi, risolutoreDiProva ?: RisolutorePc())
    // Una sola copia di sicurezza per la sezione delle Impostazioni e per il socket.
    val copia = CopiaFinestra(CopiaPc(servizi), avvisi)
    val guscio = StatoGuscioPc().apply { ripristina(salvata) }
    // Le scelte della finestra si scrivono appena cambiano; misura, posizione, scheda e pannello poco dopo ogni cambio e
    // di nuovo all'uscita (se Windows si spegne con l'app nell'area di notifica il blocco finally non gira). Le scritture
    // vanno in fila: ognuna aspetta la precedente, così l'ultima è sempre quella che resta.
    var ultimaScrittura: Job? = null
    fun scriviFinestra(f: FinestraSalvata) {
        val precedente = ultimaScrittura
        ultimaScrittura = servizi.ambito.launch { precedente?.join(); servizi.impostazioniPc.salvaFinestra(f) }
    }
    lateinit var finestraPc: FinestraPc
    finestraPc = FinestraPc(salvata) { scriviFinestra(finestraPc.salvata(guscio)) }
    val partenza = posizioneDiPartenza(salvata.riquadro, schermiDelPc(), schermoPrincipale())
    val fotogrammi = ContatoreFotogrammi()
    val tasti = tastiMultimediali(cartella, suono)
    val azioni = AzioniFinestraPc(guscio, copia, suono, risolutoreDiProva, fotogrammi, finestraPc, tasti,
        cambiaDissolvenza = { s -> servizi.preferenze.salvaAudio(servizi.preferenze.audio.first().copy(dissolvenzaSecondi = s)) },
    ) { chiave -> servizi.db.brani().trova(chiave)?.brano() }
    // Gli aggiornamenti (fase 4): accesi solo nel programma installato; "Aggiorna e riavvia" chiude come la X.
    val aggiornatore = aggiornatoreDelPc(cartella, servizi.versione, servizi.impostazioniPc::ultimoControlloAggiornamenti,
        servizi.impostazioniPc::segnaControlloAggiornamenti, chiudi = azioni::esci) { Registro.i("Aggiornamenti", it) }
    val tastiera = TastieraPc(guscio, { suono.finestra.lettore }, { suono.finestra.volume }, allarga = azioni::allarga, finestra = finestraPc)
    val vassoio = isTraySupported
    // Aperto da Windows all'accensione con "resta nell'area di notifica": solo l'icona, la finestra si apre da lì. Senza
    // area di notifica la finestra si mostra comunque (nascosta non si potrebbe più aprire).
    if (exe.nascostoAllAvvio && vassoio) {
        finestraPc.nascondi()
        Registro.i("Brotify", "avviato con Windows: finestra nascosta nell'area di notifica")
    }
    // L'avvio con Windows segue Brotify.exe se il programma è stato spostato o reinstallato altrove.
    Thread({ runCatching { AvvioConWindows().riallinea() }.onFailure { Registro.w("Brotify", "avvio con Windows non controllato", it) } },
        "Brotify-avvio-windows").apply { isDaemon = true }.start()
    val azioniVassoio = AzioniVassoio({ suono.finestra.lettore }, apri = azioni::mostra, esci = azioni::esci)
    val regia = servizi.regiaAllineamento
    try {
        istanza.ascolta(Comandi(azioni, cartella, allineamento = servizi.allineamento::stato, provaAllineamento = ProvaAllineamentoPc(servizi)::esegui))
        Registro.i("Brotify", "istanza principale: socket in ${IstanzaSingola.fileSocket(cartella).absolutePath}")
    } catch (e: Exception) {
        Registro.w("Brotify", "istanza principale senza socket: un secondo avvio non potra' portare avanti la finestra", e)
    }
    esciDopoSecondi()?.let { secondi ->
        Registro.i("Brotify", "uscita automatica fra $secondi s (brotify.esciDopo)")
        Timer("Brotify-esciDopo", true).schedule(secondi * 1000) { azioni.esci() }
    }

    try {
        tasti.avvia()
        application(exitProcessOnExit = false) {
            val stato = rememberWindowState(
                placement = if (salvata.massimizzata) WindowPlacement.Maximized else WindowPlacement.Floating,
                position = WindowPosition(partenza.x.dp, partenza.y.dp),
                size = DpSize(partenza.larghezza.dp, partenza.altezza.dp),
            )
            SideEffect { azioni.stato = stato; finestraPc.stato = stato }
            LaunchedEffect(azioni.uscitaRichiesta) { if (azioni.uscitaRichiesta) exitApplication() }
            // I minimi dello schermo dove sta la finestra (li calcola la Window appena c'è).
            var minimi by remember { mutableStateOf<MinimiFinestra?>(null) }
            // La misura da rimettere quando dalla striscia si chiede la Coda o il Testo: solo una finestra normale.
            LaunchedEffect(stato) {
                snapshotFlow { stato.size }.collect { if (it.height >= (minimi?.altezza?.dp ?: MISURA_GRANDE_MINIMA)) azioni.misuraGrande = it }
            }
            // La misura libera da ricordare all'uscita.
            LaunchedEffect(stato) {
                snapshotFlow { listOf(stato.placement, stato.isMinimized, stato.position, stato.size) }.collect { finestraPc.segui(stato) }
            }
            // La finestra com'è, scritta un secondo dopo l'ultimo cambio (misura, posizione, scheda, pannello, Testo).
            LaunchedEffect(stato) {
                snapshotFlow {
                    listOf(stato.placement, stato.position, stato.size, guscio.nav.scheda, guscio.pannello.sceltaFatta,
                        guscio.pannello.linguetta, guscio.pannello.testoStaccato)
                }.collectLatest {
                    delay(SALVATAGGIO_FINESTRA_MS)
                    scriviFinestra(finestraPc.salvata(guscio))
                }
            }
            // I tasti multimediali presi alle altre app seguono la scelta delle Impostazioni (e PRENDI_TASTI).
            LaunchedEffect(Unit) { snapshotFlow { finestraPc.prendiTasti }.collect { tasti.prendiTasti(it) } }
            if (vassoio) VassoioBrotify(suono.finestra.lettore, azioniVassoio, servizi.importazione, regia)
            // Le scorciatoie (Spazio, Ctrl+frecce, Ctrl+K, F11...) arrivano prima di chiunque, anche senza un elemento con
            // il fuoco; mentre si scrive in un campo Spazio, frecce e Invio restano al campo. La X chiude, o nasconde
            // nell'area di notifica se lo si è scelto (e l'area c'è: senza, la X deve poter chiudere).
            Window(
                onCloseRequest = { if (vassoio && finestraPc.chiudiNelVassoio) finestraPc.nascondi() else exitApplication() },
                state = stato,
                visible = finestraPc.visibile,
                title = Marchio.NOME,
                icon = IconaBrotify,
                alwaysOnTop = finestraPc.sempreInPrimoPiano,
                onPreviewKeyEvent = tastiera::premuto,
            ) {
                SideEffect { azioni.finestra = window }
                LaunchedEffect(window) { seguiMinimi(window, stato, { minimi }) { minimi = it } }
                // Ridotta a icona o nascosta: sfondi e animazioni fermi, niente disegni in sottofondo.
                val ferma = finestraFerma(stato, window)
                SideEffect { azioni.ferma = ferma }
                Box(Modifier.fillMaxSize().then(fotogrammi.modificatore)) {
                    RadicePc(servizi, avvisi, copia, suono.finestra, ferma, finestraPc, vassoio, tasti, aggiornatore, regia) {
                        // La barra del titolo di Windows nei colori del tema, non più bianca (11/12).
                        BarraTitoloDelTema(window)
                        GuscioPc(guscio, avvisi, allarga = azioni::allarga, finestra = finestraPc)
                    }
                }
            }
        }
    } finally {
        istanza.smettiDiAscoltare()
        // La finestra com'era (misura, posizione, scheda, pannello, scelte), prima di chiudere il DataStore.
        runCatching { runBlocking { ultimaScrittura?.join(); servizi.impostazioniPc.salvaFinestra(finestraPc.salvata(guscio)) } }
            .onFailure { Registro.w("Brotify", "finestra non salvata", it) }
        // Prima i tasti multimediali (sessione di Windows chiusa, tasti restituiti alle altre app), poi il suono (coda e
        // punto salvati, ascolto in corso nella cronologia, FFmpeg, thread audio, linea), poi i servizi con il database:
        // dopo l'uscita non resta niente di vivo.
        tasti.close()
        suono.close()
        // I thread di lavoro (suono, controlli di Windows, tasti presi) si chiamano brotify-*: nessuno deve restare vivo.
        val vivi = Thread.getAllStackTraces().keys.filter { it.isAlive && it.name.startsWith("brotify-") }.map { it.name }
        Registro.i("Brotify", if (vivi.isEmpty()) "nessun thread di lavoro vivo all'uscita" else "thread di lavoro ancora vivi all'uscita: $vivi")
        Registro.i("Vigile", "Richieste a YouTube in questa sessione: ${Rete.vigile.passate}")
        servizi.close()
        istanza.close()
    }
    exitProcess(0)
}

/**
 * I tasti multimediali della finestra (W12a): i controlli di Windows con SMTCAdapter.dll (se la DLL non va o il suo
 * init non riesce, senza), i tasti presi con RegisterHotKey quando la scelta è accesa, le copertine per Windows accanto
 * a quelle di Coil (una cartella per i dati veri e una per le prove, come la cache di Coil). Tutto finisce nel registro
 * con l'etichetta "Tasti".
 */
private fun tastiMultimediali(cartella: File, suono: SuonoPc): TastiMultimediali {
    val copertine = CopertinePerWindows(cartellaCopertineWindows(cartella))
    val diario: (String) -> Unit = { Registro.i("Tasti", it) }
    return TastiMultimediali(
        lettore = { suono.finestra.lettore },
        apriControlli = { premuto -> ControlliSmtc.apri(premuto, diario) },
        apriPresa = { premuto, esito -> TastiPresi.prendi(premuto, esito, diario) },
        copertina = copertine::file,
        diario = diario,
    )
}

/** Quanto aspettare, dopo l'ultimo cambio, prima di scrivere la finestra nel DataStore. */
private const val SALVATAGGIO_FINESTRA_MS = 1000L

/**
 * Prima che la finestra abbia i suoi minimi: sotto questa altezza esterna la finestra è (o sta per diventare) la
 * striscia, non è la misura "grande" da rimettere.
 */
private val MISURA_GRANDE_MINIMA = 400.dp

/**
 * La misura minima della [finestra] (W15, [MinimiFinestra]) sullo schermo dove sta: si ricalcola a ogni spostamento e
 * cambio di misura e quando AWT dice che lo schermo è cambiato (un altro schermo, un altro zoom); Windows applica la
 * larghezza e il minimo della striscia. Finito il ridimensionamento ([FINE_RIDIMENSIONAMENTO_MS] senza cambi) una
 * finestra libera fra la striscia e metà schermo scatta alla più vicina. Gira finché c'è la finestra.
 */
private suspend fun seguiMinimi(finestra: ComposeWindow, stato: WindowState, attuali: () -> MinimiFinestra?, nuovi: (MinimiFinestra) -> Unit) {
    fun ricalcola() {
        val m = minimiFinestra(areaUtile(finestra.graphicsConfiguration), finestra.insets.let { it.top + it.bottom })
        if (m == attuali()) return
        nuovi(m)
        finestra.minimumSize = Dimension(m.larghezza, ALTEZZA_MINIMA)
        Registro.d("Finestra", "misura minima ${m.larghezza} x ${m.altezza} dp, striscia fino a ${m.daScattare - 1}")
    }
    ricalcola()
    val schermoCambiato = PropertyChangeListener { EventQueue.invokeLater(::ricalcola) }
    finestra.addPropertyChangeListener("graphicsConfiguration", schermoCambiato)
    try {
        snapshotFlow { listOf(stato.position, stato.size, stato.placement, stato.isMinimized) }.collectLatest {
            ricalcola()
            delay(FINE_RIDIMENSIONAMENTO_MS)
            // Di nuovo: alla prima misura la barra del titolo poteva non esserci ancora (decorazioni a zero).
            ricalcola()
            val m = attuali() ?: return@collectLatest
            if (stato.placement != WindowPlacement.Floating || stato.isMinimized) return@collectLatest
            val altezza = stato.size.height.value.roundToInt()
            val scatto = m.altezzaDopoIlRidimensionamento(altezza)
            if (scatto != altezza) {
                Registro.d("Finestra", "altezza $altezza dp fra la striscia e metà schermo: scatta a $scatto")
                stato.size = DpSize(stato.size.width, scatto.dp)
            }
        }
    } finally {
        finestra.removePropertyChangeListener("graphicsConfiguration", schermoCambiato)
    }
}

/** Le aree utili degli schermi attaccati (senza la barra delle applicazioni), nei pixel logici di AWT cioè in dp. */
private fun schermiDelPc(): List<Riquadro> =
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { areaUtile(it.defaultConfiguration) }

private fun schermoPrincipale(): Riquadro = areaUtile(GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration)

private fun areaUtile(gc: GraphicsConfiguration): Riquadro {
    val b = gc.bounds
    val bordi = Toolkit.getDefaultToolkit().getScreenInsets(gc)
    return Riquadro(b.x + bordi.left, b.y + bordi.top, b.width - bordi.left - bordi.right, b.height - bordi.top - bordi.bottom)
}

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
