package it.fonoteca.pc.importa

import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.importa.EsitoImportazione
import it.fonoteca.importa.LavoroSpotify
import it.fonoteca.importa.MotoreImportaSpotify
import it.fonoteca.importa.StatoImportazione
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.importa.StatoImportazionePc.Fase
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.spotify.AlbumSpotify
import it.fonoteca.sorgenti.spotify.Embed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Il lavoro dell'importazione del PC (quello che WorkManager fa sul telefono), a tempo virtuale: uno alla volta con la
 * fila, attesa della rete, pause di WorkManager dopo "rallenta", Interrompi, ripresa dal file del lavoro dopo una
 * chiusura a metà; poi con il motore comune vero sopra un database in un file temporaneo (zip piccolo, ripresa senza
 * ricercare i già fatti, link dalla ricerca) e con i servizi del PC (ascolti di una copia non doppi). Nessuna
 * richiesta in rete: le ricerche sono finte e il vigile non deve vederne passare nessuna.
 */
class ImportazionePcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private val aperti = mutableListOf<AutoCloseable>()
    private val passatePrima = Rete.vigile.passate

    companion object {
        @BeforeClass @JvmStatic fun bloccaRete() = ReteBloccata.installa()
    }

    @After fun chiudi() {
        aperti.reversed().forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    /** Una chiamata al motore finto: cosa, quando (tempo virtuale) e con quale tentativo. */
    private data class Chiamata(val lavoro: LavoroSpotify, val ora: Long, val tentativo: Int)

    /** L'osservatore della rete finto: [torna] avvisa come il passaggio da "senza rete" a "con rete". */
    private class ReteProva : OsservatoreRete {
        private val azioni = mutableListOf<() -> Unit>()
        var attiva = true
        override fun allaRiconnessione(azione: () -> Unit): AutoCloseable { azioni += azione; return AutoCloseable { azioni -= azione } }
        fun torna() { attiva = true; azioni.toList().forEach { it() } }
        val osservatori get() = azioni.size
    }

    private fun TestScope.importazione(
        cartella: File, rete: ReteProva = ReteProva(), esecutore: EsecutoreImportazione,
    ): ImportazionePc {
        val d = StandardTestDispatcher(testScheduler)
        return ImportazionePc(cartella, esecutore, rete, { rete.attiva }, interfaccia = d, io = d,
            orologio = { testScheduler.currentTime }, controlloReteMs = 30_000, attesaChiusuraMs = 0).also { aperti += it }
    }

    private val link = LavoroSpotify.Link("playlist", "AAAAAAAAAA")
    private val altroLink = LavoroSpotify.Link("album", "BBBBBBBBBB")
    private fun fatto(nome: String? = null) = EsitoImportazione.Fatto(StatoImportazione("fatto", nome = nome, playlist = 1, certi = 2))

    // ------------------------------------------------------------ Il lavoro unico, con il motore finto

    @Test fun unaAllaVoltaUnaNuovaAspettaInFila() = runTest {
        val chiamate = mutableListOf<Chiamata>()
        val primo = CompletableDeferred<EsitoImportazione>()
        val imp = importazione(cartelle.newFolder("importa"), esecutore = { l, t, av, _ ->
            chiamate += Chiamata(l, testScheduler.currentTime, t)
            if (l == link) { av(StatoImportazione("abbino", 3, 10)); primo.await() } else fatto("seconda")
        })
        imp.daLink(link.tipo, link.id)
        runCurrent()
        assertEquals(Fase.IN_CORSO, imp.stato.value.fase)
        assertEquals("abbino", imp.stato.value.avanzamento?.fase)

        // Una nuova durante la prima: in fila, non parte; la stessa di nuovo non si aggiunge.
        imp.daLink(altroLink.tipo, altroLink.id)
        imp.daLink(altroLink.tipo, altroLink.id)
        runCurrent()
        assertEquals(1, chiamate.size)
        assertEquals(1, imp.stato.value.inCoda)
        assertTrue(TestiImportaPc.stato(imp.stato.value)!!.endsWith("Poi parte un'altra importazione già chiesta."))
        assertEquals(listOf(link, altroLink), FileLavoro(File(cartelle.root, "importa/lavoro.json")).leggi()?.lavori)

        primo.complete(fatto("prima"))
        advanceUntilIdle()
        assertEquals(listOf(link, altroLink), chiamate.map { it.lavoro })
        assertEquals(Fase.FATTA, imp.stato.value.fase)
        assertEquals(altroLink, imp.stato.value.lavoro)
        assertEquals("seconda", imp.stato.value.avanzamento?.nome)
        assertEquals(0, imp.stato.value.inCoda)
        assertFalse("a fila vuota il file sparisce", File(cartelle.root, "importa/lavoro.json").exists())
    }

    @Test fun dopoRallentaLeAtteseDiWorkManager() = runTest {
        assertEquals(30_000L, ImportazionePc.attesaPrima(1))
        assertEquals(60_000L, ImportazionePc.attesaPrima(2))
        assertEquals(120_000L, ImportazionePc.attesaPrima(3))
        assertEquals("al massimo 5 ore", 5 * 3_600_000L, ImportazionePc.attesaPrima(19))
        assertEquals(5 * 3_600_000L, ImportazionePc.attesaPrima(40))

        val chiamate = mutableListOf<Chiamata>()
        val imp = importazione(cartelle.newFolder("importa"), esecutore = { l, t, _, _ ->
            chiamate += Chiamata(l, testScheduler.currentTime, t)
            when (t) {
                0, 2 -> EsitoImportazione.Rallenta("YouTube Music")
                1 -> EsitoImportazione.Riprova
                else -> fatto()
            }
        })
        imp.daLink(link.tipo, link.id)
        runCurrent()
        // In pausa dopo il primo rallenta: chi l'ha chiesto e quando riparte.
        assertEquals(Fase.IN_PAUSA, imp.stato.value.fase)
        assertEquals("YouTube Music", imp.stato.value.motivo)
        assertEquals(30_000L, imp.stato.value.riprendeAlle)
        assertEquals("In pausa: YouTube Music ha chiesto di rallentare, riprendo da solo alle 12:34 (le ricerche fatte restano).",
            TestiImportaPc.stato(imp.stato.value) { "12:34" })
        assertTrue(imp.stato.value.inCorso)
        assertEquals(1, FileLavoro(File(cartelle.root, "importa/lavoro.json")).leggi()?.tentativo)

        advanceUntilIdle()
        // 30 s, poi 60 s, poi 120 s: i tentativi 1, 2 e 3 vanno al motore, che decide quando arrendersi.
        assertEquals(listOf(0L to 0, 30_000L to 1, 90_000L to 2, 210_000L to 3), chiamate.map { it.ora to it.tentativo })
        assertEquals(Fase.FATTA, imp.stato.value.fase)
    }

    @Test fun aspettaLaRete() = runTest {
        val rete = ReteProva().apply { attiva = false }
        val chiamate = mutableListOf<Chiamata>()
        val imp = importazione(cartelle.newFolder("importa"), rete, esecutore = { l, t, _, _ -> chiamate += Chiamata(l, testScheduler.currentTime, t); fatto() })
        imp.daLink(link.tipo, link.id)
        advanceTimeBy(10_000)
        assertEquals(Fase.ATTESA_RETE, imp.stato.value.fase)
        assertEquals("In attesa della rete…", TestiImportaPc.stato(imp.stato.value))
        assertTrue(chiamate.isEmpty())
        assertEquals(1, rete.osservatori)

        // L'osservatore avvisa: si parte subito, senza aspettare il controllo a intervalli.
        rete.torna()
        runCurrent()
        assertEquals(listOf(10_000L), chiamate.map { it.ora })
        assertEquals(0, rete.osservatori)

        // Rete tornata senza avviso (l'osservatore partiva in quel momento): la trova il controllo a intervalli.
        rete.attiva = false
        imp.daLink(altroLink.tipo, altroLink.id)
        advanceTimeBy(5_000)
        rete.attiva = true
        advanceUntilIdle()
        assertEquals(listOf(10_000L, 40_000L), chiamate.map { it.ora })
        assertEquals(Fase.FATTA, imp.stato.value.fase)
    }

    @Test fun interrompiFermaIlLavoroESvuotaLaFila() = runTest {
        val chiamate = mutableListOf<Chiamata>()
        var fermato: () -> Boolean = { false }
        val imp = importazione(cartelle.newFolder("importa"), esecutore = { l, t, av, f ->
            chiamate += Chiamata(l, testScheduler.currentTime, t)
            if (l != altroLink) { fermato = f; av(StatoImportazione("abbino", 5, 50)); awaitCancellation() } else fatto()
        })
        imp.ricontrolla()
        runCurrent()
        imp.daLink(altroLink.tipo, altroLink.id)
        runCurrent()
        assertTrue(imp.stato.value.ricontrollo)
        assertEquals(1, imp.stato.value.inCoda)
        imp.annulla()
        runCurrent()
        assertEquals(Fase.INTERROTTA, imp.stato.value.fase)
        assertEquals("Ricontrollo interrotto. I brani trovati fin qui restano.", TestiImportaPc.stato(imp.stato.value))
        assertFalse(imp.stato.value.inCorso)
        assertFalse(File(cartelle.root, "importa/lavoro.json").exists())
        advanceUntilIdle()
        assertEquals("il link in fila cade con Interrompi", 1, chiamate.size)

        // Dopo Interrompi un'importazione nuova parte; Interrompi durante la ricerca ferma anche il motore.
        imp.daLink(link.tipo, link.id)
        runCurrent()
        assertEquals(Fase.IN_CORSO, imp.stato.value.fase)
        assertFalse(fermato())
        imp.annulla()
        runCurrent()
        assertTrue(fermato())
        assertEquals(Fase.INTERROTTA, imp.stato.value.fase)
        assertEquals(link, imp.stato.value.lavoro)
        assertEquals("Importazione interrotta. Le ricerche già fatte restano: riscegliendo il file si riparte da lì.", TestiImportaPc.stato(imp.stato.value))
    }

    @Test fun nonRiuscitaFaCadereLaFila() = runTest {
        val chiamate = mutableListOf<LavoroSpotify>()
        val imp = importazione(cartelle.newFolder("importa"), esecutore = { l, _, _, _ ->
            chiamate += l
            if (l == link) EsitoImportazione.Fallito("YouTube Music non risponde, riprova domani") else fatto()
        })
        imp.daLink(link.tipo, link.id)
        imp.daLink(altroLink.tipo, altroLink.id)
        advanceUntilIdle()
        assertEquals(listOf<LavoroSpotify>(link), chiamate)
        assertEquals(Fase.NON_RIUSCITA, imp.stato.value.fase)
        assertEquals("Importazione non riuscita: YouTube Music non risponde, riprova domani.", TestiImportaPc.stato(imp.stato.value))
        assertFalse(File(cartelle.root, "importa/lavoro.json").exists())
    }

    @Test fun riprendeDopoLaChiusuraDalFileDelLavoro() = runTest {
        val cartella = cartelle.newFolder("importa")
        // Primo avvio: un ricontrollo sospeso (rallenta) e un link in fila, poi Brotify si chiude.
        val prima = importazione(cartella, esecutore = { l, _, _, _ -> if (l is LavoroSpotify.Ricontrollo) EsitoImportazione.Rallenta("SoundCloud") else awaitCancellation() })
        advanceTimeBy(1_000)
        prima.ricontrolla()
        runCurrent()
        prima.daLink(link.tipo, link.id)
        runCurrent()
        val ricontrollo = prima.stato.value.lavoro as LavoroSpotify.Ricontrollo
        assertEquals(1_000L, ricontrollo.dal)
        prima.close()
        runCurrent()
        val salvato = FileLavoro(File(cartella, "lavoro.json")).leggi()!!
        assertEquals(LavoroSalvato(listOf(ricontrollo, link), 1, 31_000L, "SoundCloud"), salvato)

        // Secondo avvio: aspetta la fine della pausa, poi lo stesso ricontrollo (stessa ora di partenza) e il link.
        val chiamate = mutableListOf<Chiamata>()
        val dopo = importazione(cartella, esecutore = { l, t, _, _ -> chiamate += Chiamata(l, testScheduler.currentTime, t); fatto() })
        dopo.riprendi()
        runCurrent()
        assertEquals(Fase.IN_PAUSA, dopo.stato.value.fase)
        assertEquals("In pausa: troppe ricerche di fila, riprendo da solo alle 08:00 (i brani trovati restano). Poi parte un'altra importazione già chiesta.",
            TestiImportaPc.stato(dopo.stato.value) { "08:00" })
        assertEquals(1, dopo.stato.value.inCoda)
        advanceUntilIdle()
        assertEquals(listOf(Chiamata(ricontrollo, 31_000L, 1), Chiamata(link, 31_000L, 0)), chiamate)
        assertFalse(File(cartella, "lavoro.json").exists())
    }

    @Test fun unFileDelLavoroRottoSiScarta() = runTest {
        val cartella = cartelle.newFolder("importa")
        File(cartella, "lavoro.json").writeText("{rotto")
        var chiamate = 0
        val imp = importazione(cartella, esecutore = { _, _, _, _ -> chiamate++; fatto() })
        imp.riprendi()
        advanceUntilIdle()
        assertEquals(0, chiamate)
        assertEquals(Fase.NESSUNA, imp.stato.value.fase)
        assertNull(TestiImportaPc.stato(imp.stato.value))
    }

    // ------------------------------------------------------------ Con il motore comune vero

    private fun database(nome: String): FonotecaDb = apriDatabasePc(cartelle.root.resolve(nome)).also { aperti += AutoCloseable(it::close) }

    private fun preferenze(nome: String) = Preferenze(archivioPreferenzePc(cartelle.root.resolve("$nome.preferences_pb")))

    private fun TestScope.conMotore(cartella: File, db: FonotecaDb, pref: Preferenze, ricerche: RicercheProva): ImportazionePc {
        val d = StandardTestDispatcher(testScheduler)
        val motore = MotoreImportaSpotify(db, pref, {}, File(cartella, "spotify.zip"), ricerche, saltaAscoltiPresenti = true,
            orologio = { testScheduler.currentTime }, io = d)
        return importazione(cartella, esecutore = { l, t, av, f -> motore.esegui(l, t, av, f) })
    }

    @Test fun unoZipPiccoloDalFileScelto() = runTest {
        val brani = (0 until 3).map(::branoSpotify)
        val album = AlbumSpotify("Album di prova", "Artista 1", "spotify:album:prova")
        val scelto = zipSpotify(cartelle.root.resolve("Download/my_spotify_data.zip"), brani, mapOf("Corsa" to brani.take(2)), listOf(album),
            ascolti = listOf(brani[0] to 1_700_000_000_000L))
        val ricerche = RicercheProva(brani, listOf(Album("MPREb_prova", "Album di prova", "Artista 1", "2020", null, "Album", null)))
        val db = database("fonoteca.db")
        val cartella = cartelle.newFolder("importa")
        val imp = conMotore(cartella, db, preferenze("impostazioni"), ricerche)

        imp.daZip(scelto)
        imp.stato.first { it.fase == Fase.FATTA }
        val e = imp.stato.value.avanzamento!!
        assertEquals(listOf(3, 1, 1, 1, 3), listOf(e.preferiti, e.playlist, e.album, e.ascolti, e.certi))
        assertEquals("Fatto. 3 preferiti, 1 playlist, 1 album, 1 ascolti nella cronologia. Trovati con certezza 3, da controllare 0, non trovati 0.",
            TestiImportaPc.stato(imp.stato.value))
        assertEquals("3 brani e un album: 4 ricerche", 4, ricerche.cercati.size)
        assertEquals("lo zip copiato nella cartella dell'importazione", scelto.readBytes().toList(), File(cartella, "spotify.zip").readBytes().toList())
        assertTrue(cartella.listFiles()!!.none { it.name.endsWith(".parziale") })
        assertFalse(File(cartella, "lavoro.json").exists())
        assertEquals(3, db.preferiti().brani().first().size)
    }

    @Test fun chiusoAMetaRiprendeSenzaRicercareIGiaFatti() = runTest {
        val brani = (0 until 60).map(::branoSpotify)
        val scelto = zipSpotify(cartelle.root.resolve("spotify.zip"), brani)
        val db = database("fonoteca.db")
        val pref = preferenze("impostazioni")
        val cartella = cartelle.newFolder("importa")
        // La 51a ricerca non risponde: il primo blocco da 50 è salvato, il secondo è a metà quando Brotify si chiude.
        val prima = conMotore(cartella, db, pref, RicercheProva(brani, ferma = { it > 50 }))
        prima.daZip(scelto)
        prima.stato.first { it.avanzamento?.fase == "abbino" && it.avanzamento?.fatti == 50 }
        prima.close()
        runCurrent()
        assertEquals(50, db.abbinamenti().quanti())
        assertTrue(File(cartella, "lavoro.json").exists())

        val ricerche = RicercheProva(brani)
        val dopo = conMotore(cartella, db, pref, ricerche)
        dopo.riprendi()
        dopo.stato.first { it.fase == Fase.FATTA }
        assertEquals("solo i 10 che mancavano", 10, ricerche.cercati.size)
        assertEquals(60, dopo.stato.value.avanzamento?.preferiti)
        assertEquals(60, db.preferiti().brani().first().size)
    }

    @Test fun unLinkDallaRicercaDiventaUnaPlaylistSeguita() = runTest {
        val brani = (0 until 4).map(::branoSpotify)
        val ricerche = RicercheProva(brani, link = Embed.Contenuto("playlist", "Corsa del mattino", "Spotify", "https://i.scdn.co/prova", brani))
        val db = database("fonoteca.db")
        val imp = conMotore(cartelle.newFolder("importa"), db, preferenze("impostazioni"), ricerche)
        imp.daLink("playlist", "37i9dQZF1DX0XUsuxWHRQd")
        imp.stato.first { it.fase == Fase.FATTA }
        assertEquals("Playlist \"Corsa del mattino\" importata: 4 brani trovati", TestiImportaPc.stato(imp.stato.value))
        val id = db.playlist().perIdEsterno("spotify:playlist:37i9dQZF1DX0XUsuxWHRQd")
        assertTrue(id != null)
        assertEquals(4, db.playlistViste().presenti(id!!).size)
    }

    // ------------------------------------------------------------ Con i servizi del PC

    /**
     * Dopo il ripristino della copia del telefono gli abbinamenti e gli ascolti ci sono già, ma non l'ora fino a cui la
     * cronologia di Spotify è entrata: reimportando lo stesso zip, nessuna ricerca e nessun ascolto doppio.
     */
    @Test fun dopoUnaCopiaDelTelefonoLoStessoZipNonRaddoppiaGliAscolti() = runBlocking {
        val brani = (0 until 2).map(::branoSpotify)
        val fine = 1_700_000_040_000L // al minuto, come nel file di Spotify
        val scelto = zipSpotify(cartelle.root.resolve("spotify.zip"), brani, ascolti = listOf(brani[0] to fine, brani[1] to fine - 600_000))
        val ricerche = RicercheProva(brani)
        val servizi = ServiziPc(cartelle.newFolder("dati"), rete = OsservatoreRete { AutoCloseable {} }, ricercheImportazione = ricerche).also { aperti += it }
        assertSame(servizi.importazione, servizi.importatoreSpotify)
        // Come dopo il ripristino della copia: brani, abbinamenti e ascolti del telefono, ascoltiSpotifyFinoA a 0.
        val yt = brani.mapIndexed { n, s -> trovatoPer(s, n) }
        servizi.db.brani().inserisciSeMancano(yt.map { it.entita() })
        servizi.db.abbinamenti().salvaTutti(brani.mapIndexed { n, s -> AbbinamentoSpotify(s.chiave, s.titolo, s.artisti.first(), yt[n].chiave(), "CERTO", 1.0, 1L) })
        servizi.db.ascolti().registraTutti(listOf(Ascolto(chiaveBrano = yt[0].chiave(), inizio = fine - 150_000, secondi = 150, saltato = false),
            Ascolto(chiaveBrano = yt[1].chiave(), inizio = fine - 600_000 - 150_000, secondi = 150, saltato = false)))

        servizi.importazione.daZip(scelto)
        withTimeout(30_000) { servizi.importazione.stato.first { it.fase == Fase.FATTA } }
        assertEquals(0, ricerche.cercati.size)
        assertEquals(0, servizi.importazione.stato.value.avanzamento?.ascolti)
        assertEquals(2, servizi.db.ascolti().quanti())
        assertEquals(2, servizi.db.preferiti().brani().first().size)
    }

    // ------------------------------------------------------------ Testi del PC

    @Test fun iTestiDellaPaginaSonoQuelliDelPc() {
        val stati = listOf(
            StatoImportazionePc(Fase.ATTESA_RETE, link),
            StatoImportazionePc(Fase.IN_PAUSA, link, riprendeAlle = 0),
            StatoImportazionePc(Fase.IN_CORSO, link, StatoImportazione("abbino", 10, 20), inCoda = 2),
            StatoImportazionePc(Fase.IN_CORSO, link, StatoImportazione("pausa", 10, 20, nome = "YouTube Music")),
            StatoImportazionePc(Fase.FATTA, LavoroSpotify.Ricontrollo(0), StatoImportazione("ricontrollato", totale = 5, certi = 2, suYtm = 1, suSc = 1)),
            StatoImportazionePc(Fase.NON_RIUSCITA, LavoroSpotify.Ricontrollo(0), motivo = "errore"),
        )
        val frasi = stati.map { TestiImportaPc.stato(it)!! } + TestiImportaPc.PASSI + listOf(TestiImportaPc.CON_CALMA, TestiImportaPc.DA_CONTROLLARE,
            TestiImportaPc.SU_SOUNDCLOUD, TestiImportaPc.NON_TROVATI, TestiImportaPc.RIGA_IMPOSTAZIONI, TestiImportaPc.ricontrolla(3))
        for (f in frasi) for (parola in listOf("tocca", "telefono", "notifica", "l'app")) assertFalse("\"$parola\" in: $f", f.contains(parola, ignoreCase = true))
        // Solo l'avvertenza parla del telefono: non importare insieme dai due.
        assertTrue(TestiImportaPc.UNA_ALLA_VOLTA.contains("telefono") && TestiImportaPc.UNA_ALLA_VOLTA.contains("PC"))
        assertEquals("Cerco i brani su YouTube Music: 10 di 20. Poi partono altre 2 importazioni già chieste.", frasi[2])
        assertEquals("Trovati 2 su 5: 1 su YouTube Music, 1 su SoundCloud.", frasi[4])
        assertEquals("Ricontrollo non riuscito: errore.", frasi[5])
        assertEquals(0.5f, TestiImportaPc.frazione(stati[2]))
        assertNull(TestiImportaPc.frazione(stati[0]))

        // Il suggerimento dell'area di notifica.
        assertEquals("Spotify: 10 di 20", TestiImportaPc.suggerimento(stati[2]))
        assertEquals("Spotify: importazione in pausa", TestiImportaPc.suggerimento(stati[0]))
        assertNull(TestiImportaPc.suggerimento(stati[4]))
    }
}
