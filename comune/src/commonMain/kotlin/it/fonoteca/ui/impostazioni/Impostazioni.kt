package it.fonoteca.ui.impostazioni

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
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
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.Marchio
import it.fonoteca.dati.ImpostazioniAudio
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.player.audio.Preset
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.LocalPartiPiattaforma
import it.fonoteca.ui.LocalTestiPiattaforma
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.schermate.Interruttore
import it.fonoteca.ui.tema.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Le impostazioni in un posto solo (piano del 26/11, punto 6; decisione di Claudio: una pagina sola divisa in sezioni).
 * Tutto quello che si sceglie con un tocco sta qui; il catalogo dei temi e l'equalizzatore, che hanno bisogno di
 * spazio, si aprono da qui con una riga. Le sezioni di una sola piattaforma (sul telefono scaricamenti, copia di
 * sicurezza, aggiornamenti e schermo spento) arrivano dalle parti di piattaforma e restano nei loro punti.
 * Con [suSoundCloud] (sul PC, "Collega" di SoundCloud dalla Libreria) la pagina si apre già scorsa al pannello
 * SoundCloud, poi lo dice a [scorsa]: chi l'ha chiesto spegne la richiesta, così tornando qui si riparte dall'alto.
 */
@Composable
fun SchermataImpostazioni(suSoundCloud: Boolean = false, scorsa: () -> Unit = {}) {
    val nav = LocalNavigazione.current
    val parti = LocalPartiPiattaforma.current
    val scorrimento = rememberScrollState()
    // Dove comincia il pannello SoundCloud nella colonna che scorre (solo se lo si è chiesto).
    var cimaSoundCloud by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(suSoundCloud) {
        if (!suSoundCloud) return@LaunchedEffect
        // Le scelte salvate arrivano dopo il primo disegno e allungano le sezioni sopra: si segue il pannello finché
        // resta fermo per [FERMO_MS] di fotogrammi, poi la richiesta si spegne.
        snapshotFlow { cimaSoundCloud }.filterNotNull().collectLatest { cima ->
            scorrimento.scrollTo(cima)
            val inizio = withFrameMillis { it }
            while (withFrameMillis { it } - inizio < FERMO_MS) Unit
            scorsa()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TastoIcona(Icone.indietro, "Indietro", alTocco = nav.indietro)
            TitoloSchermata("Impostazioni", pagina = "P900")
        }
        CompositionLocalProvider(LocalScorrimentoImpostazioni provides scorrimento) {
        Column(Modifier.fillMaxSize().verticalScroll(scorrimento).padding(horizontal = 16.dp)) {
            SezioneAspetto()
            SezioneAudio()
            SezioneRadio()
            parti.sezioneScaricamenti?.invoke()
            parti.sezioneLibreria?.invoke()
            Sezione("Account")
            it.fonoteca.ui.libreria.PannelloAccount()
            DiarioAccesso()
            // Un segno alto zero subito sopra il pannello, solo quando serve: il telefono non ha niente in più.
            if (suSoundCloud) Spacer(Modifier.onPlaced { cimaSoundCloud = it.positionInParent().y.roundToInt() })
            PannelloSoundCloud()
            parti.sezioneAggiornamenti?.invoke()
            parti.sezioneSchermoSpento?.invoke()
            parti.sezioneFinestra?.invoke()
            parti.sezioneAllineamento?.invoke()
            SezioneInformazioni()
            Spacer(Modifier.height(32.dp))
        }
        }
    }
}

/** Lo scorrimento della pagina, per le sezioni che vogliono essere portate in vista (Telefono e PC dalla notifica). */
val LocalScorrimentoImpostazioni = staticCompositionLocalOf<ScrollState?> { null }

/** Quanto il pannello SoundCloud resta fermo, aprendo la pagina scorsa, prima di lasciare lo scorrimento a chi la usa. */
private const val FERMO_MS = 300L

// ------------------------------------------------------------------ Mattoni della pagina
// Pubblici: li usano anche le sezioni di una sola piattaforma (sul telefono ImpostazioniTelefono.kt).

@Composable
fun Sezione(titolo: String) = IntestazioneSezione(titolo, modifier = Modifier.padding(top = 8.dp))

/** Una riga che apre una pagina: titolo, riassunto della scelta attuale, freccia. */
@Composable
fun RigaApri(titolo: String, riassunto: String, alTocco: () -> Unit) {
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
fun RigaInterruttore(titolo: String, spiegazione: String, acceso: Boolean, cambia: (Boolean) -> Unit) {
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
fun RigaScelta(titolo: String, spiegazione: String, scelta: Boolean, alTocco: () -> Unit) {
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
fun Nota(testo: String, accento: Boolean = false) {
    val tema = LocalTema.current
    Text(testo, style = tema.stileTesto(13.sp, FontWeight.Normal, if (accento) tema.colori.accento else tema.colori.testoTenue), modifier = Modifier.padding(vertical = 4.dp))
}

// ------------------------------------------------------------------ Sezioni

@Composable
private fun SezioneAspetto() {
    val app = LocalServizi.current
    val nav = LocalNavigazione.current
    val imp by app.temi.impostazioni.collectAsState()
    val testi = LocalTestiPiattaforma.current
    Sezione("Aspetto")
    RigaApri("Tema", when {
        imp.modo == ModoAspetto.FISSO || imp.attivi.size < 2 -> "${imp.temaFisso.nome}, fisso"
        else -> "A rotazione: ${imp.tipo.nome.lowercase()}, ${imp.attivi.size} temi"
    }) { nav.apri(Destinazione.Aspetto) }
    RigaInterruttore("Riduci animazioni", testi.riduciAnimazioni, imp.riduciAnimazioni) {
        app.temi.aggiorna(imp.copy(riduciAnimazioni = it))
    }
}

@Composable
private fun SezioneAudio() {
    val tema = LocalTema.current
    val app = LocalServizi.current
    val nav = LocalNavigazione.current
    val testi = LocalTestiPiattaforma.current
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
    RigaInterruttore("Compressione leggera", testi.compressione, s.compressione) { cambia(s.copy(compressione = it)) }
    Text("Passaggio tra i brani", style = tema.stileTesto(16.sp, FontWeight.SemiBold), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0, 2, 4, 6, 8, 10).forEach { sec ->
            val scelto = s.dissolvenzaSecondi == sec
            Text(if (sec == 0) "Senza pause" else "$sec s", style = tema.stileTesto(13.sp, FontWeight.SemiBold, if (scelto) tema.colori.suChiaro else tema.colori.testo),
                modifier = Modifier.clip(tema.forme.piccola).background(if (scelto) tema.colori.accento else tema.colori.pannello)
                    .selectable(scelto, role = Role.RadioButton) { cambia(s.copy(dissolvenzaSecondi = sec)) }.padding(horizontal = 12.dp, vertical = 10.dp))
        }
    }
    Nota("Con i secondi, il brano che finisce si abbassa piano mentre il successivo parte e si alza: per quei secondi si sentono insieme. \"Senza pause\" passa da un brano all'altro senza silenzi.")
    val spiegaPrecarica = testi.precarica ?: return
    Text("Brano dopo pronto in anticipo", style = tema.stileTesto(16.sp, FontWeight.SemiBold), modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
    it.fonoteca.dati.Precarica.entries.forEach { p -> RigaScelta(p.nome, spiegaPrecarica(p), s.precarica == p) { cambia(s.copy(precarica = p)) } }
}

@Composable
private fun SezioneRadio() {
    val r = LocalRiproduzione.current ?: return
    val modo by r.modoRadio.collectAsState(initial = ModoRadio.GENERE)
    val testi = LocalTestiPiattaforma.current
    Sezione("Radio e coda")
    Nota("Quando i brani in coda finiscono, la musica continua con:")
    ModoRadio.entries.forEach { m -> RigaScelta(m.nome, testi.modoRadio(m), modo == m) { r.cambiaModoRadio(m) } }
    Nota("Lo stesso si sceglie in alto nella Coda, dove i brani suggeriti stanno sotto «Dalla radio». Dal menu ⋯ di un brano: «Radio da questo brano».")
}

/**
 * SoundCloud dal profilo pubblico (26/11): nome o link, poi "Mi piace" e playlist arrivano in Libreria. Niente
 * password e niente pagina di accesso, quindi niente da bloccarsi.
 */
@Composable
private fun PannelloSoundCloud() {
    val soundCloud = LocalServizi.current.soundCloud
    val tema = LocalTema.current
    val sc by soundCloud.stato.collectAsState()
    var testo by remember { mutableStateOf("") }
    Pannello(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("SOUNDCLOUD", style = tema.stileEtichetta(10.sp, tema.colori.testoTenue))
            if (sc.collegato) {
                Text(sc.inCorso ?: "Collegato a ${sc.nome}: ${sc.miPiace} Mi piace e ${sc.playlist} playlist in Libreria, tra le seguite.",
                    style = tema.stileTesto(13.5.sp, FontWeight.Normal), modifier = Modifier.padding(vertical = 4.dp))
                Row(Modifier.offset(x = (-8).dp)) {
                    if (sc.inCorso == null) {
                        AzioneTesto("Aggiorna", icona = Icone.ripeti) { soundCloud.aggiorna() }
                        AzioneTesto("Scollega") { soundCloud.scollega() }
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
                    if (sc.inCorso == null) AzioneTesto("Collega", primaria = true) { if (testo.isNotBlank()) soundCloud.collega(testo) }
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
    val servizio = LocalServizi.current.account
    val account by servizio.stato.collectAsState()
    val salvato by servizio.diario.collectAsState()
    val diario = salvato ?: return
    if (account.collegato && !account.daRicollegare) return
    var aperto by remember { mutableStateOf(false) }
    val chiudi = LocalTestiPiattaforma.current.chiudiDiario
    RigaApri("Ultimo tentativo di accesso", if (aperto) chiudi else "Le tappe, senza password né chiavi: utili se l'accesso non riesce") { aperto = !aperto }
    if (aperto) Text(diario, style = androidx.compose.ui.text.TextStyle(fontFamily = it.fonoteca.ui.tema.Caratteri.jetbrainsMono, fontSize = 11.sp, color = LocalTema.current.colori.testoTenue), modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun SezioneInformazioni() {
    val versione = LocalServizi.current.versione
    val vigile = Rete.vigile
    // Si rilegge ogni volta che la pagina si ricompone: basta per uno stato che cambia ogni qualche minuto.
    val pausa = vigile.pausaFinoA.takeIf { vigile.inPausa }
    Sezione("Informazioni")
    // Il marchio accanto al nome e alla versione, nel materiale del tema.
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        MarchioCorvo(dimensione = 44.dp)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) { Nota("${Marchio.NOME} $versione: la tua musica da YouTube Music e SoundCloud, senza pubblicità.") }
    }
    Nota(if (pausa == null) "YouTube: tutto regolare. Richieste da quando hai aperto l'app: ${vigile.passate}."
        else "YouTube ha chiesto una pausa a questa rete: riprendo alle %tR.".format(java.util.Date(pausa)))
    LocalPartiPiattaforma.current.informazioniPiattaforma?.invoke()
}
