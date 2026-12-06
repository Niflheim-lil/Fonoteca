package it.fonoteca.importa

import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Priorita
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.SorgenteException
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.YouTubeMusic
import it.fonoteca.sorgenti.YouTubeInPausa
import it.fonoteca.sorgenti.spotify.Abbinatore
import it.fonoteca.sorgenti.spotify.Embed
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * Il ritmo dell'importazione, a tempo virtuale: gli stessi numeri del telefono (una ricerca ogni 800 ms, 3 insieme,
 * un minuto di pausa per tutti al primo rifiuto, sospensione al quarto rifiuto di fila, SoundCloud ogni 2 s e solo per
 * i brani che YouTube Music non ha, errori di rete con attese di 2, 4, 8 e 16 s), ricerche sempre in sottofondo e
 * senza account. Le ricerche sono finte (un link di Spotify finto con i brani da cercare): nessuna richiesta in rete.
 */
class RitmoImportazioneTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<FonotecaDb>()
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private lateinit var db: FonotecaDb
    private val stati = mutableListOf<StatoImportazione>()

    /** Un link finto con i brani [indici]; YouTube Music trova "titolo artista" solo per [trovati]. */
    private fun TestScope.prepara(indici: List<Int>, trovati: Set<Int> = indici.toSet()): Pair<MotoreImportaSpotify, RicercheFinte> {
        db = apriDatabasePc(cartella.root.resolve("fonoteca.db")).also { aperti += it }
        val pref = Preferenze(archivioPreferenzePc(cartella.root.resolve("impostazioni.preferences_pb")))
        val ricerche = RicercheFinte { testScheduler.currentTime }
        ricerche.ytmTrova(indici.filter { it in trovati }.associateWith(::spotifyDiProva))
        ricerche.link = { tipo, id -> Embed.Contenuto(tipo, "Prova $id", null, null, indici.map(::spotifyDiProva)) }
        val motore = MotoreImportaSpotify(db, pref, {}, File(cartella.root, "importa/spotify.zip"), ricerche,
            orologio = { testScheduler.currentTime }, io = StandardTestDispatcher(testScheduler))
        return motore to ricerche
    }

    private suspend fun MotoreImportaSpotify.link(tentativo: Int = 0) =
        esegui(LavoroSpotify.Link("playlist", "abcdefghij12"), tentativo, avanzamento = { stati += it })

    private fun RicercheFinte.ore(sito: String = "YouTube Music") = di(sito).map { it.ora }
    private fun List<Long>.distanze() = zipWithNext { a, b -> b - a }

    // ------------------------------------------------------------ RitmoRicerche da solo

    @Test fun ritmoUnaOgniIntervallo() = runTest {
        val ritmo = RitmoRicerche(orologio = { testScheduler.currentTime })
        val ore = (0 until 5).map { async { ritmo.attendi(); testScheduler.currentTime } }.awaitAll()
        assertEquals(listOf(0L, 800, 1600, 2400, 3200), ore)
        val sc = RitmoRicerche(intervalloMs = 2000, orologio = { testScheduler.currentTime })
        val oreSc = (0 until 4).map { async { sc.attendi(); testScheduler.currentTime } }.awaitAll()
        assertEquals(listOf(3200L, 5200, 7200, 9200), oreSc)
    }

    @Test fun ritmoRifiutoUnMinutoPerTutti() = runTest {
        val ritmo = RitmoRicerche(orologio = { testScheduler.currentTime })
        ritmo.attendi()
        ritmo.rifiutato()
        assertEquals(1, ritmo.rifiutiDiFila)
        val ore = (0 until 3).map { async { ritmo.attendi(); testScheduler.currentTime } }.awaitAll()
        assertEquals(listOf(60_000L, 60_800, 61_600), ore)
        ritmo.riuscito()
        assertEquals(0, ritmo.rifiutiDiFila)
    }

    @Test fun quandoEUnRifiuto() {
        assertTrue(RitmoRicerche.eRifiuto(YouTubeInPausa(0)))
        assertTrue(RitmoRicerche.eRifiuto(SorgenteException("YouTube Music ha risposto 403")))
        assertTrue(RitmoRicerche.eRifiuto(IOException("x", SorgenteException("YouTube Music ha risposto 429"))))
        assertFalse(RitmoRicerche.eRifiuto(IOException("timeout")))
    }

    // ------------------------------------------------------------ Nel motore

    @Test fun unaRicercaOgni800ms() = runTest {
        val (motore, ricerche) = prepara((0 until 10).toList())
        val esito = motore.link()
        assertEquals(EsitoImportazione.Fatto(StatoImportazione("fatto", nome = "Prova abcdefghij12", playlist = 1, certi = 10)), esito)
        assertEquals((0 until 10).map { it * 800L }, ricerche.ore())
        assertTrue(ricerche.chiamate.all { it.priorita == Priorita.BASSA })
    }

    @Test fun treRicercheInsieme() = runTest {
        val (motore, ricerche) = prepara((0 until 9).toList())
        val trova = ricerche.brani
        ricerche.brani = { delay(5000); trova(it) } // ogni ricerca dura 5 s
        motore.link()
        assertEquals(3, ricerche.massimoInsieme)
        assertEquals(9, ricerche.di("YouTube Music").size)
        assertTrue("almeno 800 ms fra due ricerche", ricerche.ore().distanze().all { it >= 800 })
        // Le prime tre partono a ritmo, la quarta aspetta che una finisca.
        assertEquals(listOf(0L, 800, 1600, 5000), ricerche.ore().take(4))
    }

    @Test fun unMinutoDiPausaPerTuttiAlPrimoRifiuto() = runTest {
        val (motore, ricerche) = prepara((0 until 3).toList())
        val trova = ricerche.brani
        var rifiutato = false
        ricerche.brani = { if (!rifiutato) { rifiutato = true; throw SorgenteException("YouTube Music ha risposto 429") } else trova(it) }
        val esito = motore.link()
        assertTrue("$esito", esito is EsitoImportazione.Fatto)
        assertEquals(listOf(0L, 60_000, 60_800, 61_600), ricerche.ore())
        assertEquals(StatoImportazione("pausa", nome = "YouTube Music", fatti = 0, totale = 3), stati.single { it.fase == "pausa" })
    }

    @Test fun alQuartoRifiutoDiFilaRallenta() = runTest {
        val (motore, ricerche) = prepara(listOf(0))
        ricerche.brani = { throw SorgenteException("YouTube Music ha risposto 403") }
        assertEquals(EsitoImportazione.Rallenta("YouTube Music"), motore.link())
        assertEquals(listOf(0L, 60_000, 120_000, 180_000), ricerche.ore())
        assertEquals("niente salvato", 0, db.abbinamenti().quanti())
        // Dopo 20 sospensioni (runAttemptCount 20 sul telefono) ci si arrende con il testo del telefono.
        assertEquals(EsitoImportazione.Fallito("YouTube Music non risponde, riprova domani"), motore.link(tentativo = 20))
    }

    @Test fun soundCloudOgniDueSecondiSoloPerINonTrovati() = runTest {
        val indici = (0 until 12).toList()
        val (motore, ricerche) = prepara(indici, trovati = indici.filter { it % 2 == 0 }.toSet())
        val perSoundCloud = indici.associateBy { Abbinatore.ricercaSoundCloud(spotifyDiProva(it)) }
        ricerche.soundCloud = { t -> listOf(trovatoPer(spotifyDiProva(perSoundCloud.getValue(t)), perSoundCloud.getValue(t), Fonte.SOUNDCLOUD)) }
        val esito = motore.link()
        assertEquals(EsitoImportazione.Fatto(StatoImportazione("fatto", nome = "Prova abcdefghij12", playlist = 1, certi = 12)), esito)
        assertEquals("solo i dispari, che YouTube Music non ha", indici.filter { it % 2 == 1 }.toSet(),
            ricerche.di("SoundCloud").map { perSoundCloud.getValue(it.testo) }.toSet())
        assertEquals(6, ricerche.di("SoundCloud").size)
        assertTrue("SoundCloud: ${ricerche.ore("SoundCloud")}", ricerche.ore("SoundCloud").distanze().all { it >= 2000 })
        assertTrue("YouTube Music non rallenta per SoundCloud", ricerche.ore().distanze().all { it >= 800 })
        assertTrue(ricerche.chiamate.all { it.priorita == Priorita.BASSA })
    }

    @Test fun erroriDiReteAttese2_4_8_16() = runTest {
        val (motore, ricerche) = prepara(listOf(0))
        ricerche.brani = { throw IOException("timeout") }
        // Cinque tentativi, poi la ricerca resta da rifare: si riprova più tardi.
        assertEquals(EsitoImportazione.Riprova, motore.link())
        assertEquals(listOf(0L, 2000, 6000, 14_000, 30_000), ricerche.ore())
        assertEquals(listOf(2000L, 4000, 8000, 16_000), ricerche.ore().distanze())
        assertEquals(0, db.abbinamenti().quanti())
    }

    @Test fun soundCloudDueTentativiSoli() = runTest {
        val (motore, ricerche) = prepara(listOf(0), trovati = emptySet())
        ricerche.soundCloud = { throw IOException("timeout") }
        val esito = motore.link()
        // SoundCloud che non risponde non ferma l'importazione: il brano resta fra i non trovati.
        assertEquals(EsitoImportazione.Fatto(StatoImportazione("fatto", nome = "Prova abcdefghij12", playlist = 1, certi = 0, nessuno = 1)), esito)
        assertEquals(2000L, ricerche.ore("SoundCloud").distanze().single())
        assertEquals("NESSUNO", db.abbinamenti().di(listOf(spotifyDiProva(0).chiave)).single().esito)
    }

    /** Le ricerche vere sono quelle di YouTubeMusic(conAccount = false): mai a nome dell'account. Si guarda il campo, senza rete. */
    @Test fun ricercheVereSenzaAccount() {
        val ytm = RicercheInRete::class.java.getDeclaredField("ytm").apply { isAccessible = true }.get(RicercheInRete) as YouTubeMusic
        val conAccount = YouTubeMusic::class.java.getDeclaredField("conAccount").apply { isAccessible = true }.getBoolean(ytm)
        assertFalse(conAccount)
        assertEquals("fuori dal motore la precedenza resta alta", Priorita.ALTA, Vigile.prioritaCorrente())
    }
}
