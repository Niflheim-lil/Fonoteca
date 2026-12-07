package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.Marchio
import it.fonoteca.pc.aggiornamenti.AggiornatorePc
import it.fonoteca.pc.aggiornamenti.EsitoPreparazione
import it.fonoteca.pc.aggiornamenti.TestiAggiornamentiPc
import it.fonoteca.ui.Bottone
import it.fonoteca.ui.Finestra
import it.fonoteca.ui.impostazioni.Nota
import it.fonoteca.ui.impostazioni.Sezione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.tema.LocalTema
import kotlinx.coroutines.launch

/**
 * La sezione Aggiornamenti delle Impostazioni del PC (fase 4), come SezioneAggiornamenti del telefono: versione
 * installata, "Controlla adesso" e l'esito. Se c'è una versione più nuova si apre l'avviso ([AvvisoAggiornamentoPc]).
 */
@Composable
fun SezioneAggiornamentiPc(aggiornatore: AggiornatorePc) {
    val ambito = rememberCoroutineScope()
    var esito by remember { mutableStateOf<String?>(null) }
    Sezione(TestiAggiornamentiPc.SEZIONE)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(TestiAggiornamentiPc.installata(aggiornatore.versioneInstallata), style = LocalTema.current.stileTesto(15.sp), modifier = Modifier.weight(1f))
        AzioneTesto(TestiAggiornamentiPc.CONTROLLA) {
            if (!aggiornatore.acceso) { esito = TestiAggiornamentiPc.SPENTO; return@AzioneTesto }
            esito = TestiAggiornamentiPc.CONTROLLO
            ambito.launch {
                esito = aggiornatore.cercaAdesso().fold(
                    { r -> if (r == null) TestiAggiornamentiPc.ULTIMA else { aggiornatore.trovato.value = r; TestiAggiornamentiPc.disponibile(r.versione) } },
                    { TestiAggiornamentiPc.SENZA_RETE },
                )
            }
        }
    }
    Nota(TestiAggiornamentiPc.SPIEGAZIONE)
    esito?.let { Nota(it, accento = true) }
}

/**
 * All'apertura, come AvvisoAggiornamento del telefono: si chiede a GitHub (al massimo ogni 6 ore, niente se
 * l'aggiornatore è spento) e, se c'è una versione più nuova, la finestra con le novità, "Più tardi" e "Aggiorna e
 * riavvia": l'installatore arriva con la barra di avanzamento, si controlla, si lancia e Brotify si chiude.
 */
@Composable
fun AvvisoAggiornamentoPc(aggiornatore: AggiornatorePc) {
    val tema = LocalTema.current
    val ambito = rememberCoroutineScope()
    val rilascio by aggiornatore.trovato.collectAsState()
    var avanzamento by remember { mutableStateOf<Float?>(null) }
    var errore by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(aggiornatore) { aggiornatore.controlla() }
    val r = rilascio ?: return
    Finestra({ if (avanzamento == null) aggiornatore.trovato.value = null }) {
        Text(TestiAggiornamentiPc.TITOLO, style = tema.stileTitolo(20.sp))
        Text("${Marchio.NOME} ${r.versione}", style = tema.stileTesto(14.sp, FontWeight.SemiBold, tema.colori.accento), modifier = Modifier.padding(top = 4.dp))
        if (r.note.isNotBlank()) Text(r.note, style = tema.stileTesto(14.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(top = 8.dp))
        Text(TestiAggiornamentiPc.SOPRA, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(top = 8.dp))
        avanzamento?.let { a ->
            Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(4.dp).background(tema.colori.bordo)) {
                Box(Modifier.fillMaxWidth(a).fillMaxHeight().background(tema.pennelloMateriale()))
            }
        }
        errore?.let { Text(it, style = tema.stileTesto(13.sp, colore = tema.colori.accento2), modifier = Modifier.padding(top = 8.dp)) }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            val a = avanzamento
            if (a == null) {
                Bottone(TestiAggiornamentiPc.PIU_TARDI) { aggiornatore.trovato.value = null }
                Bottone(TestiAggiornamentiPc.AGGIORNA, principale = true) {
                    errore = null; avanzamento = 0f
                    ambito.launch {
                        val esito = aggiornatore.prepara(r) { avanzamento = it }
                        avanzamento = null
                        errore = when (esito) {
                            is EsitoPreparazione.Pronto ->
                                runCatching { aggiornatore.installaERiavvia(esito.installatore) }.exceptionOrNull()?.let { TestiAggiornamentiPc.NON_PARTE }
                            is EsitoPreparazione.Scartato -> esito.motivo
                            is EsitoPreparazione.NonRiuscito -> TestiAggiornamentiPc.NON_RIUSCITO
                        }
                    }
                }
            } else Text(TestiAggiornamentiPc.avanzamento(a), style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), modifier = Modifier.padding(12.dp))
        }
    }
}
