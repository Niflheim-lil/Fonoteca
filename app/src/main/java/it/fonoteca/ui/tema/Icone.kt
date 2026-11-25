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
    val impostazioni = icona("impostazioni", "M4 7h10", "M18 7h2", "M14 5v4", "M4 17h2", "M10 17h10", "M6 15v4")
    val chiudi = icona("chiudi", "M5 5l14 14", "M19 5L5 19")
    val indietro = icona("indietro", "M15 4l-8 8 8 8")
    val altro = icona("altro", pieno = "M4 10.5h3v3H4z M10.5 10.5h3v3h-3z M17 10.5h3v3h-3z")
    val play = icona("play", pieno = "M7 4l13 8-13 8z")
    val pausa = icona("pausa", pieno = "M6 4h4v16H6z M14 4h4v16h-4z")
    val avanti = icona("avanti", "M18 5v14", pieno = "M5 5l10 7-10 7z")
}
