package it.fonoteca.ui.pagine

import it.fonoteca.ui.Pagina
import it.fonoteca.ui.Scheda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import androidx.compose.runtime.saveable.SaverScope
import org.junit.Test

/**
 * Le regole del guscio del telefono di oggi (app/.../ui/Guscio.kt, righe 50-58 e 97, più i gesti indietro delle
 * schermate del player): quando il telefono adotterà StatoNavigazione (W14) queste prove devono restare verdi.
 */
class StatoNavigazioneTest {
    private val album = Destinazione.DiAlbum("MPREb1")
    private val artista = Destinazione.DiArtista("UC1", "Artista")

    @Test fun siParteDaHomeSenzaPagine() {
        val nav = StatoNavigazione()
        assertEquals(Scheda.HOME, nav.scheda)
        assertEquals(Pagina.NESSUNA, nav.pagina)
        assertTrue(nav.pila.isEmpty())
        assertNull(nav.destinazione)
        assertEquals(PassoIndietro.NIENTE, nav.indietro())
    }

    @Test fun aprireMetteInCimaEChiudeIlPlayer() {
        val nav = StatoNavigazione(Scheda.CERCA)
        nav.pagina = Pagina.PLAYER
        nav.navigazione.apri(album)
        nav.navigazione.apri(artista)
        assertEquals(listOf(album, artista), nav.pila)
        assertEquals(artista, nav.destinazione)
        assertEquals(Pagina.NESSUNA, nav.pagina)
    }

    @Test fun navigazioneIndietroToglieUnaPaginaESenzaPagineNonFaNiente() {
        val nav = StatoNavigazione()
        nav.navigazione.apri(album)
        nav.navigazione.apri(artista)
        nav.navigazione.indietro()
        assertEquals(listOf(album), nav.pila)
        nav.navigazione.indietro()
        nav.navigazione.indietro()
        assertTrue(nav.pila.isEmpty())
        assertEquals(Scheda.HOME, nav.scheda)
    }

    @Test fun leImpostazioniSiApronoUnaVoltaSola() {
        val nav = StatoNavigazione()
        nav.apriImpostazioni()
        nav.apriImpostazioni()
        assertEquals(listOf<Destinazione>(Destinazione.Impostazioni), nav.pila)
        // Sotto un'altra pagina si riaprono: conta solo quella in cima.
        nav.navigazione.apri(Destinazione.Aspetto)
        nav.apriImpostazioni()
        assertEquals(listOf(Destinazione.Impostazioni, Destinazione.Aspetto, Destinazione.Impostazioni), nav.pila)
    }

    @Test fun scegliereUnaSchedaSvuotaLaPilaAncheSeEGiaQuella() {
        val nav = StatoNavigazione(Scheda.LIBRERIA)
        nav.navigazione.apri(album)
        nav.scegliScheda(Scheda.LIBRERIA)
        assertTrue(nav.pila.isEmpty())
        nav.navigazione.apri(album)
        nav.scegliScheda(Scheda.CERCA)
        assertEquals(Scheda.CERCA, nav.scheda)
        assertTrue(nav.pila.isEmpty())
    }

    @Test fun condizioniDeiDueGestiDelGuscio() {
        val nav = StatoNavigazione()
        assertFalse(nav.indietroNellaPila)
        assertFalse(nav.indietroAllaHome)
        nav.scegliScheda(Scheda.CERCA)
        assertTrue(nav.indietroAllaHome)
        nav.navigazione.apri(album)
        assertTrue(nav.indietroNellaPila)
        // Con il player aperto nessuno dei due: vince il gesto del player.
        nav.pagina = Pagina.PLAYER
        assertFalse(nav.indietroNellaPila)
        assertFalse(nav.indietroAllaHome)
        nav.pagina = Pagina.CODA
        assertFalse(nav.indietroNellaPila)
        assertFalse(nav.indietroAllaHome)
    }

    /** L'ordine completo: sotto-pagina del player, player, pila dall'ultima, scheda verso Home, poi l'app si chiude. */
    @Test fun ordineDellIndietroDelTelefono() {
        val nav = StatoNavigazione(Scheda.LIBRERIA)
        nav.navigazione.apri(album)
        nav.navigazione.apri(artista)
        nav.pagina = Pagina.TESTO
        val passi = generateSequence { nav.indietro().takeIf { it != PassoIndietro.NIENTE } }.toList()
        assertEquals(
            listOf(PassoIndietro.AL_PLAYER, PassoIndietro.CHIUDE_PLAYER, PassoIndietro.CHIUDE_PAGINA, PassoIndietro.CHIUDE_PAGINA, PassoIndietro.ALLA_HOME),
            passi,
        )
        assertEquals(Scheda.HOME, nav.scheda)
        assertEquals(Pagina.NESSUNA, nav.pagina)
        assertTrue(nav.pila.isEmpty())
    }

    @Test fun ogniSottoPaginaTornaAlPlayer() {
        for (p in listOf(Pagina.CODA, Pagina.TESTO, Pagina.AUDIO, Pagina.TIMER)) {
            val nav = StatoNavigazione()
            nav.pagina = p
            assertEquals(p.name, PassoIndietro.AL_PLAYER, nav.indietro())
            assertEquals(Pagina.PLAYER, nav.pagina)
        }
    }

    /** Aspetto aperto dalle Impostazioni: indietro torna alle Impostazioni, poi alla scheda (che resta, se è Home). */
    @Test fun aspettoTornaAlleImpostazioniPoiAllaScheda() {
        val nav = StatoNavigazione()
        nav.apriImpostazioni()
        nav.navigazione.apri(Destinazione.Aspetto)
        assertEquals(PassoIndietro.CHIUDE_PAGINA, nav.indietro())
        assertEquals(Destinazione.Impostazioni, nav.destinazione)
        assertEquals(PassoIndietro.CHIUDE_PAGINA, nav.indietro())
        assertEquals(PassoIndietro.NIENTE, nav.indietro())
        assertEquals(Scheda.HOME, nav.scheda)
    }

    /** Tornare a Home con la scheda non svuota niente: succede solo quando la pila è già vuota. */
    @Test fun tornaAllaHomeSoloDopoLaPila() {
        val nav = StatoNavigazione(Scheda.CERCA)
        nav.navigazione.apri(album)
        assertEquals(PassoIndietro.CHIUDE_PAGINA, nav.indietro())
        assertEquals(Scheda.CERCA, nav.scheda)
        assertEquals(PassoIndietro.ALLA_HOME, nav.indietro())
        assertEquals(Scheda.HOME, nav.scheda)
    }

    /** Come sul telefono di oggi: scheda e pagina del player sopravvivono alla ricreazione, la pila riparte vuota. */
    @Test fun ilSalvataggioTieneSchedaEPaginaMaNonLaPila() {
        val nav = StatoNavigazione(Scheda.LIBRERIA)
        nav.navigazione.apri(album)
        nav.pagina = Pagina.TESTO
        val salvato = with(StatoNavigazione.SALVATAGGIO) { SaverScope { true }.save(nav) }!!
        val ripristinato = StatoNavigazione.SALVATAGGIO.restore(salvato)!!
        assertEquals(Scheda.LIBRERIA, ripristinato.scheda)
        assertEquals(Pagina.TESTO, ripristinato.pagina)
        assertTrue(ripristinato.pila.isEmpty())
    }
}
