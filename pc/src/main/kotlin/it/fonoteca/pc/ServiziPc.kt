package it.fonoteca.pc

import it.fonoteca.ServiziApp
import it.fonoteca.account.CollegamentoSoundCloud
import it.fonoteca.allineamento.MotoreAllineamento
import it.fonoteca.allineamento.RegiaAllineamento
import it.fonoteca.archivio.Scaricamenti
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Libreria
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.home.MotoreHome
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.importa.ImportatoreSpotify
import it.fonoteca.importa.MotoreImportaSpotify
import it.fonoteca.importa.RicercheImportazione
import it.fonoteca.importa.RicercheInRete
import it.fonoteca.pc.allineamento.AllineamentoPc
import it.fonoteca.pc.allineamento.ModificheDelPc
import it.fonoteca.pc.allineamento.MotoreAllineamentoPc
import it.fonoteca.pc.allineamento.PiattaformaPc
import it.fonoteca.pc.importa.ImportazionePc
import it.fonoteca.playlist.FonteBraniInRete
import it.fonoteca.playlist.FonteBraniPlaylist
import it.fonoteca.ui.tema.MotoreTemi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * La versione di Brotify per il PC, per le Informazioni e la copia di sicurezza: dalla fase 4 la stessa del telefono,
 * scritta dal build in versione.txt (FONOTECA_VERSION_NAME del rilascio, in locale 0.0.0-sviluppo).
 */
val VERSIONE_PC: String =
    ServiziPc::class.java.getResource("versione.txt")?.readText()?.trim()?.takeIf { it.isNotEmpty() } ?: "0.0.0-sviluppo"

/**
 * I servizi delle schermate comuni sul PC, come FonotecaApp sul telefono: un solo database e un solo DataStore per
 * processo nella [cartella] dei dati (due DataStore sullo stesso file si rompono a vicenda), creati la prima volta che
 * servono. Niente scaricamenti. L'account di YouTube Music è [AccountPc] (fase 3); l'importazione da Spotify (fase 3)
 * usa il motore comune con le [ricercheImportazione] (finte solo nelle prove). [attesaChiusuraMs] è quanto [close] aspetta
 * che i lavori dei servizi si fermino prima di chiudere il database, come in [ImportazionePc]. [braniPerPlaylist] cerca e
 * consiglia nella pagina di una playlist propria (finto nelle prove e nelle foto).
 */
class ServiziPc(
    cartella: File,
    override val versione: String = VERSIONE_PC,
    override val rete: OsservatoreRete = OsservatoreRetePc(),
    private val ricercheImportazione: RicercheImportazione = RicercheInRete,
    private val attesaChiusuraMs: Long = 3_000,
    override val braniPerPlaylist: FonteBraniPlaylist = FonteBraniInRete,
) : ServiziApp, AutoCloseable {
    val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override val cartellaDati: File = cartella
    private val database = lazy { apriDatabasePc(File(cartella, "fonoteca.db")) }
    override val db: FonotecaDb by database
    /** Il solo DataStore del processo: le Preferenze comuni e le impostazioni del solo PC ci stanno insieme. */
    private val datastore by lazy { archivioPreferenzePc(File(cartella, "impostazioni.preferences_pb")) }
    /** Le impostazioni della parte 1 cambiate sul PC lasciano il loro segno per l'allineamento (fase 5). */
    override val preferenze: Preferenze by lazy { Preferenze(datastore) { gruppo, valore -> db.allineamento().cambiaImpostazione(gruppo, valore) } }
    private val impostazioni = lazy { ImpostazioniPc(datastore, ambito) }
    val impostazioniPc: ImpostazioniPc by impostazioni
    override val temi by lazy { MotoreTemi(preferenze, ambito) }
    /** L'account di YouTube Music (fase 3), letto la prima volta che serve: Main.kt lo chiede prima della finestra. */
    override val account: AccountPc by lazy { AccountPc(cartella) }
    // Con l'account collegato il cuore del PC vale anche su music.youtube.com, come sul telefono.
    override val libreria by lazy { Libreria(db, ambito, cartella) { account.stato.value.collegato } }
    override val home by lazy { MotoreHome({ db }, File(cartella, "home.json")) }
    override val scaricamenti: Scaricamenti? = null
    /** SoundCloud come sul telefono, con la stessa logica del comune; il profilo in soundcloud.json, letto la prima volta che serve. */
    override val soundCloud by lazy { CollegamentoSoundCloud(ArchivioSoundCloudPc(File(cartella, "soundcloud.json")), { db }, ambito).apply { inizializza() } }
    /**
     * Il motore comune come lo usa il PC: salta gli ascolti già presenti, perché la copia di sicurezza del telefono li
     * porta senza l'ora fino a cui la cronologia di Spotify è già entrata (lo stesso zip li rimetterebbe tutti).
     */
    private val motoreImporta by lazy {
        MotoreImportaSpotify(db, preferenze, { home.aggiorna() }, importazione.zip, ricercheImportazione, saltaAscoltiPresenti = true)
    }
    private val lavoroImporta = lazy {
        ImportazionePc(File(cartella, "importa"), { lavoro, tentativo, avanzamento, fermato -> motoreImporta.esegui(lavoro, tentativo, avanzamento, fermato) }, rete)
    }
    /** Il lavoro dell'importazione da Spotify, uno per processo: la pagina Importa, la ricerca (link) e l'area di notifica. */
    val importazione: ImportazionePc by lavoroImporta
    override val importatoreSpotify: ImportatoreSpotify get() = importazione
    /**
     * Il motore dell'allineamento, uno per processo: lo usano i collegamenti, la sezione "Telefono e PC" e, nelle
     * cartelle di prova, il comando ALLINEA del socket ([ProvaAllineamentoPc]).
     */
    internal val motoreAllineamento by lazy { MotoreAllineamento(db, cartella, versione, preferenze) }
    private val allineamentoPigro = lazy {
        AllineamentoPc(cartella, MotoreAllineamentoPc(motoreAllineamento), ModificheDelPc.di(db))
    }
    /** L'allineamento con i telefoni abbinati (fase 5): parte con [avvia]; senza abbinamenti non fa niente in rete. */
    val allineamento: AllineamentoPc by allineamentoPigro

    /** La sezione "Telefono e PC" delle Impostazioni (Z8): senza abbinamenti non legge né il motore né il database. */
    val regiaAllineamento: RegiaAllineamento by lazy {
        RegiaAllineamento(PiattaformaPc(allineamento, cartella, ambito), db, { motoreAllineamento }, cartella, versione, ambito)
    }

    /**
     * Come FonotecaApp.onCreate: il tema dell'apertura (senza, la finestra resta sul fondo scuro), l'importazione
     * lasciata a metà e l'allineamento con i telefoni.
     */
    fun avvia() {
        ambito.launch { temi.avvia() }
        importazione.riprendi()
        allineamento.avvia()
    }

    override fun close() {
        // Prima l'allineamento: il motore (Z4) scrive nel database, che si chiude per ultimo.
        if (allineamentoPigro.isInitialized()) allineamentoPigro.value.close()
        if (impostazioni.isInitialized()) impostazioni.value.scriviOra()
        // Prima l'importazione (si ferma e lascia il database), poi il resto: il suo file resta per la ripresa.
        if (lavoroImporta.isInitialized()) lavoroImporta.value.close()
        // I lavori dei servizi si fermano e si aspettano per poco: uno ancora dentro il database (la DELETE di Scollega
        // di SoundCloud già partita) cadeva con "Database is closed", o apriva il database pigro dopo la chiusura.
        // Quelli che si fermano subito non allungano l'uscita; passata l'attesa si chiude comunque.
        val lavori = ambito.coroutineContext.job
        lavori.cancel()
        if (!lavori.isCompleted && attesaChiusuraMs > 0) runBlocking { withTimeoutOrNull(attesaChiusuraMs) { lavori.join() } }
        (rete as? AutoCloseable)?.close()
        if (database.isInitialized()) database.value.close()
    }
}
