package it.fonoteca.dati

import java.io.File
import java.net.URI

/**
 * Le immagini delle playlist scelte a mano (compito 62): un JPEG quadrato per playlist nella cartella dei dati
 * dell'app, indicato in [PlaylistEntita.copertina] con un indirizzo `file:`. Basta la colonna che c'era già, senza
 * migrazione: `file:` = scelta a mano, http(s) = immagine originale importata, null = copertina del primo brano.
 */
object ImmaginiPlaylist {
    private const val CARTELLA = "immagini-playlist"

    fun sceltaAMano(copertina: String?) = copertina?.startsWith("file:") == true

    fun cartella(cartellaDati: File) = File(cartellaDati, CARTELLA)

    /**
     * Il file di un'immagine scelta a mano. Solo se sta nella cartella delle immagini: un indirizzo che punta altrove
     * (per esempio arrivato da una copia rovinata) non si legge e non si cancella mai.
     */
    fun file(copertina: String?, cartellaDati: File): File? {
        if (!sceltaAMano(copertina)) return null
        val f = runCatching { File(URI(copertina)) }.getOrNull() ?: return null
        return f.takeIf { it.parentFile?.canonicalFile == cartella(cartellaDati).canonicalFile }
    }

    /**
     * Scrive [jpeg] come immagine della playlist [id] e ne dà l'indirizzo. Il nome cambia a ogni scelta, così le
     * schermate (che tengono in memoria le immagini per indirizzo) mostrano subito quella nuova.
     */
    fun scrivi(cartellaDati: File, id: Long, jpeg: ByteArray): String {
        val c = cartella(cartellaDati).apply { mkdirs() }
        val nome = "playlist-$id-${System.nanoTime()}.jpg"
        val parziale = File(c, "$nome.parziale")
        parziale.writeBytes(jpeg)
        val file = File(c, nome)
        check(parziale.renameTo(file)) { "Immagine della playlist non salvata" }
        return file.toURI().toString()
    }
}
