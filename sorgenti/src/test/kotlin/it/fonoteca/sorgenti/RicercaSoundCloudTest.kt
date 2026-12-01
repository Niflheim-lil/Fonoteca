package it.fonoteca.sorgenti

import it.fonoteca.sorgenti.RilevanzaSoundCloud.Candidato
import it.fonoteca.sorgenti.RilevanzaSoundCloud.Utente
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

/**
 * Riordino dei risultati di SoundCloud (patch 0.9, P1), senza rete: le liste ricalcano quello che SoundCloud dava il
 * 01/12/2026 per le ricerche provate da Claudio ("salmo" dava solo salmi e remix di "Salmo Wave").
 */
class RicercaSoundCloudTest {
    private var n = 0
    private fun c(autore: String, titolo: String, secondi: Int = 200, anteprima: Boolean = false) =
        Candidato(Brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/x/${n++}", titolo, listOf(autore), null, secondi, null), autore, anteprima = anteprima)

    private fun titoli(l: List<Brano>) = l.map { "${it.artisti.first()} | ${it.titolo}" }

    /** La prima pagina di SoundCloud per "salmo", seguita dai brani più ascoltati del profilo "Salmo". */
    private val salmo = listOf(
        c("Oruam", "Salmo 121 (feat. João Santos)"),
        c("Salmo Wave", "Steve Angello, Robin S. - Show Me Love (Salmo Wave Remix)"),
        c("Gustavo Alves", "Felipe Salvaon - Salmo 121( Música Yeshua José Augusto).mp3"),
        c("Salmo Wave", "PUMPIN' (Salmo Wave Rework)"),
        c("Jeiizii Camilo", "Salmo 108", 433),
        c("Salmo Wave", "Fine Night (Salmo Wave Rolling Edit)"),
        c("Salmo Wave", "Nelly - Dilemma (Salmo WaveRemix)"),
        c("Mensageiros", "Salmo 23"),
        c("Salmo", "90MIN"),
        c("Salmo", "Il Cielo Nella Stanza (feat. NSTASIA)"),
        c("Salmo", "Russell Crowe (Remix)"),
    )

    @Test fun salmoMetteInCimaIBraniDiSalmo() {
        val r = titoli(RilevanzaSoundCloud.ordina(salmo, "salmo"))
        assertEquals(listOf("Salmo | 90MIN", "Salmo | Il Cielo Nella Stanza (feat. NSTASIA)"), r.take(2))
        // I salmi (titolo che contiene la ricerca) prima dei remix di Salmo Wave, che restano in fondo.
        assertTrue(r.indexOf("Mensageiros | Salmo 23") < r.indexOf("Salmo Wave | PUMPIN' (Salmo Wave Rework)"))
        assertTrue(r.takeLast(4).all { it.startsWith("Salmo Wave") })
        // Il remix dell'artista stesso scende sotto i salmi, ma sopra i remix degli altri.
        assertTrue(r.indexOf("Salmo | Russell Crowe (Remix)") > r.indexOf("Oruam | Salmo 121 (feat. João Santos)"))
    }

    @Test fun lazzaCenereSenzaRemixEVersioniRallentate() {
        val l = listOf(
            c("Lazza", "CENERE"),
            c("Federico Riva", "Lazza - Cenere (Federico Riva Remix)", 326),
            c("Mattia Cipriani", "CENERE X LEVELS (Lazza, Avicii) [Mattia Cipriani Mashup]"),
            c("Pekka", "LAZZA - CENERE (PEKKA REMIX)"),
            c("𝕮𝔯𝔦", "lazza - cenere (slowed)"),
            c("Gordo", "CENERE (Gordo Remix)"),
            c("cartesco", "Lazza - Cenere (speed up)"),
            c("Mirco Akuma", "Lazza x  Rihanna & Calvin Harris - We Found Cenere (Mirco Akuma Mashup)"),
            c("Pinco", "Lazza - Cenere"),
            c("Lazza", "100 MESSAGGI"),
        )
        val r = titoli(RilevanzaSoundCloud.ordina(l, "lazza cenere"))
        assertEquals(listOf("Lazza | CENERE", "Pinco | Lazza - Cenere", "Lazza | 100 MESSAGGI"), r.take(3))
        assertEquals("Gordo | CENERE (Gordo Remix)", r.last())
    }

    @Test fun seSiCercaUnRemixIRemixRestanoInAlto() {
        val l = listOf(
            c("Lazza", "CENERE"),
            c("Federico Riva", "Lazza - Cenere (Federico Riva Remix)"),
            c("Pekka", "LAZZA - CENERE (PEKKA REMIX)"),
            c("cartesco", "Lazza - Cenere (speed up)"),
        )
        val r = titoli(RilevanzaSoundCloud.ordina(l, "lazza cenere remix"))
        assertEquals(listOf("Federico Riva | Lazza - Cenere (Federico Riva Remix)", "Pekka | LAZZA - CENERE (PEKKA REMIX)"), r.take(2))
        assertEquals("cartesco | Lazza - Cenere (speed up)", r.last())
        // E le versioni rallentate, se cercate, non scendono.
        assertFalse(RilevanzaSoundCloud.versioneNonCercata("lazza - cenere (slowed + reverb)", "cenere slowed reverb"))
        assertTrue(RilevanzaSoundCloud.versioneNonCercata("lazza - cenere (slowed + reverb)", "cenere"))
    }

    @Test fun annaDesireOmonimiSenzaMixInCima() {
        val l = listOf(
            c("Adriann", "MIDNIGHT DESIRE"),
            c("Dj Anna Pavlova", "Desire", 160),
            c("Anna Calvi", "Desire"),
            c("Dax&Atragun", "Dax&Atragun Vs Second Mars - Desire(Ft Anna Basel)(Eugenio Tokarev Radio Edit)"),
            c("ISKCON Desire Tree", "Jayapataka Swami Various - Anna Prasana Ceremony", 1534),
            c("ANNA SILER", "Anna Siler – Melodic Afro Tech House Mix", 3185),
        )
        val r = titoli(RilevanzaSoundCloud.ordina(l, "anna desire"))
        assertEquals(listOf("Dj Anna Pavlova | Desire", "Anna Calvi | Desire"), r.take(2))
        // Le registrazioni oltre 15 minuti scendono: il mix di un'ora va in fondo.
        assertTrue(r.indexOf("ISKCON Desire Tree | Jayapataka Swami Various - Anna Prasana Ceremony") >= 2)
        assertEquals("ANNA SILER", r.last().substringBefore(" |"))
    }

    @Test fun artistaScrittoNelTitoloEAltreVersioni() {
        val l = listOf(
            c("Andry J", "Lazza - CENERE (Andry J Mashboot)"),
            c("Surmacchio", "Lazza - Cenere (RMX)"),
            c("Dj Danny S.", "Lazza- Cenere (Piano Version)"),
            c("Geolier", "P secondigliano (feat. Nicola Siciliano)"),
            c("17", "Geolier - MIAMI"),
            c("Pinco", "Salmo Wave - Geolier"),
        )
        l.take(3).forEach { assertTrue(it.brano.titolo, RilevanzaSoundCloud.versioneNonCercata(it.brano.titolo, "lazza cenere")) }
        // "Geolier - MIAMI" caricato da un altro vale come un brano di Geolier.
        val r = titoli(RilevanzaSoundCloud.ordina(l.drop(3), "geolier"))
        assertEquals(listOf("Geolier | P secondigliano (feat. Nicola Siciliano)", "17 | Geolier - MIAMI", "Pinco | Salmo Wave - Geolier"), r)
    }

    @Test fun ricercaNeutraTieneLOrdineDiSoundCloud() {
        val l = listOf(c("Kid Yugi", "Berserker"), c("Kid Yugi", "64 BARRE DI TERRORE (Red Bull 64 Bars)"), c("Kid Yugi", "Lilith"),
            c("daflo", "KID YUGI - FERRO DI ČHECOV X TEST & RECOGNISE (DAFLO MASHUP)"), c("Kid Yugi", "Sintetico"))
        val r = titoli(RilevanzaSoundCloud.ordina(l, "kid yugi"))
        assertEquals(listOf("Kid Yugi | Berserker", "Kid Yugi | 64 BARRE DI TERRORE (Red Bull 64 Bars)", "Kid Yugi | Lilith", "Kid Yugi | Sintetico"), r.take(4))
        assertEquals("daflo", r.last().substringBefore(" |"))
    }

    @Test fun anteprimeEDoppioniFuori() {
        val a = c("Lazza", "CENERE")
        val l = listOf(a, c("Lazza", "CENERE (anteprima)", 30), c("Lazza", "OUVERTURE", anteprima = true), a.copy(autore = "Lazza"))
        assertEquals(listOf("Lazza | CENERE"), titoli(RilevanzaSoundCloud.ordina(l, "lazza")))
    }

    @Test fun artistaDaiProfiliOppureDagliAutori() {
        val profili = listOf(
            Utente(1, "Salmo Wave", 7600, 104),
            Utente(2, "Salmo", 17017, 202),
            Utente(3, "YDX", 1158, 194),
            Utente(4, "Salmo", 1451, 9),
            Utente(5, "Salmo 23 + 91", 688, 15),
        )
        assertEquals(2L, RilevanzaSoundCloud.artistaCercato(profili, "Salmo")?.id)
        // Un profilo con lo stesso nome ma nessun brano non conta ("anna desire": profili vuoti di omonimi).
        assertNull(RilevanzaSoundCloud.artistaCercato(listOf(Utente(9, "Anna Desire", 0, 0)), "anna desire"))
        // "lazza cenere": il profilo non esce fra gli utenti, ma è l'autore del primo brano.
        assertEquals(7L, RilevanzaSoundCloud.artistaCercato(listOf(Utente(8, "Beauty Centre Lahza", 0, 0), Utente(7, "Lazza")), "lazza cenere")?.id)
        // A parità di nome vince il profilo verificato.
        assertEquals(11L, RilevanzaSoundCloud.artistaCercato(listOf(Utente(10, "Kid Yugi", 50_000), Utente(11, "Kid Yugi", 28_371, verificato = true)), "kid yugi")?.id)
        assertEquals(12L, RilevanzaSoundCloud.artistaCercato(listOf(Utente(12, "Geolier Official", 9819)), "geolier")?.id)
        assertNull(RilevanzaSoundCloud.artistaCercato(listOf(Utente(13, "Kid", 100)), "kidyugi"))
    }

    /** Lettura di una risposta dell'API (inventata, nella forma di quelle vere). */
    @Test fun letturaDellaRisposta() {
        val testo = """{"collection":[
            {"title":"Brano finto","permalink_url":"https://soundcloud.com/autore-finto/brano-finto","duration":215400,
             "artwork_url":"https://i1.sndcdn.com/artworks-finto-large.jpg","policy":"ALLOW",
             "publisher_metadata":{"artist":"Altro Nome"},
             "user":{"id":42,"username":"Autore Finto","followers_count":1234,"verified":true,"avatar_url":"https://i1.sndcdn.com/avatars-finto-large.jpg"}},
            {"title":"Solo un assaggio","permalink_url":"https://soundcloud.com/autore-finto/assaggio","duration":30000,"full_duration":180000,
             "artwork_url":null,"policy":"SNIP","user":{"id":42,"username":"Autore Finto","avatar_url":"https://i1.sndcdn.com/avatars-finto-large.jpg"}},
            {"kind":"track","id":7}
        ]}"""
        val l = SoundCloud.candidati(Json.parseToJsonElement(testo))
        assertEquals(2, l.size)
        val b = l[0].brano
        assertEquals("https://soundcloud.com/autore-finto/brano-finto", b.id)
        assertEquals(listOf("Autore Finto"), b.artisti)   // il profilo, non l'artista dichiarato
        assertEquals(215, b.durataSecondi)
        assertEquals("https://i1.sndcdn.com/artworks-finto-t500x500.jpg", b.copertina)
        assertEquals(Utente(42, "Autore Finto", 1234, 1, true), l[0].profilo)
        assertFalse(l[0].anteprima)
        assertTrue(l[1].anteprima)
        assertTrue(l[1].brano.copertina!!.contains("avatars-finto-t500x500"))

        assertFalse(l[0].bloccato)

        val utenti = SoundCloud.utenti(Json.parseToJsonElement("""{"collection":[{"id":5,"username":"Nome","followers_count":10,"track_count":0,"verified":false},{"username":"senza id"}]}"""))
        assertEquals(listOf(Utente(5, "Nome", 10, 0, false)), utenti)
        assertTrue(SoundCloud.candidati(Json.parseToJsonElement("{}")).isEmpty())
    }

    /**
     * I brani che non si ascoltano (01/12 "GIORNO DA CANI": "Could not get any stream", solo flussi cifrati) non escono
     * nei risultati, ma il loro autore vale ancora per riconoscere l'artista cercato. Risposta inventata.
     */
    @Test fun braniNonAscoltabiliScartati() {
        fun flussi(vararg protocolli: String) =
            protocolli.joinToString(",", "\"media\":{\"transcodings\":[", "]}") { "{\"url\":\"https://finto/$it\",\"format\":{\"protocol\":\"$it\"}}" }
        val testo = """{"collection":[
            {"title":"GIORNO FINTO","permalink_url":"https://soundcloud.com/autore-finto/cifrato","duration":180000,"policy":"MONETIZE",
             "streamable":true,${flussi("cbc-encrypted-hls", "ctr-encrypted-hls")},"user":{"id":7,"username":"Autore Finto"}},
            {"title":"Vietato","permalink_url":"https://soundcloud.com/autore-finto/vietato","duration":180000,"policy":"BLOCK",
             "streamable":true,${flussi()},"user":{"id":7,"username":"Autore Finto"}},
            {"title":"Non in streaming","permalink_url":"https://soundcloud.com/autore-finto/no","duration":180000,"policy":"ALLOW",
             "streamable":false,"user":{"id":7,"username":"Autore Finto"}},
            {"title":"Senza flussi","permalink_url":"https://soundcloud.com/autore-finto/vuoto","duration":180000,"policy":"MONETIZE",
             ${flussi()},"user":{"id":7,"username":"Autore Finto"}},
            {"title":"Si ascolta","permalink_url":"https://soundcloud.com/autore-finto/si","duration":180000,"policy":"MONETIZE",
             "streamable":true,${flussi("ctr-encrypted-hls", "hls")},"user":{"id":7,"username":"Autore Finto"}},
            {"title":"Senza campi","permalink_url":"https://soundcloud.com/autore-finto/campi","duration":180000,"user":{"id":7,"username":"Autore Finto"}}
        ]}"""
        val l = SoundCloud.candidati(Json.parseToJsonElement(testo))
        assertEquals(listOf(true, true, true, true, false, false), l.map { it.bloccato })
        assertEquals(listOf("Si ascolta", "Senza campi"), RilevanzaSoundCloud.ordina(l, "autore finto").map { it.titolo })
        assertEquals(7L, RilevanzaSoundCloud.artistaCercato(l.take(1).mapNotNull { it.profilo }, "autore finto")?.id)
    }

    /** Lo stesso brano caricato da due fan resta una volta; il remix e un brano diverso dello stesso titolo restano. */
    @Test fun doppioniDiProfiliDiversi() {
        val l = listOf(
            c("Fan Uno", "Geolier - Amsterdam").brano,
            c("Fan Due", "Geolier - AMSTERDAM (Official Audio)").brano,
            c("Geolier", "Amsterdam").brano,
            c("Fan Tre", "Geolier - Amsterdam (Tizio Remix)").brano,
            c("Altro Artista", "Amsterdam").brano,
            c("Fan Uno", "♪♪").brano,
            c("Fan Uno", "♪").brano,
        )
        assertEquals(
            listOf("Fan Uno | Geolier - Amsterdam", "Fan Tre | Geolier - Amsterdam (Tizio Remix)", "Altro Artista | Amsterdam",
                "Fan Uno | ♪♪", "Fan Uno | ♪"),
            titoli(RilevanzaSoundCloud.senzaDoppioni(l)),
        )
    }
}
