package it.fonoteca.aggiornamenti

import it.fonoteca.Marchio
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class NovitaTest {
    @Test fun primaInstallazioneNonMostra() {
        assertFalse(Novita.daMostrare(aggiornata = false, viste = null))
    }

    @Test fun aggiornamentoMostraUnaVoltaSola() {
        // Da una versione che non conosceva le novità (0.8.x): nessuna versione vista.
        assertTrue(Novita.daMostrare(aggiornata = true, viste = null))
        // Novità di una versione precedente già chiuse.
        assertTrue(Novita.daMostrare(aggiornata = true, viste = "0.8.9"))
        // Già chiuse: non tornano, nemmeno reinstallando la stessa versione o con un aggiornamento senza novità nuove.
        assertFalse(Novita.daMostrare(aggiornata = true, viste = Novita.VERSIONE))
    }

    /** Le note del rilascio su GitHub (body, che l'avviso "È disponibile un aggiornamento" mostra) sono le stesse. */
    @Test fun noteDelRilascioUguali() {
        val file = File("../tasks/rilascio ${Novita.VERSIONE}.txt")
        assertTrue("manca $file", file.exists())
        val righe = file.readLines(Charsets.UTF_8).map { it.trimEnd() }
        assertEquals("${Marchio.NOME} ${Novita.VERSIONE}", righe.first())
        assertEquals(Novita.ELENCO, righe.drop(1).filter { it.isNotBlank() }.map { it.removePrefix("- ") })
        assertTrue("ogni novità è una riga \"- ...\"", righe.drop(1).filter { it.isNotBlank() }.all { it.startsWith("- ") })
    }
}
