package it.fonoteca.dati

import it.fonoteca.Registro
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Brano
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Operazioni sulla libreria personale: preferiti di brani e album, playlist proprie (compiti 12 e 13).
 * [accountCollegato] dice se c'è l'account di YouTube Music: senza valore predefinito, così nessuna piattaforma
 * smette in silenzio di mandare i mi piace. In [cartellaDati] stanno le immagini delle playlist scelte a mano.
 */
class Libreria(private val db: FonotecaDb, private val ambito: CoroutineScope, private val cartellaDati: File,
               private val accountCollegato: () -> Boolean) {
    private fun adesso() = System.currentTimeMillis()

    fun preferito(b: Brano): Flow<Boolean> = db.preferiti().branoPreferito(b.chiave())
    fun cambiaPreferito(b: Brano, preferito: Boolean) = ambito.launch(Dispatchers.IO) {
        db.brani().inserisciSeMancano(listOf(b.entita()))
        if (preferito) db.preferiti().aggiungiBrano(PreferitoBrano(b.chiave(), adesso())) else db.preferiti().togliBrano(b.chiave())
        // Con l'account collegato il cuore vale anche su music.youtube.com (compito 19).
        if (b.fonte == it.fonoteca.sorgenti.Fonte.YOUTUBE_MUSIC && accountCollegato()) {
            runCatching { it.fonoteca.sorgenti.YouTubeMusic().mettiMiPiace(b.id, preferito) }
                .onFailure { e -> Registro.w("Libreria", "Mi piace non inviato a YouTube Music: ${e.message}") }
        }
    }

    fun albumPreferito(id: String): Flow<Boolean> = db.preferiti().albumPreferito(id)
    fun cambiaAlbumPreferito(a: Album, preferito: Boolean) = ambito.launch(Dispatchers.IO) {
        db.preferiti().salvaAlbum(AlbumEntita(a.id, a.titolo, a.artista, a.idArtista, a.anno, a.tipo, a.copertina))
        if (preferito) db.preferiti().aggiungiAlbum(PreferitoAlbum(a.id, adesso())) else db.preferiti().togliAlbum(a.id)
    }

    suspend fun creaPlaylist(nome: String, brani: List<Brano> = emptyList(), origine: String = "fonoteca",
                             seguita: Boolean = false, autore: String? = null, idEsterno: String? = null): Long = withContext(Dispatchers.IO) {
        val id = db.playlist().crea(PlaylistEntita(nome = nome.trim().ifEmpty { "Nuova playlist" }, origine = origine,
            creataIl = adesso(), modificataIl = adesso(), seguita = seguita, autore = autore, idEsterno = idEsterno))
        if (brani.isNotEmpty()) aggiungiSubito(id, brani)
        id
    }

    private suspend fun aggiungiSubito(id: Long, brani: List<Brano>): Int {
        // A blocchi: provato con 2000 brani (compito 4, prova di carico).
        db.brani().inserisciSeMancano(brani.distinctBy { it.chiave() }.map { it.entita() })
        return db.playlistViste().aggiungiInFondo(id, brani.map { it.chiave() }, adesso())
    }

    /** Aggiunge in fondo alla playlist, senza doppioni; restituisce quanti brani sono stati aggiunti davvero. */
    suspend fun aggiungiAPlaylist(id: Long, brani: List<Brano>): Int = withContext(Dispatchers.IO) { aggiungiSubito(id, brani) }

    fun rinomina(id: Long, nome: String) = ambito.launch(Dispatchers.IO) { db.playlist().rinomina(id, nome.trim(), adesso()) }
    fun elimina(id: Long) = ambito.launch(Dispatchers.IO) {
        val immagine = ImmaginiPlaylist.file(db.playlist().copertina(id), cartellaDati)
        db.playlist().elimina(id)
        immagine?.delete()
    }

    /** L'immagine della playlist scelta dalla galleria (JPEG già quadrato e ridotto dalla piattaforma); la vecchia si cancella. */
    fun cambiaImmagine(id: Long, jpeg: ByteArray) = ambito.launch(Dispatchers.IO) {
        sostituisciImmagine(id, ImmaginiPlaylist.scrivi(cartellaDati, id, jpeg))
    }

    /** Torna alla copertina automatica (quella del primo brano) e cancella l'immagine scelta a mano. */
    fun immagineAutomatica(id: Long) = ambito.launch(Dispatchers.IO) { sostituisciImmagine(id, null) }

    private suspend fun sostituisciImmagine(id: Long, nuova: String?) {
        val vecchia = ImmaginiPlaylist.file(db.playlist().copertina(id), cartellaDati)
        db.playlist().cambiaCopertina(id, nuova, adesso())
        vecchia?.delete()
    }
    fun riordina(id: Long, chiavi: List<String>) = ambito.launch(Dispatchers.IO) { db.playlist().impostaBrani(id, chiavi, adesso()) }
    fun togliDaPlaylist(id: Long, chiavi: List<String>, daTogliere: String) = riordina(id, chiavi.filter { it != daTogliere })
}
