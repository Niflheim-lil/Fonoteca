package it.fonoteca.pc

import it.fonoteca.dati.archivioPreferenzePc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * La finestra ricordata: la regola "posizione valida o centrata" con schermi finti (aree utili, in dp), le proprietà
 * di Skiko e il salvataggio nel DataStore del PC.
 */
class MemoriaFinestraTest {
    @get:Rule val cartelle = TemporaryFolder()

    /** Lo schermo principale, 1920 x 1080 al 100 % con la barra delle applicazioni in basso (48 dp). */
    private val principale = Riquadro(0, 0, 1920, 1032)

    /** Un secondo schermo a sinistra del principale, come quello di Claudio quando è attaccato. */
    private val aSinistra = Riquadro(-1920, 0, 1920, 1080)

    @Test fun unaPosizioneSulloSchermoPrincipaleResta() {
        val salvata = Riquadro(200, 100, 1100, 700)
        assertEquals(salvata, posizioneDiPartenza(salvata, listOf(principale), principale))
    }

    @Test fun sulSecondoSchermoAttaccatoResta() {
        val salvata = Riquadro(-1700, 80, 1280, 800)
        assertEquals(salvata, posizioneDiPartenza(salvata, listOf(principale, aSinistra), principale))
    }

    @Test fun conIlSecondoSchermoStaccatoTornaCentrataSulPrincipale() {
        val salvata = Riquadro(-1700, 80, 1280, 800)
        assertEquals(Riquadro(320, 116, 1280, 800), posizioneDiPartenza(salvata, listOf(principale), principale))
    }

    @Test fun unaBarraDelTitoloQuasiFuoriNonBasta() {
        // Solo 60 dp della barra del titolo sullo schermo: non si prende bene col mouse, si centra.
        val salvata = Riquadro(1860, 300, 800, 600)
        assertEquals(Riquadro(560, 216, 800, 600), posizioneDiPartenza(salvata, listOf(principale), principale))
        // La barra sotto il fondo dello schermo (finestra trascinata in basso e risoluzione cambiata): si centra.
        val sotto = Riquadro(100, 1030, 800, 600)
        assertEquals(Riquadro(560, 216, 800, 600), posizioneDiPartenza(sotto, listOf(principale), principale))
        // Mezza finestra fuori a destra ma la barra si prende: resta dov'è.
        val mezza = Riquadro(1500, 300, 800, 600)
        assertEquals(mezza, posizioneDiPartenza(mezza, listOf(principale), principale))
        // I bordi invisibili di Windows danno x = -7 a una finestra appoggiata a sinistra: resta.
        val bordo = Riquadro(-7, 0, 900, 700)
        assertEquals(bordo, posizioneDiPartenza(bordo, listOf(principale), principale))
    }

    @Test fun laPrimaVoltaCentrata() {
        assertEquals(Riquadro(320, 116, 1280, 800), posizioneDiPartenza(null, listOf(principale), principale))
        // Uno schermo piccolo (1366 x 768 al 100 %, barra di 40): la misura predefinita non ci sta e si riduce.
        val piccolo = Riquadro(0, 0, 1366, 728)
        assertEquals(Riquadro(43, 0, 1280, 728), posizioneDiPartenza(null, listOf(piccolo), piccolo))
    }

    @Test fun unaPosizioneRaggiungibileMaPiuGrandeDelloSchermoSiRestringeEResta() {
        val schermo = Riquadro(0, 0, 1706, 928)
        assertEquals(Riquadro(0, 0, 1706, 928), posizioneDiPartenza(Riquadro(100, 50, 2000, 1300), listOf(schermo), schermo))
        assertEquals("solo la larghezza: si sposta solo x", Riquadro(0, 50, 1706, 600),
            posizioneDiPartenza(Riquadro(100, 50, 2000, 600), listOf(schermo), schermo))
    }

    @Test fun centrandoLaMisuraNonSuperaLoSchermoMaiSottoLaMinima() {
        val grande = Riquadro(-3800, 50, 3000, 1600)
        assertEquals(Riquadro(0, 0, 1920, 1032), posizioneDiPartenza(grande, listOf(principale), principale))
        val minuscola = Riquadro(100, 100, 50, 40)
        // Dalla W15 la larghezza minima è un quinto dello schermo: 384 dp su un Full HD.
        assertEquals(Riquadro(100, 100, 384, ALTEZZA_MINIMA), posizioneDiPartenza(minuscola, listOf(principale), principale))
    }

    @Test fun loSchermoPrincipaleNonParteDaZero() {
        // Un principale a destra di un altro schermo (coordinate positive): si centra su di lui.
        val destra = Riquadro(2560, 0, 1600, 860)
        assertEquals(Riquadro(2720, 30, 1280, 800), posizioneDiPartenza(Riquadro(9000, 9000, 1280, 800), listOf(destra), destra))
    }

    @Test fun leProprietaDiSkikoSenzaToccareLaRigaDiComando() {
        val nessuna: (String) -> String? = { null }
        assertEquals(mapOf(RIDIMENSIONAMENTO_SINCRONO to "true"), proprietaGrafiche(MotoreGrafico.AUTOMATICO, nessuna))
        assertEquals(mapOf(RENDER_API to "OPENGL", RIDIMENSIONAMENTO_SINCRONO to "true"), proprietaGrafiche(MotoreGrafico.OPENGL, nessuna))
        assertEquals(mapOf(RENDER_API to "SOFTWARE_FAST", RIDIMENSIONAMENTO_SINCRONO to "true"), proprietaGrafiche(MotoreGrafico.SOFTWARE, nessuna))
        // La prova di fumo passa -Dskiko.renderApi=SOFTWARE_FAST: vince lei, e anche un false dato a mano resta.
        val date = mapOf(RENDER_API to "SOFTWARE_FAST", RIDIMENSIONAMENTO_SINCRONO to "false")
        assertEquals(emptyMap<String, String>(), proprietaGrafiche(MotoreGrafico.OPENGL, date::get))
    }

    @Test fun unMotoreSconosciutoEAutomatico() {
        assertEquals(MotoreGrafico.AUTOMATICO, MotoreGrafico.da(null))
        assertEquals(MotoreGrafico.AUTOMATICO, MotoreGrafico.da("VULKAN"))
        assertEquals(MotoreGrafico.OPENGL, MotoreGrafico.da("OPENGL"))
    }

    @Test fun laFinestraSiSalvaESiRilegge() {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val impostazioni = ImpostazioniPc(archivioPreferenzePc(cartelle.newFile("impostazioni.preferences_pb").apply { delete() }), ambito)
            runBlocking {
                assertEquals("la prima volta niente di salvato", FinestraSalvata(), impostazioni.finestra())
                val tutta = FinestraSalvata(Riquadro(-1700, 80, 1280, 800), massimizzata = true, scheda = "LIBRERIA", pannelloAperto = false,
                    linguetta = "TESTO", testoStaccato = true, sempreInPrimoPiano = true, chiudiNelVassoio = true, motoreGrafico = MotoreGrafico.OPENGL,
                    prendiTasti = true)
                impostazioni.salvaFinestra(tutta)
                assertEquals(tutta, impostazioni.finestra())
                // Il pannello tornato "decide il layout" e la misura mai vista si tolgono, non restano quelle di prima.
                val poca = FinestraSalvata(scheda = "HOME")
                impostazioni.salvaFinestra(poca)
                assertEquals(poca, impostazioni.finestra())
            }
        } finally {
            ambito.cancel()
        }
    }
}
