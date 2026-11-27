package it.fonoteca.dati

import java.io.File

/**
 * Copia un file di comune/src/jvmTest/resources in [cartella] e lo restituisce. Le prove non aprono mai le risorse
 * dove stanno: SQLite riscrive il database e i file -wal e -shm appena li apre.
 */
fun copiaDiProva(nome: String, cartella: File): File {
    val destinazione = File(cartella, nome)
    val origine = requireNotNull(FileDiProva::class.java.getResourceAsStream("/$nome")) { "Manca la risorsa di prova $nome" }
    origine.use { entrata -> destinazione.outputStream().use { entrata.copyTo(it) } }
    return destinazione
}

private object FileDiProva

/** Un brano finto riconoscibile dal numero, per le prove che riempiono il database da zero. */
fun branoDiProva(n: Int) = BranoEntita(
    chiave = "yt:id$n", fonte = "YOUTUBE_MUSIC", idFonte = "id$n", titolo = "Brano $n", artisti = "Artista${BranoEntita.SEPARATORE_ARTISTI}Ospite",
    artistaPrincipale = "Artista", album = "Album", albumId = "MPREb_$n", anno = "2024", genere = null,
    durataSecondi = 200, copertina = "https://x/$n.jpg", loudnessDb = -12.0, aggiuntoIl = n.toLong(),
)
