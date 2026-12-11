package it.fonoteca.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.TastoIcona
import it.fonoteca.ui.tema.TitoloSchermata

/** Tre schede (decisione di Claudio del 25/11): Home, Cerca, Libreria. La Coda si apre dal mini player. */
enum class Scheda(val nome: String, val pagina: String, val icona: ImageVector) {
    HOME("Home", "P100", Icone.home),
    CERCA("Cerca", "P200", Icone.cerca),
    LIBRERIA("Libreria", "P300", Icone.fonoteca),
}

/** Pagine che si aprono sopra le schede: il player a schermo intero e le sue sotto-pagine. */
enum class Pagina { NESSUNA, PLAYER, CODA, TESTO, AUDIO, TIMER }

/** Testata di ogni schermata: titolo del tema (con pagina televideo in Segnale) e accesso alle impostazioni. */
@Composable
fun Testata(titolo: String, pagina: String, apriAspetto: (() -> Unit)?, modifier: Modifier = Modifier, sinistra: (@Composable () -> Unit)? = null) {
    val tema = LocalTema.current
    Row(modifier.fillMaxWidth().padding(start = if (sinistra == null) 16.dp else 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        sinistra?.invoke()
        TitoloSchermata(titolo, pagina = pagina, modifier = Modifier.weight(1f))
        if (apriAspetto != null) TastoIcona(Icone.impostazioni, "Impostazioni", colore = tema.colori.testoTenue, alTocco = apriAspetto)
        else Spacer(Modifier.height(48.dp))
    }
}

@Composable
fun Testata(scheda: Scheda, apriAspetto: () -> Unit, modifier: Modifier = Modifier) =
    Testata(scheda.nome, scheda.pagina, apriAspetto, modifier)

/**
 * Stato vuoto comune: una riga di titolo e una di spiegazione, nello stile del tema. Nel riquadro sopra l'[icona] di
 * quello che manca (rifinitura dell'11/12: il riquadro vuoto sembrava un'immagine non caricata).
 */
@Composable
fun StatoVuoto(titolo: String, spiegazione: String, modifier: Modifier = Modifier, icona: ImageVector? = null) {
    val tema = LocalTema.current
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(tema.forme.pannello).border(1.dp, tema.colori.bordo, tema.forme.pannello)
            .background(Brush.linearGradient(tema.materiale.map { it.copy(alpha = 0.18f) })), contentAlignment = Alignment.Center) {
            if (icona != null) androidx.compose.material3.Icon(icona, null, Modifier.size(26.dp), tint = tema.colori.accento)
        }
        Spacer(Modifier.height(16.dp))
        Text(titolo, style = tema.stileTesto(17.sp, FontWeight.SemiBold), textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(spiegazione, style = tema.stileTesto(14.sp, colore = tema.colori.testoTenue), textAlign = TextAlign.Center)
    }
}
