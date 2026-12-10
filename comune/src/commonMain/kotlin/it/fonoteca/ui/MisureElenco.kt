package it.fonoteca.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.LocalTema

/**
 * Le misure delle righe e delle carte delle schermate comuni. I predefiniti sono quelli del telefono, a cui nessuno
 * passa niente: il telefono resta com'è al pixel. Il PC fornisce le sue ([LocalMisureElenco]) dal guscio della finestra,
 * secondo la larghezza che il contenuto ha davvero.
 */
@Immutable
data class MisureElenco(
    /** Altezza di una riga di brano (e delle righe dei risultati di ricerca). */
    val altezzaRiga: Dp = 64.dp,
    /** Il lato della copertina di una riga di brano. */
    val copertinaRiga: Dp = 48.dp,
    /** Il lato della copertina di una riga quando i brani stanno in tabella. */
    val copertinaTabella: Dp = 36.dp,
    /** Il lato della copertina di una riga della Coda. */
    val copertinaCoda: Dp = 44.dp,
    /** Brani in forma di tabella (numero, titolo e artista, album, durata) con la sua intestazione. */
    val tabella: Boolean = false,
    /** Con la tabella, se ha la colonna Album: il PC la toglie quando il contenuto è stretto, titolo e artista prendono il posto. */
    val colonnaAlbum: Boolean = true,
    /** Colonne degli elenchi che si possono affiancare (risultati, album, playlist, consigliati). */
    val colonne: Int = 1,
    /** I lati delle carte della Home, degli album in fila e delle raccolte; il mosaico di una raccolta è la metà. */
    val cartaBrano: Dp = 128.dp,
    val cartaAlbum: Dp = 132.dp,
    val cartaRaccolta: Dp = 164.dp,
    /**
     * Le pagine di album, artista e playlist con l'intestazione grande (copertina da 208 dp, titolo grande) e, nella
     * pagina dell'artista, brani e album affiancati se c'è posto: solo il PC con il contenuto largo. Il telefono no.
     */
    val intestazioneGrande: Boolean = false,
)

val LocalMisureElenco = staticCompositionLocalOf { MisureElenco() }

/**
 * Quante colonne stanno in [larghezza], ognuna larga almeno [minima] con [spazio] fra l'una e l'altra, da 1 a
 * [massimo]. Con meno di una colonna e mezza di spazio ne esce una sola.
 */
fun numeroColonne(larghezza: Dp, minima: Dp, massimo: Int = 3, spazio: Dp = 24.dp): Int {
    if (minima <= 0.dp || larghezza <= 0.dp) return 1
    return ((larghezza + spazio) / (minima + spazio)).toInt().coerceIn(1, maxOf(1, massimo))
}

/**
 * Gli elementi di [lista] in [colonne] colonne affiancate, una riga di colonne per volta. Con una colonna sola sono
 * gli elementi di sempre ([items] con la loro chiave): il telefono non cambia. [spazio] è quello fra le colonne. In colonne la chiave è quella del primo
 * elemento di ogni riga; le colonne vuote in fondo tengono la larghezza.
 */
fun <T> LazyListScope.elementiInColonne(lista: List<T>, colonne: Int, chiave: (T) -> Any, spazio: Dp = COLONNE_SPAZIO, contenuto: @Composable (T) -> Unit) {
    if (colonne <= 1) {
        items(lista, key = chiave) { contenuto(it) }
        return
    }
    items(lista.chunked(colonne), key = { riga -> chiave(riga.first()) }) { riga ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spazio)) {
            riga.forEach { Box(Modifier.weight(1f)) { contenuto(it) } }
            repeat(colonne - riga.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** Lo spazio fra le colonne affiancate. */
val COLONNE_SPAZIO: Dp = 24.dp

/**
 * Le colonne della tabella dei brani: righe e intestazione le usano insieme, così restano allineate. Il numero e la
 * durata hanno larghezza fissa; titolo con artista e album si dividono il resto (3 a 2).
 */
object ColonneTabella {
    val NUMERO: Dp = 48.dp
    val DURATA: Dp = 64.dp
    /** Copertina (se la riga ne ha una) e lo spazio che la segue: il titolo comincia dopo. */
    val COPERTINA_E_SPAZIO: Dp = 48.dp
    const val PESO_TITOLO = 3f
    const val PESO_ALBUM = 2f
    /** Larghezza del menu ⋯ in fondo alla riga (un tasto icona). */
    val MENU: Dp = 48.dp
}

/**
 * L'intestazione della tabella dei brani: Titolo, Album (se [conAlbum]) e Durata sopra le colonne di [RigaBrano].
 * [conCopertina] dice se le righe hanno la copertina, [codaExtra] quanto spazio hanno le righe oltre il menu ⋯ (la
 * playlist propria ha i tasti Togli e Trascina).
 */
@Composable
fun IntestazioneTabella(conAlbum: Boolean = true, conCopertina: Boolean = false, codaExtra: Dp = 0.dp) {
    val tema = LocalTema.current
    val stile = tema.stileEtichetta(10.sp, tema.colori.testoTenue)
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("#", style = stile, textAlign = TextAlign.Center, modifier = Modifier.width(ColonneTabella.NUMERO))
        if (conCopertina) Box(Modifier.width(ColonneTabella.COPERTINA_E_SPAZIO))
        Text(if (tema.id == IdTema.CROMO) "Titolo" else "TITOLO", style = stile, maxLines = 1, modifier = Modifier.weight(ColonneTabella.PESO_TITOLO))
        if (conAlbum) Text(if (tema.id == IdTema.CROMO) "Album" else "ALBUM", style = stile, maxLines = 1, modifier = Modifier.weight(ColonneTabella.PESO_ALBUM).padding(start = 8.dp))
        Text(if (tema.id == IdTema.CROMO) "Durata" else "DURATA", style = stile, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width(ColonneTabella.DURATA))
        Box(Modifier.width(ColonneTabella.MENU + codaExtra))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(tema.colori.bordo))
}
