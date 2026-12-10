package it.fonoteca.pc.ui

import androidx.compose.ui.input.key.Key
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.scatti.PLAYLIST_DI_PROVA
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.SchermataScatto
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.playlist.RicercaPerPlaylist
import it.fonoteca.ui.tema.IdTema
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * S3 nella finestra, con le sorgenti finte delle foto e la rete bloccata: dalla pagina della playlist propria si cerca e
 * si aggiunge un brano senza uscirne (la ricerca accanto ai brani, il "+" che diventa spunta, Esc che la chiude), e i
 * consigli in fondo non hanno i brani della playlist.
 */
class AggiungiInPlaylistPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private lateinit var servizi: ServiziPc
    private val avvisi = AvvisiFinestra()

    companion object {
        @BeforeClass @JvmStatic fun bloccaRete() {
            ReteBloccata.installa()
            @OptIn(coil3.annotation.DelicateCoilApi::class)
            coil3.SingletonImageLoader.setUnsafe(copertineFinte())
        }

        @AfterClass @JvmStatic fun nessunaRichiesta() = assertEquals(emptyList<Any>(), ReteBloccata.tentativi.toList())

        private const val GIA_PRESENTE = "Già in «Prova riordinata»"
        private fun aggiungi(titolo: String) = "Aggiungi $titolo a «Prova riordinata»"
    }

    @Before fun prepara() {
        servizi = serviziDiProva(cartelle.newFolder("dati"))
        runBlocking { servizi.preparaTema(IdTema.FREQUENZA) }
    }

    @After fun chiudi() = servizi.close()

    private fun chiaviDellaPlaylist() = runBlocking { servizi.db.playlistViste().brani(PLAYLIST_DI_PROVA.id).first().map { it.chiave } }

    private fun conPlaylist(prova: (ScenaSenzaSchermo) -> Unit) {
        val contenuto = SchermataScatto.PLAYLIST.contenuto(avvisi)
        // Larga abbastanza perché, con la Coda accanto, la ricerca stia accanto ai brani.
        ScenaSenzaSchermo(1700, 900, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }.use { s ->
            s.assesta()
            prova(s)
        }
    }

    @Test fun siCercaESiAggiungeSenzaUscireDallaPlaylist() = conPlaylist { s ->
        s.clicSu("Cerca brani da aggiungere")
        s.assesta()
        assertTrue(s.scriviNelCampo("strada"))
        Thread.sleep(RicercaPerPlaylist.ATTESA_MS + 300)
        s.assesta()
        // La ricerca sta accanto: i brani della playlist restano in vista.
        assertTrue("manca Fuoco in ${s.testi()}", "Fuoco" in s.testi())
        val attesi = listOf("Dai tuoi preferiti", "Strada Amore Mai", "Da YouTube Music", "Strada di notte")
        assertTrue("mancano in ${s.testi()}", attesi.all { it in s.testi() })
        // "Strada Amore Mai", preferito e già nella playlist, ha la spunta al posto del "+".
        assertEquals(1, s.descrizioni().count { it == GIA_PRESENTE })
        assertFalse(aggiungi("Strada Amore Mai") in s.descrizioni())

        s.clicSu(aggiungi("Strada di notte"))
        s.assesta()
        val chiavi = chiaviDellaPlaylist()
        assertEquals(5, chiavi.size)
        assertEquals("yt:pl1", chiavi.last())
        assertEquals(2, s.descrizioni().count { it == GIA_PRESENTE })
        assertTrue("Aggiunto a «Prova riordinata»" in s.testi())

        // Esc chiude la ricerca e la pagina resta quella della playlist.
        s.premi(Key.Escape)
        s.assesta()
        assertTrue("Cerca brani da aggiungere" in s.testi())
        assertFalse("Dai tuoi preferiti" in s.testi())
        assertTrue("Prova riordinata" in s.testi())
    }

    @Test fun iConsigliNonHannoIBraniDellaPlaylistESiAggiungonoConUnClic() = conPlaylist { s ->
        s.scorriFinoA("Consigliati per questa playlist")
        assertTrue(aggiungi("Luce lontana") in s.descrizioni())
        // "Fuoco" è nella radio finta ma già nella playlist: fra i consigli non c'è.
        assertFalse(aggiungi("Fuoco") in s.descrizioni())
        s.clicSu(aggiungi("Luce lontana"))
        s.assesta()
        assertEquals("yt:pl10", chiaviDellaPlaylist().last())
        // Aggiunto, lascia il posto a un altro consiglio.
        assertFalse(aggiungi("Luce lontana") in s.descrizioni())
        assertTrue(aggiungi("Antenna sul tetto") in s.descrizioni())
    }
}
