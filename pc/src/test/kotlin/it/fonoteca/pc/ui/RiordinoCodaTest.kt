package it.fonoteca.pc.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.SchermataScatto
import it.fonoteca.pc.scatti.SuonoDiScena
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.pc.scatti.suSwing
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.tema.IdTema
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Il riordino della Coda trascinando la maniglia (R1, prove di Claudio del 10/12: "a volte non lo sposta o lo sposta
 * male"). La coda è l'album finto con in ascolto il terzo brano; si trascina sul lettore del PC sopra il Motore che non
 * suona, e si guarda l'ordine vero del lettore, non quello mostrato.
 */
class RiordinoCodaTest {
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

        private const val A = "Accensione"; private const val OC = "Onde corte"; private const val FN = "Frequenza notturna"
        private const val CR = "Cromo e ruggine"; private const val ST = "Statico"; private const val UT = "Ultima trasmissione"
        private const val RB = "Rumore bianco"; private const val RI = "Ritorno"
    }

    @Before fun prepara() {
        servizi = serviziDiProva(cartelle.newFolder("dati"))
        runBlocking { servizi.preparaTema(IdTema.FREQUENZA) }
    }

    @After fun chiudi() = servizi.close()

    private fun conCoda(prova: (ScenaSenzaSchermo, SuonoDiScena, TastieraPc) -> Unit) {
        val guscio = StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.CODA) }
        SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
            val tastiera = TastieraPc(guscio, { suono.lettore }, { suono.finestra.volume })
            val contenuto = SchermataScatto.HOME.contenuto(avvisi, guscio)
            ScenaSenzaSchermo(1280, 1200, 1f) { RadicePc(servizi, avvisi, suono = suono.finestra, contenuto = contenuto) }.use { s ->
                s.assesta()
                prova(s, suono, tastiera)
            }
        }
    }

    private fun SuonoDiScena.ordine() = suSwing { lettore.coda.value.brani.map { it.titolo } }

    /** La maniglia della riga di [titolo]: la colonna delle maniglie, all'altezza del titolo. */
    private fun ScenaSenzaSchermo.maniglia(titolo: String) = Offset(centroDi("Trascina per riordinare").x, centroDi(titolo).y)

    /** Trascina la riga di [titolo] di [righe] righe (in giù se positive) e aspetta che la coda si assesti. */
    private fun ScenaSenzaSchermo.trascinaRiga(titolo: String, righe: Int) {
        val passo = centroDi(RB).y - centroDi(UT).y
        val da = maniglia(titolo)
        trascina(da, da + Offset(0f, righe * passo), passi = 12)
        assesta()
    }

    /**
     * Lo stesso brano trascinato due volte: la seconda volta la maniglia usava ancora l'indice e la lista della prima
     * composizione (la libreria tiene il gesto con le lambda di quando è partito), e spostava un altro brano.
     */
    @Test fun loStessoBranoTrascinatoDueVolteFinisceDoveLoSiLascia() {
        conCoda { s, suono, _ ->
            assertEquals(listOf(A, OC, FN, CR, ST, UT, RB, RI), suono.ordine())
            s.trascinaRiga(ST, 2)
            assertEquals(listOf(A, OC, FN, CR, UT, RB, ST, RI), suono.ordine())
            s.trascinaRiga(ST, -2)
            assertEquals(listOf(A, OC, FN, CR, ST, UT, RB, RI), suono.ordine())
            s.trascinaRiga(UT, 1)
            assertEquals(listOf(A, OC, FN, CR, ST, RB, UT, RI), suono.ordine())
        }
    }

    /** Un trascinamento lasciato dov'era non sposta niente, e uno dopo un altro brano spostato con Alt+giù va nel posto giusto. */
    @Test fun trascinamentoDopoAltENessunoSpostamento() {
        conCoda { s, suono, tastiera ->
            s.trascinaRiga(UT, 0)
            assertEquals(listOf(A, OC, FN, CR, ST, UT, RB, RI), suono.ordine())
            s.clicIn(s.centroDi(CR))
            s.assesta()
            assertTrue(s.premi(Key.DirectionDown, alt = true, finestra = tastiera::premuto))
            s.assesta()
            assertEquals(listOf(A, OC, FN, ST, CR, UT, RB, RI), suono.ordine())
            s.trascinaRiga(RB, -1)
            assertEquals(listOf(A, OC, FN, ST, CR, RB, UT, RI), suono.ordine())
        }
    }

    /**
     * La coda che cambia mentre si trascina (il brano in ascolto finisce e parte il successivo): lo spostamento resta
     * quello del gesto.
     */
    @Test fun laCodaCheCambiaDuranteIlTrascinamentoNonPerdeLoSpostamento() {
        conCoda { s, suono, _ ->
            val passo = s.centroDi(RB).y - s.centroDi(UT).y
            val da = s.maniglia(RI)
            s.trascina(da, da + Offset(0f, -passo), passi = 6, lascia = false)
            suSwing { suono.lettore.successivo() }
            s.assesta(tettoMs = 300)
            s.trascina(da + Offset(0f, -passo), da + Offset(0f, -2 * passo), passi = 6, premi = false)
            s.assesta()
            assertEquals(listOf(A, OC, FN, CR, ST, RI, UT, RB), suono.ordine())
            assertEquals(CR, suSwing { suono.lettore.stato.value.brano?.titolo })
        }
    }
}
