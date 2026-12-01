package it.fonoteca.sorgenti

import it.fonoteca.sorgenti.spotify.Abbinatore
import it.fonoteca.sorgenti.spotify.Abbinatore.Esito
import it.fonoteca.sorgenti.spotify.BranoSpotify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ricerche di riserva per i brani di Spotify non trovati (patch 0.9, P2a), senza rete: le ricerche sono funzioni che
 * rispondono con risultati fissati e contano quante volte vengono chiamate.
 */
class AbbinatoreRiservaTest {
    private var n = 0
    private fun yt(titolo: String, vararg artisti: String, durata: Int? = null) =
        Brano(Fonte.YOUTUBE_MUSIC, "yt${n++}", titolo, artisti.toList(), null, durata, null)
    private fun sc(autore: String, titolo: String, durata: Int? = 200) =
        Brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/x/${n++}", titolo, listOf(autore), null, durata, null)

    // ------------------------------------------------------------ Titolo e ricerche

    @Test fun titoloPulito() {
        assertEquals("Gorilla", Abbinatore.titoloPulito("Gorilla [G-Mix] (con Pharrell e R Kelly)"))
        assertEquals("Pamplona", Abbinatore.titoloPulito("Pamplona (feat. Thegiornalisti)"))
        assertEquals("Amore che torni", Abbinatore.titoloPulito("Amore che torni ft. Qualcuno"))
        assertEquals("Rolls Royce", Abbinatore.titoloPulito("Rolls Royce - Sanremo 2019"))
        assertEquals("Il mio canto libero", Abbinatore.titoloPulito("Il mio canto libero – Live"))
        // "con" fuori dalle parentesi fa parte del titolo; un titolo fatto solo di parentesi resta com'è.
        assertEquals("Vivere con te", Abbinatore.titoloPulito("Vivere con te"))
        assertEquals("(Intro)", Abbinatore.titoloPulito("(Intro)"))
    }

    @Test fun ricercheDiRiservaSenzaQuellaGiaFatta() {
        val gorilla = BranoSpotify("Gorilla [G-Mix] (con Pharrell e R Kelly)", listOf("Bruno Mars"))
        assertEquals(listOf("Gorilla Bruno Mars", "Gorilla"), Abbinatore.ricercheDiRiserva(gorilla))
        assertEquals("Bruno Mars Gorilla", Abbinatore.ricercaSoundCloud(gorilla))
        // Titolo già pulito: "Futura Lucio Dalla" è la ricerca principale, resta solo il titolo.
        assertEquals(listOf("Futura"), Abbinatore.ricercheDiRiserva(BranoSpotify("Futura", listOf("Lucio Dalla"))))
        // Titoli fatti solo di simboli: niente ricerche vuote.
        assertTrue(Abbinatore.ricercheDiRiserva(BranoSpotify("!!!!!!!", listOf("Billie Eilish"))).none { Rilevanza.normalizza(it).isEmpty() })
    }

    // ------------------------------------------------------------ YouTube Music con il titolo da solo

    @Test fun titoloDaSoloSenzaArtistaNonSiPrende() {
        val s = BranoSpotify("Futura", listOf("Lucio Dalla"))
        // "Futura" da sola: in cima un omonimo di un altro artista. Prima sarebbe stato "incerto" e importato.
        val altri = listOf(yt("Futura", "Marracash"), yt("Futura (Remix)", "Altro"))
        assertNotEquals(Esito.NESSUNO, Abbinatore.scegli(s, altri).esito)
        assertEquals(Esito.NESSUNO, Abbinatore.scegliRiserva(s, altri).esito)
        assertEquals(Esito.CERTO, Abbinatore.scegliRiserva(s, altri + yt("Futura", "Lucio Dalla")).esito)
    }

    // ------------------------------------------------------------ SoundCloud

    @Test fun soundCloudSceglieIlBranoGiustoNonIRemix() {
        val s = BranoSpotify("CENERE", listOf("Lazza"), durataMs = 172_000)
        val r = listOf(
            sc("Federico Riva", "Lazza - Cenere (Federico Riva Remix)", 326),
            sc("𝕮𝔯𝔦", "lazza - cenere (slowed)", 190),
            sc("Pinco", "Lazza - Cenere", 173),
            sc("Lazza Official", "CENERE", 172),
        )
        val a = Abbinatore.scegliSoundCloud(s, r)
        assertEquals(Esito.CERTO, a.esito)
        assertEquals("CENERE", a.brano!!.titolo)
        // Senza il profilo dell'artista va bene anche "Artista - Titolo" caricato da altri.
        assertEquals("Lazza - Cenere", Abbinatore.scegliSoundCloud(s, r.dropLast(1)).brano!!.titolo)
    }

    @Test fun soundCloudRemixECoverMaiCerti() {
        val s = BranoSpotify("CENERE", listOf("Lazza"))
        listOf(sc("Pekka", "LAZZA - CENERE (PEKKA REMIX)"), sc("Gordo", "Lazza - Cenere (slowed + reverb)"), sc("Anna", "Lazza - Cenere (cover)"))
            .forEach { assertNotEquals(it.titolo, Esito.CERTO, Abbinatore.scegliSoundCloud(s, listOf(it)).esito) }
        // Se Spotify stesso dice che è un remix, il remix va bene.
        val remix = BranoSpotify("CENERE (Pekka Remix)", listOf("Lazza"))
        assertEquals(Esito.CERTO, Abbinatore.scegliSoundCloud(remix, listOf(sc("Pekka", "LAZZA - CENERE (PEKKA REMIX)"))).esito)
    }

    @Test fun soundCloudExtendedMixEBootlegNonSonoIlBrano() {
        // Dalla prova sull'emulatore: per la versione radio di Rovazzi era stato preso un bootleg come certo.
        val s = BranoSpotify("Andiamo a comandare - Radio Version", listOf("Fabio Rovazzi"))
        val bootleg = sc("PAWAX BOOTLEG/MASHUP", "Fabio Rovazzi - Andiamo A Comandare (Pawax Extended Mix)", 259)
        assertEquals(Esito.NESSUNO, Abbinatore.scegliSoundCloud(s, listOf(bootleg)).esito)
        assertEquals(Esito.NESSUNO, Abbinatore.scegliSoundCloud(s, listOf(sc("Dj Tizio", "Fabio Rovazzi - Andiamo a comandare (VIP)"))).esito)
        // Una parentesi che Spotify non ha e che non è un ospite o il produttore: al massimo da controllare.
        assertEquals(Esito.INCERTO, Abbinatore.scegliSoundCloud(s, listOf(sc("thababygod", "Fabio Rovazzi - Andiamo A Comandare (ma sei fatto)"))).esito)
        assertEquals(Esito.CERTO, Abbinatore.scegliSoundCloud(s, listOf(sc("Rovazzi", "Andiamo A Comandare (prod. Danti) [Official Audio]"))).esito)
        // Se Spotify stesso è un "Original Mix", il mix va bene.
        val mix = BranoSpotify("Tranne te - Original Mix", listOf("Fabri Fibra"))
        assertEquals(Esito.CERTO, Abbinatore.scegliSoundCloud(mix, listOf(sc("Fabri Fibra", "Tranne te (Original Mix)"))).esito)
    }

    @Test fun cognomeDaSoloSuYouTubeMusic() {
        // Spotify scrive "Fabio Rovazzi", YouTube Music "Rovazzi": è lui. Un nome di battesimo da solo invece no.
        val s = BranoSpotify("Andiamo a comandare - Radio Version", listOf("Fabio Rovazzi"))
        assertEquals(Esito.CERTO, Abbinatore.scegliRiserva(s, listOf(yt("Andiamo a comandare", "Rovazzi"))).esito)
        assertEquals(Esito.NESSUNO, Abbinatore.scegliRiserva(s, listOf(yt("Andiamo a comandare", "Fabio"))).esito)
    }

    @Test fun soundCloudSenzaArtistaODurataSbagliata() {
        val s = BranoSpotify("Cenere", listOf("Lazza"), durataMs = 172_000)
        // Un omonimo di un altro autore, senza Lazza da nessuna parte: no.
        assertEquals(Esito.NESSUNO, Abbinatore.scegliSoundCloud(s, listOf(sc("Mario Rossi", "Cenere", 172))).esito)
        // Durata molto diversa: non certo.
        assertEquals(Esito.INCERTO, Abbinatore.scegliSoundCloud(s, listOf(sc("Lazza", "Cenere", 240))).esito)
        // Mix di un'ora e anteprime da 30 secondi: fuori.
        assertEquals(Esito.NESSUNO, Abbinatore.scegliSoundCloud(s, listOf(sc("Lazza", "Cenere", 3600), sc("Lazza", "Cenere", 30))).esito)
        assertEquals(Esito.NESSUNO, Abbinatore.scegliSoundCloud(s, emptyList()).esito)
    }

    // ------------------------------------------------------------ Il percorso completo

    private class Ricerche(val ytm: Map<String, List<Brano>?> = emptyMap(), val sc: Map<String, List<Brano>?> = emptyMap()) {
        val fatte = mutableListOf<String>()
        val cercaYtm: suspend (String) -> List<Brano>? = { q -> fatte += "ytm:$q"; if (q in ytm) ytm[q] else emptyList() }
        val cercaSc: suspend (String) -> List<Brano>? = { q -> fatte += "sc:$q"; if (q in sc) sc[q] else emptyList() }
    }

    private val gorilla = BranoSpotify("Gorilla [G-Mix] (con Pharrell e R Kelly)", listOf("Bruno Mars"))

    @Test fun primaRiservaSuYouTubeMusicEPoiBasta() = runBlocking {
        val r = Ricerche(ytm = mapOf("Gorilla Bruno Mars" to listOf(yt("Gorilla", "Bruno Mars"))))
        val a = Abbinatore.conRiserva(gorilla, r.cercaYtm, r.cercaSc)!!
        assertEquals(Esito.CERTO, a.esito)
        assertEquals(Fonte.YOUTUBE_MUSIC, a.brano!!.fonte)
        assertEquals(listOf("ytm:Gorilla Bruno Mars"), r.fatte)
    }

    @Test fun soloSuSoundCloud() = runBlocking {
        val r = Ricerche(sc = mapOf("Bruno Mars Gorilla" to listOf(sc("Bruno Mars", "Gorilla (Remix)"), sc("fan", "Bruno Mars - Gorilla"))))
        val a = Abbinatore.conRiserva(gorilla, r.cercaYtm, r.cercaSc)!!
        assertEquals(Esito.CERTO, a.esito)
        assertEquals(Fonte.SOUNDCLOUD, a.brano!!.fonte)
        assertEquals("Bruno Mars - Gorilla", a.brano!!.titolo)
        assertEquals(listOf("ytm:Gorilla Bruno Mars", "ytm:Gorilla", "sc:Bruno Mars Gorilla"), r.fatte)
    }

    @Test fun trovatoSuYouTubeMusicNonSiCercaSuSoundCloud() = runBlocking {
        // SoundCloud solo per i brani che ci sono solo lì: anche un incerto di YouTube Music resta e SoundCloud non si interroga.
        val r = Ricerche(
            ytm = mapOf("Gorilla" to listOf(yt("Gorilla (Live)", "Bruno Mars"))),
            sc = mapOf("Bruno Mars Gorilla" to listOf(sc("Bruno Mars", "Gorilla"))),
        )
        val a = Abbinatore.conRiserva(gorilla, r.cercaYtm, r.cercaSc)!!
        assertEquals(Esito.INCERTO, a.esito)
        assertEquals(Fonte.YOUTUBE_MUSIC, a.brano!!.fonte)
        assertTrue(r.fatte.none { it.startsWith("sc:") })
    }

    @Test fun nienteDaNessunaParte() = runBlocking {
        val r = Ricerche()
        val a = Abbinatore.conRiserva(gorilla, r.cercaYtm, r.cercaSc)!!
        assertEquals(Esito.NESSUNO, a.esito)
        assertNull(a.brano)
        assertEquals(3, r.fatte.size)
    }

    @Test fun ricercaNonRiuscitaDaRiprovare() = runBlocking {
        // Una ricerca non riuscita (rete, rifiuto) non vuol dire "non trovato": il risultato è null e si riprova poi.
        assertNull(Abbinatore.conRiserva(gorilla, Ricerche(ytm = mapOf("Gorilla" to null)).cercaYtm, Ricerche().cercaSc))
        assertNull(Abbinatore.conRiserva(gorilla, Ricerche().cercaYtm, Ricerche(sc = mapOf("Bruno Mars Gorilla" to null)).cercaSc))
    }

    @Test fun migliore() {
        val certo = Abbinatore.Abbinamento(Esito.CERTO, yt("a", "b"), 0.9)
        val incerto = Abbinatore.Abbinamento(Esito.INCERTO, yt("a", "b"), 1.2)
        val nessuno = Abbinatore.Abbinamento(Esito.NESSUNO, null, 0.0)
        assertEquals(certo, Abbinatore.migliore(incerto, certo))
        assertEquals(incerto, Abbinatore.migliore(nessuno, incerto))
        assertEquals(incerto, Abbinatore.migliore(incerto, incerto.copy(punteggio = 0.7)))
    }
}
