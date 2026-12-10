package it.fonoteca

import android.app.Application
import it.fonoteca.account.ServizioAccountAndroid
import it.fonoteca.account.ArchivioSoundCloudAndroid
import it.fonoteca.account.CollegamentoSoundCloud
import it.fonoteca.archivio.ScaricamentiAndroid
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.di
import it.fonoteca.home.OsservatoreReteAndroid
import it.fonoteca.importa.ImportaSpotify
import it.fonoteca.importa.ImportatoreSpotify
import it.fonoteca.player.Riproduzione
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.tema.MotoreTemi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Punto di partenza dell'app: un solo database, una sola copia delle impostazioni e del motore dei temi. Fa anche da
 * [ServiziApp] per le schermate comuni, con gli scaricamenti dell'Archivio, l'account, SoundCloud, la rete e l'importazione da Spotify del telefono.
 */
class FonotecaApp : Application(), ServiziApp {
    val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override val db by lazy { FonotecaDb.di(this) }
    /**
     * L'unica istanza delle impostazioni (MotoreTemi, pagine, lettore e motore dell'allineamento): un tema cambiato qui
     * lascia il suo segno per il PC, e uno arrivato dal PC si vede subito (fase 5).
     */
    override val preferenze by lazy { Preferenze(this) { gruppo, valore -> db.allineamento().cambiaImpostazione(gruppo, valore) } }
    override val temi by lazy { MotoreTemi(preferenze, ambito) }
    override val libreria by lazy { it.fonoteca.dati.Libreria(db, ambito, filesDir) { it.fonoteca.account.Account.stato.value.collegato } }
    override val home by lazy { it.fonoteca.home.MotoreHome({ db }, java.io.File(filesDir, "home.json")) }
    override val scaricamenti by lazy { ScaricamentiAndroid(this) }
    override val account by lazy { ServizioAccountAndroid(this) }
    // La logica di SoundCloud è nel comune; il profilo resta nelle SharedPreferences "soundcloud" di sempre.
    override val soundCloud by lazy { CollegamentoSoundCloud(ArchivioSoundCloudAndroid(getSharedPreferences("soundcloud", MODE_PRIVATE)), { db }, ambito) }
    override val rete by lazy { OsservatoreReteAndroid(this) }
    // Lo stesso lavoro WorkManager 'importa-spotify' di prima (WorkManager prende comunque il contesto dell'applicazione).
    override val importatoreSpotify = ImportatoreSpotify { tipo, id -> ImportaSpotify.daLink(this, tipo, id) }
    override val braniPerPlaylist = it.fonoteca.playlist.FonteBraniInRete
    // Letta ogni volta, come prima faceva CacheTesti con ctx.filesDir.
    override val cartellaDati: java.io.File get() = filesDir
    // Con -prova e -misura nelle varianti, come prima nelle Informazioni.
    override val versione: String get() = BuildConfig.VERSION_NAME
    val riproduzione by lazy { Riproduzione(this, ambito, db, preferenze).also { r -> r.alCambioBrano += { b -> temi.cambioBrano(b?.let { "${it.fonte.name}:${it.id}" }) } } }
    /**
     * Il motore dell'allineamento con i PC: uno solo per il database, creato al primo PC collegato (o aprendo la sezione
     * con un PC abbinato). Con lui parte la notifica del freno in secondo piano (Z8b): senza abbinamenti mai.
     */
    internal val motoreAllineamento by lazy {
        it.fonoteca.allineamento.MotoreAllineamento(db, filesDir, versione, preferenze).also { m ->
            it.fonoteca.allineamento.NotificaAllineamento(this, allineamento).segui(m, ambito)
        }
    }
    // Il PC che toglie l'abbinamento lo dice nella sessione cifrata: si toglie anche qui (Z8); un PC tolto qui quando non
    // era collegato lo sa alla sessione dopo (Z8b).
    private val cicloAllineamento: it.fonoteca.allineamento.CicloTelefono by lazy {
        it.fonoteca.allineamento.CicloTelefono(motoreAllineamento, db, alTolto = allineamento::toltoDalPc, daCongedare = allineamento::daCongedare)
    }
    /** Telefono e PC (fase 5): con zero abbinamenti non pubblica niente e non apre porte. */
    val allineamento: it.fonoteca.allineamento.AllineamentoTelefono by lazy {
        it.fonoteca.allineamento.AllineamentoTelefono(this, { db }, it.fonoteca.allineamento.MotoreTelefonoVero { cicloAllineamento })
    }
    /** La sezione "Telefono e PC" delle Impostazioni (Z8): senza abbinamenti non crea il motore e non legge il database. */
    val regiaAllineamento by lazy {
        it.fonoteca.allineamento.RegiaAllineamento(
            it.fonoteca.allineamento.PiattaformaTelefono(allineamento, ambito), db, { motoreAllineamento }, filesDir, versione, ambito,
        )
    }

    override fun onCreate() {
        super.onCreate()
        ambito.launch { temi.avvia() }
        ambito.launch(Dispatchers.IO) { Rete.inizializza() }
        // Nelle build di prova ogni richiesta a YouTube finisce nel registro (adb logcat -s Vigile): si contano.
        if (BuildConfig.DEBUG) Rete.vigile.traccia = { android.util.Log.d("Vigile", it) }
        // Il player chiede il file locale di un brano prima di andare in rete.
        // Account di YouTube Music (se collegato): i cookie cifrati si leggono prima di qualunque richiesta.
        it.fonoteca.account.Account.inizializza(this)
        soundCloud.inizializza()
        it.fonoteca.player.Risolutore.fileArchiviato = { chiave ->
            kotlinx.coroutines.runBlocking { it.fonoteca.archivio.Archivio.fileDi(this@FonotecaApp, chiave) }
        }
        // Download rimasti a metà (app chiusa, rete caduta): si riprendono, con o senza "Solo con il Wi-Fi". Se la
        // scelta cambia, il lavoro in coda si rifà con il nuovo vincolo di rete.
        ambito.launch {
            var prima: Boolean? = null
            preferenze.soloWifi.collect { v ->
                it.fonoteca.archivio.Archivio.soloWifi = v
                it.fonoteca.archivio.Archivio.avviaLavoro(this@FonotecaApp, sostituisci = prima != null && prima != v)
                prima = v
            }
        }
        // La Home si aggiorna ogni giorno; il lunedì arrivano le raccolte nuove.
        it.fonoteca.home.LavoroHome.pianifica(this)
        // L'identità del telefono per l'allineamento; il resto parte solo se c'è un PC abbinato.
        allineamento.avvia()
    }
}
