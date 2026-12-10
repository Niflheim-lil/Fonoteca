package it.fonoteca.playlist

import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Libreria
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.chiave
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Rilevanza
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/**
 * S3, cercare e farsi consigliare brani dalla pagina di una playlist propria: l'aggiunta senza doppioni sul database
 * del PC, la ricerca con la pausa di chi scrive e la memoria, i consigli senza i brani presenti, in memoria per la
 * playlist e senza errori quando la rete non c'è. Le sorgenti sono finte: nessuna prova va in rete.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BraniPerPlaylistTest {
    @get:Rule val cartella = TemporaryFolder()
    private var db: FonotecaDb? = null
    @After fun chiudi() { db?.close() }

    private fun yt(n: Int, titolo: String = "Brano $n", artista: String = "Artista $n") =
        Brano(Fonte.YOUTUBE_MUSIC, "id$n", titolo, listOf(artista), "Album $n", 200, null)
    private fun sc(n: Int, titolo: String, artista: String) =
        Brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/x/$n", titolo, listOf(artista), null, 200, null)

    /** Sorgenti finte che contano le richieste; [senzaRete] le fa fallire tutte come senza connessione. */
    private class FonteFinta(var youtube: List<Brano> = emptyList(), var soundcloud: List<Brano> = emptyList(),
                             var radio: List<Brano> = emptyList(), var senzaRete: Boolean = false) : FonteBraniPlaylist {
        val ricerche = mutableListOf<String>()
        var richiesteSoundCloud = 0
        val semi = mutableListOf<String>()
        override suspend fun braniYouTube(testo: String): List<Brano> {
            ricerche += testo
            if (senzaRete) throw IOException("rete assente")
            return youtube
        }
        override suspend fun braniSoundCloud(testo: String): List<Brano> {
            richiesteSoundCloud++
            if (senzaRete) throw IOException("rete assente")
            return soundcloud
        }
        override suspend fun radio(seme: Brano): List<Brano> {
            semi += seme.id
            if (senzaRete) throw IOException("rete assente")
            return radio
        }
    }

    // ------------------------------------------------------------------ Aggiunta

    @Test fun aggiungereMetteInFondoEUnBranoPresenteNonSiRipete() = runTest {
        val db = apriDatabasePc(cartella.root.resolve("fonoteca.db")).also { this@BraniPerPlaylistTest.db = it }
        val libreria = Libreria(db, backgroundScope, cartella.newFolder("dati")) { false }
        val id = libreria.creaPlaylist("Mia", listOf(yt(1), yt(2)))
        assertEquals(1, libreria.aggiungiAPlaylist(id, listOf(yt(3))))
        // Il "+" premuto due volte, o un brano già presente: niente doppioni.
        assertEquals(0, libreria.aggiungiAPlaylist(id, listOf(yt(3))))
        assertEquals(0, libreria.aggiungiAPlaylist(id, listOf(yt(1))))
        assertEquals(listOf("yt:id1", "yt:id2", "yt:id3"), db.playlistViste().brani(id).first().map { it.chiave })
    }

    // ------------------------------------------------------------------ Ricerca

    @Test fun laRicercaAspettaLaPausaEFaUnaRichiestaPerSorgente() = runTest {
        val fonte = FonteFinta(youtube = listOf(yt(1, "Strada", "Le Antenne")), soundcloud = listOf(sc(9, "Strada nuova", "Ruggine")))
        // Nell'ambito della prova (non in quello di sottofondo): advanceUntilIdle aspetta anche la ricerca.
        val ricerca = RicercaPerPlaylist(fonte, this)
        ricerca.scrivi("s"); ricerca.scrivi("st"); ricerca.scrivi("strada")
        advanceTimeBy(RicercaPerPlaylist.ATTESA_MS - 1)
        assertEquals(emptyList<String>(), fonte.ricerche)
        advanceUntilIdle()
        assertEquals(listOf("strada"), fonte.ricerche)
        assertEquals(1, fonte.richiesteSoundCloud)
        val s = ricerca.stato.value
        assertEquals("strada", s.cercato)
        assertNull(s.errore)
        assertEquals(listOf("yt:id1"), s.youtube.map { it.chiave() })
        assertEquals(listOf("Strada nuova"), s.soundcloud.map { it.titolo })
        // Cancellata e riscritta: la ricerca ricordata, senza altre richieste.
        ricerca.scrivi(""); ricerca.scrivi("strada")
        advanceUntilIdle()
        assertEquals(listOf("strada"), fonte.ricerche)
        assertEquals(listOf("yt:id1"), ricerca.stato.value.youtube.map { it.chiave() })
    }

    @Test fun senzaReteLaRicercaDiceCheNonERiuscitaENonSiRicorda() = runTest {
        val fonte = FonteFinta(youtube = listOf(yt(1)), senzaRete = true)
        val ricerca = RicercaPerPlaylist(fonte, this)
        ricerca.scrivi("strada")
        advanceUntilIdle()
        val s = ricerca.stato.value
        assertEquals("Ricerca non riuscita. Controlla la connessione e riprova.", s.errore)
        assertTrue(s.youtube.isEmpty() && s.soundcloud.isEmpty() && !s.inCorso)
        // Torna la rete: "Riprova" chiede di nuovo e l'errore sparisce.
        fonte.senzaRete = false
        ricerca.cercaSubito()
        advanceUntilIdle()
        assertEquals(listOf("strada", "strada"), fonte.ricerche)
        assertNull(ricerca.stato.value.errore)
        assertEquals(listOf("yt:id1"), ricerca.stato.value.youtube.map { it.chiave() })
    }

    @Test fun laMemoriaSopravviveAllaRicercaRifatta() = runTest {
        var adesso = 0L
        val fonte = FonteFinta(youtube = listOf(yt(1, "Strada", "Le Antenne")), soundcloud = listOf(sc(9, "Strada nuova", "Ruggine")))
        val memoria = MemoriaRicerchePlaylist { adesso }
        RicercaPerPlaylist(fonte, this, memoria = memoria).scrivi("strada")
        advanceUntilIdle()
        assertEquals(listOf("strada"), fonte.ricerche)
        // Ricerca chiusa ("Fine") e riaperta, o pannello ricreato: un'altra RicercaPerPlaylist, nessuna richiesta nuova.
        adesso += MemoriaRicerchePlaylist.DURATA_MS - 1
        val riaperta = RicercaPerPlaylist(fonte, this, memoria = memoria)
        riaperta.scrivi("Strada ")
        advanceUntilIdle()
        assertEquals(listOf("strada"), fonte.ricerche)
        assertEquals(1, fonte.richiesteSoundCloud)
        val s = riaperta.stato.value
        assertEquals("Strada ", s.cercato)
        assertEquals(listOf("yt:id1"), s.youtube.map { it.chiave() })
        assertEquals(listOf("Strada nuova"), s.soundcloud.map { it.titolo })
        // Dopo 10 minuti si chiede di nuovo.
        adesso += 1
        RicercaPerPlaylist(fonte, this, memoria = memoria).scrivi("strada")
        advanceUntilIdle()
        assertEquals(listOf("strada", "strada"), fonte.ricerche)
        assertEquals(2, fonte.richiesteSoundCloud)
    }

    @Test fun laMemoriaPredefinitaEDellaSorgenteETienePocheVoci() = runTest {
        val fonte = FonteFinta(youtube = listOf(yt(1)))
        assertSame(MemoriaRicerchePlaylist.di(fonte), MemoriaRicerchePlaylist.di(fonte))
        assertNotSame(MemoriaRicerchePlaylist.di(fonte), MemoriaRicerchePlaylist.di(FonteFinta()))
        RicercaPerPlaylist(fonte, this).scrivi("luce")
        advanceUntilIdle()
        RicercaPerPlaylist(fonte, this).scrivi("luce")
        advanceUntilIdle()
        assertEquals(listOf("luce"), fonte.ricerche)
        // Oltre le voci tenute, la più vecchia si dimentica.
        val memoria = MemoriaRicerchePlaylist { 0L }
        (0..MemoriaRicerchePlaylist.VOCI).forEach { memoria.ricorda("r$it", StatoRicercaPlaylist(cercato = "r$it")) }
        assertNull(memoria.leggi("r0"))
        assertEquals("r1", memoria.leggi("R1")?.cercato)
    }

    /** Il filtro di prima della preparazione dei testi: ogni campo normalizzato a ogni chiamata. */
    private fun comePrima(brani: List<Brano>, testo: String): List<Brano> {
        if (testo.isBlank()) return emptyList()
        val q = Rilevanza.normalizza(testo.trim())
        return brani.filter { b -> (listOf(b.titolo, b.album.orEmpty()) + b.artisti).any { Rilevanza.normalizza(it).contains(q) } }
    }

    @Test fun iPreferitiSiTrovanoSenzaAccentiNeMaiuscole() {
        val preferiti = listOf(yt(1, "Café", "Franco Battiato"), yt(2, "Fuoco", "Ennio Morricone"), yt(3, "Altro", "Battiato"))
        val cercabili = preparaPerCercare(preferiti)
        assertEquals(listOf("yt:id1"), braniCheCorrispondono(cercabili, "CAFE").map { it.chiave() })
        assertEquals(listOf("yt:id1", "yt:id3"), braniCheCorrispondono(cercabili, "battiato").map { it.chiave() })
        assertEquals(listOf("yt:id1"), braniCheCorrispondono(cercabili, "battiato", quanti = 1).map { it.chiave() })
        assertEquals(emptyList<Brano>(), braniCheCorrispondono(cercabili, "  "))
    }

    @Test fun iTestiPreparatiDannoGliStessiRisultatiDiPrima() {
        val preferiti = listOf(
            yt(1, "Café", "Franco Battiato"), yt(2, "Perché no?!", "Lucio Battisti"), yt(3, "CITTÀ VUOTA", "Mina"),
            yt(4, "Über alles", "Kraftwerk"), yt(5, "L'anno che verrà", "Lucio Dalla"), sc(6, "Strada (Live)", "Ruggine"),
            Brano(Fonte.YOUTUBE_MUSIC, "id7", "Senza album", listOf("Più Artisti", "Ospite"), null, 200, null),
            Brano(Fonte.YOUTUBE_MUSIC, "id8", "Due", listOf("Gruppo"), "Ça ira, 1789", 200, null),
        )
        val cercabili = preparaPerCercare(preferiti)
        val ricerche = listOf("cafe", "CAFÉ", "perche", "PERCHÉ NO", "citta", "Città vuota", "uber", "l anno", "l'anno",
            "verra", "live", "più", "piu artisti", "ca ira", "1789", "album", "lucio", " mina ", "!!", "x", "", "a")
        ricerche.forEach { q ->
            assertEquals("per \"$q\"", comePrima(preferiti, q).map { it.chiave() }, braniCheCorrispondono(cercabili, q).map { it.chiave() })
        }
    }

    @Test fun normalizzaResta() {
        assertEquals("citta", Rilevanza.normalizza("Città!"))
        assertEquals("perche no", Rilevanza.normalizza("  Perché   no?! "))
        assertEquals("l anno che verra", Rilevanza.normalizza("L'anno che verrà"))
        assertEquals("uber alles", Rilevanza.normalizza("ÜBER ALLES"))
        assertEquals("ca ira 1789", Rilevanza.normalizza("Ça ira, 1789"))
        assertEquals("ac dc", Rilevanza.normalizza("AC/DC"))
        assertEquals("", Rilevanza.normalizza("?!—"))
        assertEquals("", Rilevanza.normalizza(""))
    }

    // ------------------------------------------------------------------ Consigli

    @Test fun iConsigliNonHannoIBraniPresentiNeLeLoroAltreVersioni() = runTest {
        val presenti = listOf(yt(1, "Luce", "Le Antenne"), yt(2, "Mare", "Marea"))
        val fonte = FonteFinta(radio = listOf(
            yt(1, "Luce", "Le Antenne"),               // lo stesso brano
            yt(7, "Luce (Live)", "Le Antenne"),        // un'altra versione dello stesso artista
            yt(3, "Vetro", "Cromo"), yt(4, "Sale", "Marea"),
        ))
        val consigli = ConsigliPlaylist(backgroundScope) { 0L }
        val raccolta = consigli.raccolta(1, presenti, fonte)
        assertEquals(setOf("yt:id3", "yt:id4"), raccolta.map { it.chiave() }.toSet())
        // Aggiunto "Vetro" alla playlist, sparisce dai consigli senza nuove richieste.
        val semiPrima = fonte.semi.size
        assertEquals(listOf("yt:id4"), ConsigliPlaylist.escludiPresenti(raccolta, presenti + yt(3, "Vetro", "Cromo")).map { it.chiave() })
        assertEquals(semiPrima, fonte.semi.size)
    }

    @Test fun iConsigliSiChiedonoUnaVoltaPerPlaylistEPoiStannoInMemoria() = runTest {
        var adesso = 0L
        val fonte = FonteFinta(radio = listOf(yt(5), yt(6)))
        val consigli = ConsigliPlaylist(backgroundScope) { adesso }
        val brani = listOf(yt(1), yt(2), yt(3))
        consigli.raccolta(7, brani, fonte)
        // Due richieste, una per seme: gli ultimi due brani aggiunti.
        assertEquals(listOf("id3", "id2"), fonte.semi)
        // Riaprendo la pagina o aggiungendo un brano (i semi cambiano): la memoria, nessuna richiesta.
        assertEquals(setOf("yt:id5", "yt:id6"), consigli.ricordati(7)?.map { it.chiave() }?.toSet())
        consigli.raccolta(7, brani + yt(5), fonte)
        assertEquals(2, fonte.semi.size)
        // Dopo mezz'ora si chiede di nuovo.
        adesso += ConsigliPlaylist.DURATA_MS
        assertNull(consigli.ricordati(7))
        consigli.raccolta(7, brani, fonte)
        assertEquals(4, fonte.semi.size)
        // "Altri consigli": i due brani prima.
        consigli.raccolta(7, brani + yt(4), fonte, giro = 1)
        assertEquals(listOf("id2", "id1"), fonte.semi.takeLast(2))
    }

    @Test fun senzaReteIConsigliSonoVuotiSenzaErroriESiRiprovaPiuTardi() = runTest {
        var adesso = 0L
        val fonte = FonteFinta(radio = listOf(yt(5)), senzaRete = true)
        val consigli = ConsigliPlaylist(backgroundScope) { adesso }
        assertEquals(emptyList<Brano>(), consigli.raccolta(3, listOf(yt(1), yt(2)), fonte))
        assertEquals(2, fonte.semi.size)
        // Subito dopo, nessun altro tentativo: la rete non si martella a ogni apertura della pagina.
        assertEquals(emptyList<Brano>(), consigli.raccolta(3, listOf(yt(1), yt(2)), fonte))
        assertEquals(2, fonte.semi.size)
        adesso += ConsigliPlaylist.DURATA_FALLITA_MS
        fonte.senzaRete = false
        assertEquals(listOf("yt:id5"), consigli.raccolta(3, listOf(yt(1), yt(2)), fonte).map { it.chiave() })
    }

    @Test fun playlistVuotaOSoloSoundCloudNessunaRichiesta() = runTest {
        val fonte = FonteFinta(radio = listOf(yt(5)))
        val consigli = ConsigliPlaylist(backgroundScope) { 0L }
        assertEquals(emptyList<Brano>(), consigli.raccolta(1, emptyList(), fonte))
        assertEquals(emptyList<Brano>(), consigli.raccolta(2, listOf(sc(1, "Demo", "Ruggine")), fonte))
        assertEquals(emptyList<String>(), fonte.semi)
        runCurrent()
    }

    @Test fun semiDagliUltimiAggiuntiSoloDiYouTubeMusic() {
        val brani = listOf(yt(1), sc(2, "Demo", "Ruggine"), yt(3), yt(4), yt(4))
        assertEquals(listOf("id4", "id3"), ConsigliPlaylist.semi(brani).map { it.id })
        assertEquals(listOf("id1", "id4"), ConsigliPlaylist.semi(brani, giro = 1).map { it.id })
        assertEquals(listOf("id1"), ConsigliPlaylist.semi(listOf(yt(1))).map { it.id })
    }
}
