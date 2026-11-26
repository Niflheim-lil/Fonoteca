package it.fonoteca.sorgenti.spotify

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Rilevanza
import kotlin.math.abs

/**
 * Abbina un brano di Spotify al brano di YouTube Music (compito 20): si cerca "titolo artista" e si sceglie
 * tra i primi risultati quello con titolo e artista che corrispondono.
 * CERTO = si importa da solo; INCERTO = si importa il migliore ma si mostra nell'elenco da controllare; NESSUNO = non trovato.
 */
object Abbinatore {
    enum class Esito { CERTO, INCERTO, NESSUNO }
    data class Abbinamento(val esito: Esito, val brano: Brano?, val punteggio: Double)

    private const val CANDIDATI = 8

    /** Il testo da cercare su YouTube Music. */
    fun ricerca(s: BranoSpotify): String = "${pulisci(s.titolo)} ${s.artisti.firstOrNull().orEmpty()}".trim()

    fun scegli(s: BranoSpotify, risultati: List<Brano>): Abbinamento {
        val migliore = risultati.take(CANDIDATI).withIndex()
            .map { (i, c) -> c to punteggio(s, c) - i * 0.005 } // a parità vince chi YouTube Music mette prima
            .maxByOrNull { it.second }
            ?: return Abbinamento(Esito.NESSUNO, null, 0.0)
        val (c, p) = migliore
        val esito = when {
            p >= 0.85 && titolo(s.titolo, c.titolo) >= 0.8 && artista(s, c) >= 0.7 -> Esito.CERTO
            p >= 0.6 -> Esito.INCERTO
            else -> Esito.NESSUNO
        }
        return Abbinamento(esito, c.takeIf { esito != Esito.NESSUNO }, p)
    }

    internal fun punteggio(s: BranoSpotify, c: Brano): Double {
        var p = 0.6 * titolo(s.titolo, c.titolo) + 0.4 * artista(s, c)
        val ds = s.durataMs?.div(1000)
        val dc = c.durataSecondi
        if (ds != null && dc != null) p += when { abs(ds - dc) <= 3 -> 0.1; abs(ds - dc) > 20 -> -0.3; else -> 0.0 }
        if (!s.album.isNullOrBlank() && c.album != null && Rilevanza.normalizza(s.album) == Rilevanza.normalizza(c.album)) p += 0.05
        // Versioni diverse da quella cercata (dal vivo, karaoke, cover...) solo se anche Spotify lo dice.
        for (parola in VERSIONI) {
            if (contiene(c.titolo, parola) && !contiene(s.titolo, parola)) p -= 0.25
        }
        return p
    }

    private val VERSIONI = listOf("live", "karaoke", "instrumental", "strumentale", "cover", "remix", "acoustic", "acustica", "sped up", "slowed", "nightcore", "8d")

    private fun contiene(t: String, parola: String) = " ${Rilevanza.normalizza(t)} ".contains(" $parola ")

    /** 1 = stesso titolo; 0,85 = uno contiene l'altro a parole intere; altrimenti le parole in comune. */
    internal fun titolo(a: String, b: String): Double {
        val x = base(a); val y = base(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (" $y ".contains(" $x ") || " $x ".contains(" $y ")) return 0.85
        val px = x.split(' ').toSet(); val py = y.split(' ').toSet()
        return (px intersect py).size.toDouble() / (px union py).size
    }

    /** 1 = un artista uguale; 0,8 = contenuto (es. "Salmo" in "Salmo & Noyz Narcos" o nel titolo del video); 0 = no. */
    internal fun artista(s: BranoSpotify, c: Brano): Double {
        val nomi = s.artisti.map(Rilevanza::normalizza).filter { it.isNotEmpty() }
        if (nomi.isEmpty()) return 0.5
        val loro = c.artisti.map(Rilevanza::normalizza)
        if (nomi.any { it in loro }) return 1.0
        val tutto = " " + (loro + Rilevanza.normalizza(c.titolo)).joinToString(" ") + " "
        return if (nomi.any { tutto.contains(" $it ") }) 0.8 else 0.0
    }

    /** Titolo senza le aggiunte di Spotify (" - Remastered 2011", " - Live at...") e quelle comuni ("feat.", parentesi). */
    internal fun base(t: String): String = Rilevanza.titoloBase(pulisci(t))

    private val AGGIUNTA = Regex("(?i)\\s+-\\s+.*\\b(remaster(ed)?|version|versione|edit|mix|mono|stereo|deluxe|from|bonus|single|radio|anniversary|recorded)\\b.*$")

    fun pulisci(t: String): String = t.replace(AGGIUNTA, "").trim()
}
