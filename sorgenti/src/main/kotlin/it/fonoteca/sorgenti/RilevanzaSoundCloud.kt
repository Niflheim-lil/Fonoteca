package it.fonoteca.sorgenti

import it.fonoteca.sorgenti.Rilevanza.normalizza

/**
 * Ordine dei risultati di SoundCloud (patch 0.9, P1). SoundCloud ordina per testo e non sa che "salmo" è un rapper:
 * in cima finivano salmi religiosi, remix di "Salmo Wave", omonimi. Qui si riordinano i candidati con un punteggio:
 * conta soprattutto quante parole cercate stanno nel titolo o nel nome dell'autore, poi se l'autore (il profilo o
 * l'artista scritto in "Artista - Titolo") è proprio l'artista cercato; remix, versioni rallentate, cover e simili scendono se non si cercavano, e così le registrazioni
 * oltre 15 minuti (mix, dirette). A parità resta l'ordine di SoundCloud.
 */
object RilevanzaSoundCloud {

    /**
     * Un brano trovato, con il nome del profilo che l'ha caricato: l'artista dichiarato dai profili è spesso sbagliato
     * (i remix di "Salmo Wave" dichiarano "SALMO").
     */
    data class Candidato(
        val brano: Brano, val autore: String, val profilo: Utente? = null, val anteprima: Boolean = false, val bloccato: Boolean = false,
    )

    /** Un profilo di SoundCloud, dalla ricerca fra gli utenti o dall'autore di un brano. */
    data class Utente(val id: Long, val nome: String, val seguaci: Int = 0, val brani: Int = 1, val verificato: Boolean = false)

    /** Aggiunte che indicano un'altra versione del brano: si cercano anche dentro le parole ("WaveRemix"). */
    private val DENTRO = listOf("remix", "rmx", "mashup", "mashboot", "rework", "bootleg", "nightcore", "karaoke", "instrumental", "strumentale")

    /** Aggiunte che contano solo come parole intere ("edit" sì, "credit" no; "Piano Version"). */
    private val PAROLE = listOf("mash up", "edit", "edits", "flip", "slowed", "sped up", "speed up", "reverb", "cover", "live",
        "type beat", "version", "versione")

    /** Parole di contorno nei nomi dei profili: "Salmo Official" è Salmo. */
    private val CONTORNO = Regex(" (official|ufficiale|music)$")

    /** "Artista - Titolo": così si caricano spesso i brani di altri. */
    private val TRATTINO = Regex(" [-–—] ")

    private const val OLTRE_SECONDI = 15 * 60

    fun nomeProfilo(nome: String): String = normalizza(nome).replace(CONTORNO, "")

    /** True se il titolo dice che è un'altra versione (remix, slowed...) che la ricerca non chiedeva. */
    fun versioneNonCercata(titolo: String, ricerca: String): Boolean {
        val t = " ${normalizza(titolo)} "; val q = " ${normalizza(ricerca)} "
        return DENTRO.any { it in t && it !in q } || PAROLE.any { " $it " in t && " $it " !in q }
    }

    fun punteggio(c: Candidato, ricerca: String): Int {
        val q = normalizza(ricerca)
        if (q.isEmpty()) return 0
        val parole = q.split(" ")
        // L'autore è il profilo, ma anche l'artista scritto nel titolo ("Geolier - MIAMI" caricato da un altro).
        val pezzi = c.brano.titolo.split(TRATTINO, limit = 2)
        val titolo = normalizza(pezzi.last()).ifEmpty { normalizza(c.brano.titolo) }
        val autori = (listOf(nomeProfilo(c.autore)) + if (pezzi.size == 2) listOf(nomeProfilo(pezzi[0])) else emptyList()).filter { it.isNotEmpty() }
        val nel = (normalizza(c.brano.titolo).split(" ") + autori.flatMap { it.split(" ") }).toSet()
        val coperte = parole.count { it in nel }
        val p = 40 * coperte / parole.size + (if (coperte == parole.size) 20 else 0) +
            (autori.ifEmpty { listOf("") }.maxOf { perAutore(it, q, titolo) }) -
            (if (versioneNonCercata(c.brano.titolo, ricerca)) 50 else 0) -
            (if ((c.brano.durataSecondi ?: 0) > OLTRE_SECONDI) 40 else 0)
        return p
    }

    /**
     * L'autore: la ricerca è il suo nome, oppure lo contiene ("lazza cenere"), oppure è parte di un nome più lungo
     * ("Salmo Wave"). Poi il resto della ricerca, tolto l'autore: è il titolo del brano o una sua parte?
     */
    private fun perAutore(autore: String, q: String, titolo: String): Int {
        val conAutore = autore.isNotEmpty() && " $q ".contains(" $autore ")
        val perNome = when {
            autore == q -> 40
            conAutore -> 15
            autore.isNotEmpty() && " $autore ".contains(" $q ") -> 5
            else -> 0
        }
        val resto = if (conAutore) " $q ".replaceFirst(" $autore ", " ").trim() else q
        return perNome + when {
            resto.isEmpty() -> 0
            titolo == resto -> 15
            " $titolo ".contains(" $resto ") -> 8
            else -> 0
        }
    }

    /**
     * I candidati senza doppioni, senza le anteprime da 30 secondi dei brani a pagamento e senza i brani che non si
     * ascoltano (vietati in Italia), dal più pertinente. Il profilo dei brani scartati serve comunque a
     * [artistaCercato]. A parità di punteggio resta l'ordine in cui arrivano (prima la ricerca di SoundCloud, poi i
     * brani dell'artista).
     */
    fun ordina(candidati: List<Candidato>, ricerca: String): List<Brano> = candidati
        .filter { !it.anteprima && !it.bloccato && it.brano.durataSecondi !in 29..31 }
        .distinctBy { it.brano.id }
        .withIndex().sortedWith(compareByDescending<IndexedValue<Candidato>> { punteggio(it.value, ricerca) }.thenBy { it.index })
        .map { it.value.brano }

    /**
     * Lo stesso brano caricato da più profili ("Geolier - Amsterdam" da due fan) si mostra una volta sola: resta il
     * primo, cioè il più pertinente se la lista è già ordinata. Vale titolo base più artista, letto come in
     * "Artista - Titolo" se il titolo è scritto così, altrimenti il profilo; un remix o una versione rallentata
     * tengono le loro parentesi e restano a parte. Un titolo fatto solo di simboli non si confronta.
     */
    fun senzaDoppioni(brani: List<Brano>): List<Brano> = brani.distinctBy { b ->
        val pezzi = b.titolo.split(TRATTINO, limit = 2)
        val titolo = pezzi.last()
        val base = if (versioneNonCercata(titolo, "")) normalizza(titolo) else Rilevanza.titoloBase(titolo)
        if (base.isEmpty()) b.id to ""
        else base to nomeProfilo(if (pezzi.size == 2) pezzi[0] else b.artisti.firstOrNull().orEmpty())
    }

    /**
     * L'artista di cui si cercano i brani: un profilo con brani il cui nome è la ricerca, o il suo inizio ("lazza
     * cenere" → Lazza). Prima il nome uguale, poi i profili verificati, poi quelli con più seguaci (i profili dei fan
     * hanno lo stesso nome ma pochi seguaci). null se nessuno corrisponde.
     */
    fun artistaCercato(utenti: List<Utente>, ricerca: String): Utente? {
        val q = normalizza(ricerca)
        if (q.isEmpty()) return null
        return utenti.filter { it.brani > 0 }
            .mapNotNull { u -> val n = nomeProfilo(u.nome)
                when {
                    n == q -> 2 to u
                    n.length >= 3 && q.startsWith("$n ") -> 1 to u
                    else -> null
                }
            }
            .sortedWith(compareByDescending<Pair<Int, Utente>> { it.first }.thenByDescending { it.second.verificato }.thenByDescending { it.second.seguaci })
            .firstOrNull()?.second
    }

    // ------------------------------------------------------------ Solo su SoundCloud (patch 0.9, P1b)

    /**
     * I brani di SoundCloud che YouTube Music non ha fra i risultati della stessa ricerca. Claudio (01/12): "a noi
     * interessa la ricerca su SoundCloud solo per i brani che si trovano solo lì o quasi"; gli stessi brani caricati
     * anche su SoundCloud (dall'artista o da un fan) sono doppioni. Si confronta con tutto quello che YouTube Music ha
     * dato finora (scheda in cima, ricerca mista, sezione Brani, tutti i brani dell'artista cercato): chi chiama rifà il
     * filtro quando arriva altro.
     */
    fun soloSuSoundCloud(r: RisultatiRicerca): List<Brano> = soloSuSoundCloud(r.soundcloud, braniYouTube(r))

    fun soloSuSoundCloud(soundcloud: List<Brano>, youtube: List<Brano>): List<Brano> {
        if (soundcloud.isEmpty() || youtube.isEmpty()) return soundcloud
        val noti = youtube.map { it to letture(it) }
        return soundcloud.filterNot { s -> val sue = letture(s); noti.any { (y, loro) -> stessoBrano(s, sue, y, loro) } }
    }

    private fun braniYouTube(r: RisultatiRicerca): List<Brano> =
        (listOfNotNull((r.principaleYtm as? Elemento.DiBrano)?.brano) + r.misti.filterIsInstance<Elemento.DiBrano>().map { it.brano } +
            r.brani + r.correlatiPrincipale + r.braniArtista).filter { it.fonte == Fonte.YOUTUBE_MUSIC }

    /**
     * L'artista di YouTube Music nominato nella ricerca ("lazza", "lazza cenere"), di cui prendere tutti i brani per il
     * confronto (P1c): le ricerche di YouTube Music non portano tutti i suoi brani noti (il 01/12 "lazza" non dava
     * CENERE neanche fra i 43 della sezione Brani), mentre su SoundCloud lui o i fan li hanno caricati. Si guarda il risultato
     * principale, i suoi artisti e gli artisti trovati; il nome deve stare nella ricerca a parole intere, da 3 lettere.
     */
    fun artistaDaConfrontare(r: RisultatiRicerca, ricerca: String): String? {
        val q = " ${normalizza(ricerca)} "
        val principale = when (val p = r.principaleYtm) {
            is Elemento.DiArtista -> listOf(p.artista.id to p.artista.nome)
            is Elemento.DiBrano -> p.brano.idArtisti.zip(p.brano.artisti)
            else -> emptyList()
        }
        val trovati = (r.misti.filterIsInstance<Elemento.DiArtista>().map { it.artista } + r.artisti).map { it.id to it.nome }
        return (principale + trovati).firstOrNull { (id, nome) -> val n = normalizza(nome)
            id.startsWith("UC") && n.length >= 3 && q.contains(" $n ") }?.first
    }

    /** Un modo di leggere un titolo: il titolo vero (base, senza parentesi e ospiti) e chi lo canta. */
    private class Lettura(val titolo: String, val artisti: List<String>)

    /**
     * "Artista - Titolo" (o, più di rado, "Titolo - Artista") si legge in tutti e due i modi; il titolo intero vale con
     * gli artisti dichiarati (su SoundCloud il profilo, "Lazza Official" vale Lazza). Vale anche per i video di YouTube.
     */
    private fun letture(b: Brano): List<Lettura> {
        val dichiarati = b.artisti.map(::nomeProfilo).filter { it.isNotEmpty() }
        val pezzi = b.titolo.split(TRATTINO, limit = 2)
        val l = mutableListOf(Lettura(Rilevanza.titoloBase(b.titolo), dichiarati))
        if (pezzi.size == 2) {
            l += Lettura(Rilevanza.titoloBase(pezzi[1]), dichiarati + nomeProfilo(pezzi[0]))
            l += Lettura(Rilevanza.titoloBase(pezzi[0]), dichiarati + nomeProfilo(pezzi[1]))
        }
        return l.filter { it.titolo.isNotEmpty() }
    }

    /**
     * Lo stesso brano: stesso titolo e un artista in comune ("Lazza" e "Lazza & Sfera Ebbasta" valgono); senza artista
     * in comune basta la stessa durata, entro 3 secondi (un fan che lo carica col solo titolo). Un remix, una versione
     * rallentata e simili che YouTube Music non nomina sono un altro brano: restano.
     */
    private fun stessoBrano(s: Brano, sue: List<Lettura>, y: Brano, loro: List<Lettura>): Boolean {
        if (versioneNonCercata((listOf(s.titolo) + s.artisti).joinToString(" "), y.titolo)) return false
        val stessaDurata = s.durataSecondi != null && y.durataSecondi != null && kotlin.math.abs(s.durataSecondi - y.durataSecondi) <= 3
        return sue.any { a -> loro.any { b -> a.titolo == b.titolo && (stessaDurata || a.artisti.any { x -> b.artisti.any { stessoArtista(x, it) } }) } }
    }

    /** Uguali, oppure uno è parte dell'altro a parole intere ("lazza" in "lazza sfera ebbasta"), da 3 lettere in su. */
    private fun stessoArtista(a: String, b: String): Boolean = a.isNotEmpty() && b.isNotEmpty() &&
        (a == b || (b.length >= 3 && " $a ".contains(" $b ")) || (a.length >= 3 && " $b ".contains(" $a ")))
}
