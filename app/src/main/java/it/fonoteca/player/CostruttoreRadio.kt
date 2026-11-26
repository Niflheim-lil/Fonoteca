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
import kotlinx.coroutines.flow.first
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.brano
import it.fonoteca.dati.chiave
import it.fonoteca.sorgenti.Rilevanza
import it.fonoteca.ui.libreria.brano as branoArchiviato

/**
 * Brani con cui continuare dopo [seme] (26/11): la radio di YouTube Music, ripulita dalle altre versioni dello stesso
 * brano e con gli artisti alternati. Con [ModoRadio.ARTISTA] restano i brani dello stesso artista, allargati con i
 * suoi brani più ascoltati e con quelli di due suoi album a caso. Con [ModoRadio.SCOPERTE] (26/11 sera) restano solo
 * artisti che non si ascoltano mai, allargati con i brani più ascoltati di artisti simili. Con [ModoRadio.PREFERITI]
 * niente rete: preferiti e scaricati mescolati.
 */
object CostruttoreRadio {
    const val QUANTI = 25

    suspend fun brani(seme: Brano, presenti: List<Brano>, modo: ModoRadio, app: FonotecaApp? = null): List<Brano> = withContext(Dispatchers.IO + Vigile.sottofondo()) {
        if (modo == ModoRadio.SPENTA) return@withContext emptyList()
        if (modo == ModoRadio.PREFERITI) return@withContext dallaLibreria(app, presenti)
        if (seme.fonte != Fonte.YOUTUBE_MUSIC) return@withContext emptyList()
        val yt = YouTubeMusic()
        val radio = runCatching { yt.radio(seme.id) }.onFailure { Log.w("Radio", "Radio non letta: ${it.message}") }.getOrDefault(emptyList())
        when (modo) {
            ModoRadio.ARTISTA -> Radio.diversifica(radio + dellArtista(yt, seme), presenti, modo, seme).take(QUANTI)
            ModoRadio.SCOPERTE -> {
                val noti = artistiNoti(app)
                Radio.diversifica(radio + daArtistiSimili(yt, seme, noti), presenti, modo, seme, noti).take(QUANTI)
            }
            else -> Radio.diversifica(radio, presenti, modo, seme).take(QUANTI)
        }
    }

    private fun dellArtista(yt: YouTubeMusic, seme: Brano): List<Brano> {
        val id = seme.idArtisti.firstOrNull() ?: return emptyList()
        val pagina = runCatching { yt.paginaArtista(id) }.getOrNull() ?: return emptyList()
        val album = (pagina.album + pagina.singoli).shuffled().take(2)
            .flatMap { a -> runCatching { yt.braniAlbum(a) }.getOrDefault(emptyList()) }
        return (pagina.braniTop + album).shuffled()
    }

    /** Scoperte: i brani più ascoltati di quattro artisti simili a quello di partenza che non si ascoltano già. */
    private fun daArtistiSimili(yt: YouTubeMusic, seme: Brano, noti: Set<String>): List<Brano> {
        val id = seme.idArtisti.firstOrNull() ?: return emptyList()
        val simili = runCatching { yt.paginaArtista(id).simili }.getOrDefault(emptyList())
            .filter { Rilevanza.normalizza(it.nome) !in noti }
            .shuffled().take(4)
        return simili.flatMap { a -> runCatching { yt.paginaArtista(a.id).braniTop.take(3) }.getOrDefault(emptyList()) }.shuffled()
    }

    /** Gli artisti che si ascoltano già (cronologia e preferiti), normalizzati come in [Radio.artistaPrincipale]. */
    private suspend fun artistiNoti(app: FonotecaApp?): Set<String> {
        app ?: return emptySet()
        val ascoltati = app.db.ascolti().artistiPiuAscoltati(0, 300).map { Rilevanza.normalizza(it.nome) }
        val preferiti = app.db.preferiti().brani().first().map { Rilevanza.normalizza(it.artistaPrincipale) }
        return (ascoltati + preferiti).filter { it.isNotBlank() }.toSet()
    }

    /** Dai preferiti: preferiti e scaricati mescolati, senza quelli già in coda. Funziona senza rete. */
    private suspend fun dallaLibreria(app: FonotecaApp?, presenti: List<Brano>): List<Brano> {
        app ?: return emptyList()
        val preferiti = app.db.preferiti().brani().first().map { it.brano() }
        val scaricati = app.db.catalogo().archiviati().first().filter { it.file != null }.map { it.branoArchiviato() }
        val giaInCoda = presenti.map { it.chiave() }.toSet()
        val tutti = (preferiti + scaricati).distinctBy { it.chiave() }.filter { it.chiave() !in giaInCoda }.shuffled()
        return Radio.diversifica(tutti, presenti, ModoRadio.PREFERITI, presenti.lastOrNull()).take(QUANTI)
    }
}
