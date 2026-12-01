package it.fonoteca.ui.schermate

import it.fonoteca.sorgenti.Artista
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Elemento
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Rilevanza
import it.fonoteca.sorgenti.RisultatiRicerca
import it.fonoteca.sorgenti.YouTubeMusic
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * "Solo su SoundCloud" nella Generale (patch 0.9, P1c), senza rete: col nome di un artista la ricerca mista porta pochi
 * brani di YouTube Music, quindi il filtro si fa dopo la sezione Brani. Brani inventati, sul modello di "lazza".
 */
class SoloSuSoundCloudCercaTest {
    private var n = 0
    private fun yt(titolo: String) = Brano(Fonte.YOUTUBE_MUSIC, "yt${n++}", titolo, listOf("Lazza"), null, 200, null)
    private fun sc(titolo: String) = Brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/x/${n++}", titolo, listOf("Lazza Official"), null, 200, null)

    /** La Generale di "lazza": la scheda dell'artista e due soli brani sotto. */
    private fun dopoLaMista(): StatoCerca {
        val r = RisultatiRicerca(emptyList(), emptyList(), emptyList(),
            principaleYtm = Elemento.DiArtista(Artista("UC1", "Lazza", null)), correlatiPrincipale = listOf(yt("OUVERTURE"), yt("ZERO")))
        return StatoCerca(testo = "lazza", risultati = r, generale = Rilevanza.generale(r, "lazza"))
    }

    private val soundcloud = listOf(sc("CENERE"), sc("100 MESSAGGI"), sc("OUVERTURE"), sc("BOZZA 2019"))
    private val sezioneBrani = RisultatiRicerca(listOf(yt("CENERE"), yt("100 MESSAGGI"), yt("OUVERTURE")), emptyList(), emptyList())

    private fun soloSc(st: StatoCerca) = st.generale!!.soundcloud.map { it.titolo }

    @Test fun conLaSezioneBraniRestaSoloQuelloCheYouTubeMusicNonHa() {
        // Come in CercaViewModel: prima entra la sezione Brani, poi SoundCloud.
        val conBrani = CercaViewModel.conRisultati(dopoLaMista(), CercaViewModel.conSezione(dopoLaMista().risultati!!, sezioneBrani, YouTubeMusic.Filtro.BRANI))
        assertEquals(listOf("BOZZA 2019"), soloSc(CercaViewModel.conSoundCloud(conBrani, soundcloud)))
    }

    @Test fun senzaLaSezioneBraniSiFiltraSuQuelloCheCe() {
        // La sezione Brani non è arrivata (errore): resta il filtro sulla sola ricerca mista.
        assertEquals(listOf("CENERE", "100 MESSAGGI", "BOZZA 2019"), soloSc(CercaViewModel.conSoundCloud(dopoLaMista(), soundcloud)))
    }

    @Test fun senzaRisultatiNonCambiaNulla() {
        val vuoto = StatoCerca(testo = "lazza")
        assertEquals(vuoto, CercaViewModel.conSoundCloud(vuoto, soundcloud))
    }
}
