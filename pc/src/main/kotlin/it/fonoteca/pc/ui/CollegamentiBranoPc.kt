package it.fonoteca.pc.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import it.fonoteca.sorgenti.Brano
import it.fonoteca.ui.pagine.Destinazione

/** Un pezzo di testo della barra del lettore: con [destinazione] è un collegamento a quella pagina. */
data class PezzoCollegato(val testo: String, val destinazione: Destinazione?)

/**
 * Il titolo del brano in ascolto collegato al suo album (o singolo: l'album che YouTube Music gli dà), come la voce
 * "Vai all'album" del menu; null se il brano non ne conosce l'id.
 */
fun collegamentoTitolo(b: Brano): PezzoCollegato =
    PezzoCollegato(b.titolo, b.albumId?.let { Destinazione.DiAlbum(it) })

/**
 * Gli artisti del brano, ognuno col suo collegamento alla pagina dell'artista, separati da ", ". Gli id seguono l'ordine
 * dei nomi solo se sono tanti quanti i nomi; altrimenti, come "Vai all'artista" del menu, si collega il solo primo nome
 * al primo id e gli altri restano testo. Senza id nessun collegamento: niente ricerche.
 */
fun collegamentiArtisti(b: Brano): List<PezzoCollegato> {
    val ids = b.idArtisti
    return b.artisti.mapIndexed { i, nome ->
        val id = if (ids.size == b.artisti.size) ids[i] else ids.firstOrNull()?.takeIf { i == 0 }
        PezzoCollegato(nome, id?.let { Destinazione.DiArtista(it, nome) })
    }
}

/**
 * La riga sotto il titolo nel player In ascolto: gli artisti (collegati come nella barra, separati da ", ") e, dopo " · ",
 * l'album collegato alla sua pagina. Lo stesso testo del player del telefono, carattere per carattere.
 */
fun pezziSottoInAscolto(b: Brano): List<PezzoCollegato> = buildList {
    collegamentiArtisti(b).forEachIndexed { i, p ->
        if (i > 0) add(PezzoCollegato(", ", null))
        add(p)
    }
    b.album?.let { album ->
        if (isNotEmpty()) add(PezzoCollegato(" · ", null))
        add(PezzoCollegato(album, b.albumId?.let { Destinazione.DiAlbum(it) }))
    }
}

/**
 * Titolo e riga sotto del player In ascolto sul PC (vista e linguetta), con gli stili del player: il titolo porta
 * all'album, gli artisti alle loro pagine, l'album alla sua. Senza id restano testo semplice: niente ricerche.
 */
@Composable
fun TitoliInAscolto(b: Brano, stileTitolo: TextStyle, stileSotto: TextStyle, apri: (Destinazione) -> Unit) {
    TestoCollegato(listOf(collegamentoTitolo(b)), stileTitolo, apri, maxLines = 2)
    TestoCollegato(pezziSottoInAscolto(b), stileSotto, apri, separatore = "")
}

/**
 * Una riga di testo con i [pezzi] collegati: col mouse sopra il collegamento si sottolinea e il puntatore è la mano; un
 * clic chiama [apri]. Il resto della riga lascia passare il clic a chi sta sotto (la barra apre In ascolto).
 */
@Composable
fun TestoCollegato(pezzi: List<PezzoCollegato>, stile: TextStyle, apri: (Destinazione) -> Unit, modifier: Modifier = Modifier, separatore: String = ", ",
                   maxLines: Int = 1) {
    val testo: AnnotatedString = buildAnnotatedString {
        pezzi.forEachIndexed { i, p ->
            if (i > 0) append(separatore)
            val d = p.destinazione
            if (d == null) append(p.testo)
            else withLink(LinkAnnotation.Clickable(p.testo, STILE_COLLEGAMENTO) { apri(d) }) { append(p.testo) }
        }
    }
    BasicText(testo, modifier, style = stile, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** Il collegamento non cambia colore: solo la sottolineatura al passaggio del mouse, sobria come il resto della barra. */
private val STILE_COLLEGAMENTO = TextLinkStyles(style = SpanStyle(), hoveredStyle = SpanStyle(textDecoration = TextDecoration.Underline))
