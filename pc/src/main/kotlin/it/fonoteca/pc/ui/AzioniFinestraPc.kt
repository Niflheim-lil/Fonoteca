package it.fonoteca.pc.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import it.fonoteca.pc.AzioniFinestra
import it.fonoteca.pc.EsitoCopia
import it.fonoteca.pc.StatoFinestra
import it.fonoteca.pc.lettore.BraniDiProva
import it.fonoteca.pc.lettore.RisolutoreDiProva
import it.fonoteca.pc.lettore.SuonoPc
import it.fonoteca.pc.multimedia.Provenienza
import it.fonoteca.pc.multimedia.TastiMultimediali
import it.fonoteca.pc.multimedia.TastoMedia
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.Scheda
import kotlinx.coroutines.runBlocking
import java.awt.Component
import java.awt.Frame
import java.io.File
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

/**
 * Le azioni del socket sulla finestra vera. Il socket gira su un altro thread, Compose e AWT vogliono il thread
 * dell'interfaccia: ogni azione passa da [suInterfaccia]. [stato] e [finestra] li assegna la Window appena esistono.
 * La copia di sicurezza passa dalla stessa [copia] della sezione delle Impostazioni: il thread del socket aspetta
 * l'esito, mentre la finestra mostra "Un momento…" e poi l'avviso. SUONA e PAUSA comandano il lettore di [suono] come
 * i tasti della finestra; le chiavi si cercano nel database con [trovaBrano].
 */
class AzioniFinestraPc(
    private val guscio: StatoGuscioPc,
    private val copia: CopiaFinestra,
    private val suono: SuonoPc? = null,
    /** Solo nelle cartelle di prova: serve un brano della libreria da un file (SUONA <chiave> <file>). */
    private val risolutoreDiProva: RisolutoreDiProva? = null,
    /** I fotogrammi disegnati dalla finestra, per STATO. */
    private val fotogrammi: ContatoreFotogrammi? = null,
    /** La finestra oltre il guscio (nascosta, puntina, schermo intero), dalla W11. */
    private val finestraPc: FinestraPc? = null,
    /** I tasti multimediali, dalla W12a: TASTO_MEDIA entra da qui come un tasto vero. */
    private val tasti: TastiMultimediali? = null,
    /** DISSOLVENZA del socket (W13): i secondi del passaggio fra i brani nelle preferenze Audio del PC. */
    private val cambiaDissolvenza: suspend (Int) -> Unit = {},
    private val trovaBrano: suspend (String) -> Brano? = { null },
) : AzioniFinestra {
    var stato: WindowState? = null
    @Volatile var finestra: Frame? = null
    /** Finestra ridotta a icona o nascosta, con sfondi e animazioni fermi (lo assegna la Window). */
    var ferma = false
    var uscitaRichiesta by mutableStateOf(false)
        private set
    /** L'ultima misura della finestra fuori dalla striscia (la aggiorna Main): Coda e Testo della striscia la rimettono. */
    var misuraGrande = DpSize(1280.dp, 800.dp)

    /** Dalla striscia alla finestra grande, con la misura di prima. */
    fun allarga() { suInterfaccia { stato?.let { it.placement = WindowPlacement.Floating; it.size = misuraGrande } } }

    /**
     * Anche dall'area di notifica: la finestra nascosta torna visibile subito (non al prossimo disegno di Compose,
     * altrimenti toFront non avrebbe una finestra da portare su).
     */
    override fun mostra() { suInterfaccia {
        finestraPc?.mostra()
        stato?.isMinimized = false
        finestra?.let {
            if (!it.isVisible) it.isVisible = true
            it.extendedState = it.extendedState and Frame.ICONIFIED.inv()
            // Il processo principale non è in primo piano: Windows lascia solo lampeggiare la barra, salvo questo ripiego.
            if (!it.isAlwaysOnTop) { it.isAlwaysOnTop = true; it.isAlwaysOnTop = false }
            it.toFront()
            it.requestFocus()
        }
    } }

    override fun stato(): StatoFinestra {
        // I numeri dal database, fuori dal thread dell'interfaccia.
        val numeri = fuoriDallInterfaccia { copia.numeri() }
        return suInterfaccia { statoFinestra().copy(libreria = numeri) }
    }

    private fun statoFinestra(): StatoFinestra {
        val (larghezza, altezza) = misuraVera(finestra, stato)
        val disposizione = guscio.disposizione
        val lettore = suono?.lettore?.stato?.value
        return StatoFinestra(
            larghezza = larghezza,
            altezza = altezza,
            scheda = guscio.nav.scheda.name,
            pagine = guscio.nav.pila.map { it.toString() },
            layout = disposizione?.layout?.nome,
            pannello = disposizione?.let { guscio.pannello.visibile(it)?.chiave },
            inAscolto = guscio.inAscolto && disposizione?.striscia == false,
            brano = lettore?.brano?.titolo,
            coda = suono?.lettore?.coda?.value?.brani?.map { it.titolo }.orEmpty(),
            posizioneMs = lettore?.posizioneMs,
            inPausa = lettore?.let { !it.inRiproduzione },
            inCaricamento = lettore?.inCaricamento,
            livelloDb = suono?.motore?.livelloUscitaDb,
            // Nascosta, la finestra non disegna più e non ricompone: il valore assegnato dal suo contenuto resta quello di
            // prima, quindi lo si legge anche dalla finestra di AWT.
            ferma = ferma || finestra?.isVisible == false,
            fotogrammi = fotogrammi?.disegnati,
            visibile = finestra?.isVisible,
            sempreInPrimoPiano = finestraPc?.sempreInPrimoPiano,
            chiudiNelVassoio = finestraPc?.chiudiNelVassoio,
            x = stato?.position?.takeIf { it.isSpecified }?.x?.value?.roundToInt(),
            y = stato?.position?.takeIf { it.isSpecified }?.y?.value?.roundToInt(),
            posizione = stato?.placement?.let { NOMI_POSIZIONE.getValue(it) },
            testoAccanto = disposizione?.let { guscio.pannello.testoAccanto(it) },
            smtc = tasti?.smtcAttivo,
            tastiPresi = tasti?.let { t -> finestraPc?.prendiTasti == true && t.esitoTasti?.presi?.isNotEmpty() == true },
            ultimoTasto = tasti?.ultimo,
            successivoPronto = suono?.motore?.successivoPronto,
            incrocio = suono?.motore?.inIncrocio,
            aperturaMs = suono?.motore?.misure?.aperture?.let { a -> synchronized(a) { a.lastOrNull() } },
            tabella = disposizione?.tabella,
            pannelloAccanto = disposizione?.pannelloAccanto,
        )
    }

    override fun tastoMedia(t: TastoMedia) {
        val m = tasti ?: error("nessun tasto multimediale")
        m.ricevi(t, Provenienza.SOCKET)
    }

    override fun prendiTasti(acceso: Boolean) { suInterfaccia { finestraPc?.cambiaPrendiTasti(acceso) } }

    override fun riduci() { suInterfaccia { stato?.isMinimized = true } }

    override fun nascondi() { suInterfaccia { finestraPc?.nascondi() } }

    override fun schermoIntero(attivo: Boolean) { suInterfaccia { finestraPc?.impostaSchermoIntero(attivo) } }

    override fun suona(cosa: String): String {
        val s = suono ?: return "ERRORE nessun lettore"
        if (cosa.isEmpty()) {
            suInterfaccia { if (!s.lettore.stato.value.inRiproduzione) s.lettore.playPausa() }
            return "OK"
        }
        val servito = CHIAVE_E_FILE.matchEntire(cosa)
        if (servito != null) {
            val r = risolutoreDiProva ?: return "ERRORE nessun risolutore di prova"
            val (chiave, percorso) = servito.destructured
            val file = File(percorso.removeSurrounding("\"")).takeIf { it.isFile } ?: return "ERRORE il file non c'è: $percorso"
            r.serviDaFile(chiave, file)
            return suona(chiave)
        }
        val b = fuoriDallInterfaccia { BraniDiProva.brano(cosa, trovaBrano) } ?: return "ERRORE né una chiave (yt:, sc:) né un file: $cosa"
        suInterfaccia { s.lettore.suona(listOf(b)) }
        return "OK"
    }

    override fun inCoda(cosa: String): String {
        val s = suono ?: return "ERRORE nessun lettore"
        val b = fuoriDallInterfaccia { BraniDiProva.brano(cosa, trovaBrano) } ?: return "ERRORE né una chiave (yt:, sc:) né un file: $cosa"
        suInterfaccia { s.lettore.aggiungiInCoda(b) }
        return "OK"
    }

    override fun dissolvenza(secondi: Int) { fuoriDallInterfaccia { cambiaDissolvenza(secondi) } }

    override fun pausa() { suInterfaccia { suono?.lettore?.let { if (it.stato.value.inRiproduzione) it.playPausa() } } }

    override fun esci() { suInterfaccia { uscitaRichiesta = true } }

    override fun scegliScheda(scheda: Scheda) { suInterfaccia { guscio.scegliScheda(scheda) } }

    override fun inAscolto(apri: Boolean) { suInterfaccia {
        // Nella striscia la vista non si disegna: aprirla di nascosto la farebbe comparire da sola allargando la finestra.
        if (!apri) guscio.chiudiInAscolto() else if (guscio.disposizione?.striscia != true) guscio.apriInAscolto()
    } }

    override fun misura(larghezza: Int, altezza: Int) { suInterfaccia {
        stato?.let {
            it.placement = WindowPlacement.Floating
            it.size = DpSize(larghezza.dp, altezza.dp)
        }
    } }

    override fun salvaCopia(file: File): EsitoCopia = fuoriDallInterfaccia { copia.salva(file) }

    override fun ripristinaCopia(file: File): EsitoCopia = fuoriDallInterfaccia { copia.ripristina(file) }

    /** Aspetta un lavoro della copia dal thread del socket: dal thread dell'interfaccia si bloccherebbe da solo. */
    private fun <T> fuoriDallInterfaccia(lavoro: suspend () -> T): T {
        check(!SwingUtilities.isEventDispatchThread()) { "La copia non si aspetta dal thread dell'interfaccia" }
        return runBlocking { lavoro() }
    }

    private fun <T> suInterfaccia(azione: () -> T): T {
        if (SwingUtilities.isEventDispatchThread()) return azione()
        var risultato: Result<T>? = null
        SwingUtilities.invokeAndWait { risultato = runCatching(azione) }
        return risultato!!.getOrThrow()
    }

    internal companion object {
        /**
         * La misura da riportare in STATO (dp): quella della [finestra] di AWT, la vera. Una MISURA sotto il minimo la
         * lascia al minimo, e se c'era già Windows non la cambia: lo [stato] di Compose non riceve nessun cambio e resta
         * alla misura chiesta. Senza la finestra (prove), quella dello [stato]. Le unità di AWT sono i dp di Compose.
         */
        fun misuraVera(finestra: Component?, stato: WindowState?): Pair<Int, Int> {
            if (finestra != null && finestra.width > 0 && finestra.height > 0) return finestra.width to finestra.height
            val misura = stato?.size
            return (misura?.width?.value?.roundToInt() ?: 0) to (misura?.height?.value?.roundToInt() ?: 0)
        }

        /** SUONA <chiave> <file>: una chiave senza spazi, poi il percorso del file (spazi compresi). */
        private val CHIAVE_E_FILE = Regex("^((?:yt|sc):\\S+)\\s+(.+)$")

        private val NOMI_POSIZIONE = mapOf(
            WindowPlacement.Floating to "libera", WindowPlacement.Maximized to "ingrandita", WindowPlacement.Fullscreen to "schermo intero",
        )
    }
}
