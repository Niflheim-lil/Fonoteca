package it.fonoteca.sorgenti

import org.junit.Assert.*
import org.junit.Test

/**
 * "Solo su SoundCloud" (patch 0.9, P1b), senza rete: dei brani di SoundCloud restano solo quelli che YouTube Music non
 * ha fra i risultati della stessa ricerca. Brani e profili inventati, sul modello di quelli visti il 01/12.
 */
class SoloSuSoundCloudTest {
    private var n = 0
    private fun yt(titolo: String, vararg artisti: String, secondi: Int? = 200) =
        Brano(Fonte.YOUTUBE_MUSIC, "yt${n++}", titolo, artisti.toList(), null, secondi, null)
    private fun sc(profilo: String, titolo: String, secondi: Int? = 200) =
        Brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/x/${n++}", titolo, listOf(profilo), null, secondi, null)

    private fun titoli(l: List<Brano>) = l.map { "${it.artisti.first()} | ${it.titolo}" }

    @Test fun ilBranoCheYouTubeMusicHaNonCompare() {
        val youtube = listOf(yt("CENERE", "Lazza", secondi = 190), yt("100 MESSAGGI", "Lazza", secondi = 170))
        val soundcloud = listOf(
            sc("Lazza Official", "CENERE", 191),                     // l'artista stesso: doppione
            sc("Pinco", "Lazza - Cenere [Official Audio]", 260),     // caricato da un fan come "Artista - Titolo"
            sc("Pallino", "Cenere - Lazza", 150),                    // al contrario
            sc("rapitalia", "100 messaggi", 171),                    // solo il titolo, ma stessa durata
            sc("Gordo", "CENERE (Gordo Remix)"),                     // un remix che YouTube Music non ha: resta
            sc("cartesco", "Lazza - Cenere (speed up)"),             // versione accelerata: resta
            sc("Lazza", "CENERE (prod. Drillionaire)", 240),         // parentesi che non cambia il brano: doppione
            sc("Lazza", "BOZZA 2019"),                               // solo su SoundCloud: resta
            sc("Tizio", "Cenere", 400),                              // omonimo di un altro artista, durata diversa: resta
        )
        assertEquals(
            listOf("Gordo | CENERE (Gordo Remix)", "cartesco | Lazza - Cenere (speed up)", "Lazza | BOZZA 2019", "Tizio | Cenere"),
            titoli(RilevanzaSoundCloud.soloSuSoundCloud(soundcloud, youtube)),
        )
    }

    @Test fun ospitiEVideoDiYouTube() {
        val youtube = listOf(
            yt("Il Cielo Nella Stanza (feat. NSTASIA)", "Salmo", "NSTASIA"),
            yt("Salmo - 90MIN (Official Video)", "Salmo"),          // un video: il titolo vero è dopo il trattino
        )
        val soundcloud = listOf(
            sc("Salmo", "Il Cielo Nella Stanza ft. NSTASIA", 300),
            sc("fan", "Salmo - 90MIN", 120),
            sc("NSTASIA", "Il cielo nella stanza", 90),              // artista ospite: lo stesso brano
            sc("Salmo Wave", "90MIN (Salmo Wave Rework)"),
        )
        assertEquals(listOf("Salmo Wave | 90MIN (Salmo Wave Rework)"), titoli(RilevanzaSoundCloud.soloSuSoundCloud(soundcloud, youtube)))
    }

    @Test fun conTuttoQuelloCheYouTubeMusicHaDato() {
        val soundcloud = listOf(sc("Lazza", "CENERE"), sc("Lazza", "OUVERTURE"), sc("Lazza", "INEDITO"))
        val misto = RisultatiRicerca(emptyList(), emptyList(), emptyList(), soundcloud = soundcloud,
            principaleYtm = Elemento.DiBrano(yt("CENERE", "Lazza")))
        // Prima della sezione Brani resta OUVERTURE...
        assertEquals(listOf("OUVERTURE", "INEDITO"), RilevanzaSoundCloud.soloSuSoundCloud(misto).map { it.titolo })
        // ...che sparisce quando la sezione Brani (arrivata dopo) lo porta; così la Generale.
        val conBrani = misto.copy(brani = listOf(yt("OUVERTURE", "Lazza")))
        assertEquals(listOf("INEDITO"), RilevanzaSoundCloud.soloSuSoundCloud(conBrani).map { it.titolo })
        assertEquals(listOf("INEDITO"), Rilevanza.generale(conBrani, "lazza").soundcloud.map { it.titolo })
        // Anche i brani più ascoltati sotto la scheda di un artista contano.
        val artista = misto.copy(principaleYtm = Elemento.DiArtista(Artista("UC1", "Lazza", null)), correlatiPrincipale = listOf(yt("INEDITO", "Lazza")))
        assertEquals(listOf("CENERE", "OUVERTURE"), RilevanzaSoundCloud.soloSuSoundCloud(artista).map { it.titolo })
    }

    @Test fun iBraniDellArtistaCercatoContano() {
        // P1c: la ricerca "lazza" non porta CENERE, la lista intera dei brani di Lazza sì.
        val r = RisultatiRicerca(emptyList(), emptyList(), emptyList(), soundcloud = listOf(sc("Lazza", "CENERE"), sc("Lazza", "BOZZA 2019")),
            principaleYtm = Elemento.DiArtista(Artista("UC1", "Lazza", null)))
        assertEquals(listOf("CENERE", "BOZZA 2019"), RilevanzaSoundCloud.soloSuSoundCloud(r).map { it.titolo })
        assertEquals(listOf("BOZZA 2019"), RilevanzaSoundCloud.soloSuSoundCloud(r.copy(braniArtista = listOf(yt("CENERE", "Lazza")))).map { it.titolo })
    }

    @Test fun artistaNominatoNellaRicerca() {
        val lazza = Artista("UC1", "Lazza", null)
        val vuoto = RisultatiRicerca(emptyList(), emptyList(), emptyList())
        assertEquals("UC1", RilevanzaSoundCloud.artistaDaConfrontare(vuoto.copy(principaleYtm = Elemento.DiArtista(lazza)), "lazza"))
        // Un brano in cima: i suoi artisti, se la ricerca li nomina.
        val cenere = yt("CENERE", "Lazza").copy(idArtisti = listOf("UC1"))
        assertEquals("UC1", RilevanzaSoundCloud.artistaDaConfrontare(vuoto.copy(principaleYtm = Elemento.DiBrano(cenere)), "Lazza Cenere"))
        assertNull(RilevanzaSoundCloud.artistaDaConfrontare(vuoto.copy(principaleYtm = Elemento.DiBrano(cenere)), "cenere"))
        // Fra gli artisti trovati; parte di una parola non vale ("lazzaro"), nemmeno un nome troppo corto.
        assertEquals("UC1", RilevanzaSoundCloud.artistaDaConfrontare(vuoto.copy(artisti = listOf(Artista("UC2", "Sfera Ebbasta", null), lazza)), "lazza e sfera"))
        assertNull(RilevanzaSoundCloud.artistaDaConfrontare(vuoto.copy(artisti = listOf(lazza)), "lazzaro"))
        assertNull(RilevanzaSoundCloud.artistaDaConfrontare(vuoto.copy(artisti = listOf(Artista("UC3", "BB", null))), "bb king"))
    }

    @Test fun senzaYouTubeMusicRestanoTutti() {
        val soundcloud = listOf(sc("Lazza", "CENERE"), sc("Lazza", "OUVERTURE"))
        assertEquals(soundcloud, RilevanzaSoundCloud.soloSuSoundCloud(soundcloud, emptyList()))
        assertEquals(emptyList<Brano>(), RilevanzaSoundCloud.soloSuSoundCloud(emptyList(), listOf(yt("CENERE", "Lazza"))))
    }
}
