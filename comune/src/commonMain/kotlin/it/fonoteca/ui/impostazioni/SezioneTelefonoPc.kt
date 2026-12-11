package it.fonoteca.ui.impostazioni

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.allineamento.DispositivoInSezione
import it.fonoteca.allineamento.DomandaInSezione
import it.fonoteca.allineamento.PassoAbbinamento
import it.fonoteca.allineamento.RegiaAllineamento
import it.fonoteca.allineamento.TestiAllineamento as T
import it.fonoteca.dati.CopiaAutomatica
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.Pannello
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.roundToInt

/**
 * La sezione "Telefono e PC" delle Impostazioni (fase 5, fetta Z8, parte 4 del piano), la stessa sul telefono e sul PC:
 * spiegazione, una riga per dispositivo abbinato (toccandola: Allinea adesso, Cambia nome, Togli abbinamento), le
 * domande (prima unione, freno), l'abbinamento e le copie automatiche. Tutto dentro la pagina delle Impostazioni, senza
 * finestre sopra: uscendo dalla pagina l'abbinamento si chiude (sul telefono lo sportello), ma solo dopo un attimo
 * ([RegiaAllineamento.paginaChiusa]): una rotazione del telefono ricompone la pagina e non lo interrompe.
 */
@Composable
fun SezioneTelefonoPc(regia: RegiaAllineamento) {
    val s by regia.stato.collectAsState()
    val sulPc = regia.sulPc
    // Le ore relative ("adesso", "oggi alle") si rinfrescano da sole.
    var adesso by remember { mutableLongStateOf(regia.adesso()) }
    LaunchedEffect(Unit) {
        regia.aggiornaCopie()
        while (true) {
            delay(RINFRESCO_MS)
            adesso = regia.adesso()
        }
    }
    DisposableEffect(regia) {
        regia.paginaAperta()
        onDispose { regia.paginaChiusa() }
    }
    PortaInVista(regia)
    Sezione(T.TITOLO)
    Nota(T.SPIEGAZIONE)
    s.messaggio?.let { Nota(it, accento = true) }
    var aperto by remember { mutableStateOf<String?>(null) }
    s.dispositivi.forEach { d ->
        // Una prima unione rimandata ("Non ora"): toccando la riga si rivede l'anteprima, poi le azioni.
        val tocca = if (d.domanda is DomandaInSezione.PrimaUnione && d.domandaNascosta) {
            { regia.riapri(d.id) }
        } else {
            { aperto = if (aperto == d.id) null else d.id }
        }
        RigaDispositivo(d, adesso, aperto == d.id, tocca, regia)
    }
    s.dispositivi.forEach { d ->
        val domanda = d.domanda
        if (domanda != null && !d.domandaNascosta) PannelloDomanda(d, domanda, sulPc, regia)
    }
    // Solo sul telefono: il suo indirizzo, da scrivere sul PC se la rete blocca la ricerca (0.10.1).
    val indirizzo by regia.piattaforma.indirizzoQui.collectAsState()
    // Anche se ne manca uno solo (11/12): «TIMBALLO» non raggiungibile con «Biscotto» collegato non diceva niente.
    val lontani = s.dispositivi.filter { !it.raggiungibile }.map { it.nome }
    NonSiVedono(lontani.isNotEmpty(), indirizzo = indirizzo,
        testo = if (lontani.size == s.dispositivi.size) T.RETE + (if (sulPc) "" else " " + T.nonSiVedono(lontani, sulPc = false)) else T.nonSiVedono(lontani, sulPc))
    val passo = s.abbinamento
    if (passo == null) {
        // Sul PC il tasto parte dal margine del testo; sul telefono resta come gli altri tasti delle Impostazioni.
        Row(Modifier.offset(x = if (sulPc) 0.dp else (-8).dp)) {
            AzioneTesto(if (sulPc) T.ABBINA_UN_TELEFONO else T.ABBINA_UN_PC, primaria = true) { regia.piattaforma.apriAbbinamento() }
        }
    } else {
        PannelloAbbinamento(passo, s.nomeQui, sulPc, regia, indirizzo)
    }
    ElencoCopie(s.copie, s.dispositivi.isEmpty(), adesso, regia)
}

/**
 * Aperta dalla notifica del freno (sul telefono): la pagina scorre finché il titolo della sezione è in alto, come per il
 * pannello SoundCloud (un segno alto zero sopra la sezione, poi [ScrollState.scrollTo]). Le sezioni sopra possono
 * allungarsi mentre arrivano i loro dati, quindi si segue il segno finché resta fermo per [FERMO_IN_VISTA_MS].
 */
@Composable
private fun PortaInVista(regia: RegiaAllineamento) {
    val scorrimento = LocalScorrimentoImpostazioni.current
    var cima by remember { mutableStateOf<Int?>(null) }
    val mostra by regia.mostraSezione.collectAsState()
    LaunchedEffect(mostra, scorrimento) {
        if (!mostra) return@LaunchedEffect
        if (scorrimento == null) return@LaunchedEffect regia.sezioneMostrata()
        snapshotFlow { cima }.filterNotNull().collectLatest { c ->
            scorrimento.scrollTo(c)
            val inizio = withFrameMillis { it }
            while (withFrameMillis { it } - inizio < FERMO_IN_VISTA_MS) Unit
            regia.sezioneMostrata()
        }
    }
    Spacer(Modifier.onPlaced { cima = it.positionInParent().y.roundToInt() })
}

/**
 * Il messaggio della rete, solo se dura: all'apertura il PC ha bisogno di qualche secondo per trovare il telefono. Sul
 * telefono, con la porta accesa, segue il suo [indirizzo] da scrivere sul PC.
 */
@Composable
private fun NonSiVedono(attivo: Boolean, dopoMs: Long = ATTESA_RETE_MS, indirizzo: String? = null, testo: String = T.RETE) {
    var mostra by remember { mutableStateOf(false) }
    LaunchedEffect(attivo) {
        mostra = false
        if (attivo) {
            delay(dopoMs)
            mostra = true
        }
    }
    if (attivo && mostra) {
        Nota(testo)
        indirizzo?.let { Testo(T.indirizzoQuestoTelefono(it)) }
    }
}

@Composable
private fun RigaDispositivo(d: DispositivoInSezione, adesso: Long, aperto: Boolean, tocca: () -> Unit, regia: RegiaAllineamento) {
    val tema = LocalTema.current
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = d.nome, onClick = tocca).padding(vertical = 10.dp)) {
        Text(T.nome(d.nome), style = tema.stileTesto(16.sp, FontWeight.SemiBold))
        Text(T.stato(d, adesso), style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue))
        d.avviso?.let { Text(it, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.accento), modifier = Modifier.padding(top = 2.dp)) }
    }
    if (aperto) AzioniDispositivo(d, regia)
}

/**
 * Toccando un dispositivo abbinato: [Allinea adesso] [Cambia nome] [Togli abbinamento], con la conferma di "Togli". I
 * tre tasti vanno a capo quando non stanno in una riga (telefono stretto, caratteri larghi di Segnale): nessun testo tagliato.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AzioniDispositivo(d: DispositivoInSezione, regia: RegiaAllineamento) {
    var modo by remember(d.id) { mutableStateOf(ModoAzioni.TASTI) }
    var nota by remember(d.id) { mutableStateOf<String?>(null) }
    RiquadroSezione {
        when (modo) {
            ModoAzioni.TASTI -> {
                FlowRow(Modifier.offset(x = if (regia.sulPc) 0.dp else (-8).dp)) {
                    AzioneTesto(T.ALLINEA_ADESSO) {
                        regia.piattaforma.allineaAdesso(d.id)
                        nota = if (d.raggiungibile) null else T.nonRaggiungibileAdesso(d.nome)
                    }
                    // Solo sul PC (0.10.1): il telefono che la ricerca non trova più, all'indirizzo scritto a mano.
                    if (regia.sulPc) AzioneTesto(T.SCRIVI_L_INDIRIZZO) { modo = ModoAzioni.INDIRIZZO }
                    AzioneTesto(T.CAMBIA_NOME) { modo = ModoAzioni.NOME }
                    AzioneTesto(T.TOGLI_ABBINAMENTO) { modo = ModoAzioni.TOGLI }
                }
                nota?.let { Nota(it) }
            }
            ModoAzioni.NOME -> CampoNome(d.nome, fatto = { nuovo -> nuovo?.let { regia.piattaforma.rinomina(d.id, it) }; modo = ModoAzioni.TASTI })
            ModoAzioni.INDIRIZZO -> CampoIndirizzo(
                T.DOVE_INDIRIZZO_ABBINATO,
                collega = { testo -> regia.piattaforma.scriviIndirizzo(d.id, testo).also { if (it == null) modo = ModoAzioni.TASTI } },
                annulla = { modo = ModoAzioni.TASTI },
            )
            ModoAzioni.TOGLI -> {
                Testo(T.togliDomanda(d.nome))
                Row(Modifier.offset(x = if (regia.sulPc) 0.dp else (-8).dp)) {
                    AzioneTesto(T.TOGLI, primaria = true) { regia.piattaforma.togli(d.id) }
                    AzioneTesto(T.ANNULLA) { modo = ModoAzioni.TASTI }
                }
            }
        }
    }
}

private enum class ModoAzioni { TASTI, NOME, TOGLI, INDIRIZZO }

@Composable
private fun PannelloDomanda(d: DispositivoInSezione, domanda: DomandaInSezione, sulPc: Boolean, regia: RegiaAllineamento) {
    val tema = LocalTema.current
    RiquadroSezione {
        when (domanda) {
            is DomandaInSezione.PrimaUnione -> {
                Text(T.primaUnioneCon(d.nome), style = tema.stileTesto(16.sp, FontWeight.SemiBold))
                T.anteprima(domanda.anteprima).forEach { Testo(it) }
                Testo(T.PRIMA_DI_UNIRE)
                Row(Modifier.offset(x = if (regia.sulPc) 0.dp else (-8).dp)) {
                    AzioneTesto(T.UNISCI, primaria = true) { regia.unisci(d.id) }
                    AzioneTesto(T.NON_ORA) { regia.nonOra(d.id) }
                }
            }
            is DomandaInSezione.Freno -> {
                Testo(T.freno(domanda.domanda.cancellazioni, sulPc))
                Row(Modifier.offset(x = if (regia.sulPc) 0.dp else (-8).dp)) {
                    AzioneTesto(T.SI_TOGLI) { regia.rispondiFreno(d.id, togli = true) }
                    AzioneTesto(T.NO_TIENILI, primaria = true) { regia.rispondiFreno(d.id, togli = false) }
                }
            }
        }
    }
}

/** L'abbinamento, sul PC (telefoni pronti, codice grande) o sul telefono (nome, campo del codice). */
@Composable
private fun PannelloAbbinamento(passo: PassoAbbinamento, nomeQui: String, sulPc: Boolean, regia: RegiaAllineamento, indirizzo: String?) {
    val tema = LocalTema.current
    val p = regia.piattaforma
    var cambiaNome by remember { mutableStateOf(false) }
    RiquadroSezione {
        Testo(if (sulPc) T.ISTRUZIONI_PC else T.ISTRUZIONI_TELEFONO)
        if (cambiaNome) {
            CampoNome(nomeQui, fatto = { nuovo -> nuovo?.let(p::cambiaNomeQui); cambiaNome = false })
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (sulPc) T.questoPc(nomeQui) else T.questoTelefono(nomeQui), style = tema.stileTesto(14.sp, FontWeight.Normal), modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                AzioneTesto(T.CAMBIA_NOME) { cambiaNome = true }
            }
        }
        when (passo) {
            is PassoAbbinamento.CercaTelefoni -> {
                Text(T.TELEFONI_PRONTI, style = tema.stileTesto(15.sp, FontWeight.SemiBold), modifier = Modifier.padding(top = 6.dp))
                if (passo.pronti.isEmpty()) Nota(T.NESSUN_TELEFONO_PRONTO)
                passo.pronti.forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(T.nome(t.nome), style = tema.stileTesto(15.sp), modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(8.dp))
                        AzioneTesto(T.SCEGLI, primaria = true) { p.scegli(t.id) }
                    }
                }
                NonSiVedono(passo.pronti.isEmpty(), ATTESA_PRONTI_MS)
                if (sulPc) IndirizzoAMano(p::abbinaAllIndirizzo)
            }
            is PassoAbbinamento.MostraCodice -> {
                passo.errore?.let { Nota(it, accento = true) }
                Text(T.codiceGrande(passo.cifre), style = tema.stileTitolo(44.sp), modifier = Modifier.padding(vertical = 8.dp))
                Testo(T.SCRIVILO)
            }
            is PassoAbbinamento.AttesaPc -> {
                passo.errore?.let { Nota(it, accento = true) }
                indirizzo?.let { Testo(T.indirizzoQuestoTelefono(it)) }
                Nota(T.IN_ATTESA_DEL_PC)
                NonSiVedono(true, ATTESA_PC_MS)
            }
            is PassoAbbinamento.ScriviCodice -> {
                passo.errore?.let { Nota(it, accento = true) }
                Testo(T.pcVuoleAbbinarsi(passo.nomePc))
                CampoCodice(passo.inProva, p::scriviCodice)
            }
            is PassoAbbinamento.Riuscito -> Nota(T.abbinato(passo.nome), accento = true)
            is PassoAbbinamento.Fermo -> Nota(passo.testo, accento = true)
        }
        Nota(T.RETE_CONDIVISA)
        Row(Modifier.offset(x = if (regia.sulPc) 0.dp else (-8).dp)) {
            val finito = passo is PassoAbbinamento.Riuscito || passo is PassoAbbinamento.Fermo
            AzioneTesto(if (finito) T.FINE else T.ANNULLA) { p.chiudiAbbinamento() }
        }
    }
}

/** Il campo delle 6 cifre: solo numeri, al massimo 6; "Abbina" solo con 6 cifre. */
@Composable
private fun CampoCodice(inProva: Boolean, abbina: (String) -> Unit) {
    val tema = LocalTema.current
    var cifre by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        BasicTextField(
            value = cifre, onValueChange = { nuovo -> cifre = nuovo.filter { it in '0'..'9' }.take(6) }, singleLine = true,
            textStyle = tema.stileTesto(22.sp, FontWeight.SemiBold), cursorBrush = SolidColor(tema.colori.accento),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.widthIn(min = 140.dp, max = 180.dp).clip(tema.forme.tasto).background(tema.colori.fondo.copy(alpha = 0.6f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { campo -> if (cifre.isEmpty()) Text("_ _ _ _ _ _", style = tema.stileTesto(22.sp, colore = tema.colori.testoTenue)); campo() },
        )
        Spacer(Modifier.width(8.dp))
        if (inProva) Nota(T.UN_MOMENTO)
        else AzioneTesto(T.ABBINA, primaria = true) {
            if (cifre.length == 6) {
                abbina(cifre)
                cifre = ""
            }
        }
    }
}

/** PC (0.10.1): "Non lo trovi? Scrivi l'indirizzo", per le reti che bloccano la ricerca; toccandolo il campo. */
@Composable
private fun IndirizzoAMano(collega: (String) -> String?) {
    var aperto by remember { mutableStateOf(false) }
    if (aperto) CampoIndirizzo(T.DOVE_INDIRIZZO_ABBINA, collega, annulla = { aperto = false })
    else AzioneTesto(T.NON_LO_TROVI) { aperto = true }
}

/** Il campo "a.b.c.d:porta" con [Collega]: [collega] restituisce il testo dell'errore, o null se parte. */
@Composable
private fun CampoIndirizzo(spiegazione: String, collega: (String) -> String?, annulla: () -> Unit) {
    val tema = LocalTema.current
    var testo by remember { mutableStateOf("") }
    var errore by remember { mutableStateOf<String?>(null) }
    Testo(spiegazione)
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = testo, onValueChange = { testo = it.take(32); errore = null }, singleLine = true,
            textStyle = tema.stileTesto(15.sp), cursorBrush = SolidColor(tema.colori.accento),
            modifier = Modifier.widthIn(min = 200.dp, max = 260.dp).clip(tema.forme.tasto).background(tema.colori.fondo.copy(alpha = 0.6f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { campo -> if (testo.isEmpty()) Text(T.ESEMPIO_INDIRIZZO, style = tema.stileTesto(15.sp, colore = tema.colori.testoTenue)); campo() },
        )
        Spacer(Modifier.width(8.dp))
        AzioneTesto(T.COLLEGA, primaria = true) { errore = collega(testo) }
        AzioneTesto(T.ANNULLA, alTocco = annulla)
    }
    errore?.let { Nota(it, accento = true) }
}

/** Un nome nuovo (di questo dispositivo o di uno abbinato): [fatto] riceve null se si annulla. */
@Composable
private fun CampoNome(iniziale: String, fatto: (String?) -> Unit) {
    val tema = LocalTema.current
    var testo by remember { mutableStateOf(iniziale) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = testo, onValueChange = { testo = it.take(64) }, singleLine = true,
            textStyle = tema.stileTesto(15.sp), cursorBrush = SolidColor(tema.colori.accento),
            modifier = Modifier.weight(1f).clip(tema.forme.tasto).background(tema.colori.fondo.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 10.dp),
        )
        AzioneTesto(T.SALVA, primaria = true) { fatto(testo.trim().takeIf { it.isNotEmpty() }) }
        AzioneTesto(T.ANNULLA) { fatto(null) }
    }
}

/** Le copie automatiche: elenco con data, [Torna a questa copia] solo senza abbinamenti (due conferme), sul PC [Apri la cartella]. */
@Composable
private fun ElencoCopie(copie: List<CopiaAutomatica>, senzaAbbinamenti: Boolean, adesso: Long, regia: RegiaAllineamento) {
    val tema = LocalTema.current
    var scelta by remember { mutableStateOf<CopiaAutomatica?>(null) }
    var seconda by remember { mutableStateOf(false) }
    Text(T.COPIE_AUTOMATICHE, style = tema.stileTesto(16.sp, FontWeight.SemiBold), modifier = Modifier.padding(top = 10.dp))
    Nota(T.COPIE_SPIEGAZIONE)
    if (copie.isEmpty()) Nota(T.NESSUNA_COPIA)
    copie.forEach { c ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(T.copia(c, adesso), style = tema.stileTesto(14.sp, FontWeight.Normal), modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            if (senzaAbbinamenti && scelta == null) AzioneTesto(T.TORNA_A_QUESTA_COPIA) { scelta = c; seconda = false }
        }
        if (scelta == c) RiquadroSezione {
            Testo(if (seconda) T.TORNA_SICURO else T.tornaDomanda(c, adesso))
            Row(Modifier.offset(x = if (regia.sulPc) 0.dp else (-8).dp)) {
                AzioneTesto(if (seconda) T.SI_TORNA else T.TORNA, primaria = true) {
                    if (!seconda) seconda = true else { regia.tornaACopia(c); scelta = null }
                }
                AzioneTesto(T.ANNULLA) { scelta = null }
            }
        }
    }
    if (copie.isNotEmpty() && !senzaAbbinamenti) Nota(T.SOLO_SENZA_ABBINAMENTI)
    // Solo sul PC: il tasto parte dal margine del testo, come "Abbina un telefono".
    regia.piattaforma.apriCartellaCopie?.let { apri -> AzioneTesto(T.APRI_LA_CARTELLA, alTocco = apri) }
}

@Composable
private fun RiquadroSezione(contenuto: @Composable ColumnScope.() -> Unit) {
    Pannello(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), content = contenuto)
    }
}

@Composable
private fun Testo(testo: String) {
    val tema = LocalTema.current
    Text(testo, style = tema.stileTesto(14.sp, FontWeight.Normal), modifier = Modifier.padding(vertical = 3.dp))
}

private const val RINFRESCO_MS = 30_000L

private const val FERMO_IN_VISTA_MS = 400L

/** Dopo quanto, senza nessun dispositivo raggiungibile, si dice che non si vedono. */
private const val ATTESA_RETE_MS = 20_000L

/** Sul PC: dopo quanto senza telefoni pronti. */
private const val ATTESA_PRONTI_MS = 15_000L

/** Sul telefono: dopo quanto senza che un PC chiami. */
private const val ATTESA_PC_MS = 30_000L
