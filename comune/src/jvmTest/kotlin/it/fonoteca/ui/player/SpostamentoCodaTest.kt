package it.fonoteca.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Gli indici dello spostamento della Coda dopo un trascinamento, contati sulla coda viva del lettore (R1). */
class SpostamentoCodaTest {
    private val coda = listOf("a", "b", "c", "d", "e")

    private fun applica(viva: List<String>, mossa: Pair<Int, Int>) = viva.toMutableList().apply { add(mossa.second, removeAt(mossa.first)) }

    @Test fun inGiuInSuEInCima() {
        assertEquals(1 to 3, spostamentoNellaCoda(coda, listOf("a", "c", "d", "b", "e"), "b"))
        assertEquals(3 to 1, spostamentoNellaCoda(coda, listOf("a", "d", "b", "c", "e"), "d"))
        assertEquals(4 to 0, spostamentoNellaCoda(coda, listOf("e", "a", "b", "c", "d"), "e"))
        assertEquals(0 to 4, spostamentoNellaCoda(coda, listOf("b", "c", "d", "e", "a"), "a"))
    }

    @Test fun lasciataDovEraONonPiuInCodaNonSposta() {
        assertNull(spostamentoNellaCoda(coda, coda, "c"))
        assertNull(spostamentoNellaCoda(coda, listOf("a", "x", "b"), "x"))
        assertNull(spostamentoNellaCoda(coda, listOf("a", "b"), "c"))
    }

    /** Mentre la radio si rifà la lista non mostra i suoi brani dopo quello in ascolto: gli indici restano quelli della coda. */
    @Test fun conIBraniNascostiDellaRadio() {
        val viva = listOf("a", "b", "r1", "r2", "c", "d")
        val mostrato = listOf("a", "d", "b", "c")
        val mossa = spostamentoNellaCoda(viva, mostrato, "d")!!
        assertEquals(listOf("a", "d", "b", "r1", "r2", "c"), applica(viva, mossa))
    }

    /** La coda è cambiata durante il gesto (la radio ha aggiunto in fondo): il brano va comunque dopo quello sopra di lui. */
    @Test fun conLaCodaCambiataDuranteIlGesto() {
        val viva = coda + listOf("r1", "r2")
        val mossa = spostamentoNellaCoda(viva, listOf("a", "b", "e", "c", "d"), "e")!!
        assertEquals(listOf("a", "b", "e", "c", "d", "r1", "r2"), applica(viva, mossa))
    }
}
