package it.fonoteca.sorgenti.spotify

import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Rilevanza
import it.fonoteca.sorgenti.RilevanzaSoundCloud
import kotlin.math.abs

/**
 * Abbina un brano di Spotify al brano di YouTube Music (compito 20): si cerca "titolo artista" e si sceglie
 * tra i primi risultati quello con titolo e artista che corrispondono.
 * CERTO = si importa da solo; INCERTO = si importa il migliore ma si mostra nell'elenco da controllare; NESSUNO = non trovato.
 * Per i non trovati ci sono le ricerche di riserva, anche su SoundCloud ([conRiserva]).
 */
object Abbinatore {
    enum class Esito { CERTO, INCERTO, NESSUNO }
    data class Abbinamento(val esito: Esito, val brano: Brano?, val punteggio: Double)

    private const val CANDIDATI = 8

    /** Il testo da cercare su YouTube Music. */
    fun ricerca(s: BranoSpotify): String = "${pulisci(s.titolo)} ${s.artisti.firstOrNull().orEmpty()}".trim()

    fun scegli(s: BranoSpotify, risultati: List<Brano>): Abbinamento {
        val migliore = risultati.take(CANDIDATI).withIndex()
            .map { (i, c) -> c to punteggio(s, c) - i * 0.005 } // a parità vince chi YouTube Music mette prima
            .maxByOrNull { it.second }
            ?: return Abbinamento(Esito.NESSUNO, null, 0.0)
        val (c, p) = migliore
        val esito = when {
            p >= 0.85 && titolo(s.titolo, c.titolo) >= 0.8 && artista(s, c) >= 0.7 -> Esito.CERTO
            p >= 0.6 -> Esito.INCERTO
            else -> Esito.NESSUNO
        }
        return Abbinamento(esito, c.takeIf { esito != Esito.NESSUNO }, p)
    }

    internal fun punteggio(s: BranoSpotify, c: Brano): Double {
        var p = 0.6 * titolo(s.titolo, c.titolo) + 0.4 * artista(s, c)
        val ds = s.durataMs?.div(1000)
        val dc = c.durataSecondi
        if (ds != null && dc != null) p += when { abs(ds - dc) <= 3 -> 0.1; abs(ds - dc) > 20 -> -0.3; else -> 0.0 }
        if (!s.album.isNullOrBlank() && c.album != null && Rilevanza.normalizza(s.album) == Rilevanza.normalizza(c.album)) p += 0.05
        // Versioni diverse da quella cercata (dal vivo, karaoke, cover...) solo se anche Spotify lo dice.
        for (parola in VERSIONI) {
            if (contiene(c.titolo, parola) && !contiene(s.titolo, parola)) p -= 0.25
        }
        return p
    }

    private val VERSIONI = listOf("live", "karaoke", "instrumental", "strumentale", "cover", "remix", "acoustic", "acustica", "sped up", "slowed", "nightcore", "8d")

    private fun contiene(t: String, parola: String) = " ${Rilevanza.normalizza(t)} ".contains(" $parola ")

    /** 1 = stesso titolo; 0,85 = uno contiene l'altro a parole intere; altrimenti le parole in comune. */
    internal fun titolo(a: String, b: String): Double {
        val x = base(a); val y = base(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (" $y ".contains(" $x ") || " $x ".contains(" $y ")) return 0.85
        val px = x.split(' ').toSet(); val py = y.split(' ').toSet()
        return (px intersect py).size.toDouble() / (px union py).size
    }

    /**
     * 1 = un artista uguale; 0,8 = contenuto (es. "Salmo" in "Salmo & Noyz Narcos" o nel titolo del video), oppure il
     * nome di YouTube Music è una parte di quello di Spotify ("Rovazzi" per "Fabio Rovazzi", almeno 6 lettere: un nome
     * di battesimo da solo non basta); 0 = no.
     */
    internal fun artista(s: BranoSpotify, c: Brano): Double {
        val nomi = s.artisti.map(Rilevanza::normalizza).filter { it.isNotEmpty() }
        if (nomi.isEmpty()) return 0.5
        val loro = c.artisti.map(Rilevanza::normalizza)
        if (nomi.any { it in loro }) return 1.0
        val tutto = " " + (loro + Rilevanza.normalizza(c.titolo)).joinToString(" ") + " "
        if (nomi.any { tutto.contains(" $it ") }) return 0.8
        return if (loro.any { l -> l.length >= 6 && nomi.any { " $it ".contains(" $l ") } }) 0.8 else 0.0
    }

    /** Titolo senza le aggiunte di Spotify (" - Remastered 2011", " - Live at...") e quelle comuni ("feat.", parentesi). */
    internal fun base(t: String): String = Rilevanza.titoloBase(pulisci(t))

    private val AGGIUNTA = Regex("(?i)\\s+-\\s+.*\\b(remaster(ed)?|version|versione|edit|mix|mono|stereo|deluxe|from|bonus|single|radio|anniversary|recorded)\\b.*$")

    fun pulisci(t: String): String = t.replace(AGGIUNTA, "").trim()

    // ------------------------------------------------------------ Ricerche di riserva (patch 0.9, P2a)

    /*
     * Molti brani "non trovati" ci sono, ma la ricerca "titolo artista" non li fa uscire: il titolo di Spotify si porta
     * dietro parentesi e ospiti ("Gorilla [G-Mix] (con Pharrell e R Kelly)") o un trattino di versione, oppure il brano
     * su YouTube Music non c'è e qualcuno l'ha caricato su SoundCloud. Per questi si fanno, una dopo l'altra, ricerche
     * più semplici; ci si ferma al primo abbinamento certo.
     */

    /** Parentesi tonde, quadre e graffe. Tutte le chiusure con "\": le espressioni regolari di Android (ICU) le vogliono così. */
    private val PARENTESI = Regex("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}")
    /** Gli ospiti fuori dalle parentesi: solo "feat."/"ft.", perché "con" e "with" stanno anche nei titoli ("Vivere con te"). */
    private val OSPITI = Regex("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s+.*$")
    private val TRATTINO = Regex("\\s+[-–—]\\s+")

    /** Il titolo nudo per le ricerche di riserva: senza parentesi, ospiti e tutto quello che segue un trattino. */
    fun titoloPulito(t: String): String {
        val nudo = t.replace(PARENTESI, " ").replace(OSPITI, " ").split(TRATTINO).first().replace(Regex("\\s+"), " ").trim()
        return nudo.ifEmpty { pulisci(t) }
    }

    /**
     * Le ricerche su YouTube Music da provare quando "titolo artista" non ha trovato niente: titolo pulito con
     * l'artista principale, poi il titolo da solo. Senza quelle uguali alla ricerca già fatta.
     */
    fun ricercheDiRiserva(s: BranoSpotify): List<String> {
        val titolo = titoloPulito(s.titolo)
        val fatte = mutableSetOf(Rilevanza.normalizza(ricerca(s)))
        return listOf("$titolo ${s.artisti.firstOrNull().orEmpty()}".trim(), titolo)
            .filter { Rilevanza.normalizza(it).isNotEmpty() && fatte.add(Rilevanza.normalizza(it)) }
    }

    /** Su SoundCloud i brani si caricano spesso come "Artista - Titolo": si cerca in quell'ordine. */
    fun ricercaSoundCloud(s: BranoSpotify): String = "${s.artisti.firstOrNull().orEmpty()} ${titoloPulito(s.titolo)}".trim()

    /**
     * Come [scegli], ma per i risultati di una ricerca di riserva: con il titolo da solo esce di tutto, quindi senza
     * nessun segno dell'artista (nei suoi artisti o nel titolo del video) il brano non si prende nemmeno come incerto.
     */
    fun scegliRiserva(s: BranoSpotify, risultati: List<Brano>): Abbinamento {
        val a = scegli(s, risultati)
        return if (a.brano != null && artista(s, a.brano) == 0.0) Abbinamento(Esito.NESSUNO, null, a.punteggio) else a
    }

    /**
     * Abbinamento con i risultati di SoundCloud, con lo stesso tipo di punteggio di YouTube Music. Qui l'autore è il
     * profilo che ha caricato il brano, e spesso l'artista è scritto nel titolo ("Salmo - 90MIN" caricato da un fan):
     * contano entrambi. Remix, versioni rallentate, cover e simili (se Spotify non lo dice) non sono mai certi; le
     * registrazioni oltre i 15 minuti (mix, dirette) e le anteprime da 30 secondi non si prendono.
     */
    fun scegliSoundCloud(s: BranoSpotify, risultati: List<Brano>): Abbinamento {
        val migliore = risultati.filter { (it.durataSecondi ?: 0) <= 15 * 60 && it.durataSecondi !in 29..31 }
            .take(CANDIDATI_SC).withIndex()
            .map { (i, c) -> c to punteggioSoundCloud(s, c) - i * 0.005 }
            .maxByOrNull { it.second }
            ?: return Abbinamento(Esito.NESSUNO, null, 0.0)
        val (c, p) = migliore
        val versione = altraVersioneSoundCloud(s, c)
        val esito = when {
            !versione && !parentesiSconosciuta(s, c) && p >= 0.85 && titoloSoundCloud(s, c) >= 0.8 && artistaSoundCloud(s, c) >= 0.7 -> Esito.CERTO
            p >= 0.6 && artistaSoundCloud(s, c) > 0.0 -> Esito.INCERTO
            else -> Esito.NESSUNO
        }
        return Abbinamento(esito, c.takeIf { esito != Esito.NESSUNO }, p)
    }

    private const val CANDIDATI_SC = 12

    internal fun punteggioSoundCloud(s: BranoSpotify, c: Brano): Double {
        var p = 0.6 * titoloSoundCloud(s, c) + 0.4 * artistaSoundCloud(s, c)
        val ds = s.durataMs?.div(1000)
        val dc = c.durataSecondi
        if (ds != null && dc != null) p += when { abs(ds - dc) <= 3 -> 0.1; abs(ds - dc) > 20 -> -0.3; else -> 0.0 }
        if (altraVersioneSoundCloud(s, c)) p -= 0.5
        return p
    }

    /** Su SoundCloud anche "Extended Mix", "VIP", "Bootleg"... sono altre versioni, se Spotify non le nomina. */
    private val ALTRE_VERSIONI_SC = listOf("mix", "extended", "bootleg", "vip", "remake", "pitched", "reprise", "riddim")

    /**
     * Un'altra versione del brano, che Spotify non chiedeva: si guarda il titolo e anche il nome di chi l'ha caricato
     * (la prova sull'emulatore del 01/12 ha preso "Andiamo a comandare (Pawax Extended Mix)" del profilo
     * "PAWAX BOOTLEG/MASHUP" per la versione radio di Rovazzi).
     */
    private fun altraVersioneSoundCloud(s: BranoSpotify, c: Brano): Boolean {
        val testo = (listOf(c.titolo) + c.artisti).joinToString(" ")
        if (RilevanzaSoundCloud.versioneNonCercata(testo, s.titolo)) return true
        val t = " ${Rilevanza.normalizza(testo)} "; val q = " ${Rilevanza.normalizza(s.titolo)} "
        return ALTRE_VERSIONI_SC.any { " $it " in t && " $it " !in q }
    }

    /** Parole che nelle parentesi dei titoli non cambiano il brano: ospiti, produttore, "audio ufficiale", anno. */
    private val PARENTESI_INNOCUE = setOf("feat", "ft", "featuring", "con", "with", "prod", "prodotto", "by", "official", "ufficiale",
        "audio", "video", "lyrics", "testo", "explicit", "clean", "hq", "hd", "original", "versione", "version", "radio", "edit", "e", "x", "and")

    /**
     * Su SoundCloud una parentesi che Spotify non ha, con parole che non sono ospiti, produttore e simili, è spesso
     * una versione fatta da altri ("Andiamo A Comandare (ma sei fatto)", altra prova del 01/12): il brano si prende
     * al massimo come incerto, da controllare.
     */
    private fun parentesiSconosciuta(s: BranoSpotify, c: Brano): Boolean {
        val spotify = Rilevanza.normalizza(s.titolo + " " + s.artisti.joinToString(" ")).split(' ').toSet()
        return PARENTESI.findAll(c.titolo).any { p ->
            val parole = Rilevanza.normalizza(p.value).split(' ').filter { it.isNotEmpty() }
            parole.firstOrNull() !in OSPITI_O_PRODUTTORE &&
                parole.any { it !in PARENTESI_INNOCUE && it !in spotify && it.toIntOrNull() == null }
        }
    }

    /** "(feat. Coez)", "(prod. Charlie Charles)": quello che segue non conta. */
    private val OSPITI_O_PRODUTTORE = setOf("feat", "ft", "featuring", "con", "with", "prod", "prodotto", "by")

    /** Il titolo intero o, in "Artista - Titolo", la parte dopo il trattino. */
    private fun titoloSoundCloud(s: BranoSpotify, c: Brano): Double {
        val pezzi = c.titolo.split(TRATTINO, limit = 2)
        return maxOf(titolo(s.titolo, c.titolo), if (pezzi.size == 2) titolo(s.titolo, pezzi[1]) else 0.0)
    }

    /**
     * 1 = il profilo è l'artista ("Lazza Official" vale Lazza); 0,9 = l'artista è scritto prima del trattino (caricato
     * da altri: a parità vince il profilo dell'artista); 0,8 = l'artista è nel nome o nel titolo, o il nome è una parte
     * di quello di Spotify ("Rovazzi"), come per YouTube Music; 0 = da nessuna parte.
     */
    private fun artistaSoundCloud(s: BranoSpotify, c: Brano): Double {
        val nomi = s.artisti.map(Rilevanza::normalizza).filter { it.isNotEmpty() }
        if (nomi.isEmpty()) return 0.5
        val profili = c.artisti.map(RilevanzaSoundCloud::nomeProfilo).filter { it.isNotEmpty() }
        if (nomi.any { it in profili }) return 1.0
        val pezzi = c.titolo.split(TRATTINO, limit = 2)
        val nelTitolo = if (pezzi.size == 2) Rilevanza.normalizza(pezzi[0]) else ""
        if (nelTitolo.isNotEmpty() && nelTitolo in nomi) return 0.9
        val tutto = " " + (profili + Rilevanza.normalizza(c.titolo)).joinToString(" ") + " "
        if (nomi.any { tutto.contains(" $it ") }) return 0.8
        return if ((profili + nelTitolo).any { l -> l.length >= 6 && nomi.any { " $it ".contains(" $l ") } }) 0.8 else 0.0
    }

    /** Il migliore fra due abbinamenti: prima l'esito (certo, incerto, nessuno), poi il punteggio. */
    fun migliore(a: Abbinamento, b: Abbinamento): Abbinamento =
        if (compareValuesBy(a, b, { -it.esito.ordinal }, { it.punteggio }) >= 0) a else b

    /**
     * Le ricerche di riserva per un brano che "titolo artista" non ha trovato: su YouTube Music [ricercheDiRiserva]
     * (ci si ferma al primo abbinamento certo) e, solo se YouTube Music non ha dato niente di accettabile, SoundCloud
     * con [ricercaSoundCloud]. SoundCloud serve per i brani che ci sono solo lì (richiesta di Claudio del 01/12): un
     * brano trovato su YouTube Music, anche incerto, non si sostituisce mai con uno di SoundCloud.
     * Le ricerche le fa chi chiama (con il ritmo giusto per ciascun sito) e ritornano null se non sono riuscite:
     * allora anche qui il risultato è null, cioè "da riprovare", non "non trovato".
     */
    suspend fun conRiserva(
        s: BranoSpotify,
        cercaYtm: suspend (String) -> List<Brano>?,
        cercaSc: suspend (String) -> List<Brano>?,
    ): Abbinamento? {
        var scelto = Abbinamento(Esito.NESSUNO, null, 0.0)
        for (q in ricercheDiRiserva(s)) {
            scelto = migliore(scelto, scegliRiserva(s, cercaYtm(q) ?: return null))
            if (scelto.esito == Esito.CERTO) return scelto
        }
        if (scelto.esito != Esito.NESSUNO) return scelto
        return migliore(scelto, scegliSoundCloud(s, cercaSc(ricercaSoundCloud(s)) ?: return null))
    }
}
