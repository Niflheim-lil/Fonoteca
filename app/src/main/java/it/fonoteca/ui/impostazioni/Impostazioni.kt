package it.fonoteca.ui.impostazioni

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
import it.fonoteca.dati.ImpostazioniAudio
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.player.audio.Preset
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.schermate.Interruttore
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Le impostazioni in un posto solo (piano del 26/11, punto 6; decisione di Claudio: una pagina sola divisa in sezioni).
 * Tutto quello che si sceglie con un tocco sta qui; il catalogo dei temi e l'equalizzatore, che hanno bisogno di
 * spazio, si aprono da qui con una riga.
 */
@Composable
fun SchermataImpostazioni() {
    val nav = LocalNavigazione.current
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TastoIcona(Icone.indietro, "Indietro", alTocco = nav.indietro)
            TitoloSchermata("Impostazioni", pagina = "P900")
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SezioneAspetto()
            SezioneAudio()
            SezioneRadio()
            SezioneScaricamenti()
            SezioneLibreria()
            Sezione("Account")
            it.fonoteca.ui.libreria.PannelloAccount()
            DiarioAccesso()
            PannelloSoundCloud()
            SezioneAggiornamenti()
            SezioneSchermoSpento()
            SezioneInformazioni()
            Spacer(Modifier.height(32.dp))
        }
    }
}

// ------------------------------------------------------------------ Mattoni della pagina

@Composable
private fun Sezione(titolo: String) = IntestazioneSezione(titolo, modifier = Modifier.padding(top = 8.dp))

/** Una riga che apre una pagina: titolo, riassunto della scelta attuale, freccia. */
@Composable
private fun RigaApri(titolo: String, riassunto: String, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Apri $titolo", onClick = alTocco).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titolo, style = tema.stileTesto(16.sp, FontWeight.SemiBold))
            Text(riassunto, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
        }
        Icon(Icone.indietro, null, Modifier.size(18.dp).rotate(180f), tint = tema.colori.testoTenue)
    }
}

@Composable
private fun RigaInterruttore(titolo: String, spiegazione: String, acceso: Boolean, cambia: (Boolean) -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().toggleable(acceso, role = Role.Switch, onValueChange = cambia).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titolo, style = tema.stileTesto(16.sp, FontWeight.SemiBold))
            Text(spiegazione, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
        }
        Spacer(Modifier.width(12.dp))
        Interruttore(acceso)
    }
}

/** Una scelta fra più (pallino pieno se scelta). */
@Composable
private fun RigaScelta(titolo: String, spiegazione: String, scelta: Boolean, alTocco: () -> Unit) {
    val tema = LocalTema.current
    Row(Modifier.fillMaxWidth().selectable(scelta, role = Role.RadioButton, onClick = alTocco).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp).clip(tema.forme.piccola).background(if (scelta) tema.colori.accento else tema.colori.bordo), contentAlignment = Alignment.Center) {
            if (!scelta) Box(Modifier.size(14.dp).clip(tema.forme.piccola).background(tema.colori.fondo))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(titolo, style = tema.stileTesto(15.sp, FontWeight.SemiBold, if (scelta) tema.colori.accento else tema.colori.testo))
            Text(spiegazione, style = tema.stileTesto(12.5.sp, FontWeight.Normal, tema.colori.testoTenue))
        }
    }
}

@Composable
private fun Nota(testo: String, accento: Boolean = false) {
    val tema = LocalTema.current
    Text(testo, style = tema.stileTesto(13.sp, FontWeight.Normal, if (accento) tema.colori.accento else tema.colori.testoTenue), modifier = Modifier.padding(vertical = 4.dp))
}

// ------------------------------------------------------------------ Sezioni

@Composable
private fun SezioneAspetto() {
    val app = LocalContext.current.applicationContext as FonotecaApp
    val nav = LocalNavigazione.current
    val imp by app.temi.impostazioni.collectAsState()
    Sezione("Aspetto")
    RigaApri("Tema", when {
        imp.modo == ModoAspetto.FISSO || imp.attivi.size < 2 -> "${imp.temaFisso.nome}, fisso"
        else -> "A rotazione: ${imp.tipo.nome.lowercase()}, ${imp.attivi.size} temi"
    }) { nav.apri(Destinazione.Aspetto) }
    RigaInterruttore("Riduci animazioni", "Fondo fermo e passaggi calmi, per risparmiare batteria.", imp.riduciAnimazioni) {
        app.temi.aggiorna(imp.copy(riduciAnimazioni = it))
    }
}

@Composable
private fun SezioneAudio() {
    val tema = LocalTema.current
    val app = LocalContext.current.applicationContext as FonotecaApp
    val nav = LocalNavigazione.current
    val ambito = rememberCoroutineScope()
    val a by app.preferenze.audio.collectAsState(initial = null)
    val s = a ?: return
    fun cambia(n: ImpostazioniAudio) { ambito.launch { app.preferenze.salvaAudio(n) } }
    Sezione("Audio")
    RigaApri("Equalizzatore", when {
        !s.eqAttivo -> "Spento"
        s.preset != null -> "Acceso: ${Preset.entries.find { it.name == s.preset }?.nome ?: s.preset}"
        else -> "Acceso: regolato a mano"
    }) { nav.apri(Destinazione.Audio) }
    RigaInterruttore("Volume uniforme", "Tutti i brani allo stesso livello, dal volume dichiarato da YouTube.", s.volumeUniforme) { cambia(s.copy(volumeUniforme = it)) }
    RigaInterruttore("Compressione leggera", "Avvicina i passaggi piano e forte: utile in auto.", s.compressione) { cambia(s.copy(compressione = it)) }
    Text("Passaggio tra i brani", style = tema.stileTesto(16.sp, FontWeight.SemiBold), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0, 2, 4, 6, 8, 10).forEach { sec ->
            val scelto = s.dissolvenzaSecondi == sec
            Text(if (sec == 0) "Senza pause" else "$sec s", style = tema.stileTesto(13.sp, FontWeight.SemiBold, if (scelto) tema.colori.suChiaro else tema.colori.testo),
                modifier = Modifier.clip(tema.forme.piccola).background(if (scelto) tema.colori.accento else tema.colori.pannello)
                    .selectable(scelto, role = Role.RadioButton) { cambia(s.copy(dissolvenzaSecondi = sec)) }.padding(horizontal = 12.dp, vertical = 10.dp))
        }
    }
    Nota("Con i secondi, il brano che finisce sfuma mentre entra il successivo.")
}

@Composable
private fun SezioneRadio() {
    val r = LocalRiproduzione.current ?: return
    val modo by r.modoRadio.collectAsState(initial = ModoRadio.GENERE)
    Sezione("Radio e coda")
    Nota("Quando i brani in coda finiscono, la musica continua con:")
    RigaScelta("Stesso genere", "Brani simili di artisti diversi, alternati. La scelta di partenza.", modo == ModoRadio.GENERE) { r.cambiaModoRadio(ModoRadio.GENERE) }
    RigaScelta("Stesso artista", "Altri brani e altri album dello stesso artista.", modo == ModoRadio.ARTISTA) { r.cambiaModoRadio(ModoRadio.ARTISTA) }
    RigaScelta("Spenta", "A fine coda la musica si ferma.", modo == ModoRadio.SPENTA) { r.cambiaModoRadio(ModoRadio.SPENTA) }
    Nota("Lo stesso si sceglie in alto nella Coda, dove i brani suggeriti stanno sotto «Dalla radio».")
}

@Composable
private fun SezioneScaricamenti() {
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
        else "$scaricati brani scaricati, %.0f MB sul telefono.".format(byte / 1_000_000.0))
    if (inAttesa > 0) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$inAttesa ancora da scaricare.", style = LocalTema.current.stileTesto(13.sp, FontWeight.Normal, LocalTema.current.colori.testoTenue), modifier = Modifier.weight(1f))
        AzioneTesto("Riprova i mancanti") { Archivio.avviaLavoro(ctx, sostituisci = true) }
    }
}

/** Copia di sicurezza (solo ripristino su un telefono nuovo: decisione di Claudio del 26/11) e Spotify. */
@Composable
private fun SezioneLibreria() {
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
                val testo = Copia.esporta(app.db, BuildConfig.VERSION_NAME)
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
                when (val e = Copia.ripristina(app.db, t)) {
                    is EsitoRipristino.Fatto -> {
                        if (e.daRiscaricare > 0) Archivio.avviaLavoro(ctx)
                        "Libreria ripristinata: ${e.brani} brani, ${e.playlist} playlist, ${e.preferiti} preferiti." +
                            if (e.daRiscaricare > 0) " I ${e.daRiscaricare} brani scaricati si riscaricano in sottofondo (circa ${e.mbDaRiscaricare} MB), con i loro numeri ${Marchio.SIGLA}." else ""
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

/**
 * SoundCloud dal profilo pubblico (26/11): nome o link, poi "Mi piace" e playlist arrivano in Libreria. Niente
 * password e niente pagina di accesso, quindi niente da bloccarsi.
 */
@Composable
private fun PannelloSoundCloud() {
    val ctx = LocalContext.current
    val tema = LocalTema.current
    val sc by it.fonoteca.account.SoundCloudProfilo.stato.collectAsState()
    var testo by remember { mutableStateOf("") }
    Pannello(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("SOUNDCLOUD", style = tema.stileEtichetta(10.sp, tema.colori.testoTenue))
            if (sc.collegato) {
                Text(sc.inCorso ?: "Collegato a ${sc.nome}: ${sc.miPiace} Mi piace e ${sc.playlist} playlist in Libreria, tra le seguite.",
                    style = tema.stileTesto(13.5.sp, FontWeight.Normal), modifier = Modifier.padding(vertical = 4.dp))
                Row(Modifier.offset(x = (-8).dp)) {
                    if (sc.inCorso == null) {
                        AzioneTesto("Aggiorna", icona = Icone.ripeti) { it.fonoteca.account.SoundCloudProfilo.aggiorna(ctx) }
                        AzioneTesto("Scollega") { it.fonoteca.account.SoundCloudProfilo.scollega(ctx) }
                    }
                }
            } else {
                Text("Scrivi il nome del tuo profilo o incolla il suo link: i tuoi Mi piace e le playlist pubbliche arrivano in Libreria. Non serve la password.",
                    style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = testo, onValueChange = { testo = it }, singleLine = true,
                        textStyle = tema.stileTesto(15.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(tema.colori.accento),
                        modifier = Modifier.weight(1f).clip(tema.forme.tasto).background(tema.colori.fondo.copy(alpha = 0.6f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        decorationBox = { campo -> if (testo.isEmpty()) Text("nome o link del profilo", style = tema.stileTesto(15.sp, colore = tema.colori.testoTenue)); campo() },
                    )
                    Spacer(Modifier.width(8.dp))
                    if (sc.inCorso == null) AzioneTesto("Collega", primaria = true) { if (testo.isNotBlank()) it.fonoteca.account.SoundCloudProfilo.collega(ctx, testo) }
                }
                sc.inCorso?.let { Nota(it) }
            }
            sc.errore?.let { Text(it, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.accento2), modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}

/** Se l'accesso a YouTube Music non è riuscito: le tappe dell'ultimo tentativo, da mandare in una schermata. */
@Composable
private fun DiarioAccesso() {
    val account by it.fonoteca.account.Account.stato.collectAsState()
    val salvato by it.fonoteca.account.Account.diario.collectAsState()
    val diario = salvato ?: return
    if (account.collegato && !account.daRicollegare) return
    var aperto by remember { mutableStateOf(false) }
    RigaApri("Ultimo tentativo di accesso", if (aperto) "Tocca per chiudere" else "Le tappe, senza password né chiavi: utili se l'accesso non riesce") { aperto = !aperto }
    if (aperto) Text(diario, style = androidx.compose.ui.text.TextStyle(fontFamily = it.fonoteca.ui.tema.Caratteri.jetbrainsMono, fontSize = 11.sp, color = LocalTema.current.colori.testoTenue), modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun SezioneAggiornamenti() {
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
private fun SezioneSchermoSpento() {
    var guida by remember { mutableStateOf(false) }
    Sezione("Musica a schermo spento")
    RigaApri("Se la musica si ferma quando spegni lo schermo", "Cosa cambiare sul telefono (Xiaomi, Redmi, POCO e altri).") { guida = true }
    if (guida) it.fonoteca.ui.GuidaBatteria(forzata = true) { guida = false }
}

@Composable
private fun SezioneInformazioni() {
    val vigile = Rete.vigile
    // Si rilegge ogni volta che la pagina si ricompone: basta per uno stato che cambia ogni qualche minuto.
    val pausa = vigile.pausaFinoA.takeIf { vigile.inPausa }
    Sezione("Informazioni")
    Nota("${Marchio.NOME} ${BuildConfig.VERSION_NAME}: la tua musica da YouTube Music e SoundCloud, senza pubblicità.")
    Nota(if (pausa == null) "YouTube: tutto regolare. Richieste da quando hai aperto l'app: ${vigile.passate}."
        else "YouTube ha chiesto una pausa a questa rete: riprendo alle %tR.".format(java.util.Date(pausa)))
}
