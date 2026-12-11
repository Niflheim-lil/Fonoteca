package it.fonoteca.pc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import it.fonoteca.Marchio
import it.fonoteca.allineamento.RegiaAllineamento
import it.fonoteca.allineamento.TestiAllineamento
import it.fonoteca.pc.importa.ImportazionePc
import it.fonoteca.pc.importa.TestiImportaPc
import it.fonoteca.pc.multimedia.TastoMedia
import it.fonoteca.pc.multimedia.premi
import it.fonoteca.player.Lettore
import it.fonoteca.player.StatoPlayer
import it.fonoteca.ui.tema.Corvo
import it.fonoteca.ui.tema.disegnaCorvo
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** I caratteri al massimo della riga dell'allineamento nel suggerimento. */
private const val RIGA_ALLINEAMENTO_MAX = 60

/** Le voci del menu dell'icona vicino all'orologio. */
enum class VoceVassoio { APRI, PLAY_PAUSA, SUCCESSIVO, ESCI }

/** Una voce del menu com'è adesso: il testo (Play o Pausa) e se si può scegliere. */
data class StatoVoce(val voce: VoceVassoio, val testo: String, val attiva: Boolean)

/**
 * Il menu dell'area di notifica per lo stato [s] del lettore: Apri, Play o Pausa (secondo se suona; spento senza
 * brano), Successivo (spento senza un brano dopo, come nella barra), Esci.
 */
fun vociVassoio(s: StatoPlayer): List<StatoVoce> = listOf(
    StatoVoce(VoceVassoio.APRI, "Apri", true),
    StatoVoce(VoceVassoio.PLAY_PAUSA, if (s.inRiproduzione) "Pausa" else "Play", s.brano != null),
    StatoVoce(VoceVassoio.SUCCESSIVO, "Successivo", s.haSuccessivo),
    StatoVoce(VoceVassoio.ESCI, "Esci", true),
)

/**
 * Il suggerimento sull'icona: il nome dell'app e il brano in ascolto e, sotto, l'avanzamento dell'importazione da
 * Spotify ([importazione], dalla fase 3), che con la finestra nascosta si vede solo qui, e la riga dell'allineamento
 * ([allineamento], Z8: solo con un telefono abbinato). Windows ne mostra al massimo 127 caratteri: il titolo si accorcia,
 * le altre righe restano intere.
 */
fun suggerimentoVassoio(s: StatoPlayer, importazione: String? = null, allineamento: String? = null): String {
    // La riga dell'allineamento porta un nome scelto a mano: accorciata, così il titolo trova sempre posto.
    val riga = listOfNotNull(importazione, allineamento?.take(RIGA_ALLINEAMENTO_MAX)).joinToString("") { "\n$it" }
    return s.brano?.let { "${Marchio.NOME}: ${it.titolo}".take(120 - riga.length) + riga } ?: (Marchio.NOME + riga)
}

/**
 * Le azioni del menu, separate dal menu di Windows per provarle una per una: [apri] porta su la finestra anche se è
 * nascosta (la stessa di MOSTRA), [esci] è la chiusura ordinata (coda salvata, suono chiuso). Play/Pausa e Successivo
 * passano da [premi], come i tasti multimediali.
 */
class AzioniVassoio(private val lettore: () -> Lettore?, private val apri: () -> Unit, private val esci: () -> Unit) {
    fun esegui(v: VoceVassoio) {
        when (v) {
            VoceVassoio.APRI -> apri()
            VoceVassoio.PLAY_PAUSA -> lettore()?.premi(TastoMedia.PLAY_PAUSA)
            VoceVassoio.SUCCESSIVO -> lettore()?.premi(TastoMedia.SUCCESSIVO)
            VoceVassoio.ESCI -> esci()
        }
    }
}

/**
 * L'icona di Brotify nell'area di notifica (Tray di Compose: un TrayIcon con il menu nativo di Windows, i clic arrivano
 * sul thread dell'interfaccia). Il doppio clic sull'icona apre la finestra. Il menu non si aggiorna mentre è aperto
 * (CMP-1679): Play e Pausa cambiano alla riapertura. Con [importazione] il suggerimento dice anche a che punto è; con
 * la [regia] dell'allineamento (Z8) anche la riga dei telefoni abbinati, se ce ne sono.
 */
@Composable
fun ApplicationScope.VassoioBrotify(
    lettore: Lettore,
    azioni: AzioniVassoio,
    importazione: ImportazionePc? = null,
    regia: RegiaAllineamento? = null,
) {
    // Solo brano, riproduzione e successivo: la posizione cambia a ogni tick e non serve né al menu né al suggerimento.
    val s by remember(lettore) {
        lettore.stato.map { StatoPlayer(brano = it.brano, inRiproduzione = it.inRiproduzione, haSuccessivo = it.haSuccessivo) }.distinctUntilChanged()
    }.collectAsState(StatoPlayer())
    val spotify by remember(importazione) {
        importazione?.stato?.map(TestiImportaPc::suggerimento)?.distinctUntilChanged() ?: flowOf(null)
    }.collectAsState(null)
    val telefoni by remember(regia) {
        regia?.dispositivi?.map(TestiAllineamento::rigaBreve)?.distinctUntilChanged() ?: flowOf(null)
    }.collectAsState(null)
    Tray(IconaBrotify, tooltip = suggerimentoVassoio(s, spotify, telefoni), onAction = { azioni.esegui(VoceVassoio.APRI) }) {
        vociVassoio(s).forEach { v ->
            if (v.voce == VoceVassoio.ESCI) Separator()
            Item(v.testo, enabled = v.attiva, onClick = { azioni.esegui(v.voce) })
        }
    }
}

/**
 * L'icona di Brotify per la finestra, l'area di notifica, il file .ico del programma e le immagini dell'installazione
 * ([it.fonoteca.pc.scatti.GeneraIcona]): il corvo del marchio ([Corvo]) chiaro sul quadrato notte dagli angoli tondi,
 * con l'aureola nel materiale olografico e un chiarore lilla appena accennato dietro di lei. Fuori dall'app il tema non si
 * conosce, e con la rotazione a ogni brano l'icona nella barra di Windows cambierebbe colore di continuo: i colori sono
 * fissi, quelli dell'app scura. Fino a 32 px la variante piccola del corvo (masse delle ali, anello pieno), che riempie
 * di più il quadrato; da 40 px la grande, con le spine e l'ornamento. Disegnata, così è nitida a ogni zoom di Windows.
 */
object IconaBrotify : Painter() {
    private val NOTTE = Color(0xFF08071A)
    private val CHIARO = Color(0xFFEEF0F8)
    private val LILLA = Color(0xFFBBA6FF)
    /** Il materiale olografico di Frequenza, senza il ritorno al ciano: sull'aureola piccola basta un giro. */
    private val OLOGRAFICO = listOf(Color(0xFF86F0FF), Color(0xFFBBA6FF), Color(0xFFFF97E0), Color(0xFFFFE4A0))
    /** Quanto del quadrato prende il riquadro del corvo: la grande lascia un filo di notte attorno alle ali. */
    private const val RIEMPIMENTO_GRANDE = 0.94f
    private const val RIEMPIMENTO_PICCOLO = 0.98f

    override val intrinsicSize: Size = Size(64f, 64f)

    override fun DrawScope.onDraw() {
        val lato = size.minDimension
        val quadrato = Path().apply { addRoundRect(RoundRect(0f, 0f, lato, lato, CornerRadius(lato * 0.18f))) }
        drawPath(quadrato, NOTTE)
        val piccolo = lato < Corvo.SOGLIA_PICCOLA
        val riquadro = lato * if (piccolo) RIEMPIMENTO_PICCOLO else RIEMPIMENTO_GRANDE
        val p = Corvo.pezzi(riquadro, Offset((lato - riquadro) / 2f, (lato - riquadro) / 2f), piccolo)
        val r = p.raggioAureola
        val aureola = Brush.linearGradient(OLOGRAFICO, start = p.centroAureola - Offset(r, r), end = p.centroAureola + Offset(r, r))
        // Il chiarore e le punte delle ali restano dentro il quadrato: gli angoli dell'icona sono trasparenti.
        clipPath(quadrato) { disegnaCorvo(p, SolidColor(CHIARO), aureola, alone = LILLA) }
    }
}
