package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.pc.AccountPc
import it.fonoteca.pc.accesso.FaseAccesso
import it.fonoteca.pc.accesso.GiroAccesso
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.tema.Caratteri
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.Pannello

/**
 * La pagina di accesso a YouTube Music del PC (fase 3, X3), aperta dalle schermate comuni (Libreria, Impostazioni):
 * sul PC l'account dei servizi è sempre [AccountPc]. Il giro vive quanto la pagina: uscendo, la finestra di accesso
 * si chiude.
 */
@Composable
fun SchermataAccessoPc() {
    val account = LocalServizi.current.account as? AccountPc ?: return
    val ambito = rememberCoroutineScope()
    val giro = remember(account) { GiroAccesso(account.collegamento, ambito) }
    PaginaAccessoPc(giro)
}

/**
 * La pagina con la struttura di quella del telefono (ui/account/Accesso.kt) senza il browser dentro: la spiegazione,
 * "Apri l'accesso" (la finestra di Edge o Chrome, o quella di Brotify se non partono o se Google le rifiuta), lo stato
 * dell'attesa con Annulla (con Edge o Chrome: chiudi la finestra dopo l'accesso, poi "leggo la chiave"), "Collego
 * l'account…", il riquadro di errore con Riprova e Indietro (e la finestra di Brotify dopo la strada A, o la chiave da
 * incollare in evidenza se Google ha rifiutato anche lei), le tappe del tentativo e, sotto, la voce discreta per
 * incollare la chiave a mano. Al successo torna indietro come il telefono. [incollaAperta]: solo per le foto, con il
 * campo già aperto.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaginaAccessoPc(giro: GiroAccesso, incollaAperta: Boolean = false) {
    val tema = LocalTema.current
    val nav = LocalNavigazione.current
    val fase by giro.fase.collectAsState()
    val tappe by giro.tappe.collectAsState()
    var incolla by remember { mutableStateOf(incollaAperta) }
    var chiave by remember { mutableStateOf("") }
    val tenue = tema.stileTesto(13.5.sp, FontWeight.Normal, tema.colori.testoTenue)
    DisposableEffect(giro) { onDispose { giro.chiudi() } }
    LaunchedEffect(fase) { if (fase == FaseAccesso.Collegato) nav.indietro() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)) {
            Column(Modifier.widthIn(max = 640.dp)) {
                Text(TestiAccessoPc.ETICHETTA, style = tema.stileEtichetta(10.sp, tema.colori.accento))
                Text(TestiAccessoPc.TITOLO, style = tema.stileTitolo(26.sp))
                Spacer(Modifier.height(10.dp))
                Text(TestiAccessoPc.SPIEGAZIONE, style = tenue)
                Spacer(Modifier.height(14.dp))
                when (val f = fase) {
                    is FaseAccesso.InAttesa -> {
                        f.nota?.let { Text(it, style = tema.stileTesto(14.sp, FontWeight.Normal), modifier = Modifier.padding(bottom = 8.dp)) }
                        Text(TestiAccessoPc.attesa(f.dove), style = tema.stileTesto(15.sp, FontWeight.SemiBold))
                        // Edge o Chrome li chiude chi accede; la finestra di Brotify si chiude da sola.
                        val come = if (!f.chiudiTu) TestiAccessoPc.IN_ATTESA else f.dove?.let(TestiAccessoPc::chiudiTu)
                        come?.let { Text(it, style = tenue, modifier = Modifier.padding(vertical = 6.dp)) }
                        AzioneTesto(TestiAccessoPc.ANNULLA) { giro.annulla() }
                    }
                    is FaseAccesso.Leggo -> {
                        Text(TestiAccessoPc.leggo(f.dove), style = tema.stileTesto(15.sp, FontWeight.SemiBold))
                        AzioneTesto(TestiAccessoPc.ANNULLA) { giro.annulla() }
                    }
                    FaseAccesso.Collego, FaseAccesso.Collegato ->
                        Text(TestiAccessoPc.COLLEGO, style = tema.stileTesto(15.sp, FontWeight.SemiBold))
                    FaseAccesso.Pronta, is FaseAccesso.Errore -> AzioneTesto(TestiAccessoPc.APRI, primaria = true) { giro.apri() }
                }
                if (tappe.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Text(TestiAccessoPc.TAPPE, style = tema.stileEtichetta(10.sp))
                    Text(tappe.joinToString("\n"), style = TextStyle(fontFamily = Caratteri.jetbrainsMono, fontSize = 11.sp, color = tema.colori.testoTenue),
                        modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(24.dp))
                // La strada C, discreta: una riga tenue che apre il campo.
                Text(TestiAccessoPc.INCOLLA, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue),
                    modifier = Modifier.clickable(role = Role.Button) { incolla = !incolla }.padding(vertical = 8.dp))
                if (incolla) {
                    Text(TestiAccessoPc.COME_INCOLLARE, style = tenue, modifier = Modifier.padding(bottom = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // La chiave è un segreto: nel campo non si legge, come una password.
                        BasicTextField(
                            value = chiave, onValueChange = { chiave = it }, singleLine = true,
                            textStyle = tema.stileTesto(14.sp), cursorBrush = SolidColor(tema.colori.accento),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f).clip(tema.forme.tasto).background(tema.colori.fondo.copy(alpha = 0.6f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            decorationBox = { campo ->
                                if (chiave.isEmpty()) Text(TestiAccessoPc.CAMPO, style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue))
                                campo()
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        if (fase !is FaseAccesso.Collego) AzioneTesto(TestiAccessoPc.COLLEGA, primaria = true) { giro.incolla(chiave); chiave = "" }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
        // L'errore in un riquadro chiaro sopra la pagina, come sul telefono.
        (fase as? FaseAccesso.Errore)?.let { e ->
            // Il velo consuma i clic: la pagina oscurata sotto non si può usare.
            Box(Modifier.fillMaxSize().background(tema.colori.fondo.copy(alpha = 0.82f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.Center) {
                Pannello(Modifier.padding(24.dp).widthIn(max = 560.dp).fillMaxWidth()) {
                    Column(Modifier.padding(18.dp)) {
                        Text(TestiAccessoPc.NON_COMPLETATO, style = tema.stileTitolo(20.sp))
                        Text(e.motivo, style = tema.stileTesto(14.sp), modifier = Modifier.padding(vertical = 8.dp))
                        // A capo nelle finestre strette: i tasti restano tutti in vista.
                        FlowRow(Modifier.offset(x = (-8).dp)) {
                            // Google ha rifiutato anche la finestra di Brotify: la chiave incollata va per prima, in evidenza.
                            if (e.incolla) AzioneTesto(TestiAccessoPc.INCOLLA_ORA, primaria = true) { giro.torna(); incolla = true }
                            AzioneTesto(TestiAccessoPc.RIPROVA) { giro.riprova() }
                            if (e.finestraB) AzioneTesto(TestiAccessoPc.FINESTRA_B) { giro.apriFinestraB() }
                            if (!e.incolla) AzioneTesto(TestiAccessoPc.INCOLLA_ORA) { giro.torna(); incolla = true }
                            AzioneTesto(TestiAccessoPc.INDIETRO) { nav.indietro() }
                        }
                    }
                }
            }
        }
    }
}
