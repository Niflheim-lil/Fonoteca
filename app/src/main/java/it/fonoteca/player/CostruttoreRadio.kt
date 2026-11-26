package it.fonoteca.player

import android.util.Log
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Radio
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Brani con cui continuare dopo [seme] (26/11): la radio di YouTube Music, ripulita dalle altre versioni dello stesso
 * brano e con gli artisti alternati. Con [ModoRadio.ARTISTA] restano i brani dello stesso artista, allargati con i
 * suoi brani più ascoltati e con quelli di due suoi album a caso, così non si sente sempre lo stesso disco.
 */
object CostruttoreRadio {
    const val QUANTI = 25

    suspend fun brani(seme: Brano, presenti: List<Brano>, modo: ModoRadio): List<Brano> = withContext(Dispatchers.IO + Vigile.sottofondo()) {
        if (seme.fonte != Fonte.YOUTUBE_MUSIC || modo == ModoRadio.SPENTA) return@withContext emptyList()
        val yt = YouTubeMusic()
        val radio = runCatching { yt.radio(seme.id) }.onFailure { Log.w("Radio", "Radio non letta: ${it.message}") }.getOrDefault(emptyList())
        val altri = if (modo == ModoRadio.ARTISTA) dellArtista(yt, seme) else emptyList()
        Radio.diversifica(radio + altri, presenti, modo, seme).take(QUANTI)
    }

    private fun dellArtista(yt: YouTubeMusic, seme: Brano): List<Brano> {
        val id = seme.idArtisti.firstOrNull() ?: return emptyList()
        val pagina = runCatching { yt.paginaArtista(id) }.getOrNull() ?: return emptyList()
        val album = (pagina.album + pagina.singoli).shuffled().take(2)
            .flatMap { a -> runCatching { yt.braniAlbum(a) }.getOrDefault(emptyList()) }
        return (pagina.braniTop + album).shuffled()
    }
}
