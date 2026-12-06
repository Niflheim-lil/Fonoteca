package it.fonoteca.pc

import it.fonoteca.pc.ui.LayoutFinestra
import it.fonoteca.pc.ui.disposizione
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La misura minima della finestra (W15, decisione di Claudio del 06/12): un quinto della larghezza e metà
 * dell'altezza dell'area utile dello schermo, la striscia come caso a parte e lo scatto fra le due. Schermi finti in dp
 * (lo zoom di Windows divide i pixel), barra delle applicazioni da 48 px (40 sul 1366 x 768), decorazioni da 39 dp.
 */
class MinimiFinestraTest {
    private val decorazioni = 39

    /** L'area utile di uno schermo [px] x [py] pixel con lo [zoom] di Windows e la barra delle applicazioni da [barra] px. */
    private fun schermo(px: Int, py: Int, zoom: Double = 1.0, barra: Int = 48) =
        Riquadro(0, 0, (px / zoom).toInt(), ((py - barra) / zoom).toInt())

    private val fullHd = schermo(1920, 1080)

    @Test fun fullHdUnQuintoEMeta() {
        val m = minimiFinestra(fullHd, decorazioni)
        assertEquals(384, m.larghezza)
        assertEquals("metà dei 1032 dp utili", 516, m.altezza)
        assertEquals("la striscia piena: 300 dp di contenuto più le decorazioni", 339, m.striscia)
        assertEquals("sotto 308 dp di contenuto è sempre la striscia", 347, m.daScattare)
    }

    @Test fun altriSchermiEZoom() {
        // 2560 x 1440: più spazio, minimi più grandi.
        assertEquals(MinimiFinestra(512, 696, 339, 347), minimiFinestra(schermo(2560, 1440), decorazioni))
        // 1366 x 768: un quinto sono 273 dp, troppo pochi per la colonna: resta la larghezza minima di sempre; metà
        // dell'altezza (364) sarebbe ancora vicina alla striscia, quindi la finestra normale parte da 332 + 39.
        assertEquals(MinimiFinestra(360, 371, 339, 347), minimiFinestra(schermo(1366, 768, barra = 40), decorazioni))
        // Full HD al 125 %: 1536 x 825 dp.
        assertEquals(MinimiFinestra(360, 412, 339, 347), minimiFinestra(schermo(1920, 1080, 1.25), decorazioni))
        // Full HD al 150 %: 1280 x 688 dp, metà altezza sotto la soglia della striscia.
        assertEquals(MinimiFinestra(360, 371, 339, 347), minimiFinestra(schermo(1920, 1080, 1.5), decorazioni))
        // 2560 x 1440 al 150 %: 1706 x 928 dp.
        assertEquals(MinimiFinestra(360, 464, 339, 347), minimiFinestra(schermo(2560, 1440, 1.5), decorazioni))
    }

    @Test fun sugliSchermiMoltoLarghiLaColonnaResta() {
        // Un quinto di 3840 (4K al 100 %) o di 3440 (ultra largo) supera la soglia della colonna: il minimo si ferma a 627,
        // sotto i 628 dp da cui le icone tornano alla colonna (il contenuto, senza i bordi, è ancora più stretto).
        assertEquals(627, LARGHEZZA_MINIMA_MASSIMA)
        for (s in listOf(schermo(3840, 2160), schermo(3440, 1440), schermo(5120, 1440), schermo(7680, 4320))) {
            assertEquals("$s", LARGHEZZA_MINIMA_MASSIMA, minimiFinestra(s, decorazioni).larghezza)
        }
        // Al tetto la finestra più stretta è la colonna, anche venendo dalle icone; la striscia resta per l'altezza.
        val icone = disposizione(1000f, 800f)
        assertEquals(LayoutFinestra.COLONNA, disposizione(LARGHEZZA_MINIMA_MASSIMA.toFloat(), 800f, icone).layout)
        assertTrue(disposizione(LARGHEZZA_MINIMA_MASSIMA.toFloat(), 300f, icone).striscia)
        // Fino a 3135 dp di schermo vale ancora un quinto (2560 x 1440: 512).
        assertEquals(512, larghezzaMinima(Riquadro(0, 0, 2560, 1392)))
        assertEquals(627, larghezzaMinima(Riquadro(0, 0, 3135, 1392)))
    }

    @Test fun cambiandoSchermoIMinimiCambiano() {
        val grande = minimiFinestra(schermo(2560, 1440), decorazioni)
        val piccolo = minimiFinestra(schermo(1366, 768, barra = 40), decorazioni)
        assertTrue(grande.larghezza > piccolo.larghezza && grande.altezza > piccolo.altezza)
        // Lo stesso schermo con lo zoom al 150 %: in dp è più piccolo, e così i minimi.
        val zoom = minimiFinestra(schermo(2560, 1440, 1.5), decorazioni)
        assertTrue(zoom.larghezza < grande.larghezza && zoom.altezza < grande.altezza)
    }

    @Test fun fraLaStrisciaEMetaSchermoSiScattaAllaPiuVicina() {
        val m = minimiFinestra(fullHd, decorazioni)
        // Sotto la soglia: la striscia, alta quanto si vuole (fino al minimo di Windows).
        for (h in listOf(ALTEZZA_MINIMA, 200, 339, 346)) assertEquals("$h", h, m.altezzaDopoIlRidimensionamento(h))
        // Finestra normale: resta.
        for (h in listOf(516, 600, 1032)) assertEquals("$h", h, m.altezzaDopoIlRidimensionamento(h))
        // In mezzo: la più vicina fra 339 e 516 (a metà strada, 427,5, la finestra normale da 428).
        assertEquals(339, m.altezzaDopoIlRidimensionamento(347))
        assertEquals(339, m.altezzaDopoIlRidimensionamento(400))
        assertEquals(339, m.altezzaDopoIlRidimensionamento(427))
        assertEquals(516, m.altezzaDopoIlRidimensionamento(428))
        assertEquals(516, m.altezzaDopoIlRidimensionamento(515))
    }

    @Test fun loScattoPortaSempreFuoriDallaZona() {
        for (s in listOf(fullHd, schermo(1366, 768, barra = 40), schermo(2560, 1440), schermo(1920, 1080, 1.5))) {
            val m = minimiFinestra(s, decorazioni)
            for (h in m.daScattare until m.altezza) {
                val dopo = m.altezzaDopoIlRidimensionamento(h)
                assertTrue("$s $h -> $dopo", dopo == m.striscia || dopo == m.altezza)
                assertEquals("uno scatto basta", dopo, m.altezzaDopoIlRidimensionamento(dopo))
            }
            // La striscia piena è striscia anche con l'isteresi, la finestra normale non lo è mai.
            assertTrue(m.striscia - decorazioni < 308 && m.altezza - decorazioni >= 332)
        }
    }

    @Test fun allaPartenzaLaLarghezzaMinimaDelloSchermo() {
        val grande = Riquadro(0, 0, 2560, 1392)
        assertEquals(Riquadro(100, 100, 512, 600), posizioneDiPartenza(Riquadro(100, 100, 400, 600), listOf(grande), grande))
        assertEquals(384, larghezzaMinima(fullHd))
        assertEquals(LARGHEZZA_MINIMA, larghezzaMinima(Riquadro(0, 0, 1366, 728)))
    }
}
