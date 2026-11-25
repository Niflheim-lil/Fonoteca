package it.fonoteca.sorgenti

import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfoItem

class SoundCloud {
    fun cercaBrani(testo: String, quanti: Int = 10): List<Brano> {
        Rete.inizializza()
        val estrattore = ServiceList.SoundCloud.getSearchExtractor(testo, listOf("tracks"), "")
        try {
            estrattore.fetchPage()
        } catch (e: Exception) {
            throw SorgenteException("Ricerca su SoundCloud non riuscita", e)
        }
        return estrattore.initialPage.items.filterIsInstance<StreamInfoItem>()
            // Le anteprime dei brani a pagamento durano 30 secondi esatti: non servono.
            .filter { it.duration !in 29L..31L }
            .take(quanti).map {
            Brano(
                fonte = Fonte.SOUNDCLOUD,
                id = it.url,
                titolo = it.name,
                artisti = listOfNotNull(it.uploaderName),
                album = null,
                durataSecondi = it.duration.toInt().takeIf { d -> d > 0 },
                copertina = it.thumbnails.maxByOrNull { t -> t.height }?.url,
            )
        }
    }
}
