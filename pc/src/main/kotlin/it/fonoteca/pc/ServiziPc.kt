package it.fonoteca.pc

import it.fonoteca.ServiziApp
import it.fonoteca.account.ServizioAccount
import it.fonoteca.account.CollegamentoSoundCloud
import it.fonoteca.account.StatoAccount
import it.fonoteca.archivio.Scaricamenti
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Libreria
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.home.MotoreHome
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.importa.ImportatoreSpotify
import it.fonoteca.ui.tema.MotoreTemi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** La versione del programma per il PC, per le Informazioni (sul telefono è quella dell'APK). */
const val VERSIONE_PC = "0.10.0-pc"

/**
 * I servizi delle schermate comuni sul PC, come FonotecaApp sul telefono: un solo database e un solo DataStore per
 * processo nella [cartella] dei dati (due DataStore sullo stesso file si rompono a vicenda), creati la prima volta che
 * servono. Niente scaricamenti né importazione da Spotify; l'account di YouTube Music arriva nella fase 3.
 */
class ServiziPc(
    cartella: File,
    override val versione: String = VERSIONE_PC,
    override val rete: OsservatoreRete = OsservatoreRetePc(),
) : ServiziApp, AutoCloseable {
    val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override val cartellaDati: File = cartella
    private val database = lazy { apriDatabasePc(File(cartella, "fonoteca.db")) }
    override val db: FonotecaDb by database
    /** Il solo DataStore del processo: le Preferenze comuni e le impostazioni del solo PC ci stanno insieme. */
    private val datastore by lazy { archivioPreferenzePc(File(cartella, "impostazioni.preferences_pb")) }
    override val preferenze: Preferenze by lazy { Preferenze(datastore) }
    private val impostazioni = lazy { ImpostazioniPc(datastore, ambito) }
    val impostazioniPc: ImpostazioniPc by impostazioni
    override val temi by lazy { MotoreTemi(preferenze, ambito) }
    override val account: ServizioAccount = AccountNonCollegato
    // Il parametro dell'account c'è già: quando l'account arriverà sul PC i mi piace partiranno da soli.
    override val libreria by lazy { Libreria(db, ambito, cartella) { account.stato.value.collegato } }
    override val home by lazy { MotoreHome({ db }, File(cartella, "home.json")) }
    override val scaricamenti: Scaricamenti? = null
    /** SoundCloud come sul telefono, con la stessa logica del comune; il profilo in soundcloud.json, letto la prima volta che serve. */
    override val soundCloud by lazy { CollegamentoSoundCloud(ArchivioSoundCloudPc(File(cartella, "soundcloud.json")), { db }, ambito).apply { inizializza() } }
    override val importatoreSpotify: ImportatoreSpotify? = null

    /** Come FonotecaApp.onCreate: il tema dell'apertura (senza, la finestra resta sul fondo scuro). */
    fun avvia() { ambito.launch { temi.avvia() } }

    override fun close() {
        if (impostazioni.isInitialized()) impostazioni.value.scriviOra()
        ambito.cancel()
        (rete as? AutoCloseable)?.close()
        if (database.isInitialized()) database.value.close()
    }
}

/** YouTube Music sul PC arriva nella fase 3: account sempre "non collegato", e nelle Impostazioni nessun tasto. */
object AccountNonCollegato : ServizioAccount {
    override val stato: StateFlow<StatoAccount> = MutableStateFlow(StatoAccount()).asStateFlow()
    override val diario: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    override fun esci() {}
}
