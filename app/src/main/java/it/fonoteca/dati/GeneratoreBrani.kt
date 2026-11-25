package it.fonoteca.dati

import kotlin.random.Random

/**
 * Brani finti ma realistici per le prove di carico (una libreria di preferiti Spotify da migliaia di brani).
 * Usato solo dai test e dalla variante "misura": nella versione distribuita R8 lo toglie perché nessuno lo chiama.
 */
object GeneratoreBrani {
    private val artisti = listOf(
        "Salmo", "Lucio Dalla", "Mina", "Måneskin", "Ludovico Einaudi", "Rosalía", "Björk", "Sigur Rós", "Beyoncé",
        "Fabrizio De André", "Franco Battiato", "Caparezza", "Ultimo", "Marracash", "Elodie", "Mahmood", "Daft Punk",
        "Radiohead", "Ennio Morricone", "Nina Simone", "Gué", "Madame", "Anna", "Tananai", "Måns Zelmerlöw",
        "Joan Manuel Serrat", "Céline Dion", "Motörhead", "Sade", "Kendrick Lamar", "Pino Daniele", "Vasco Rossi",
    )
    private val parole = listOf(
        "Notte", "Sole", "Mare", "Città", "Perché", "Già", "Amore", "Fuoco", "Luna", "Strada", "Ciò", "Cuore",
        "Più", "Giù", "Vento", "Cielo", "Sogno", "Tempo", "Libertà", "Verità", "Café", "Niño", "Über", "Coração",
        "🔥", "✨", "💔", "🌙", "Ultimo", "Bianco", "Nero", "Rosso", "Domani", "Ieri", "Sempre", "Mai",
    )

    fun brani(quanti: Int, seme: Int = 2026): List<BranoEntita> {
        val r = Random(seme)
        return (1..quanti).map { n ->
            val artista = artisti[r.nextInt(artisti.size)]
            val ospite = if (r.nextInt(6) == 0) artisti[r.nextInt(artisti.size)].takeIf { it != artista } else null
            val titolo = (1..(1 + r.nextInt(4))).joinToString(" ") { parole[r.nextInt(parole.size)] } +
                if (r.nextInt(12) == 0) " (Remastered ${1990 + r.nextInt(35)})" else ""
            val album = if (r.nextInt(10) == 0) null else "${parole[r.nextInt(parole.size)]} ${artista.split(" ").first()} ${1 + r.nextInt(6)}"
            BranoEntita(
                chiave = "yt:prova$n", fonte = "YOUTUBE_MUSIC", idFonte = "prova$n", titolo = titolo,
                artisti = listOfNotNull(artista, ospite).joinToString(BranoEntita.SEPARATORE_ARTISTI),
                artistaPrincipale = artista, album = album, albumId = album?.let { "MPREb_$it" },
                anno = "${1965 + r.nextInt(61)}", genere = listOf("Pop", "Rap", "Rock", "Classica", "Elettronica", "Cantautori")[r.nextInt(6)],
                durataSecondi = 90 + r.nextInt(420), copertina = "https://esempio.invalid/copertina/$n.jpg",
                loudnessDb = -20.0 + r.nextDouble() * 14.0, aggiuntoIl = 1_700_000_000_000L + n * 3_600_000L,
            )
        }
    }
}
