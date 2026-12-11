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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.LocalServizi
import it.fonoteca.ServiziApp
import it.fonoteca.allineamento.RegiaAllineamento
import it.fonoteca.pc.CopiaPc
import it.fonoteca.pc.aggiornamenti.AggiornatorePc
import it.fonoteca.pc.multimedia.TastiMultimediali
import it.fonoteca.player.Lettore
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.Avvisatore
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.LocalPartiPiattaforma
import it.fonoteca.ui.PartiPiattaforma
import it.fonoteca.ui.LocalTestiPiattaforma
import it.fonoteca.ui.impostazioni.SezioneTelefonoPc
import it.fonoteca.ui.tema.LocalScalaSfondi
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.RadiceTema
import kotlinx.coroutines.delay

/**
 * Le pagine e le sezioni che esistono su una sola piattaforma: sul PC la pagina Importa da Spotify e quella di accesso
 * a YouTube Music (fase 3), la copia di sicurezza con la riga dell'importazione, nella sezione Libreria
 * delle Impostazioni, la sezione Aggiornamenti ([aggiornatore], fase 4), le sezioni Finestra e Tasti multimediali
 * ([tasti]) prima delle Informazioni e le licenze dei caratteri nelle Informazioni
 * (niente scaricamenti e schermo spento; l'immagine delle playlist dalla finestra "Apri" di Windows). [vassoio]:
 * Windows ha l'area di notifica. Con la [regia] dell'allineamento (Z8) c'è anche la sezione "Telefono e PC", subito
 * prima delle Informazioni. Si crea una volta per finestra: un valore nuovo a ogni ricomposizione farebbe
 * ricomporre tutto l'albero.
 */
fun partiPc(
    copia: CopiaFinestra,
    finestra: FinestraPc,
    vassoio: Boolean,
    tasti: TastiMultimediali,
    aggiornatore: AggiornatorePc,
    regia: RegiaAllineamento? = null,
) = PartiPiattaforma(
    importaSpotify = { SchermataImportaPc() }, accessoYtm = { SchermataAccessoPc() }, sezioneScaricamenti = null, sezioneLibreria = { SezioneCopiaPc(copia) },
    sezioneAggiornamenti = { SezioneAggiornamentiPc(aggiornatore) }, sezioneSchermoSpento = null,
    sceltaImmagine = { alRisultato -> SceltaImmaginePc(alRisultato) },
    sezioneFinestra = { SezioneFinestraPc(finestra, vassoio); SezioneTastiPc(finestra, tasti) },
    informazioniPiattaforma = { InformazioniPc() },
    sezioneAllineamento = regia?.let { r -> { SezioneTelefonoPc(r) } },
)

/** Senza lettore la musica non muove gli sfondi; una funzione sola per lo stesso motivo di [partiPc]. */
private val SENZA_LIVELLO: () -> Float = { 0f }

/**
 * Quello che la finestra prende dal suono: il lettore delle schermate comuni, il volume dell'app e il livello della
 * musica (0..1) per gli sfondi. Nella finestra viene da SuonoPc; nelle foto da un lettore senza suono.
 */
class SuonoFinestra(val lettore: Lettore, val volume: VolumePc, val livello: () -> Float)

/**
 * La radice della finestra, come setContent in MainActivity: temi, servizi, avvisi e parti della piattaforma, il
 * lettore (LocalRiproduzione) e il volume dell'app dal [suono], i testi del PC ([TESTI_PC]) e la scala degli sfondi
 * per la densità della finestra. Senza suono (le prove e le foto che non lo usano)
 * LocalRiproduzione è null e le schermate comuni reggono lo stesso (comandi spenti, barra del lettore vuota). La usa
 * anche lo strumento delle foto, così le foto mostrano la stessa radice della finestra. [copia] la passa Main, che la
 * dà anche al socket; le prove e le foto che non la toccano usano quella predefinita. [ferma] (finestra ridotta a icona
 * o nascosta, [finestraFerma]) ferma sfondi e animazioni come "Riduci animazioni". [finestra] e [vassoio] servono
 * alla sezione Finestra delle Impostazioni: le foto e le prove usano una finestra con le scelte di partenza e
 * mostrano anche "Chiudi nell'area di notifica". [tasti] (dalla W12a) alla sezione dei tasti multimediali: nelle foto e
 * nelle prove senza controlli di Windows né tasti presi, salvo quelli dati a mano. [aggiornatore] (fase 4) per la
 * sezione Aggiornamenti e l'avviso all'apertura sopra il [contenuto]: nelle foto e nelle prove uno spento, salvo
 * quello dato a mano. [regia] (Z8) per la sezione "Telefono e PC" e la riga in fondo alla barra laterale: nelle foto e
 * nelle prove nessuna, salvo quella data a mano.
 */
@Composable
fun RadicePc(
    servizi: ServiziApp,
    avvisi: Avvisatore,
    copia: CopiaFinestra = remember(servizi, avvisi) { CopiaFinestra(CopiaPc(servizi), avvisi) },
    suono: SuonoFinestra? = null,
    ferma: Boolean = false,
    finestra: FinestraPc = remember { FinestraPc() },
    vassoio: Boolean = true,
    tasti: TastiMultimediali = remember { TastiMultimediali() },
    aggiornatore: AggiornatorePc = remember(servizi) { AggiornatorePc.spento(servizi.versione) },
    regia: RegiaAllineamento? = null,
    contenuto: @Composable () -> Unit,
) {
    val parti = remember(copia, finestra, vassoio, tasti, aggiornatore, regia) { partiPc(copia, finestra, vassoio, tasti, aggiornatore, regia) }
    val densita = LocalDensity.current.density
    val scala = remember(densita) { scalaSfondiPc(densita) }
    RadiceTema(servizi.temi, animazioniDiSistemaSpente = ferma, livello = suono?.livello ?: SENZA_LIVELLO) {
        CompositionLocalProvider(
            LocalRiproduzione provides suono?.lettore,
            LocalVolumePc provides suono?.volume,
            LocalServizi provides servizi,
            LocalAvvisi provides avvisi,
            LocalPartiPiattaforma provides parti,
            LocalTestiPiattaforma provides TESTI_PC,
            LocalScalaSfondi provides scala,
            LocalRegiaAllineamento provides regia,
        ) {
            contenuto()
            AvvisoAggiornamentoPc(aggiornatore)
        }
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
