package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.ServiziApp
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.Avvisatore
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.LocalPartiPiattaforma
import it.fonoteca.ui.PartiPiattaforma
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.RadiceTema
import kotlinx.coroutines.delay

/**
 * Le pagine e le sezioni che esistono su una sola piattaforma: sul PC per ora nessuna (Importa da Spotify, accesso a
 * YouTube Music, scaricamenti, copia di sicurezza, aggiornamenti, schermo spento, galleria). Una sola istanza: un valore
 * nuovo a ogni ricomposizione farebbe ricomporre tutto l'albero.
 */
val PARTI_PC = PartiPiattaforma(
    importaSpotify = null, accessoYtm = null, sezioneScaricamenti = null, sezioneLibreria = null,
    sezioneAggiornamenti = null, sezioneSchermoSpento = null, sceltaImmagine = null,
)

/** Senza lettore la musica non muove gli sfondi; una funzione sola per lo stesso motivo di [PARTI_PC]. */
private val SENZA_LIVELLO: () -> Float = { 0f }

/**
 * La radice della finestra, come setContent in MainActivity: temi, servizi, avvisi e parti della piattaforma. Niente
 * lettore finché non c'è LettorePc: con LocalRiproduzione null le schermate comuni reggono (comandi spenti, niente mini
 * player). La usa anche lo strumento delle foto, così le foto mostrano la stessa radice della finestra.
 */
@Composable
fun RadicePc(servizi: ServiziApp, avvisi: Avvisatore, contenuto: @Composable () -> Unit) {
    RadiceTema(servizi.temi, animazioniDiSistemaSpente = false, livello = SENZA_LIVELLO) {
        CompositionLocalProvider(
            LocalRiproduzione provides null,
            LocalServizi provides servizi,
            LocalAvvisi provides avvisi,
            LocalPartiPiattaforma provides PARTI_PC,
            content = contenuto,
        )
    }
}

/** Gli avvisi brevi delle schermate comuni ("In coda: ..."): sul PC una riga dentro la finestra, non un Toast. */
class AvvisiFinestra : Avvisatore {
    /** [numero] distingue due avvisi uguali di fila: ognuno riparte con il suo tempo. */
    data class Avviso(val testo: String, val numero: Long)

    private var contatore = 0L
    var attuale by mutableStateOf<Avviso?>(null)
        private set

    override fun avvisa(testo: String) { attuale = Avviso(testo, ++contatore) }

    fun chiudi(avviso: Avviso) { if (attuale == avviso) attuale = null }

    companion object { const val DURATA_MS = 2_500L }
}

/** L'avviso in basso al centro, sopra il contenuto; sparisce da solo. */
@Composable
fun AvvisoInBasso(avvisi: AvvisiFinestra, modifier: Modifier = Modifier) {
    val avviso = avvisi.attuale ?: return
    val tema = LocalTema.current
    LaunchedEffect(avviso) { delay(AvvisiFinestra.DURATA_MS); avvisi.chiudi(avviso) }
    Box(
        modifier.padding(bottom = 24.dp, start = 16.dp, end = 16.dp).widthIn(max = 520.dp)
            .clip(tema.forme.pannello).background(tema.colori.pannello).border(1.dp, tema.colori.bordo, tema.forme.pannello)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) { Text(avviso.testo, style = tema.stileTesto(14.sp), textAlign = TextAlign.Center) }
}
