package it.fonoteca.player

import it.fonoteca.Registro
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Radio
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import it.fonoteca.dati.brano
import it.fonoteca.dati.chiave
import it.fonoteca.sorgenti.Rilevanza

/**
 * Brani con cui continuare dopo [seme] (26/11): la radio di YouTube Music, ripulita dalle altre versioni dello stesso
 * brano e con gli artisti alternati. Con [ModoRadio.ARTISTA] restano i brani dello stesso artista, allargati con i
 * suoi brani più ascoltati e con quelli di due suoi album a caso. Con [ModoRadio.SCOPERTE] (26/11 sera) restano solo
 * artisti che non si ascoltano mai, allargati con i brani più ascoltati di artisti simili. Con [ModoRadio.PREFERITI]
 * niente rete: preferiti e scaricati mescolati.
 *
 * Il database è obbligatorio: senza, Dai preferiti resterebbe vuota e Scoperte perderebbe in silenzio il filtro degli
 * artisti già noti.
 */
object CostruttoreRadio {
    const val QUANTI = 25

    suspend fun brani(seme: Brano, presenti: List<Brano>, modo: ModoRadio, db: FonotecaDb): List<Brano> = withContext(Dispatchers.IO + Vigile.sottofondo()) {
        if (modo == ModoRadio.SPENTA) return@withContext emptyList()
        if (modo == ModoRadio.PREFERITI) return@withContext dallaLibreria(db, presenti)
        if (seme.fonte != Fonte.YOUTUBE_MUSIC) return@withContext emptyList()
        val yt = YouTubeMusic()
        val radio = runCatching { yt.radio(seme.id) }.onFailure { Registro.w("Radio", "Radio non letta: ${it.message}") }.getOrDefault(emptyList())
        when (modo) {
            ModoRadio.ARTISTA -> Radio.diversifica(radio + dellArtista(yt, seme), presenti, modo, seme).take(QUANTI)
            ModoRadio.SCOPERTE -> {
                val noti = artistiNoti(db)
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
    private suspend fun artistiNoti(db: FonotecaDb): Set<String> {
        val ascoltati = db.ascolti().artistiPiuAscoltati(0, 300).map { Rilevanza.normalizza(it.nome) }
        val preferiti = db.preferiti().brani().first().map { Rilevanza.normalizza(it.artistaPrincipale) }
        return (ascoltati + preferiti).filter { it.isNotBlank() }.toSet()
    }

    /** Dai preferiti: preferiti e scaricati mescolati, senza quelli già in coda. Funziona senza rete. */
    private suspend fun dallaLibreria(db: FonotecaDb, presenti: List<Brano>): List<Brano> {
        val preferiti = db.preferiti().brani().first().map { it.brano() }
        val scaricati = db.catalogo().archiviati().first().filter { it.file != null }.map { it.brano() }
        val giaInCoda = presenti.map { it.chiave() }.toSet()
        val tutti = (preferiti + scaricati).distinctBy { it.chiave() }.filter { it.chiave() !in giaInCoda }.shuffled()
        // Ne servono 25: si passano a diversifica solo i primi a caso, perché confronta ogni brano con tutti quelli già
        // tenuti. Con 2000 preferiti ci metteva minuti e la Coda restava in attesa (prova del 01/12, compito 59).
        return Radio.diversifica(tutti.take(QUANTI * 8), presenti, ModoRadio.PREFERITI, presenti.lastOrNull()).take(QUANTI)
    }
}
