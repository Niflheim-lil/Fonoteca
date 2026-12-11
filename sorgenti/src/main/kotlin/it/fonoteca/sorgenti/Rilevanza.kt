package it.fonoteca.sorgenti

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * Ordine dei risultati della ricerca (regole di Claudio, 25/11/2026).
 * Generale: 1) l'artista, 2) gli album (prima quelli dell'artista trovato), 3) i brani, 4) le playlist.
 * Dentro ogni gruppo: prima chi ha la ricerca intera nel nome (esatta o parola intera), poi chi la contiene in parte.
 * Per i brani conta prima l'artista: "Salmo" di un altro artista va dopo i brani di Salmo.
 * A parità di punteggio resta l'ordine di YouTube Music (che conosce la popolarità).
 */
object Rilevanza {

    // Compilate una volta: normalizza si chiama a ogni carattere scritto, su ogni brano confrontato.
    private val SEGNI_DIACRITICI = Regex("\\p{M}+")
    private val NON_LETTERE_NE_CIFRE = Regex("[^\\p{L}\\p{N}]+")

    /** Minuscole, senza accenti né punteggiatura: "Città!" e "citta" sono la stessa parola. */
    fun normalizza(s: String): String = Normalizer.normalize(s.lowercase(Locale.ITALIAN), Normalizer.Form.NFD)
        .replace(SEGNI_DIACRITICI, "")
        .replace(NON_LETTERE_NE_CIFRE, " ")
        .trim()

    /** 3 = nome uguale alla ricerca, 2 = la ricerca è una o più parole intere del nome, 1 = contenuta in parte, 0 = no. */
    fun grado(nome: String?, ricerca: String): Int {
        if (nome == null) return 0
        val n = normalizza(nome); val q = normalizza(ricerca)
        return when {
            q.isEmpty() -> 0
            n == q -> 3
            " $n ".contains(" $q ") -> 2
            n.contains(q) -> 1
            else -> 0
        }
    }

    /** Titolo senza le aggiunte che non contano per riconoscerlo: "(Remastered 2009)", "[Live]", "feat. X", "con X". */
    fun titoloBase(t: String): String = normalizza(
        t.replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .replace(Regex("(?i)\\s+(feat\\.?|ft\\.?|con)\\s+.*$"), " ")
    ).ifEmpty { normalizza(t) }

    /** Corrispondenza di un elemento con la ricerca, contando anche "titolo + artista" scritti insieme. */
    fun gradoElemento(e: Elemento, ricerca: String): Int = when (e) {
        is Elemento.DiArtista -> grado(e.artista.nome, ricerca)
        is Elemento.DiAlbum -> maxOf(grado(e.album.titolo, ricerca), titoloEArtista(e.album.titolo, listOfNotNull(e.album.artista), ricerca))
        is Elemento.DiBrano -> maxOf(grado(titoloBase(e.brano.titolo), ricerca), grado(e.brano.titolo, ricerca),
            titoloEArtista(e.brano.titolo, e.brano.artisti, ricerca))
        is Elemento.DiPlaylist -> grado(e.playlist.titolo, ricerca)
    }

    /** 3 se la ricerca contiene per intero sia il titolo sia uno degli artisti (es. "ho paura di uscire salmo"). */
    fun titoloEArtista(titolo: String, artisti: List<String>, ricerca: String): Int {
        val q = " ${normalizza(ricerca)} "; val t = titoloBase(titolo)
        if (t.isEmpty() || !q.contains(" $t ")) return 0
        return if (artisti.any { a -> normalizza(a).let { it.isNotEmpty() && q.contains(" $it ") } }) 3 else 0
    }

    /**
     * La ricerca è dubbia (11/12): sembra una frase (almeno 3 parole) e nessun risultato la contiene per intero nel nome,
     * nel titolo o in titolo + artista. Allora si prova Genius con le parole dei testi ([Genius]). "ne è valsa la pena"
     * trova il brano col suo titolo e non è dubbia; "tu parli di me ma guardati te" sì.
     */
    fun ricercaDubbia(g: Generale, ricerca: String): Boolean {
        if (normalizza(ricerca).split(' ').count { it.isNotEmpty() } < 3) return false
        val ricerche = listOf(ricerca, g.ricercaUsata).filter { it.isNotBlank() }.distinct()
        return (listOfNotNull(g.principale) + g.resto).none { e -> ricerche.any { gradoElemento(e, it) >= 2 } }
    }

    enum class Legame(val titolo: String) {
        ALBUM_DEL_BRANO("Dall'album"), ARTISTA("Artista"), ALTRE_VERSIONI("Altre versioni"),
        BRANI_ALBUM("Brani dell'album"), ALBUM_ARTISTA("Album"), BRANI_ARTISTA("Brani più ascoltati"), BRANI_PLAYLIST("Brani della playlist"),
    }

    data class Gruppo(val legame: Legame, val elementi: List<Elemento>)

    data class Generale(
        /** Il risultato che corrisponde meglio, di qualunque tipo. */
        val principale: Elemento?,
        /** Gli elementi collegati al principale, a gruppi (album e artista di un brano, album e brani di un artista...). */
        val collegati: List<Gruppo>,
        /** Album o playlist principale: i suoi brani vanno caricati a parte (pagina browse). */
        val daCaricare: Elemento?,
        /** Tutto il resto, per grado di corrispondenza: prima chi contiene tutta la ricerca, poi chi ne contiene una parte. */
        val resto: List<Elemento>,
        /** Solo i brani di SoundCloud che YouTube Music non ha (patch 0.9, P1b). */
        val soundcloud: List<Brano>,
        /** La ricerca usata per i confronti: quella corretta da YouTube Music se c'era un refuso. */
        val ricercaUsata: String,
    )

    /**
     * Regole di Claudio (25/11/2026, seconda versione): la Generale capisce cosa si cerca.
     * 1) In cima il risultato principale, di qualunque tipo: la corrispondenza migliore; a parità vince quello che
     *    YouTube Music mette in cima (che conosce popolarità e refusi), poi l'ordine di YouTube Music.
     * 2) Subito dopo i suoi collegati. 3) Poi il resto per grado di corrispondenza.
     */
    fun generale(r: RisultatiRicerca, ricercaScritta: String, quantiResto: Int = 25, quantiSc: Int = 5): Generale {
        val q = r.correzione ?: ricercaScritta
        // Tutti i candidati, senza doppioni, nell'ordine di YouTube Music: prima la ricerca mista, poi quelle filtrate.
        val tutti = LinkedHashMap<String, Elemento>()
        listOfNotNull(r.principaleYtm).plus(r.misti)
            .plus(r.artisti.map(Elemento::DiArtista)).plus(r.album.map(Elemento::DiAlbum))
            .plus(r.brani.map { Elemento.DiBrano(it) }).plus(r.playlist.map(Elemento::DiPlaylist))
            .forEach { e -> tutti.putIfAbsent(e.chiave, e) }
        val candidati = tutti.values.toList()

        // Il principale: un video in cima viene sostituito dal brano ufficiale con lo stesso titolo e artista, se c'è.
        val inCima = r.principaleYtm?.let { p -> if (p is Elemento.DiBrano && p.video) versioneUfficiale(p.brano, candidati) ?: p else p }
        val migliore = candidati.maxOfOrNull { gradoElemento(it, q) } ?: 0
        val scelto = when {
            inCima != null && gradoElemento(inCima, q) >= migliore -> inCima
            // Pareggio di corrispondenza: tipo di quello che YouTube Music mette in cima, poi ordine di YouTube Music.
            else -> candidati.filter { gradoElemento(it, q) == migliore && migliore > 0 }
                .sortedBy { if (inCima != null && it::class == inCima::class) 0 else 1 }.firstOrNull() ?: inCima
        }
        // La scheda in cima di YouTube Music non dice l'album del brano: lo si prende dallo stesso brano nella ricerca "Brani".
        val principale = if (scelto is Elemento.DiBrano && scelto.brano.albumId == null) {
            r.brani.firstOrNull { it.id == scelto.brano.id && it.albumId != null }
                ?.let { completo -> scelto.copy(brano = scelto.brano.copy(album = completo.album, albumId = completo.albumId,
                    idArtisti = scelto.brano.idArtisti.ifEmpty { completo.idArtisti })) } ?: scelto
        } else scelto

        val gruppi = mutableListOf<Gruppo>()
        var daCaricare: Elemento? = null
        when (principale) {
            is Elemento.DiBrano -> {
                val b = principale.brano
                albumDi(b, r)?.let { gruppi += Gruppo(Legame.ALBUM_DEL_BRANO, listOf(it)) }
                artistaDi(b.idArtisti.firstOrNull(), b.artisti.firstOrNull(), r, candidati)?.let { gruppi += Gruppo(Legame.ARTISTA, listOf(it)) }
                val base = titoloBase(b.titolo)
                val versioni = (candidati + r.correlatiPrincipale.map { Elemento.DiBrano(it) }).filterIsInstance<Elemento.DiBrano>()
                    .filter { it.brano.id != b.id && base.isNotEmpty() && " ${normalizza(it.brano.titolo)} ".contains(" $base ") }
                    // Stessa canzone: stesso artista, oppure il suo nome nel titolo (remix "Salmo - ..."); "90MIN DI SCHIAFFI" di un altro no.
                    .filter { v -> v.brano.artisti.any { a -> b.artisti.any { normalizza(it) == normalizza(a) } } ||
                        b.artisti.any { a -> normalizza(a).let { it.isNotEmpty() && " ${normalizza(v.brano.titolo)} ".contains(" $it ") } } }
                    .distinctBy { it.chiave }.take(4)
                if (versioni.isNotEmpty()) gruppi += Gruppo(Legame.ALTRE_VERSIONI, versioni)
            }
            is Elemento.DiAlbum -> {
                artistaDi(principale.album.idArtista, principale.album.artista, r, candidati)?.let { gruppi += Gruppo(Legame.ARTISTA, listOf(it)) }
                daCaricare = principale
            }
            is Elemento.DiArtista -> {
                val a = principale.artista
                val suoiAlbum = candidati.filterIsInstance<Elemento.DiAlbum>().filter { dellArtista(it.album.idArtista, it.album.artista, a) }.take(8)
                if (suoiAlbum.isNotEmpty()) gruppi += Gruppo(Legame.ALBUM_ARTISTA, suoiAlbum)
                // I correlati della scheda di un artista non riportano l'artista: è lui.
                val correlati = r.correlatiPrincipale.takeIf { r.principaleYtm == principale }.orEmpty()
                    .map { if (it.artisti.isEmpty()) it.copy(artisti = listOf(a.nome), idArtisti = listOf(a.id)) else it }
                val suoiBrani = (correlati.map { Elemento.DiBrano(it) } +
                    candidati.filterIsInstance<Elemento.DiBrano>().filter { e -> a.id in e.brano.idArtisti || e.brano.artisti.any { normalizza(it) == normalizza(a.nome) } })
                    .distinctBy { it.chiave }.take(6)
                if (suoiBrani.isNotEmpty()) gruppi += Gruppo(Legame.BRANI_ARTISTA, suoiBrani)
            }
            is Elemento.DiPlaylist -> daCaricare = principale
            null -> {}
        }

        val giaMostrati = (listOfNotNull(principale) + gruppi.flatMap { it.elementi }).map { it.chiave }.toSet()
        val resto = candidati.filter { it.chiave !in giaMostrati }
            .withIndex().sortedWith(compareByDescending<IndexedValue<Elemento>> { gradoElemento(it.value, q) }.thenBy { it.index })
            .map { it.value }.take(quantiResto)
        return Generale(principale, gruppi, daCaricare, resto, RilevanzaSoundCloud.soloSuSoundCloud(r).take(quantiSc), q)
    }

    /**
     * Con la sola ricerca mista (piano del 26/11) manca un dato: la scheda in cima di YouTube Music non dice l'album di
     * un brano. Solo in quel caso serve anche la sezione Brani, che lo riporta ("Dall'album" sotto il principale).
     */
    fun serveSezioneBrani(g: Generale): Boolean =
        (g.principale as? Elemento.DiBrano)?.brano?.let { it.fonte == Fonte.YOUTUBE_MUSIC && it.albumId == null } == true

    private fun versioneUfficiale(video: Brano, candidati: List<Elemento>): Elemento? = candidati.filterIsInstance<Elemento.DiBrano>()
        .firstOrNull { !it.video && it.brano.id != video.id && titoloBase(it.brano.titolo) == titoloBase(video.titolo) &&
            it.brano.artisti.any { a -> video.artisti.any { normalizza(it) == normalizza(a) } } }

    private fun albumDi(b: Brano, r: RisultatiRicerca): Elemento? {
        val id = b.albumId ?: return null
        val trovato = (r.album + r.misti.filterIsInstance<Elemento.DiAlbum>().map { it.album }).firstOrNull { it.id == id }
        return Elemento.DiAlbum(trovato ?: Album(id, b.album ?: return null, b.artisti.firstOrNull(), null, b.copertina, null, b.idArtisti.firstOrNull()))
    }

    private fun artistaDi(id: String?, nome: String?, r: RisultatiRicerca, candidati: List<Elemento>): Elemento? {
        val trovato = candidati.filterIsInstance<Elemento.DiArtista>().map { it.artista }
            .firstOrNull { (id != null && it.id == id) || (nome != null && normalizza(it.nome) == normalizza(nome)) }
        return when {
            trovato != null -> Elemento.DiArtista(trovato)
            id != null && nome != null -> Elemento.DiArtista(Artista(id, nome, null))
            else -> null
        }
    }

    fun artisti(l: List<Artista>, ricerca: String): List<Artista> = stabile(l) { grado(it.nome, ricerca) }

    fun album(l: List<Album>, ricerca: String, artista: Artista? = null): List<Album> =
        stabile(l) { a -> (if (artista != null && dellArtista(a.idArtista, a.artista, artista)) 100 else 0) + grado(a.titolo, ricerca) * 10 + grado(a.artista, ricerca) }

    fun brani(l: List<Brano>, ricerca: String, artista: Artista?): List<Brano> = stabile(l) { b ->
        val suo = artista != null && (artista.id in b.idArtisti || b.artisti.any { normalizza(it) == normalizza(artista.nome) })
        (if (suo) 100 else 0) + (b.artisti.maxOfOrNull { grado(it, ricerca) } ?: 0) * 10 + grado(b.titolo, ricerca)
    }

    fun playlist(l: List<PlaylistTrovata>, ricerca: String): List<PlaylistTrovata> = stabile(l) { grado(it.titolo, ricerca) }

    private fun dellArtista(id: String?, nome: String?, artista: Artista) =
        (id != null && id == artista.id) || (nome != null && normalizza(nome) == normalizza(artista.nome))

    /** Ordina per punteggio decrescente mantenendo l'ordine originale a parità. */
    private fun <T> stabile(l: List<T>, punteggio: (T) -> Int): List<T> =
        l.withIndex().sortedWith(compareByDescending<IndexedValue<T>> { punteggio(it.value) }.thenBy { it.index }).map { it.value }

    // ------------------------------------------------------------------ Ordinamenti scelti dall'utente

    enum class Ordine(val nome: String) { RILEVANZA("Rilevanza"), TITOLO("Titolo A-Z"), ARTISTA("Artista"), DURATA("Durata"), RECENTI("Più recenti") }

    private val alfabeto: Collator = Collator.getInstance(Locale.ITALIAN).apply { strength = Collator.PRIMARY }

    fun ordinaBrani(l: List<Brano>, o: Ordine): List<Brano> = when (o) {
        Ordine.TITOLO -> l.sortedWith(compareBy(alfabeto) { it.titolo })
        Ordine.ARTISTA -> l.sortedWith(compareBy<Brano, String>(alfabeto) { it.artisti.firstOrNull().orEmpty() }.thenBy(alfabeto) { it.titolo })
        Ordine.DURATA -> l.sortedBy { it.durataSecondi ?: Int.MAX_VALUE }
        else -> l
    }
    fun ordinaAlbum(l: List<Album>, o: Ordine): List<Album> = when (o) {
        Ordine.TITOLO -> l.sortedWith(compareBy(alfabeto) { it.titolo })
        Ordine.ARTISTA -> l.sortedWith(compareBy<Album, String>(alfabeto) { it.artista.orEmpty() }.thenBy(alfabeto) { it.titolo })
        Ordine.RECENTI -> l.sortedByDescending { it.anno?.toIntOrNull() ?: 0 }
        else -> l
    }
    fun ordinaArtisti(l: List<Artista>, o: Ordine): List<Artista> =
        if (o == Ordine.TITOLO) l.sortedWith(compareBy(alfabeto) { it.nome }) else l
    fun ordinaPlaylist(l: List<PlaylistTrovata>, o: Ordine): List<PlaylistTrovata> = when (o) {
        Ordine.TITOLO -> l.sortedWith(compareBy(alfabeto) { it.titolo })
        Ordine.ARTISTA -> l.sortedWith(compareBy(alfabeto) { it.autore.orEmpty() })
        else -> l
    }
}
