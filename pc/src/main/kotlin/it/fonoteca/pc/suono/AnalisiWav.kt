package it.fonoteca.pc.suono

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Controlla con i numeri una registrazione del motore (senza ascoltarla): attorno a ogni evento (inizio brano, salto,
 * pausa, ripresa) cerca i clic — un salto fra due campioni vicini molto più grande del solito per quel brano — e
 * mostra l'andamento del volume, per vedere che la dissolvenza scende e risale liscia.
 */
object AnalisiWav {
    private const val F = Decodificatore.FREQUENZA

    class Esito(val testo: String, val clic: Int)

    fun analizza(file: File, eventi: List<Pair<String, Long>>): Esito {
        val byte = file.readBytes()
        val bb = ByteBuffer.wrap(byte, 44, byte.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        val n = (byte.size - 44) / 4
        val sx = FloatArray(n)
        for (i in 0 until n) { sx[i] = bb.getShort() / 32768f; bb.getShort() }
        val r = StringBuilder()
        r.appendLine("Registrazione: ${n / F} s, ${eventi.size} eventi")
        var clic = 0
        for ((nome, fotogramma) in eventi) {
            val c = fotogramma.toInt().coerceIn(0, n - 1)
            // "Solito" salto fra campioni: il 99,9° percentile nei 2 s attorno, fuori dalla zona dell'evento.
            val zona = (maxOf(0, c - 2 * F) until minOf(n - 1, c + 2 * F)).filter { abs(it - c) > F / 50 }
            val salti = zona.map { abs(sx[it + 1] - sx[it]) }.sorted()
            val solito = if (salti.isEmpty()) 0f else salti[(salti.size * 0.999).toInt().coerceAtMost(salti.size - 1)]
            val vicino = (maxOf(0, c - F / 200) until minOf(n - 1, c + F / 200)).maxOfOrNull { abs(sx[it + 1] - sx[it]) } ?: 0f
            val sospetto = vicino > maxOf(0.05f, solito * 1.5f)
            if (sospetto) clic++
            r.appendLine("• $nome a ${"%.2f".format(c.toFloat() / F)} s: salto max vicino ${"%.4f".format(vicino)} (solito ${"%.4f".format(solito)})${if (sospetto) "  ← POSSIBILE CLIC" else ""}")
            // Volume (dBFS) in finestre da 250 ms, da 2 s prima a 2 s dopo.
            val finestre = (-8 until 8).map { k ->
                val da = c + k * F / 4; val a = da + F / 4
                if (da < 0 || a > n) null else {
                    var s = 0.0; for (i in da until a) s += sx[i] * sx[i]
                    20 * log10(sqrt(s / (a - da)).coerceAtLeast(1e-6))
                }
            }
            r.appendLine("  volume ogni 250 ms (−2 s…+2 s): " + finestre.joinToString(" ") { it?.let { v -> "%.0f".format(v) } ?: "·" })
        }
        return Esito(r.toString(), clic)
    }
}
