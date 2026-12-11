package it.fonoteca.dati

import it.fonoteca.Registro
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Brano
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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

    /** Artisti seguiti (11/12, filtro Artisti della Libreria): nome e foto si salvano con l'id, per l'elenco senza rete. */
    fun artistaSeguito(id: String): Flow<Boolean> = db.preferiti().artistaSeguito(id)
    fun cambiaArtistaSeguito(id: String, nome: String, copertina: String?, seguito: Boolean) = ambito.launch(Dispatchers.IO) {
        if (seguito) db.preferiti().segui(ArtistaSeguito(id, nome, copertina, adesso())) else db.preferiti().smettiDiSeguire(id)
    }

    /** L'id della playlist con [idEsterno] se è nella Libreria, altrimenti null (si aggiorna da solo). */
    fun playlistSalvata(idEsterno: String): Flow<Long?> = db.playlist().osservaPerIdEsterno(idEsterno)

    /**
     * Salva nella Libreria, come playlist seguita, la playlist di un altro utente con i brani che la sua pagina ha già
     * caricato: nessuna richiesta in più. Se c'è già (stesso [idEsterno]) resta quella. Gira nell'ambito della
     * Libreria e non della pagina: chi la lascia a metà non trova una playlist senza brani. Si toglie con [elimina].
     */
    fun salvaPlaylistSeguita(idEsterno: String, nome: String, autore: String?, copertina: String?, brani: List<Brano>): Deferred<Long> =
        ambito.async(Dispatchers.IO) {
            val adesso = adesso()
            db.brani().inserisciSeMancano(brani.distinctBy { it.chiave() }.map { it.entita() })
            db.playlist().salvaSeguita(PlaylistEntita(nome = nome.trim().ifEmpty { "Playlist" }, origine = "youtube",
                creataIl = adesso, modificataIl = adesso, seguita = true, autore = autore?.takeIf { it.isNotBlank() },
                idEsterno = idEsterno, copertina = copertina), brani.map { it.chiave() })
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
    fun riordina(id: Long, chiavi: List<String>) = ambito.launch(Dispatchers.IO) { db.playlist().riordina(id, chiavi, adesso()) }
    fun togliDaPlaylist(id: Long, chiavi: List<String>, daTogliere: String) = riordina(id, chiavi.filter { it != daTogliere })

    /** Le playlist che contengono [b] (il + della barra del PC, 11/12); si aggiorna da solo. */
    fun playlistCon(b: Brano): Flow<Set<Long>> = db.playlistViste().conBrano(b.chiave()).map { it.toSet() }

    /** Toglie [b] dalla playlist [id], dovunque sia (il menu del + della barra del PC, 11/12). */
    fun togliBrano(id: Long, b: Brano) = ambito.launch(Dispatchers.IO) {
        val chiavi = db.playlistViste().inOrdine(id)
        val k = b.chiave()
        if (k in chiavi) db.playlist().riordina(id, chiavi.filter { it != k }, adesso())
    }

    companion object {
        /**
         * L'idEsterno di una playlist di YouTube Music: "VL" più il suo id, come la chiede YouTubeMusic.braniPlaylist,
         * così "PL…" e "VLPL…" sono la stessa. Null per "Brani che ti piacciono" (VLLM), che è già nei preferiti.
         */
        fun idEsternoYouTube(id: String): String? = (if (id.startsWith("VL")) id else "VL$id").takeIf { it != "VLLM" }
    }
}
