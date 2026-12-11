package it.fonoteca.ui.tema

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Icone a linee dritte e estremità squadrate (vanno bene per tutti e tre i temi). Griglia 24 x 24. */
object Icone {
    private fun icona(nome: String, vararg tracciati: String, pieno: String? = null) =
        ImageVector.Builder(nome, 24.dp, 24.dp, 24f, 24f).apply {
            tracciati.forEach {
                addPath(addPathNodes(it), stroke = SolidColor(Color.White), strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Square, strokeLineJoin = StrokeJoin.Miter)
            }
            pieno?.let { addPath(addPathNodes(it), fill = SolidColor(Color.White)) }
        }.build()

    val cerca = icona("cerca", "M4 4h11v11H4z", "M15 15l5 5")
    val home = icona("home", "M4 11l8-7 8 7", "M6 10v10h12V10", "M10 20v-6h4v6")
    val playlist = icona("playlist", "M4 6h11", "M4 11h11", "M4 16h6", "M17 9v8", "M17 9h4")
    val fonoteca = icona("fonoteca", "M4 4v16", "M8 4v16", "M12 4v16", "M15 5l5 14")
    val coda = icona("coda", "M4 6h16", "M4 11h16", "M4 16h9", "M16 15l4 2.5-4 2.5z")
    val scarica = icona("scarica", "M12 4v11", "M7 10l5 5 5-5", "M5 20h14")
    val impostazioni = icona("impostazioni", "M4 7h10", "M18 7h2", "M14 5v4", "M4 17h2", "M10 17h10", "M6 15v4")
    val chiudi = icona("chiudi", "M5 5l14 14", "M19 5L5 19")
    val indietro = icona("indietro", "M15 4l-8 8 8 8")
    val altro = icona("altro", pieno = "M4 10.5h3v3H4z M10.5 10.5h3v3h-3z M17 10.5h3v3h-3z")
    val play = icona("play", pieno = "M7 4l13 8-13 8z")
    val pausa = icona("pausa", pieno = "M6 4h4v16H6z M14 4h4v16h-4z")
    val avanti = icona("avanti", "M18 5v14", pieno = "M5 5l10 7-10 7z")
    val indietroBrano = icona("indietroBrano", "M6 5v14", pieno = "M19 5L9 12l10 7z")
    val giu = icona("giu", "M5 9l7 7 7-7")
    val casuale = icona("casuale", "M3 7h4l10 10h4", "M3 17h4l10-10h4", "M18 4l3 3-3 3", "M18 14l3 3-3 3")
    val ripeti = icona("ripeti", "M4 11V8h14", "M15 5l3 3-3 3", "M20 13v3H6", "M9 19l-3-3 3-3")
    val ripetiUno = icona("ripetiUno", "M4 11V8h14", "M15 5l3 3-3 3", "M20 13v3H6", "M9 19l-3-3 3-3", "M12 10v4")
    val testo = icona("testo", "M4 6h16", "M4 11h16", "M4 16h10")
    val audio = icona("audio", "M6 4v16", "M12 4v16", "M18 4v16", "M4 14h4", "M10 8h4", "M16 16h4")
    val timer = icona("timer", "M9 3h6", "M12 3v3", "M5 13a7 7 0 1 0 14 0a7 7 0 1 0 -14 0", "M12 13V9")
    val cuore = icona("cuore", "M12 20l-8-8a4.5 4.5 0 0 1 8-5a4.5 4.5 0 0 1 8 5z")
    val cuorePieno = icona("cuorePieno", pieno = "M12 20l-8-8a4.5 4.5 0 0 1 8-5a4.5 4.5 0 0 1 8 5z")
    val trascina = icona("trascina", "M5 9h14", "M5 15h14")
    val togli = icona("togli", "M6 12h12")
    val archivia = icona("archivia", "M12 4v11", "M7 10l5 5 5-5", "M5 20h14")
    val aggiungi = icona("aggiungi", "M12 5v14", "M5 12h14")
    val fatto = icona("fatto", "M5 12l5 5 9-10")
    /** Rifinitura dell'11/12: artisti e album avevano le icone della Home e della Libreria. */
    val artista = icona("artista", "M12 4a4 4 0 1 0 0 8a4 4 0 1 0 0-8z", "M4 21v-1a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v1")
    val album = icona("album", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z", "M12 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4z")
    val modifica = icona("modifica", "M4 20v-4L15 5l4 4L8 20z", "M12 8l4 4")
    /** "Fissa in cima" (11/12, come su Spotify): una puntina; piena accanto agli elementi fissati. */
    val puntina = icona("puntina", "M9 3h6", "M10 3v6l-3 4h10l-3-4V3", "M12 13v8")
    val puntinaPiena = icona("puntinaPiena", "M12 14v7", pieno = "M8 2h8v2h-2v5l3 4v2H7v-2l3-4V4H8z")
}
