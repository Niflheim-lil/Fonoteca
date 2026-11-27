package it.fonoteca.player

import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.brano
import it.fonoteca.dati.branoDiProva
import it.fonoteca.dati.chiave
import it.fonoteca.sorgenti.ModoRadio
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * La radio nei modi che non vanno in rete, sul database del PC riempito a mano con brani finti: Dai preferiti prende
 * solo preferiti e scaricati con il file, mai quelli già in coda, al massimo [CostruttoreRadio.QUANTI]; Spenta è vuota.
 */
class CostruttoreRadioTest {
    @get:Rule val cartella = TemporaryFolder()
    private lateinit var db: FonotecaDb

    private fun apri() = apriDatabasePc(cartella.root.resolve("fonoteca.db")).also { db = it }
    @After fun chiudi() { if (::db.isInitialized) db.close() }

    /** Brani da 1 a [quanti]; preferiti quelli in [preferiti], archiviati quelli in [archiviati], con il file solo [conFile]. */
    private suspend fun riempi(quanti: Int, preferiti: IntRange, archiviati: IntRange, conFile: IntRange) {
        val db = apri()
        db.brani().salvaTutti((1..quanti).map(::branoDiProva))
        db.preferiti().aggiungiBrani(preferiti.map { PreferitoBrano("yt:id$it", it.toLong()) })
        for (n in archiviati) {
            val fnt = db.catalogo().archivia("yt:id$n", n.toLong())
            if (n in conFile) db.catalogo().registraFile(fnt, "FNT$fnt.m4a", 1000, "m4a")
        }
    }

    private fun inCoda(vararg n: Int) = n.map { branoDiProva(it).brano() }

    @Test fun daiPreferitiPrendeSoloPreferitiEScaricatiConIlFileFuoriDallaCoda() = runTest {
        riempi(quanti = 12, preferiti = 1..4, archiviati = 5..9, conFile = 5..7)
        val presenti = inCoda(2, 6, 11)
        val radio = CostruttoreRadio.brani(presenti.last(), presenti, ModoRadio.PREFERITI, db)
        // Preferiti 1, 3, 4 e scaricati con il file 5 e 7: niente 2 e 6 (già in coda), 8 e 9 (senza file), 10-12 (altro).
        assertEquals(setOf("yt:id1", "yt:id3", "yt:id4", "yt:id5", "yt:id7"), radio.map { it.chiave() }.toSet())
        assertEquals(5, radio.size)
    }

    @Test fun daiPreferitiNeDaAlMassimoVenticinque() = runTest {
        riempi(quanti = 60, preferiti = 1..30, archiviati = 31..60, conFile = 31..60)
        val presenti = inCoda(1, 31)
        val radio = CostruttoreRadio.brani(presenti.last(), presenti, ModoRadio.PREFERITI, db)
        assertEquals(CostruttoreRadio.QUANTI, radio.size)
        assertEquals(radio.size, radio.map { it.chiave() }.toSet().size)
        assertTrue(radio.none { it.chiave() == "yt:id1" || it.chiave() == "yt:id31" })
    }

    @Test fun spentaNonAggiungeNiente() = runTest {
        riempi(quanti = 6, preferiti = 1..3, archiviati = 4..6, conFile = 4..6)
        val presenti = inCoda(1)
        assertEquals(emptyList<Any>(), CostruttoreRadio.brani(presenti.last(), presenti, ModoRadio.SPENTA, db))
    }
}
