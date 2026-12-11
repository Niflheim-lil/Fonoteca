package it.fonoteca.dati

import it.fonoteca.allineamento.ELENCO_PREFERITI
import it.fonoteca.allineamento.testoOrdine
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Le regole pure delle fissate in cima e dell'ordine personalizzato dei preferiti (11/12/2026, richiesta di Claudio):
 * quali fissate valgono, al massimo dieci, in cima nell'ordine in cui sono state fissate, con la ricerca che resta;
 * i preferiti nell'ordine trascinato, con i nuovi in cima.
 */
class RegoleLibreriaTest {
    private fun f(chiave: String, quando: Long) = Fissata(chiave, quando)

    // ------------------------------------------------------------ fissate

    @Test fun leFissateValgonoNellOrdineInCuiSonoStateFissateESoloSeEsistono() {
        val fissate = listOf(f("pl:b", 300), f("pa:x", 100), f("pl:sparita", 50), f("pl:a", 200))
        assertEquals(listOf("pa:x", "pl:a", "pl:b"), RegoleLibreria.fissateAttive(fissate, setOf("pl:a", "pl:b", "pa:x", "pl:c")))
    }

    @Test fun aParitaDiOraDecideLaChiaveCosiTuttiIDispositiviVedonoLoStessoOrdine() {
        assertEquals(listOf("pl:a", "pl:b"), RegoleLibreria.fissateAttive(listOf(f("pl:b", 1), f("pl:a", 1)), setOf("pl:a", "pl:b")))
    }

    @Test fun dopoUnUnioneConPiuDiDieciValgonoLePrimeDieci() {
        val fissate = (1..12).map { f("pl:$it", it.toLong()) }
        val esistenti = fissate.map { it.chiave }.toSet()
        assertEquals((1..10).map { "pl:$it" }, RegoleLibreria.fissateAttive(fissate, esistenti))
    }

    @Test fun inCimaMetteLeFissateDavantiELasciaLeAltreNelLoroOrdine() {
        val elementi = listOf("c", "a", "d", "b")
        assertEquals(listOf("b", "a", "c", "d"), RegoleLibreria.inCima(elementi, listOf("pl:b", "pl:a")) { "pl:$it" })
    }

    @Test fun inCimaRispettaLaRicercaUnaFissataFiltrataNonCompare() {
        // La ricerca ha già tolto "b": resta fuori anche se è fissata, e "a" resta la prima.
        assertEquals(listOf("a", "c"), RegoleLibreria.inCima(listOf("c", "a"), listOf("pl:b", "pl:a")) { "pl:$it" })
    }

    @Test fun inCimaConElementiSenzaChiaveLiLasciaFraLeAltre() {
        assertEquals(listOf("a", "x", "c"), RegoleLibreria.inCima(listOf("x", "a", "c"), listOf("pl:a")) { if (it == "x") null else "pl:$it" })
    }

    @Test fun fissareSiPuoFinoADieciPoiNo() {
        val nove = (1..9).map { f("pl:$it", it.toLong()) }
        val esistenti = (1..20).map { "pl:$it" }.toSet()
        assertEquals(EsitoFissa.FISSATA, RegoleLibreria.puoFissare("pl:10", nove, esistenti))
        val dieci = nove + f("pl:10", 10)
        assertEquals(EsitoFissa.TROPPE, RegoleLibreria.puoFissare("pl:11", dieci, esistenti))
        assertEquals(EsitoFissa.GIA_FISSATA, RegoleLibreria.puoFissare("pl:3", dieci, esistenti))
    }

    @Test fun leFissateDiElementiSparitiNonContanoPerIlMassimo() {
        val dieci = (1..10).map { f("pl:$it", it.toLong()) }
        // La 10 non c'è più (playlist eliminata altrove): c'è posto per un'altra.
        val esistenti = (1..9).map { "pl:$it" }.toSet() + "pl:11"
        assertEquals(EsitoFissa.FISSATA, RegoleLibreria.puoFissare("pl:11", dieci, esistenti))
    }

    // ------------------------------------------------------------ ordine personalizzato dei preferiti

    private fun ordine(vararg chiavi: String, quando: Long) = OrdinePersonale(ELENCO_PREFERITI, testoOrdine(chiavi.toList()), quando)

    @Test fun senzaOrdineSalvatoRestaQuelloDiArrivo() {
        assertEquals(listOf("c", "b", "a"), RegoleLibreria.ordinePersonale(listOf("c", "b", "a"), { it }, emptyMap(), null))
    }

    @Test fun conLOrdineSalvatoIBraniStannoDoveLiHaMessiIlTrascinamento() {
        val quando = mapOf("a" to 1L, "b" to 2L, "c" to 3L)
        assertEquals(listOf("a", "c", "b"),
            RegoleLibreria.ordinePersonale(listOf("c", "b", "a"), { it }, quando, ordine("a", "c", "b", quando = 10)))
    }

    @Test fun unPreferitoNuovoVaInCimaEITogliNonLasciano() {
        // "d" aggiunto dopo il riordino (e non nell'elenco); "b" tolto dai preferiti: nell'elenco resta ma non compare.
        val quando = mapOf("a" to 1L, "c" to 3L, "d" to 20L)
        assertEquals(listOf("d", "a", "c"),
            RegoleLibreria.ordinePersonale(listOf("d", "c", "a"), { it }, quando, ordine("a", "b", "c", quando = 10)))
    }

    @Test fun unPreferitoToltoERimessoDopoIlRiordinoTornaInCima() {
        // "a" era primo nell'elenco, ma il suo cuore è di nuovo dopo il riordino: è un preferito nuovo.
        val quando = mapOf("a" to 30L, "b" to 2L, "c" to 3L)
        assertEquals(listOf("a", "b", "c"),
            RegoleLibreria.ordinePersonale(listOf("a", "c", "b"), { it }, quando, ordine("a", "b", "c", quando = 10)))
    }

    @Test fun piuPreferitiNuoviStannoInCimaDalPiuRecente() {
        val quando = mapOf("a" to 1L, "x" to 20L, "y" to 25L)
        assertEquals(listOf("y", "x", "a"),
            RegoleLibreria.ordinePersonale(listOf("y", "x", "a"), { it }, quando, ordine("a", quando = 10)))
    }
}
