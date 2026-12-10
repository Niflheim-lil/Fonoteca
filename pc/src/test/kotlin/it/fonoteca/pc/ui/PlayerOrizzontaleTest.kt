package it.fonoteca.pc.ui

import androidx.compose.runtime.CompositionLocalProvider
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.SuonoDiScena
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.player.LocalRiproduzione
import it.fonoteca.ui.player.SchermataPlayer
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Il player a schermo intero del telefono (quello del comune senza il lato della copertina, come lo chiama il guscio del
 * telefono) alle misure di un telefono in orizzontale e in verticale (S4). Il comune non ha prove con la scena: la si
 * prende in prestito dal PC, senza rete e con il lettore che non suona.
 */
class PlayerOrizzontaleTest {
    @get:Rule val cartelle = TemporaryFolder()

    companion object {
        @BeforeClass @JvmStatic fun bloccaRete() {
            ReteBloccata.installa()
            @OptIn(coil3.annotation.DelicateCoilApi::class)
            coil3.SingletonImageLoader.setUnsafe(copertineFinte())
        }

        @AfterClass @JvmStatic fun nessunaRichiesta() = assertEquals(emptyList<Any>(), ReteBloccata.tentativi.toList())
    }

    private fun conPlayer(larghezza: Int, altezza: Int, prova: (ScenaSenzaSchermo) -> Unit) {
        SuonoDiScena(cartelle.newFolder("dati"), conBrano = true).use { suono ->
            ScenaSenzaSchermo(larghezza, altezza, 1f) {
                CompositionLocalProvider(LocalRiproduzione provides suono.lettore) {
                    SchermataPlayer(chiudi = {}, apriCoda = {}, apriTesto = {}, apriAudio = {}, apriTimer = {})
                }
            }.use { s ->
                s.assesta()
                prova(s)
            }
        }
    }

    @Test fun inOrizzontaleTitoloEComandiStannoADestraDellaCopertinaEDentroLoSchermo() = conPlayer(850, 392) { s ->
        val titolo = s.centroDi(SuonoDiScena.IN_ASCOLTO.titolo)
        assertTrue("titolo a destra della copertina: $titolo", titolo.x > 850 * 0.45f)
        for (comando in listOf("Brano successivo", "Ripeti", "Testo", "Timer", "Chiudi il player")) {
            val c = s.centroDi(comando)
            assertTrue("$comando dentro lo schermo: $c", c.y in 0f..392f && c.x in 0f..850f)
        }
    }

    @Test fun inVerticaleResta(): Unit = conPlayer(392, 850) { s ->
        // Copertina sopra, titolo sotto a sinistra e la riga Testo... Timer in fondo, come sempre.
        val titolo = s.centroDi(SuonoDiScena.IN_ASCOLTO.titolo)
        assertTrue("titolo sotto la copertina: $titolo", titolo.y > 392f && titolo.x < 392 / 2f)
        assertTrue(s.centroDi("Timer").y > s.centroDi("Brano successivo").y)
    }
}
