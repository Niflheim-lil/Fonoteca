package it.fonoteca.pc

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import it.fonoteca.ServiziApp
import it.fonoteca.account.ServizioAccount
import it.fonoteca.account.ServizioSoundCloud
import it.fonoteca.account.StatoAccount
import it.fonoteca.account.StatoSoundCloud
import it.fonoteca.archivio.Scaricamenti
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Libreria
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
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
    private val datastore by lazy { PreferenceDataStoreFactory.create(produceFile = { File(cartella, "impostazioni.preferences_pb") }) }
    override val preferenze: Preferenze by lazy { Preferenze(datastore) }
    private val impostazioni = lazy { ImpostazioniPc(datastore, ambito) }
    val impostazioniPc: ImpostazioniPc by impostazioni
    override val temi by lazy { MotoreTemi(preferenze, ambito) }
    override val account: ServizioAccount = AccountNonCollegato
    // Il parametro dell'account c'è già: quando l'account arriverà sul PC i mi piace partiranno da soli.
    override val libreria by lazy { Libreria(db, ambito, cartella) { account.stato.value.collegato } }
    override val home by lazy { MotoreHome({ db }, File(cartella, "home.json")) }
    override val scaricamenti: Scaricamenti? = null
    override val soundCloud: ServizioSoundCloud = SoundCloudInArrivo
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

/**
 * SoundCloud provvisorio, finché la logica non passa nel comune (W12b). ServiziApp.soundCloud non è nullable e
 * renderlo nullable cambierebbe la firma anche per il telefono. Si usa invece uno stato "collegato" (link vuoto) e
 * "in corso" con la spiegazione: le schermate comuni lo mostrano già come un lavoro in corso, cioè la spiegazione al
 * posto del profilo, senza campo, senza Collega né Aggiorna e Scollega, sia nelle Impostazioni sia nella Libreria
 * (dove la riga apre le playlist seguite). Il telefono non cambia. La spiegazione è corta perché nella Libreria sta
 * sulla stessa riga del nome, che altrimenti si schiaccia nelle finestre strette.
 */
object SoundCloudInArrivo : ServizioSoundCloud {
    const val SPIEGAZIONE = "In arrivo sul PC"
    override val stato: StateFlow<StatoSoundCloud> = MutableStateFlow(StatoSoundCloud(link = "", inCorso = SPIEGAZIONE)).asStateFlow()
    override fun collega(testo: String) {}
    override fun aggiorna() {}
    override fun scollega() {}
}
