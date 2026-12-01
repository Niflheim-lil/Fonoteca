package it.fonoteca.player

import it.fonoteca.Marchio
import it.fonoteca.conNumero
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.brano
import it.fonoteca.home.brano
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Android Auto (compito 22): l'albero che si sfoglia sul cruscotto e la ricerca, anche a voce.
 *
 * Radice con quattro schede: Per te (ascoltati di recente, consigliati, raccolte della settimana, fuori tema),
 * Preferiti, Playlist, Album (scaricati e preferiti). Toccando un brano suona tutta la sua lista da quel punto.
 *
 * Identificativi: cartella "c|<contesto>", brano "b|<contesto>|<chiave>"; il contesto dice da quale lista viene
 * ("recenti", "consigliati", "fuori", "racc:<id>", "preferiti", "pl:<id>", "albloc:<titolo>\n<artista>",
 * "albyt:<id>", "cerca:<testo>") ed è codificato con Uri.encode.
 */
class AlberoAuto(
    private val app: FonotecaApp,
    private val ambito: CoroutineScope,
    /** Tasti multimediali (cuffie, auto) che il servizio vuole fermare prima di Media3: true = ignorato (compito 58). */
    private val filtroTasti: (MediaSession.ControllerInfo, android.content.Intent) -> Boolean = { _, _ -> false },
) : MediaLibrarySession.Callback {

    override fun onMediaButtonEvent(sessione: MediaSession, controller: MediaSession.ControllerInfo, intent: android.content.Intent): Boolean =
        filtroTasti(controller, intent)

    companion object {
        const val RADICE = "radice"
        private const val PER_TE = "scheda:perte"
        private const val PREFERITI = "scheda:preferiti"
        private const val PLAYLIST = "scheda:playlist"
        private const val ALBUM = "scheda:album"

        // Chiavi di Android Auto per l'aspetto delle liste (griglia o elenco) e per dire che la ricerca c'è.
        private const val STILE_CARTELLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val STILE_BRANI = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val STILE_VOCE = "android.media.browse.CONTENT_STYLE_SINGLE_ITEM_HINT"
        private const val RICERCA = "android.media.browse.SEARCH_SUPPORTED"
        private const val ELENCO = 1
        private const val GRIGLIA = 2

        fun idBrano(contesto: String, chiave: String) = "b|${Uri.encode(contesto)}|$chiave"
        fun idCartella(contesto: String) = "c|${Uri.encode(contesto)}"

        /** (contesto, chiave) da un id di brano, oppure null. */
        fun leggiBrano(id: String): Pair<String, String>? {
            if (!id.startsWith("b|")) return null
            val resto = id.removePrefix("b|")
            val sep = resto.indexOf('|').takeIf { it > 0 } ?: return null
            return Uri.decode(resto.substring(0, sep)) to resto.substring(sep + 1)
        }
        fun leggiCartella(id: String): String? = if (id.startsWith("c|")) Uri.decode(id.removePrefix("c|")) else null
    }

    private val ytm = YouTubeMusic()
    /** Risultati delle ricerche fatte dal cruscotto (testo → brani), per sfogliarli e suonarli. */
    private val ricerche = ConcurrentHashMap<String, List<Brano>>()

    // ---------------------------------------------------------------- Sfogliare

    override fun onGetLibraryRoot(sessione: MediaLibrarySession, browser: MediaSession.ControllerInfo, parametri: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> {
        val extra = Bundle().apply { putBoolean(RICERCA, true); putInt(STILE_CARTELLE, GRIGLIA); putInt(STILE_BRANI, ELENCO) }
        val radice = cartella(RADICE, Marchio.NOME, null)
        return immediato(LibraryResult.ofItem(radice, LibraryParams.Builder().setExtras(extra).build()))
    }

    override fun onGetChildren(
        sessione: MediaLibrarySession, browser: MediaSession.ControllerInfo, padre: String,
        pagina: Int, dimensione: Int, parametri: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = futuro {
        val figli = try { figli(padre) } catch (e: Exception) {
            Log.w("Auto", "Non riesco ad aprire $padre", e); null
        }
        if (figli == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        else LibraryResult.ofItemList(paginaDi(figli, pagina, dimensione), parametri)
    }

    override fun onGetItem(sessione: MediaLibrarySession, browser: MediaSession.ControllerInfo, id: String): ListenableFuture<LibraryResult<MediaItem>> = futuro {
        val voce = when {
            id == RADICE -> cartella(RADICE, Marchio.NOME, null)
            leggiBrano(id) != null -> leggiBrano(id)?.let { (ctx, chiave) -> braniDi(ctx).firstOrNull { Riproducibile.chiave(it) == chiave }?.let { voceAuto(ctx, it) } }
            else -> null
        }
        if (voce == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) else LibraryResult.ofItem(voce, null)
    }

    internal suspend fun figli(padre: String): List<MediaItem>? = when (padre) {
        RADICE -> listOf(
            scheda(PER_TE, "Per te"), scheda(PREFERITI, "Preferiti"), scheda(PLAYLIST, "Playlist"), scheda(ALBUM, "Album"),
        )
        PER_TE -> {
            val home = app.home.contenuto.value ?: app.home.salvata()
            val recenti = braniDi("recenti")
            buildList {
                if (recenti.isNotEmpty()) add(cartella(idCartella("recenti"), "Ascoltati di recente", recenti.firstOrNull()?.copertina))
                home?.consigliati?.takeIf { it.isNotEmpty() }?.let { add(cartella(idCartella("consigliati"), "Consigliati per te", it.first().copertina)) }
                home?.raccolte?.filter { it.brani.isNotEmpty() }?.forEach { add(cartella(idCartella("racc:${it.id}"), it.titolo, it.brani.first().copertina, it.sottotitolo)) }
                home?.fuoriTema?.takeIf { it.isNotEmpty() }?.let { add(cartella(idCartella("fuori"), "Fuori tema", it.first().copertina)) }
            }
        }
        PREFERITI -> braniDi("preferiti").map { voceAuto("preferiti", it) }
        PLAYLIST -> app.db.playlistViste().tutte().first().map { p ->
            cartella(idCartella("pl:${p.id}"), p.nome, p.copertina, conNumero(p.brani, "brano", "brani"))
        }
        ALBUM -> {
            val scaricati = albumScaricati().map { (a, n) ->
                cartella(idCartella("albloc:${a.titolo}\n${a.artista.orEmpty()}"), a.titolo, a.copertina, listOfNotNull(a.artista, conNumero(n, "brano scaricato", "brani scaricati")).joinToString(" · "))
            }
            val preferiti = app.db.preferiti().albumPreferiti().first().map { a ->
                cartella(idCartella("albyt:${a.id}"), a.titolo, a.copertina, a.artista)
            }
            (scaricati + preferiti).distinctBy { it.mediaMetadata.title.toString().lowercase() + "|" + it.mediaMetadata.subtitle }
        }
        else -> leggiCartella(padre)?.let { ctx -> braniDi(ctx).map { voceAuto(ctx, it) } }
    }

    /** I brani di una lista, dal suo contesto. */
    internal suspend fun braniDi(contesto: String): List<Brano> {
        val home by lazy { app.home.contenuto.value }
        return when {
            contesto == "recenti" -> app.db.ascolti().recenti(50).first().map { it.brano() }
            contesto == "consigliati" -> (home ?: app.home.salvata())?.consigliati.orEmpty()
            contesto == "fuori" -> (home ?: app.home.salvata())?.fuoriTema.orEmpty()
            contesto.startsWith("racc:") -> (home ?: app.home.salvata())?.raccolte?.firstOrNull { it.id == contesto.removePrefix("racc:") }?.brani.orEmpty()
            contesto == "preferiti" -> app.db.preferiti().brani().first().map(BranoEntita::brano)
            contesto.startsWith("pl:") -> contesto.removePrefix("pl:").toLongOrNull()?.let { app.db.playlistViste().brani(it).first().map(BranoEntita::brano) }.orEmpty()
            contesto.startsWith("albloc:") -> {
                val (titolo, artista) = contesto.removePrefix("albloc:").split('\n', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                app.db.catalogo().archiviati().first()
                    .filter { it.album == titolo && it.artisti.substringBefore(BranoEntita.SEPARATORE_ARTISTI) == artista }
                    .map { it.comeBrano() }
            }
            contesto.startsWith("albyt:") -> {
                val id = contesto.removePrefix("albyt:")
                val a = app.db.preferiti().album(id)
                ytm.braniAlbum(Album(id, a?.titolo ?: "", a?.artista, a?.anno, a?.copertina, a?.tipo, a?.idArtista))
            }
            contesto.startsWith("cerca:") -> contesto.removePrefix("cerca:").let { q -> ricerche[q] ?: cerca(q) }
            else -> emptyList()
        }
    }

    private suspend fun albumScaricati(): List<Pair<Album, Int>> = app.db.catalogo().archiviati().first()
        .filter { !it.album.isNullOrBlank() }
        .groupBy { it.album!! to it.artisti.substringBefore(BranoEntita.SEPARATORE_ARTISTI) }
        .map { (k, v) -> Album("locale", k.first, k.second, null, v.firstNotNullOfOrNull { it.copertina }) to v.size }
        .sortedBy { it.first.titolo.lowercase() }

    private fun it.fonoteca.dati.BranoArchiviato.comeBrano() = Brano(
        fonte = if (chiave.startsWith("sc:")) it.fonoteca.sorgenti.Fonte.SOUNDCLOUD else it.fonoteca.sorgenti.Fonte.YOUTUBE_MUSIC,
        id = chiave.substringAfter(':'), titolo = titolo,
        artisti = artisti.split(BranoEntita.SEPARATORE_ARTISTI).filter { a -> a.isNotBlank() },
        album = album, durataSecondi = durataSecondi, copertina = copertina,
    )

    // ---------------------------------------------------------------- Ricerca (anche a voce)

    private fun cerca(testo: String): List<Brano> =
        ytm.cercaBrani(testo).take(30).also { ricerche[testo] = it }

    override fun onSearch(sessione: MediaLibrarySession, browser: MediaSession.ControllerInfo, testo: String, parametri: LibraryParams?): ListenableFuture<LibraryResult<Void>> {
        ambito.launch {
            val n = runCatching { cerca(testo).size }.getOrElse { Log.w("Auto", "Ricerca non riuscita", it); 0 }
            sessione.notifySearchResultChanged(browser, testo, n, parametri)
        }
        return immediato(LibraryResult.ofVoid())
    }

    override fun onGetSearchResult(
        sessione: MediaLibrarySession, browser: MediaSession.ControllerInfo, testo: String,
        pagina: Int, dimensione: Int, parametri: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = futuro {
        val brani = ricerche[testo] ?: runCatching { cerca(testo) }.getOrDefault(emptyList())
        LibraryResult.ofItemList(paginaDi(brani.map { voceAuto("cerca:$testo", it) }, pagina, dimensione), parametri)
    }

    // ---------------------------------------------------------------- Suonare

    /**
     * Un brano toccato sul cruscotto arriva solo col suo id: si suona tutta la sua lista da lì.
     * "Ok Google, metti Salmo su Brotify" arriva senza id e con il testo da cercare.
     */
    override fun onSetMediaItems(
        sessione: MediaSession, controller: MediaSession.ControllerInfo, voci: MutableList<MediaItem>,
        indice: Int, posizioneMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        val unica = voci.singleOrNull()
        if (unica == null || unica.localConfiguration != null) return super.onSetMediaItems(sessione, controller, voci, indice, posizioneMs)
        return futuro {
            val daCercare = unica.requestMetadata.searchQuery?.toString()
            val (contesto, chiave) = when {
                leggiBrano(unica.mediaId) != null -> leggiBrano(unica.mediaId)!!
                leggiCartella(unica.mediaId) != null -> leggiCartella(unica.mediaId)!! to null
                unica.mediaId.isBlank() && daCercare != null -> "cerca:$daCercare" to null
                unica.mediaId.isBlank() -> "recenti" to null
                else -> "" to unica.mediaId
            }
            val brani = if (contesto.isEmpty()) listOfNotNull(app.db.brani().trova(chiave!!)?.brano()) else braniDi(contesto)
            val da = chiave?.let { k -> brani.indexOfFirst { Riproducibile.chiave(it) == k } }?.takeIf { it >= 0 } ?: 0
            MediaSession.MediaItemsWithStartPosition(brani.map(Riproducibile::voce), da, if (chiave != null) posizioneMs else 0L)
        }
    }

    /** Brani aggiunti alla coda dal cruscotto (solo id): si ricostruiscono dalla Fonoteca o dalla lista di provenienza. */
    override fun onAddMediaItems(sessione: MediaSession, controller: MediaSession.ControllerInfo, voci: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> {
        if (voci.all { it.localConfiguration != null }) return immediato(voci)
        return futuro {
            voci.flatMap { v ->
                when {
                    v.localConfiguration != null -> listOf(v)
                    leggiBrano(v.mediaId) != null -> leggiBrano(v.mediaId)!!.let { (ctx, k) ->
                        listOfNotNull(braniDi(ctx).firstOrNull { Riproducibile.chiave(it) == k }?.let(Riproducibile::voce))
                    }
                    v.requestMetadata.searchQuery != null -> braniDi("cerca:${v.requestMetadata.searchQuery}").map(Riproducibile::voce)
                    else -> listOfNotNull(app.db.brani().trova(v.mediaId)?.brano()?.let(Riproducibile::voce))
                }
            }.toMutableList()
        }
    }

    /** Ripresa dai comandi di sistema o dal Bluetooth dopo un riavvio: la coda salvata, dal punto in cui era. */
    override fun onPlaybackResumption(sessione: MediaSession, controller: MediaSession.ControllerInfo, perSuonare: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = futuro {
        val brani = app.db.coda().voci().mapNotNull { app.db.brani().trova(it.chiaveBrano)?.brano() }
        val (indice, pos) = app.preferenze.posizioneCoda()
        MediaSession.MediaItemsWithStartPosition(brani.map(Riproducibile::voce), indice.coerceIn(0, (brani.size - 1).coerceAtLeast(0)), pos.coerceAtLeast(0))
    }

    // ---------------------------------------------------------------- Voci

    private fun scheda(id: String, titolo: String) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(titolo).setIsBrowsable(true).setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            .setExtras(Bundle().apply { putInt(STILE_CARTELLE, GRIGLIA); putInt(STILE_BRANI, ELENCO) })
            .build(),
    ).build()

    private fun cartella(id: String, titolo: String, copertina: String?, sottotitolo: String? = null) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(titolo).setSubtitle(sottotitolo)
            // Si sfoglia e si suona tutta insieme (tasto play della cartella sul cruscotto).
            .setIsBrowsable(true).setIsPlayable(id != RADICE)
            .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
            .setArtworkUri(ProviderCopertine.uri(app, copertina))
            .setExtras(Bundle().apply { putInt(STILE_BRANI, ELENCO); putInt(STILE_VOCE, GRIGLIA) })
            .build(),
    ).build()

    private fun voceAuto(contesto: String, b: Brano) = MediaItem.Builder().setMediaId(idBrano(contesto, Riproducibile.chiave(b))).setMediaMetadata(
        MediaMetadata.Builder().setTitle(b.titolo).setArtist(b.artisti.joinToString(", ")).setAlbumTitle(b.album)
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setArtworkUri(ProviderCopertine.uri(app, b.copertina))
            .build(),
    ).build()

    private fun <T> paginaDi(l: List<T>, pagina: Int, dimensione: Int): List<T> =
        if (dimensione <= 0 || dimensione == Int.MAX_VALUE) l else l.drop(pagina * dimensione).take(dimensione)

    private fun <T> immediato(v: T): ListenableFuture<T> = SettableFuture.create<T>().apply { set(v) }

    private fun <T> futuro(blocco: suspend () -> T): ListenableFuture<T> {
        val f = SettableFuture.create<T>()
        ambito.launch(Dispatchers.IO) {
            try { f.set(blocco()) } catch (e: Throwable) { Log.w("Auto", "Richiesta non riuscita", e); f.setException(e) }
        }
        return f
    }
}
