package it.fonoteca.sorgenti

/**
 * Come continua la musica quando la coda finisce (scelta nella Coda). Decisione di Claudio del 26/11: accesa di
 * predefinito (Stesso genere), con la possibilità di spegnerla: con [SPENTA] a fine coda la musica si ferma e non
 * parte nessuna richiesta.
 */
enum class ModoRadio(val nome: String, val spiegazione: String) {
    GENERE("Stesso genere", "Brani simili di artisti diversi, alternati. La scelta di partenza."),
    ARTISTA("Stesso artista", "Altri brani e altri album dello stesso artista."),
    // 26/11, richiesta di Claudio: più modi di cercare.
    SCOPERTE("Scoperte", "Artisti simili che non ascolti mai: per scoprire musica nuova."),
    PREFERITI("Dai preferiti", "I tuoi preferiti e i brani scaricati, mescolati. Va anche senza rete."),
    SPENTA("Spenta", "A fine coda la musica si ferma."),
}

/**
 * Coda automatica dopo un brano scelto senza una coda (richiesta di Claudio del 26/11/2026): la radio di YouTube Music
 * è già dello stesso genere, qui si tolgono le altre versioni dello stesso brano (remix, live, "pt. 2", ...) e i doppioni,
 * e si alternano gli artisti, così non si sentono cinque "Ho paura di uscire" di fila.
 */
object Radio {
    private val NUMERO = Regex("^((pt|part|parte|vol)\\s*)?(\\d+|ii|iii|iv)$")
    private val VERSIONE = Regex("^(.*\\s)?(live|remix|rmx|acoustic|acustic[ao]|version|versione|edit|remaster(ed)?|demo|" +
        "instrumental|strumentale|sped up|slowed|reverb|extended|mix|unplugged|rework)(\\s.*)?$")

    /** Due titoli sono lo stesso brano se il titolo di base è uguale o se uno è l'altro più "2", "pt. 2", "live", "remix"... */
    fun stessoBrano(a: String, b: String): Boolean {
        val x = Rilevanza.titoloBase(a); val y = Rilevanza.titoloBase(b)
        if (x == y) return true
        val (corto, lungo) = if (x.length <= y.length) x to y else y to x
        if (corto.isEmpty() || !lungo.startsWith("$corto ")) return false
        val resto = lungo.removePrefix("$corto ").trim()
        return NUMERO.matches(resto) || VERSIONE.matches(resto)
    }

    fun artistaPrincipale(b: Brano): String = Rilevanza.normalizza(b.artisti.firstOrNull().orEmpty())

    private fun albumDi(b: Brano): String = b.albumId ?: Rilevanza.normalizza(b.album.orEmpty())

    /** Vero se [b] è (anche) dell'artista principale di [seme], per nome o per id. */
    fun stessoArtista(seme: Brano, b: Brano): Boolean {
        val nome = artistaPrincipale(seme)
        val id = seme.idArtisti.firstOrNull()
        return (id != null && id in b.idArtisti) || (nome.isNotEmpty() && b.artisti.any { Rilevanza.normalizza(it) == nome })
    }

    /**
     * Dalla radio toglie i brani già in coda ([presenti]) e le loro altre versioni e i doppioni interni. Con
     * [ModoRadio.GENERE] riordina il meno possibile perché lo stesso artista non compaia due volte di fila; con
     * [ModoRadio.ARTISTA] tiene solo i brani dell'artista di [seme] e alterna gli album.
     */
    fun diversifica(radio: List<Brano>, presenti: List<Brano>, modo: ModoRadio = ModoRadio.GENERE, seme: Brano? = presenti.lastOrNull(),
                    artistiNoti: Set<String> = emptySet()): List<Brano> {
        if (modo == ModoRadio.SPENTA) return emptyList()
        val tenuti = mutableListOf<Brano>()
        for (b in radio) {
            if (modo == ModoRadio.ARTISTA && seme != null && !stessoArtista(seme, b)) continue
            // Scoperte: niente artisti che si ascoltano già (né quello del brano di partenza).
            if (modo == ModoRadio.SCOPERTE && (artistaPrincipale(b) in artistiNoti || (seme != null && stessoArtista(seme, b)))) continue
            if (presenti.any { it.id == b.id || stessoBrano(it.titolo, b.titolo) }) continue
            val i = tenuti.indexOfFirst { it.id == b.id || stessoBrano(it.titolo, b.titolo) }
            if (i < 0) { tenuti += b; continue }
            // Lo stesso brano due volte: se quello tenuto è un video caricato da qualcuno (niente album) e questo è la
            // versione ufficiale (dall'album), si tiene l'ufficiale al suo posto (piano del 26/11, punto 10). Un video
            // senza equivalente ufficiale resta: spesso è l'unica versione che c'è.
            if (tenuti[i].albumId == null && b.albumId != null) tenuti[i] = b
        }
        return when (modo) {
            ModoRadio.GENERE, ModoRadio.SCOPERTE, ModoRadio.PREFERITI -> alterna(tenuti, presenti.lastOrNull()?.let(::artistaPrincipale), ::artistaPrincipale)
            ModoRadio.ARTISTA -> alterna(tenuti, presenti.lastOrNull()?.let(::albumDi), ::albumDi)
            ModoRadio.SPENTA -> emptyList()
        }
    }

    /** Ogni volta il primo brano (in ordine) con [chiave] diversa dal precedente; se non ce n'è, il primo rimasto. */
    private fun alterna(brani: List<Brano>, ultimaPrima: String?, chiave: (Brano) -> String): List<Brano> {
        val resto = brani.toMutableList()
        val esito = ArrayList<Brano>(brani.size)
        var ultima = ultimaPrima
        while (resto.isNotEmpty()) {
            val i = resto.indexOfFirst { chiave(it) != ultima }.takeIf { it >= 0 } ?: 0
            val b = resto.removeAt(i)
            esito += b; ultima = chiave(b)
        }
        return esito
    }

    /**
     * Dove va un brano messo "in coda" a mano: subito dopo quello in ascolto e dopo gli altri già messi in coda a mano
     * ([aMano] per ogni voce della coda), prima della radio.
     */
    fun posizioneInCoda(corrente: Int, aMano: List<Boolean>): Int {
        var i = (corrente + 1).coerceAtLeast(0)
        while (i < aMano.size && aMano[i]) i++
        return i.coerceAtMost(aMano.size)
    }
}
