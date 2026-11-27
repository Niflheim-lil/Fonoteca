package it.fonoteca.home

import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.copiaDiProva
import it.fonoteca.sorgenti.Fonte
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * La Home salvata: un home.json con la forma di quello del telefono (scritto a mano con brani inventati) si legge senza
 * rete e senza aprire il database, anche quando una versione più nuova ci ha aggiunto campi che questa non conosce.
 */
class MotoreHomeTest {
    @get:Rule val cartella = TemporaryFolder()

    /** Il database non deve servire: leggere la Home salvata non lo apre. */
    private val senzaDatabase: () -> FonotecaDb = { error("La Home salvata non deve aprire il database") }

    @Test fun leggeLaHomeSalvata() = runTest {
        val c = requireNotNull(MotoreHome(senzaDatabase, copiaDiProva("home.json", cartella.root)).salvata())
        assertEquals(listOf("provaC01", "provaC02"), c.consigliati.map { it.id })
        val primo = c.consigliati.first()
        assertEquals(listOf("Gruppo Inventato", "Ospite Finto"), primo.artisti)
        assertEquals(listOf("UCprova0001", "UCprova0002"), primo.idArtisti)
        assertEquals("MPREbprova01", primo.albumId)
        assertNull(c.consigliati[1].album)
        assertEquals(listOf("Album", "Singolo"), c.novita.map { it.tipo })
        assertNull(c.novita[1].idArtista)
        assertEquals(listOf("provaF01"), c.fuoriTema.map { it.id })
        assertEquals(listOf("ripetizione", "scoperte", "riscoperte"), c.raccolte.map { it.id })
        assertEquals(Fonte.SOUNDCLOUD, c.raccolte.first().brani[1].fonte)
        assertEquals("2026-W48", c.settimana)
        assertEquals(1795782466150, c.generataIl)
        assertEquals(listOf(1, 0), c.scaffali.map { it.brani.size })
        assertEquals("VLPLprova30", c.scaffali[1].playlist.single().id)
        assertEquals("MPREbprova20", c.scaffali[1].album.single().id)
    }

    /**
     * Il file scritto a mano è proprio quello che scriverebbe aggiorna(): rileggerlo e riscriverlo con la stessa
     * serializzazione di MotoreHome dà lo stesso testo. Un campo con un nome che le classi non hanno (che
     * ignoreUnknownKeys scarterebbe in silenzio) o un valore predefinito scritto per esteso farebbero fallire la prova.
     */
    @Test fun ilFileHaLaFormaCheScriveLaHome() = runTest {
        val file = copiaDiProva("home.json", cartella.root)
        val c = requireNotNull(MotoreHome(senzaDatabase, file).salvata())
        val riscritto = Json { ignoreUnknownKeys = true }.encodeToString(ContenutoHome.serializer(), c)
        assertEquals(file.readText().trimEnd(), riscritto)
    }

    @Test fun ignoraICampiSconosciuti() = runTest {
        val originale = requireNotNull(MotoreHome(senzaDatabase, copiaDiProva("home.json", cartella.root)).salvata())
        val testo = File(cartella.root, "home.json").readText()
        val conAggiunte = testo
            .replace("{\"consigliati\":", "{\"campoNuovo\":{\"a\":1},\"consigliati\":")
            .replace("\"id\":\"provaC01\",", "\"id\":\"provaC01\",\"valutazione\":5,")
            .replace("\"id\":\"scoperte\",", "\"id\":\"scoperte\",\"colore\":\"blu\",")
            .replace("\"settimana\":\"2026-W48\",", "\"settimana\":\"2026-W48\",\"altro\":[1,2],")
        assertTrue(conAggiunte.contains("campoNuovo") && conAggiunte.contains("valutazione") && conAggiunte.contains("colore") && conAggiunte.contains("altro"))
        val nuovo = File(cartella.root, "home-nuova.json").apply { writeText(conAggiunte) }
        assertEquals(originale, MotoreHome(senzaDatabase, nuovo).salvata())
    }

    @Test fun senzaFileNonCeHomeSalvata() = runTest {
        assertNull(MotoreHome(senzaDatabase, File(cartella.root, "home.json")).salvata())
    }
}
