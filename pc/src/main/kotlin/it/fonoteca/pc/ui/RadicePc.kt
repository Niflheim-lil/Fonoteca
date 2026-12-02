package it.fonoteca.pc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.ServiziApp
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.Avvisatore
import it.fonoteca.ui.GestoIndietro
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.LocalPartiPiattaforma
import it.fonoteca.ui.PartiPiattaforma
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.home.SchermataHome
import it.fonoteca.ui.libreria.OspiteAzioniBrano
import it.fonoteca.ui.libreria.SchermataLibreria
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.pagine.Navigazione
import it.fonoteca.ui.pagine.PaginaDestinazione
import it.fonoteca.ui.schermate.SchermataCerca
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.RadiceTema
import it.fonoteca.ui.tema.SfondoTema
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

/**
 * Navigazione provvisoria della finestra (la W2 farà il guscio vero con StatoNavigazione): una scheda e le pagine
 * aperte sopra, con le stesse regole del telefono. La pila non è salvabile, come sul telefono (Destinazione non entra
 * in un salvataggio).
 */
class NavigazionePc(schedaIniziale: Scheda = Scheda.HOME) {
    var scheda by mutableStateOf(schedaIniziale)
        private set
    val pila = mutableStateListOf<Destinazione>()
    val navigazione = Navigazione(apri = { pila.add(it) }, indietro = { togliUltima() })

    /** Scegliere una scheda svuota la pila, anche se è già quella attiva (come la barra delle schede del telefono). */
    fun scegli(s: Scheda) { scheda = s; pila.clear() }

    /** L'ingranaggio delle testate: le Impostazioni, se non sono già in cima. */
    val apriImpostazioni: () -> Unit = { if (pila.lastOrNull() != Destinazione.Impostazioni) navigazione.apri(Destinazione.Impostazioni) }

    fun togliUltima() { if (pila.isNotEmpty()) pila.removeAt(pila.lastIndex) }
}

/**
 * Il contenuto provvisorio della finestra: tre schede in alto, sotto la scheda o la pagina in cima alla pila, con lo
 * sfondo del tema e il velo del telefono. Esc (il gesto indietro della finestra) chiude solo la pagina in cima; i menu
 * e le finestre delle schermate comuni lo prendono prima, perché stanno sopra. Senza pagine aperte Esc non cambia
 * scheda: sul PC si preme anche per lasciare un campo di testo, e non deve portare via dalla ricerca (layout e W2:
 * menu e viste sovrapposte, poi la pila, poi lo schermo intero). [pagina] disegna la pagina in cima alla pila: lo
 * strumento delle foto ci mette pagine senza rete.
 */
@Composable
fun GuscioProvvisorio(nav: NavigazionePc, avvisi: AvvisiFinestra, pagina: @Composable (Destinazione) -> Unit = { PaginaDestinazione(it) }) {
    val tema = LocalTema.current
    GestoIndietro(nav.pila.isNotEmpty()) { nav.togliUltima() }
    CompositionLocalProvider(LocalNavigazione provides nav.navigazione) {
        OspiteAzioniBrano {
            Box(Modifier.fillMaxSize().background(tema.colori.fondo)) {
                SfondoTema(tema, Modifier.matchParentSize())
                Box(Modifier.matchParentSize().background(tema.colori.fondo.copy(alpha = 0.85f)))
                Column(Modifier.fillMaxSize()) {
                    SchedeInAlto(nav.scheda, nav::scegli)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val inCima = nav.pila.lastOrNull()
                        key(nav.scheda, inCima, nav.pila.size) {
                            if (inCima != null) pagina(inCima)
                            else when (nav.scheda) {
                                Scheda.HOME -> SchermataHome(nav.apriImpostazioni)
                                Scheda.CERCA -> SchermataCerca(nav.apriImpostazioni)
                                Scheda.LIBRERIA -> SchermataLibreria(nav.apriImpostazioni)
                            }
                        }
                    }
                }
                AvvisoInBasso(avvisi, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** Le tre schede in una riga in alto: il colore del tema solo su icona ed etichetta, una lineetta sotto la scelta. */
@Composable
private fun SchedeInAlto(attiva: Scheda, scegli: (Scheda) -> Unit) {
    val tema = LocalTema.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center) {
            Scheda.entries.forEach { s ->
                val scelta = s == attiva
                val colore = when {
                    !scelta -> tema.colori.testoTenue
                    tema.id == IdTema.SEGNALE -> tema.colori.accento
                    else -> tema.colori.testo
                }
                Column(
                    Modifier.width(132.dp).fillMaxHeight().semantics { selected = scelta }
                        .clickable(role = Role.Tab, onClickLabel = s.nome) { scegli(s) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(s.icona, null, Modifier.size(18.dp), tint = colore)
                        Spacer(Modifier.width(8.dp))
                        Text(if (tema.id == IdTema.CROMO) s.nome else s.nome.uppercase(), maxLines = 1, style = tema.stileEtichetta(11.sp, colore))
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.width(36.dp).height(2.dp).background(if (scelta) tema.colori.accento else tema.colori.fondo.copy(alpha = 0f)))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tema.colori.bordo.copy(alpha = tema.colori.bordo.alpha * 0.6f)))
    }
}
