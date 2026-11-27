package it.fonoteca.dati

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte

/** Brano della rete ↔ riga del database. La chiave è la stessa del player: "yt:<id>" o "sc:<url>". */
fun Brano.chiave(): String = if (fonte == Fonte.SOUNDCLOUD) "sc:$id" else "yt:$id"

fun Brano.entita(adesso: Long = System.currentTimeMillis(), loudnessDb: Double? = null): BranoEntita = BranoEntita(
    chiave = chiave(), fonte = fonte.name, idFonte = id, titolo = titolo,
    artisti = artisti.joinToString(BranoEntita.SEPARATORE_ARTISTI),
    artistaPrincipale = artisti.firstOrNull().orEmpty(), album = album, albumId = albumId, anno = null, genere = null,
    durataSecondi = durataSecondi, copertina = copertina, loudnessDb = loudnessDb, aggiuntoIl = adesso,
)

fun BranoEntita.brano(): Brano = Brano(
    fonte = runCatching { Fonte.valueOf(fonte) }.getOrDefault(Fonte.YOUTUBE_MUSIC), id = idFonte, titolo = titolo,
    artisti = artisti.split(BranoEntita.SEPARATORE_ARTISTI).filter { it.isNotBlank() }, album = album,
    durataSecondi = durataSecondi, copertina = copertina, albumId = albumId,
)

/** Un brano dell'archivio come brano da suonare: la fonte si ricava dal prefisso della chiave, l'album resta senza id. */
fun BranoArchiviato.brano(): Brano = Brano(
    fonte = if (chiave.startsWith("sc:")) Fonte.SOUNDCLOUD else Fonte.YOUTUBE_MUSIC,
    id = chiave.substringAfter(':'), titolo = titolo, artisti = artisti.split(BranoEntita.SEPARATORE_ARTISTI).filter { it.isNotBlank() },
    album = album, durataSecondi = durataSecondi, copertina = copertina,
)
