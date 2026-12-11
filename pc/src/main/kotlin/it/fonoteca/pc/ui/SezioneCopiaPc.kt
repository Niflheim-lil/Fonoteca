package it.fonoteca.pc.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.dati.Copia
import it.fonoteca.pc.CopiaPc
import it.fonoteca.pc.EsitoCopia
import it.fonoteca.pc.NumeriLibreria
import it.fonoteca.pc.TestiCopiaPc
import it.fonoteca.pc.importa.TestiImportaPc
import it.fonoteca.ui.Avvisatore
import it.fonoteca.ui.impostazioni.Nota
import it.fonoteca.ui.impostazioni.RigaApri
import it.fonoteca.ui.impostazioni.Sezione
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.tema.LocalTema
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.io.File
import java.io.FilenameFilter
import kotlin.coroutines.CoroutineContext

/** Dove salvare e cosa aprire. Nella finestra è la scelta dei file di Windows; il socket e le prove passano il file. */
interface SceltaFile {
    fun daAprire(): File?
    fun doveSalvare(nomeProposto: String): File?
}

/**
 * La finestra di scelta dei file di Windows (java.awt.FileDialog, quella nativa), sopra la finestra di Brotify. È
 * modale: si apre dal thread dell'interfaccia, che intanto continua a disegnare. Su Windows il filtro dei nomi non
 * vale: per aprire si propone "*.json" (o "*.zip" per Spotify), che Windows usa come filtro; per salvare il nome del
 * telefono, con .json in fondo anche se chi salva lo toglie.
 */
object DialogoFileWindows : SceltaFile {
    override fun daAprire(): File? = mostra("Ripristina una copia", FileDialog.LOAD, "*.json", cartellaUtente("Downloads"))

    /**
     * Se chi salva toglie il .json e il file con .json esiste già, Windows non ha chiesto nulla (ha controllato il
     * nome senza): si riapre la finestra con il nome .json, così la domanda di sovrascrittura arriva.
     */
    override fun doveSalvare(nomeProposto: String): File? {
        var nome = nomeProposto
        var cartella = cartellaUtente("Documents")
        while (true) {
            val scelto = mostra("Salva una copia", FileDialog.SAVE, nome, cartella) ?: return null
            val conJson = conEstensioneJson(scelto)
            if (conJson == scelto || !conJson.exists()) return conJson
            nome = conJson.name
            cartella = conJson.parentFile
        }
    }

    /** Lo zip di Spotify da importare: filtro *.zip, nella cartella Download dove il browser lo scarica. */
    fun zipDiSpotify(): File? = mostra("Scegli il file zip di Spotify", FileDialog.LOAD, "*.zip", cartellaUtente("Downloads"), listOf(".zip"))

    /** L'immagine di una playlist (11/12): i formati che Java sa leggere, nella cartella Immagini. */
    fun immagine(): File? = mostra("Scegli l'immagine della playlist", FileDialog.LOAD, ESTENSIONI_IMMAGINI.joinToString(";") { "*$it" },
        cartellaUtente("Pictures"), ESTENSIONI_IMMAGINI)

    private val ESTENSIONI_IMMAGINI = listOf(".jpg", ".jpeg", ".png", ".bmp", ".gif")

    private fun mostra(titolo: String, modo: Int, nome: String, cartella: File?, estensioni: List<String> = listOf(".json")): File? {
        val padre = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame
        val dialogo = FileDialog(padre, titolo, modo).apply {
            filenameFilter = FilenameFilter { _, n -> estensioni.any { n.endsWith(it, ignoreCase = true) } }
            cartella?.let { directory = it.absolutePath }
            file = nome
        }
        try {
            dialogo.isVisible = true
            val scelto = dialogo.file ?: return null
            return File(dialogo.directory, scelto)
        } finally {
            dialogo.dispose()
        }
    }

    private fun cartellaUtente(nome: String): File? = File(System.getProperty("user.home"), nome).takeIf { it.isDirectory }
}

/** Il file con .json in fondo: la copia si riconosce dall'estensione, anche sul telefono. */
fun conEstensioneJson(file: File): File = if (file.name.endsWith(".json", ignoreCase = true)) file else File(file.parentFile, file.name + ".json")

/**
 * Lo stato della copia di sicurezza nella finestra, uno per finestra: lo usano la sezione delle Impostazioni e il
 * socket (RIPRISTINA e SALVA nelle cartelle di prova), così le due strade fanno la stessa cosa. Il lavoro gira nel suo
 * ambito, non in quello della pagina: un ripristino non si ferma a metà se si cambia pagina. Lo stato cambia sul
 * thread dell'[interfaccia]; i file e il database su Dispatchers.IO (in [CopiaPc]). L'esito sta nella sezione se la
 * pagina è aperta, altrimenti arriva come avviso (così non compare due volte).
 */
class CopiaFinestra(
    private val copia: CopiaPc,
    private val avvisi: Avvisatore,
    private val scelta: SceltaFile = DialogoFileWindows,
    private val interfaccia: CoroutineContext = Dispatchers.Main,
) {
    private val ambito = CoroutineScope(SupervisorJob() + interfaccia)

    var inCorso by mutableStateOf(false)
        private set
    var messaggio by mutableStateOf<String?>(null)
        private set

    /** "Salva una copia": dal thread dell'interfaccia, come la finestra di scelta. */
    fun scegliESalva() {
        if (inCorso) return
        scelta.doveSalvare(Copia.nomeFile())?.let { file -> ambito.launch { salva(file) } }
    }

    /** "Ripristina": dal thread dell'interfaccia, come la finestra di scelta. */
    fun scegliERipristina() {
        if (inCorso) return
        scelta.daAprire()?.let { file -> ambito.launch { ripristina(file) } }
    }

    suspend fun salva(file: File): EsitoCopia = esegui { TestiCopiaPc.salvataggio(copia.salva(file)) }

    suspend fun ripristina(file: File): EsitoCopia = esegui { TestiCopiaPc.ripristino(copia.ripristina(file)) }

    suspend fun numeri(): NumeriLibreria = copia.numeri()

    private var paginaAperta = false

    /** La sezione entra o esce dalla composizione: finché è aperta mostra lei l'esito. */
    internal fun paginaAperta(aperta: Boolean) { paginaAperta = aperta }

    /** Lasciando la pagina il messaggio sparisce, come sul telefono; un lavoro in corso lo riscrive alla fine. */
    fun dimentica() { if (!inCorso) messaggio = null }

    /** Un lavoro alla volta: il secondo, finché il primo non finisce, non parte. */
    private suspend fun esegui(lavoro: suspend () -> EsitoCopia): EsitoCopia = withContext(interfaccia) {
        if (inCorso) return@withContext EsitoCopia(false, TestiCopiaPc.IN_CORSO)
        inCorso = true
        try {
            lavoro().also { messaggio = it.testo; if (!paginaAperta) avvisi.avvisa(it.testo) }
        } finally {
            inCorso = false
        }
    }
}

/**
 * La sezione Libreria delle Impostazioni del PC, nello stesso punto e con lo stesso aspetto di quella del telefono:
 * la copia di sicurezza e, sotto, la riga che apre la pagina Importa da Spotify (fase 3), come sul telefono.
 */
@Composable
fun SezioneCopiaPc(copia: CopiaFinestra) {
    val nav = LocalNavigazione.current
    DisposableEffect(copia) {
        copia.paginaAperta(true)
        onDispose { copia.paginaAperta(false); copia.dimentica() }
    }
    Sezione("Libreria")
    Text("Copia di sicurezza", style = LocalTema.current.stileTesto(16.sp, FontWeight.SemiBold), modifier = Modifier.padding(top = 8.dp))
    Nota(TestiCopiaPc.NOTA)
    Row {
        AzioneTesto("Salva una copia") { copia.scegliESalva() }
        AzioneTesto("Ripristina") { copia.scegliERipristina() }
    }
    if (copia.inCorso) Nota("Un momento…")
    copia.messaggio?.let { Nota(it, accento = true) }
    RigaApri("Importa da Spotify", TestiImportaPc.RIGA_IMPOSTAZIONI) { nav.apri(Destinazione.ImportaSpotify) }
}
