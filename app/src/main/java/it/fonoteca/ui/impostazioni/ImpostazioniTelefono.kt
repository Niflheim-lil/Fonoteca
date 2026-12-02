package it.fonoteca.ui.impostazioni

import it.fonoteca.conNumero
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.BuildConfig
import it.fonoteca.FonotecaApp
import it.fonoteca.Marchio
import it.fonoteca.aggiornamenti.Aggiornamenti
import it.fonoteca.archivio.Archivio
import it.fonoteca.dati.Copia
import it.fonoteca.dati.EsitoRipristino
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Le sezioni delle Impostazioni che esistono solo sul telefono: la pagina comune (Impostazioni.kt) le riceve da
// MainActivity tramite le parti di piattaforma e le mette negli stessi punti di prima.

@Composable
fun SezioneScaricamenti() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as FonotecaApp
    val ambito = rememberCoroutineScope()
    val soloWifi by app.preferenze.soloWifi.collectAsState(initial = false)
    val scaricati by app.db.catalogo().quantiScaricati().collectAsState(initial = 0)
    val inAttesa by app.db.catalogo().quantiInAttesa().collectAsState(initial = 0)
    val byte by app.db.catalogo().byteOccupati().collectAsState(initial = 0L)
    Sezione("Scaricamenti")
    RigaInterruttore("Solo con il Wi-Fi", "Con i dati mobili gli scaricamenti aspettano il Wi-Fi, anche i nuovi tentativi.", soloWifi) {
        ambito.launch { app.preferenze.salvaSoloWifi(it) }
    }
    Nota(if (scaricati == 0) "Nessun brano scaricato. Apri un album e tocca «Scarica l'album»: si ascolta anche senza rete."
        else "${conNumero(scaricati, "brano scaricato", "brani scaricati")}, %.0f MB sul telefono.".format(byte / 1_000_000.0))
    if (inAttesa > 0) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$inAttesa ancora da scaricare.", style = LocalTema.current.stileTesto(13.sp, FontWeight.Normal, LocalTema.current.colori.testoTenue), modifier = Modifier.weight(1f))
        AzioneTesto("Riprova i mancanti") { Archivio.avviaLavoro(ctx, sostituisci = true) }
    }
}

/** Copia di sicurezza (solo ripristino su un telefono nuovo: decisione di Claudio del 26/11) e Spotify. */
@Composable
fun SezioneLibreria() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as FonotecaApp
    val nav = LocalNavigazione.current
    val ambito = rememberCoroutineScope()
    var messaggio by remember { mutableStateOf<String?>(null) }
    var inCorso by remember { mutableStateOf(false) }

    val salva = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        inCorso = true
        ambito.launch {
            messaggio = runCatching {
                val testo = Copia.esporta(app.db, BuildConfig.VERSION_NAME, app.cartellaDati)
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(testo.toByteArray()) } }
                "Copia salvata (%.1f MB). Tienila su Drive o mandatela su WhatsApp: serve per ritrovare tutto su un telefono nuovo.".format(testo.length / 1_000_000.0)
            }.getOrElse { "Copia non salvata: ${it.message ?: "errore"}." }
            inCorso = false
        }
    }
    val apri = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        inCorso = true
        ambito.launch {
            val testo = runCatching { withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } } }
            messaggio = testo.fold({ t ->
                when (val e = Copia.ripristina(app.db, t, app.cartellaDati)) {
                    is EsitoRipristino.Fatto -> {
                        if (e.daRiscaricare > 0) Archivio.avviaLavoro(ctx)
                        "Libreria ripristinata: ${conNumero(e.brani, "brano", "brani")}, ${e.playlist} playlist, ${e.preferiti} preferiti." +
                            if (e.daRiscaricare == 1) " Il brano scaricato si riscarica in sottofondo (circa ${e.mbDaRiscaricare} MB), con il suo numero ${Marchio.SIGLA}."
                            else if (e.daRiscaricare > 0) " I ${e.daRiscaricare} brani scaricati si riscaricano in sottofondo (circa ${e.mbDaRiscaricare} MB), con i loro numeri ${Marchio.SIGLA}." else ""
                    }
                    EsitoRipristino.LibreriaNonVuota -> "Su questo telefono c'è già una libreria: il ripristino serve per un telefono nuovo, o dopo aver reinstallato l'app."
                    is EsitoRipristino.FileNonValido -> e.motivo
                }
            }, { "Non riesco a leggere il file." })
            inCorso = false
        }
    }

    Sezione("Libreria")
    Text("Copia di sicurezza", style = LocalTema.current.stileTesto(16.sp, FontWeight.SemiBold), modifier = Modifier.padding(top = 8.dp))
    Nota("Un file con preferiti, playlist, brani scaricati e cronologia (la musica no: si riscarica). Se cambi telefono, la apri sul nuovo e ritrovi tutto.")
    Row(Modifier.offset(x = (-8).dp)) {
        AzioneTesto("Salva una copia") { if (!inCorso) salva.launch(Copia.nomeFile()) }
        AzioneTesto("Ripristina") { if (!inCorso) apri.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
    }
    if (inCorso) Nota("Un momento…")
    messaggio?.let { Nota(it, accento = true) }
    RigaApri("Importa da Spotify", "Brani che ti piacciono e playlist, dall'esportazione dei dati di Spotify.") { nav.apri(Destinazione.ImportaSpotify) }
}

@Composable
fun SezioneAggiornamenti() {
    val ctx = LocalContext.current
    val ambito = rememberCoroutineScope()
    var esito by remember { mutableStateOf<String?>(null) }
    Sezione("Aggiornamenti")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Versione installata: ${BuildConfig.VERSION_NAME}", style = LocalTema.current.stileTesto(15.sp), modifier = Modifier.weight(1f))
        AzioneTesto("Controlla adesso") {
            if (BuildConfig.AGGIORNAMENTI_URL.isBlank()) { esito = "In questa versione di prova il controllo degli aggiornamenti è spento."; return@AzioneTesto }
            esito = "Controllo…"
            ambito.launch {
                esito = Aggiornamenti.cercaAdesso(ctx).fold(
                    { r -> if (r == null) "Hai già l'ultima versione." else { Aggiornamenti.trovato.value = r; "È disponibile la ${r.versione}." } },
                    { "Non riesco a controllare: manca la rete?" },
                )
            }
        }
    }
    Nota("L'app controlla da sola all'apertura, al massimo ogni 6 ore. Prima di installare verifica che il file sia completo e firmato come questa.")
    esito?.let { Nota(it, accento = true) }
}

@Composable
fun SezioneSchermoSpento() {
    var guida by remember { mutableStateOf(false) }
    Sezione("Musica a schermo spento")
    RigaApri("Se la musica si ferma quando spegni lo schermo", "Cosa cambiare sul telefono (Xiaomi, Redmi, POCO e altri).") { guida = true }
    if (guida) it.fonoteca.ui.GuidaBatteria(forzata = true) { guida = false }
}
