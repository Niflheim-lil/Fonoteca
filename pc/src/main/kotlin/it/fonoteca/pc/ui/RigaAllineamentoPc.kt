package it.fonoteca.pc.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.allineamento.RegiaAllineamento
import it.fonoteca.allineamento.TestiAllineamento
import it.fonoteca.ui.tema.LocalTema

/** La regia della sezione "Telefono e PC" (Z8), per la riga in fondo alla barra laterale; null nelle foto e nelle prove. */
val LocalRegiaAllineamento = staticCompositionLocalOf<RegiaAllineamento?> { null }

/**
 * La riga piccola in fondo alla barra laterale (Z8), il testo di [TestiAllineamento.rigaBreve]: "Una domanda da Redmi 12",
 * "Allineo con Redmi 12…", "Allineato con Redmi 12", "Collegato con Redmi 12", "Redmi 12 non raggiungibile" (i nomi
 * senza virgolette). Senza abbinamenti non c'è, e la barra resta com'era.
 */
@Composable
fun RigaAllineamentoPc() {
    val regia = LocalRegiaAllineamento.current ?: return
    val dispositivi by regia.dispositivi.collectAsState()
    val riga = TestiAllineamento.rigaBreve(dispositivi) ?: return
    val tema = LocalTema.current
    Text(
        riga,
        style = tema.stileTesto(12.sp, FontWeight.Normal, tema.colori.testoTenue),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
    )
}
