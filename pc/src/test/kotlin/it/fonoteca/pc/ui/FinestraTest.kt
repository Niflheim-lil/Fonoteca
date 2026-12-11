package it.fonoteca.pc.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateOf
import it.fonoteca.pc.CopiaPc
import it.fonoteca.pc.MotoreGrafico
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.ArchivioSoundCloudPc
import it.fonoteca.pc.TestiCopiaPc
import it.fonoteca.pc.importa.TestiImportaPc
import it.fonoteca.pc.multimedia.EsitoTasti
import it.fonoteca.pc.multimedia.TastiMultimediali
import it.fonoteca.pc.multimedia.TastoMedia
import it.fonoteca.pc.scatti.PLAYLIST_DI_PROVA
import it.fonoteca.pc.scatti.RICERCA_FINTA
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.SuonoDiScena
import it.fonoteca.pc.scatti.SchermataScatto
import it.fonoteca.pc.scatti.cercaViewModel
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.pc.scatti.statoDi
import it.fonoteca.pc.scatti.suSwing
import it.fonoteca.player.audio.TimerSpegnimento
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.schermate.StatoCerca
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.LocalScalaSfondi
import it.fonoteca.ui.tema.ScalaSfondi
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * La finestra senza schermo: la stessa radice e lo stesso guscio di Main, con i servizi sui dati di prova e la rete
 * bloccata. Esc arriva come nella finestra: prima a chi sta sopra (menu, finestre), poi al gesto indietro.
 */
class FinestraTest {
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
    }

    @Before fun prepara() {
        servizi = serviziDiProva(cartelle.newFolder("dati"))
        runBlocking { servizi.preparaTema(IdTema.FREQUENZA) }
    }

    @After fun chiudi() = servizi.close()

    private fun scena(guscio: StatoGuscioPc, larghezza: Int = 1000, altezza: Int = 750) =
        ScenaSenzaSchermo(larghezza, altezza, 1f) { RadicePc(servizi, avvisi) { GuscioPc(guscio, avvisi) } }

    @Test fun cercaConservaTestoERisultatiCambiandoScheda() {
        val guscio = StatoGuscioPc(Scheda.CERCA)
        val nav = guscio.nav
        scena(guscio).use { s ->
            val vm = cercaViewModel(s.proprietari)
            statoDi(vm).value = RICERCA_FINTA
            s.assesta()
            assertTrue(s.testi().containsAll(listOf("segnali lontani", "I Segnali Lontani")))

            // Fase 7: ricerca nella barra in alto. Cambiando scheda (la Libreria) il testo resta nel campo, i risultati
            // escono di vista.
            s.clicSu("Libreria")
            s.assesta()
            assertEquals(Scheda.LIBRERIA, nav.scheda)
            assertFalse("I Segnali Lontani" in s.testi())
            assertEquals(1, s.testi().count { it == "segnali lontani" })

            // Un clic nel campo della barra riporta alla scheda Cerca, con i risultati di prima.
            s.clicSu("segnali lontani")
            s.assesta()
            assertEquals(Scheda.CERCA, nav.scheda)
            assertTrue(s.testi().containsAll(listOf("segnali lontani", "I Segnali Lontani", "Onde corte")))
            // Il ViewModel è quello della finestra, non della scheda: lo stesso di prima.
            assertSame(vm, cercaViewModel(s.proprietari))

            // La Home invece svuota il campo, come su Spotify (Claudio, 11/12).
            s.clicSu("Home")
            s.assesta()
            assertEquals(Scheda.HOME, nav.scheda)
            assertEquals("", vm.stato.value.testo)
            assertFalse("segnali lontani" in s.testi())
        }
    }

    @Test fun invioNellaRicercaCercaSubito() {
        scena(StatoGuscioPc(Scheda.CERCA)).use { s ->
            statoDi(cercaViewModel(s.proprietari)).value = StatoCerca(testo = "prova invio")
            s.assesta()
            s.clicSu("prova invio")
            s.premi(Key.Enter)
            // La ricerca parte subito; la rete bloccata la fa fallire qui, senza uscire dal PC.
            val tetto = System.currentTimeMillis() + 10_000
            while (ReteBloccata.tentativi.isEmpty() && System.currentTimeMillis() < tetto) Thread.sleep(50)
            s.assesta()
            assertTrue(ReteBloccata.tentativi.all { it.host == "music.youtube.com" })
            assertTrue(ReteBloccata.tentativi.isNotEmpty())
            assertTrue("Ricerca non riuscita. Controlla la connessione e riprova." in s.testi())
            ReteBloccata.tentativi.clear()
        }
    }

    @Test fun escChiudeIlMenuPoiLaFinestraPoiLaPagina() {
        val contenuto = SchermataScatto.ALBUM.contenuto(avvisi)
        // Alta 850: con l'intestazione grande dell'album (copertina da 208 dp) a 750 "Ultima trasmissione" scendeva sotto.
        ScenaSenzaSchermo(1000, 850, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }.use { s ->
            s.assesta()
            assertTrue("Ultima trasmissione" in s.testi())

            // Il menu ⋯ di OspiteAzioniBrano si apre sopra la pagina.
            s.clicSu("Altre azioni su Statico")
            s.assesta()
            assertTrue("Radio da questo brano" in s.testi())

            // Esc chiude il menu e lascia la pagina dell'album.
            s.premi(Key.Escape)
            s.assesta()
            assertFalse("Radio da questo brano" in s.testi())
            assertTrue("Ultima trasmissione" in s.testi())

            // La finestra "Aggiungi a playlist" (un Dialog, non un menu): Esc chiude lei sola, la pagina resta.
            s.clicSu("Altre azioni su Statico")
            s.assesta()
            s.clicSu("Aggiungi a playlist")
            s.assesta()
            assertTrue("Nuova playlist" in s.testi())
            s.premi(Key.Escape)
            s.assesta()
            assertFalse("Nuova playlist" in s.testi())
            assertTrue("Ultima trasmissione" in s.testi())

            // Esc di nuovo: la pagina si chiude e resta la scheda.
            s.premi(Key.Escape)
            s.assesta()
            assertFalse("Ultima trasmissione" in s.testi())
            assertTrue("Ascoltati di recente" in s.testi())
        }
    }

    @Test fun escSenzaPagineNonCambiaScheda() {
        val guscio = StatoGuscioPc(Scheda.CERCA)
        val nav = guscio.nav
        scena(guscio).use { s ->
            statoDi(cercaViewModel(s.proprietari)).value = StatoCerca(testo = "onde corte")
            s.assesta()
            // Esc dal campo della ricerca: la ricerca resta sotto gli occhi.
            s.clicSu("onde corte")
            s.premi(Key.Escape)
            s.assesta()
            assertEquals(Scheda.CERCA, nav.scheda)
            assertTrue("onde corte" in s.testi())
        }
    }

    @Test fun pagineDiArtistaEPlaylistSenzaRete() {
        val artista = SchermataScatto.ARTISTA.contenuto(avvisi)
        ScenaSenzaSchermo(1000, 3000, 1f) { RadicePc(servizi, avvisi, contenuto = artista) }.use { s ->
            s.assesta()
            assertTrue(s.testi().containsAll(listOf("I Segnali Lontani", "Brani più ascoltati", "Singoli ed EP", "Ai fan potrebbe anche piacere", "Biografia")))
        }
        val playlist = SchermataScatto.PLAYLIST.contenuto(avvisi)
        ScenaSenzaSchermo(1000, 750, 1f) { RadicePc(servizi, avvisi, contenuto = playlist) }.use { s ->
            s.assesta()
            assertTrue("Prova riordinata" in s.testi())
        }
    }

    /** Ricompone finché [vero] non vale per i testi in vista (il salvataggio scrive il database in sottofondo). */
    private fun ScenaSenzaSchermo.aspetta(cosa: String, vero: (List<String>) -> Boolean) {
        val tetto = System.currentTimeMillis() + 5_000
        while (true) {
            assesta()
            val t = testi()
            if (vero(t)) return
            assertTrue("$cosa: ${t}", System.currentTimeMillis() < tetto)
            Thread.sleep(50)
        }
    }

    @Test fun laPlaylistDiAltriSiSalvaNellaLibreriaESiToglie() {
        val contenuto = SchermataScatto.PLAYLIST_ESTERNA.contenuto(avvisi)
        val nome = "Segnali per la notte"
        ScenaSenzaSchermo(1280, 800, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }.use { s ->
            s.assesta()
            assertTrue(s.testi().toString(), "Salva" in s.testi() && "Salvata" !in s.testi())
            assertEquals("solo il titolo della pagina", 1, s.testi().count { it == nome })
            s.clicSu("Salva")
            // Salvata: il tasto cambia, l'avviso lo dice e la playlist compare nella barra laterale (e fra le proposte
            // della Coda vuota, che pescano dalle playlist).
            s.aspetta("salvata") { "Salvata" in it && it.count { t -> t == nome } > 1 }
            assertTrue("Salvata nella Libreria" in s.testi())
            val salvata = runBlocking { servizi.db.copia().playlist() }.single { it.idEsterno == "VLfinto1" }
            assertTrue(salvata.seguita)
            assertEquals("Brotify", salvata.autore)
            assertEquals(8, runBlocking { servizi.db.playlist().voci(salvata.id) }.size)

            // Togli chiede conferma; Annulla la lascia dov'è.
            s.clicSu("Salvata")
            s.assesta()
            assertTrue("Togliere «$nome» dalla Libreria?" in s.testi())
            s.clicSu("Annulla")
            s.assesta()
            assertTrue("Salvata" in s.testi())
            s.clicSu("Salvata")
            s.assesta()
            s.clicSu("Togli")
            s.aspetta("tolta") { "Salva" in it && it.count { t -> t == nome } == 1 }
            assertTrue(runBlocking { servizi.db.copia().playlist() }.none { it.idEsterno == "VLfinto1" })
        }
    }

    @Test fun laPlaylistGiaSeguitaRisultaSalvata() {
        val contenuto = SchermataScatto.PLAYLIST_ESTERNA_SALVATA.contenuto(avvisi)
        ScenaSenzaSchermo(1280, 800, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }.use { s ->
            s.aspetta("già salvata") { "Salvata" in it }
            assertTrue("Salva" !in s.testi())
            assertEquals(1, runBlocking { servizi.db.copia().playlist() }.count { it.idEsterno == "VLprova-seguita" })
        }
    }

    @Test fun ilMenuAvvisaDentroLaFinestra() {
        val contenuto = SchermataScatto.ALBUM.contenuto(avvisi)
        // Alta 850: con la barra in alto (fase 7) a 750 la riga di "Statico" scendeva sotto il bordo.
        ScenaSenzaSchermo(1000, 850, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }.use { s ->
            s.assesta()
            s.clicSu("Altre azioni su Statico")
            s.assesta()
            s.clicSu("Aggiungi in coda")
            s.assesta()
            assertTrue("Aggiunto in coda" in s.testi())
            Thread.sleep(AvvisiFinestra.DURATA_MS + 500)
            s.assesta()
            assertFalse("Aggiunto in coda" in s.testi())
        }
    }

    @Test fun leImpostazioniHannoLaCopiaDiSicurezzaDelPc() {
        val copia = CopiaFinestra(CopiaPc(servizi), avvisi)
        val guscio = StatoGuscioPc(Scheda.HOME).apply { nav.apriImpostazioni() }
        val file = File(cartelle.newFolder("copie"), "brotify-copia.json")
        ScenaSenzaSchermo(1000, 3000, 1f) { RadicePc(servizi, avvisi, copia) { GuscioPc(guscio, avvisi) } }.use { s ->
            s.assesta()
            val testi = s.testi()
            // Nello stesso punto della sezione del telefono: la Libreria, prima dell'Account.
            val i = testi.indexOf("Copia di sicurezza")
            assertTrue("$testi", i > 0)
            assertEquals("Libreria", testi[i - 1])
            assertEquals(listOf(TestiCopiaPc.NOTA, "Salva una copia", "Ripristina"), testi.subList(i + 1, i + 4))
            assertTrue(testi.indexOf("Account") > i)
            // Dalla fase 3, sotto la copia, la riga che apre l'importazione da Spotify, come sul telefono.
            assertEquals(listOf("Importa da Spotify", TestiImportaPc.RIGA_IMPOSTAZIONI), testi.subList(i + 4, i + 6))

            // Lo stesso lavoro del tasto (senza la finestra di Windows): il messaggio sta nella sezione, senza avviso.
            val esito = runBlocking { copia.salva(file) }
            assertTrue(esito.riuscita)
            assertTrue(file.isFile)
            s.assesta()
            assertEquals(1, s.testi().count { it == esito.testo })
            assertNull(avvisi.attuale)
            assertFalse(copia.inCorso)
        }
        // Lasciando la pagina il messaggio sparisce, come sul telefono.
        assertNull(copia.messaggio)
    }

    /** W12b: dalla Libreria "Collega" porta alle Impostazioni, dove c'è il campo con Collega, come sul telefono. */
    @Test fun soundCloudDaCollegareDallaLibreriaAlleImpostazioni() {
        val guscio = StatoGuscioPc(Scheda.LIBRERIA)
        val nav = guscio.nav
        scena(guscio, altezza = 1000).use { s ->
            s.assesta()
            val testi = s.testi()
            assertTrue("SoundCloud" in testi)
            // Dalla X3 anche YouTube Music ha il suo Collega (la pagina di accesso): uno per riga.
            assertEquals(2, testi.count { it == "Collega" })
            s.clicSu("SoundCloud")
            s.assesta()
            assertEquals(Destinazione.Impostazioni, nav.pila.last())
            // W15: la pagina si apre già scorsa al pannello SoundCloud, in alto anche dopo che le scelte salvate hanno
            // allungato le sezioni sopra (i nodi fuori vista hanno il centro a 0: Tema passato sopra è a 0).
            val pannello = s.centroDi("SOUNDCLOUD").y
            val temaScorso = s.centroDi("Tema").y
            assertFalse("la richiesta si spegne dopo lo scorrimento", guscio.impostazioniSuSoundCloud)
            val impostazioni = s.testi()
            assertTrue(impostazioni.toString(), impostazioni.any { it.startsWith("Scrivi il nome del tuo profilo o incolla il suo link") })
            assertTrue("Collega" in impostazioni)
            assertFalse(impostazioni.any { it.startsWith("In arrivo") })
            // Tornando indietro e riaprendo le Impostazioni dall'ingranaggio si riparte dall'alto.
            nav.togliUltima()
            s.assesta()
            nav.apriImpostazioni()
            s.assesta()
            val aspetto = s.centroDi("Tema").y
            val pannelloDallAlto = s.centroDi("SOUNDCLOUD").y
            assertTrue("dall'alto: la prima riga è in vista ($aspetto)", aspetto > 0f && aspetto < 1000 / 3f)
            assertTrue("scorsa: pannello a $pannello invece di $pannelloDallAlto, Tema a $temaScorso invece di $aspetto",
                pannello > 0f && pannello < 1000 / 3f && (pannelloDallAlto == 0f || pannelloDallAlto > pannello) && temaScorso < aspetto)
        }
    }

    /**
     * Correzione della W15: uscendo dalle Impostazioni aperte da "Collega" prima che abbiano finito di scorrere (il loro
     * scorsa() viene annullato) la richiesta si spegne lo stesso, e l'ingranaggio le riapre dall'alto.
     */
    @Test fun laRichiestaDiSoundCloudSiSpegneAncheUscendoPrimaDelloScorrimento() {
        val guscio = StatoGuscioPc(Scheda.LIBRERIA)
        val nav = guscio.nav
        scena(guscio, altezza = 1000).use { s ->
            s.assesta()
            // Un solo fotogramma con le Impostazioni (lo scorrimento aspetta 300 ms di fotogrammi), poi Indietro.
            suSwing { guscio.collegaSoundCloud() }
            s.assesta(tettoMs = 0)
            assertEquals(Destinazione.Impostazioni, nav.pila.last())
            assertTrue("ancora da scorrere", guscio.impostazioniSuSoundCloud)
            suSwing { nav.togliUltima() }
            s.assesta()
            assertFalse("Indietro prima dello scorrimento", guscio.impostazioniSuSoundCloud)
            // Anche se le Impostazioni non arrivano nemmeno a disegnarsi.
            suSwing { guscio.collegaSoundCloud(); nav.togliUltima() }
            s.assesta()
            assertFalse("Indietro subito", guscio.impostazioniSuSoundCloud)
            suSwing { nav.apriImpostazioni() }
            s.assesta()
            val aspetto = s.centroDi("Tema").y
            assertTrue("dall'ingranaggio si parte dall'alto ($aspetto)", aspetto > 0f && aspetto < 1000 / 3f)
        }
    }

    /**
     * W12b: con soundcloud.json nella cartella dei dati il pannello dice nome e conteggi con Aggiorna e Scollega, la
     * scorciatoia della Libreria il nome; Scollega (senza rete) riporta il campo. Nessuna richiesta esce.
     */
    @Test fun soundCloudCollegatoSuUnaCartellaDiProva() {
        ArchivioSoundCloudPc(File(servizi.cartellaDati, "soundcloud.json")).apply {
            salvaProfilo("SoundCloud", "https://soundcloud.com/soundcloud", 193L)
            salvaConteggi(870, 18)
        }
        scena(StatoGuscioPc(Scheda.LIBRERIA)).use { s ->
            s.assesta()
            val testi = s.testi()
            assertEquals(testi.toString(), 2, testi.count { it == "SoundCloud" })
            // Resta solo il Collega di YouTube Music (X3).
            assertEquals(1, testi.count { it == "Collega" })
        }
        scena(StatoGuscioPc(Scheda.HOME).apply { nav.apriImpostazioni() }, altezza = 3000).use { s ->
            s.assesta()
            val testi = s.testi()
            assertTrue(testi.toString(), "Collegato a SoundCloud: 870 Mi piace e 18 playlist in Libreria, tra le seguite." in testi)
            assertTrue("Aggiorna" in testi)
            s.clicSu("Scollega")
            s.assesta()
            assertTrue("nome o link del profilo" in s.testi())
        }
        assertFalse(File(servizi.cartellaDati, "soundcloud.json").exists())
    }

    /**
     * W9: Impostazioni, Libreria (con le sue sezioni), Coda, Audio e Home del PC senza parole del telefono; la precarica
     * nascosta e, dalla X3, il pannello di YouTube Music (prima una riga diceva che l'accesso arrivava).
     */
    @Test fun lePagineDelPcNonParlanoDelTelefono() {
        fun controlla(dove: String, testi: List<String>) {
            assertTrue("$dove: $testi", testi.isNotEmpty())
            testi.forEach { assertFalse("$dove: $it", PAROLE_DEL_TELEFONO.containsMatchIn(it)) }
        }
        SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
            scenaConSuono(StatoGuscioPc(Scheda.HOME).apply { nav.apriImpostazioni() }, suono, 1000, 3000).use { s ->
                s.assesta()
                val t = s.testi()
                controlla("Impostazioni", t)
                assertTrue(t.toString(), t.containsAll(listOf(TESTI_PC.riduciAnimazioni, TESTI_PC.compressione,
                    TESTI_PC.modoRadio(ModoRadio.PREFERITI))))
                assertFalse("Brano dopo pronto in anticipo" in t)
                // Dalla X3 il pannello di YouTube Music come sul telefono, con Collega verso la pagina di accesso del PC.
                assertTrue(t.toString(), "YOUTUBE MUSIC" in t && "Collega il tuo account per avere qui le tue playlist e i brani che ti piacciono." in t)
            }
            val libreria = StatoGuscioPc(Scheda.LIBRERIA)
            scenaConSuono(libreria, suono, 1000, 750).use { s ->
                s.assesta()
                controlla("Libreria", s.testi())
                for (sezione in listOf("Album preferiti", "Playlist")) {
                    s.clicSu(sezione)
                    s.assesta()
                    controlla("Libreria, $sezione", s.testi())
                }
            }
            scenaConSuono(StatoGuscioPc(Scheda.HOME).apply { pannello.scegli(Linguetta.CODA) }, suono, 1280, 800).use { s ->
                s.assesta()
                controlla("Home con la Coda", s.testi())
            }
            scenaConSuono(StatoGuscioPc(Scheda.CERCA).apply { navigazione.apri(Destinazione.Audio) }, suono, 1000, 1400).use { s ->
                s.assesta()
                val t = s.testi()
                controlla("Audio", t)
                assertTrue(t.toString(), t.containsAll(listOf(TESTI_PC.equalizzatore, TESTI_PC.compressioneAudio)))
            }
        }
    }

    /** W9: la scala degli sfondi segue la densità della finestra (Windows al 100, 125, 150 %). */
    @Test fun laScalaDegliSfondiSegueLaDensita() {
        for (d in listOf(1f, 1.25f, 1.5f)) {
            var vista: ScalaSfondi? = null
            ScenaSenzaSchermo(400, 300, d) { RadicePc(servizi, avvisi) { vista = LocalScalaSfondi.current } }.use { it.assesta() }
            assertEquals(scalaSfondiPc(d), vista)
            assertEquals(d / 2.75f, vista!!.pixel, 0.0001f)
            assertTrue(vista.suMisura)
        }
    }

    /**
     * Una finestra che si ridimensiona: la scena resta grande e il guscio sta in un riquadro della [misura] data, come
     * la finestra vera quando si trascina il bordo.
     */
    private fun scenaRidimensionabile(guscio: StatoGuscioPc, misura: MutableState<DpSize>) = ScenaSenzaSchermo(2000, 1200, 1f) {
        RadicePc(servizi, avvisi) { Box(Modifier.size(misura.value)) { GuscioPc(guscio, avvisi) } }
    }

    private fun ScenaSenzaSchermo.ridimensiona(misura: MutableState<DpSize>, larghezza: Int, altezza: Int) {
        suSwing { misura.value = DpSize(larghezza.dp, altezza.dp) }
        assesta()
    }

    /** Ogni misura delle foto ha il suo layout; il pannello si vede da solo da 1160 dp. */
    @Test fun ogniMisuraHaIlSuoLayout() {
        val attesi = listOf(
            Triple(400 to 300, LayoutFinestra.STRISCIA, false), Triple(560 to 800, LayoutFinestra.COLONNA, false),
            Triple(760 to 700, LayoutFinestra.ICONE, false), Triple(1000 to 750, LayoutFinestra.ICONE, false),
            Triple(1280 to 800, LayoutFinestra.BARRA, true), Triple(1600 to 900, LayoutFinestra.LARGO, true),
            Triple(1920 to 1080, LayoutFinestra.LARGO, true),
        )
        for ((misura, layout, pannello) in attesi) {
            val guscio = StatoGuscioPc(Scheda.HOME)
            scena(guscio, misura.first, misura.second).use { s ->
                s.assesta()
                val testi = s.testi()
                assertEquals("$misura", layout, guscio.disposizione?.layout)
                assertEquals("$misura", pannello, "Coda vuota" in testi)
                assertEquals("$misura", layout == LayoutFinestra.STRISCIA, "Niente in ascolto" in testi)
                assertEquals("$misura", layout != LayoutFinestra.STRISCIA, "Ascoltati di recente" in testi)
                // Il filtro Playlist solo nella libreria a sinistra con le scritte (fase 7); con le icone solo copertine.
                assertEquals("$misura", layout >= LayoutFinestra.BARRA, "Playlist" in testi)
            }
        }
    }

    /** SaveableStateHolder e contenuto spostato: sezione della Libreria e ricerca restano cambiando scheda e misura. */
    @Test fun schedeERicercaRestanoCambiandoSchedaEMisura() {
        val guscio = StatoGuscioPc(Scheda.LIBRERIA)
        val misura = mutableStateOf(DpSize(1000.dp, 750.dp))
        scenaRidimensionabile(guscio, misura).use { s ->
            statoDi(cercaViewModel(s.proprietari)).value = RICERCA_FINTA
            s.assesta()
            // La sezione Playlist della Libreria (uno stato salvabile della schermata, non del guscio).
            s.clicSu("Playlist")
            s.assesta()
            assertTrue("Nuova" in s.testi())

            // Il campo della barra in alto porta alla Cerca; la Libreria si apre dal tasto in cima alle copertine.
            s.clicSu("segnali lontani")
            s.assesta()
            assertEquals(Scheda.CERCA, guscio.nav.scheda)
            assertTrue("I Segnali Lontani" in s.testi())
            assertFalse("Nuova" in s.testi())
            s.clicSu("Libreria")
            s.assesta()
            assertTrue("Nuova" in s.testi())

            // Colonna, schermo largo, striscia (contenuto a misura zero) e ritorno: la sezione resta.
            for ((l, a, layout) in listOf(Triple(560, 800, LayoutFinestra.COLONNA), Triple(1600, 900, LayoutFinestra.LARGO),
                Triple(400, 300, LayoutFinestra.STRISCIA), Triple(1000, 750, LayoutFinestra.ICONE))) {
                s.ridimensiona(misura, l, a)
                assertEquals(layout, guscio.disposizione?.layout)
                assertTrue("$l x $a", "Nuova" in s.testi())
                assertEquals("$l x $a", layout == LayoutFinestra.STRISCIA, "Allarga la finestra per scegliere la musica." in s.testi())
            }

            // La ricerca ridimensionando con la Cerca aperta.
            suSwing { guscio.scegliScheda(Scheda.CERCA) }
            s.assesta()
            for ((l, a) in listOf(560 to 800, 1920 to 1080, 760 to 700)) {
                s.ridimensiona(misura, l, a)
                assertTrue("$l x $a", s.testi().containsAll(listOf("segnali lontani", "I Segnali Lontani")))
            }
            assertEquals(Scheda.CERCA, guscio.nav.scheda)
        }
    }

    /** La pagina dell'album finto (senza rete) aperta nel [guscio]. */
    private fun scenaAlbum(guscio: StatoGuscioPc, larghezza: Int, altezza: Int) =
        ScenaSenzaSchermo(larghezza, altezza, 1f) { RadicePc(servizi, avvisi, contenuto = SchermataScatto.ALBUM.contenuto(avvisi, guscio)) }

    /** Sotto 880 dp il pannello copre la pagina: Esc chiude prima lui, poi la pagina, poi niente (la scheda resta). */
    @Test fun escChiudeIlPannelloAPaginaInteraPoiLaPaginaPoiNiente() {
        val guscio = SchermataScatto.ALBUM.guscio().apply { pannello.scegli(Linguetta.CODA) }
        scenaAlbum(guscio, 560, 800).use { s ->
            s.assesta()
            // La pagina resta composta sotto il pannello (non si ricrea): si vede che il pannello la copre dallo stato.
            assertTrue("Coda vuota" in s.testi())
            assertTrue(guscio.pannello.aPaginaIntera(guscio.disposizione!!))

            s.premi(Key.Escape)
            s.assesta()
            assertFalse("Coda vuota" in s.testi())
            assertNull(guscio.pannello.visibile(guscio.disposizione!!))
            assertTrue("Accensione" in s.testi())

            s.premi(Key.Escape)
            s.assesta()
            assertTrue(guscio.nav.pila.isEmpty())
            assertTrue("Ascoltati di recente" in s.testi())

            s.premi(Key.Escape)
            s.assesta()
            assertEquals(Scheda.HOME, guscio.nav.scheda)
            assertTrue("Ascoltati di recente" in s.testi())
        }
    }

    /** Accanto al contenuto (da 880 dp) il pannello non prende Esc: chiude la pagina, e il pannello resta. */
    @Test fun escConIlPannelloAccantoChiudeLaPagina() {
        val guscio = SchermataScatto.ALBUM.guscio()
        scenaAlbum(guscio, 1280, 800).use { s ->
            s.assesta()
            assertTrue(s.testi().containsAll(listOf("Coda vuota", "Accensione")))
            s.premi(Key.Escape)
            s.assesta()
            assertTrue(guscio.nav.pila.isEmpty())
            assertTrue("Coda vuota" in s.testi())
        }
    }

    /**
     * W15b: il pannello accanto lo decide la finestra di Windows, come la tabella. Da 880 (contenuto di 866) la Coda sta
     * accanto all'album in tabella; da 860 (contenuto di 846) copre la pagina, che ha le righe.
     */
    @Test fun ilPannelloAccantoLoDecideLaFinestra() {
        for ((finestra, accanto) in listOf(880 to true, 860 to false)) {
            val guscio = SchermataScatto.ALBUM_CODA.guscio()
            val contenuto = SchermataScatto.ALBUM_CODA.contenuto(avvisi, guscio, DpSize(finestra.dp, 800.dp))
            ScenaSenzaSchermo(finestra - 14, 761, 1f) { RadicePc(servizi, avvisi, contenuto = contenuto) }.use { s ->
                s.assesta()
                val d = guscio.disposizione!!
                assertEquals("finestra $finestra", accanto, d.pannelloAccanto)
                assertEquals("finestra $finestra", accanto, d.tabella)
                assertEquals("finestra $finestra", Linguetta.CODA, guscio.pannello.visibile(d))
                assertEquals("finestra $finestra", !accanto, guscio.pannello.aPaginaIntera(d))
                assertTrue(s.testi().containsAll(listOf("Coda vuota", "Accensione")))
            }
        }
    }

    @Test fun leLinguetteEITastiDelPannello() {
        val guscio = StatoGuscioPc(Scheda.HOME)
        scena(guscio).use { s ->
            s.assesta()
            assertFalse("Coda vuota" in s.testi())
            // Il tasto Testo della barra del lettore (anche senza brano) apre il pannello accanto al contenuto, sulla sua linguetta.
            s.clicSu("Testo")
            s.assesta()
            assertTrue(s.testi().containsAll(listOf("Nessun testo", "Ascoltati di recente")))
            s.clicSu("In ascolto")
            s.assesta()
            assertTrue("Niente in ascolto" in s.testi())
            s.clicSu("Chiudi il pannello")
            s.assesta()
            assertFalse("Niente in ascolto" in s.testi())
            assertNull(guscio.pannello.visibile(guscio.disposizione!!))
        }
    }

    @Test fun laBarraLateraleApreLePlaylist() {
        val guscio = StatoGuscioPc(Scheda.CERCA)
        scena(guscio, 1280, 800).use { s ->
            s.assesta()
            s.clicSu("Prova riordinata")
            s.assesta()
            assertEquals(Destinazione.DiPlaylistLocale(1), guscio.nav.destinazione)
            assertEquals(Scheda.CERCA, guscio.nav.scheda)
            // "Libreria" in cima alla libreria a sinistra apre la scheda a tutta pagina e svuota la pila.
            s.clicSu("Libreria")
            s.assesta()
            assertEquals(Scheda.LIBRERIA, guscio.nav.scheda)
            assertTrue(guscio.nav.pila.isEmpty())
        }
    }

    /** Fase 7: la libreria a sinistra ha i filtri Playlist, Artisti e Album; con le icone restano le copertine, col nome descritto. */
    @Test fun laLibreriaASinistraFiltraEConLeIconeMostraLeCopertine() {
        scena(StatoGuscioPc(Scheda.HOME), 1280, 800).use { s ->
            // Solo la colonna di sinistra (larga 300 dp più lo spazio delle isole): la Home ha le stesse voci nelle scorciatoie.
            fun aSinistra(testo: String) = s.riquadriDi(testo).any { it.right <= 260f }
            s.assesta()
            assertTrue(aSinistra("Preferiti"))
            assertTrue(aSinistra("Prova riordinata"))
            assertTrue("le scorciatoie della Home", s.riquadriDi("Prova riordinata").any { it.left > 260f })
            s.clicSu("Album")
            s.assesta()
            assertFalse(aSinistra("Prova riordinata"))
            assertFalse(aSinistra("Preferiti"))
            // Un altro clic spegne il filtro: tornano tutte.
            s.clicSu("Album")
            s.assesta()
            assertTrue(aSinistra("Prova riordinata"))
            // Artisti (11/12): solo gli artisti seguiti, qui nessuno.
            s.clicSu("Artisti")
            s.assesta()
            assertFalse(aSinistra("Prova riordinata"))
            s.clicSu("Artisti")
            s.assesta()
            assertTrue(aSinistra("Prova riordinata"))
        }
        val guscio = StatoGuscioPc(Scheda.HOME)
        scena(guscio, 1000, 750).use { s ->
            s.assesta()
            // Con le icone a sinistra niente scritte (larga 72 dp più lo spazio): solo copertine col nome descritto.
            assertTrue(s.riquadriDi("Prova riordinata").none { it.right <= 90f })
            assertTrue(s.descrizioni().containsAll(listOf("Libreria", "Preferiti", "Prova riordinata")))
            s.clicSu("Prova riordinata")
            s.assesta()
            assertEquals(Destinazione.DiPlaylistLocale(1), guscio.nav.destinazione)
        }
    }

    // ---------------------------------------------------------------- Il lettore (W6b)

    private fun scenaConSuono(guscio: StatoGuscioPc, suono: SuonoDiScena, larghezza: Int, altezza: Int) =
        ScenaSenzaSchermo(larghezza, altezza, 1f) { RadicePc(servizi, avvisi, suono = suono.finestra) { GuscioPc(guscio, avvisi) } }

    @Test fun laBarraDelLettoreSenzaBranoNonChiedeNiente() {
        SuonoDiScena(servizi.cartellaDati, conBrano = false).use { suono ->
            scenaConSuono(StatoGuscioPc(Scheda.HOME), suono, 1000, 750).use { s ->
                s.assesta()
                assertTrue("Scegli qualcosa da ascoltare" in s.testi())
            }
            assertEquals("nessun comando al Motore senza play", emptyList<String>(), suono.motore.comandi)
        }
    }

    @Test fun laBarraDelLettoreConUnBrano() {
        SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
            scenaConSuono(StatoGuscioPc(Scheda.HOME), suono, 1000, 750).use { s ->
                s.assesta()
                val t = s.testi()
                assertTrue(t.toString(), t.containsAll(listOf("Frequenza notturna", "I Segnali Lontani", "1:02", "3:21")))
                assertFalse("Scegli qualcosa da ascoltare" in t)
                // Il tasto Coda della barra apre la linguetta: a 1000 dp accanto al contenuto, con il resto dell'album
                // (con le righe da 56 dp a 750 dp di altezza il secondo brano dopo quello in ascolto resta sotto il bordo).
                s.clicSu("Coda")
                s.assesta()
                assertTrue(s.testi().toString(), "Cromo e ruggine" in s.testi())
                // Il volume: 70 % e la rotella a passi del 5 %.
                assertEquals(70, suono.finestra.volume.percento)
            }
            assertEquals("apri finto3", suono.motore.comandi.first())
        }
    }

    @Test fun ilTestoNelPannelloSegueIlBrano() {
        val guscio = StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.TESTO) }
        SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
            scenaConSuono(guscio, suono, 1280, 800).use { s ->
                s.assesta()
                assertTrue(s.testi().containsAll(listOf(SuonoDiScena.RIGA_CANTATA, "Frequenza notturna, portami lontano")))
            }
        }
    }

    /**
     * La vista In ascolto: si apre con un clic sul titolo della barra, sta sopra la Cerca che resta com'era, si chiude
     * con Esc, con F11 e con la freccia giù; aperta sopra una pagina, Esc chiude lei e non la pagina; l'Audio aperto da
     * lì chiude la vista e apre la pagina.
     */
    @Test fun laVistaInAscoltoStaSopraIlContenutoESiChiudeSenzaPerdereNiente() {
        val guscio = StatoGuscioPc(Scheda.CERCA)
        SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
            scenaConSuono(guscio, suono, 1000, 750).use { s ->
                s.assesta()
                assertFalse("IN RIPRODUZIONE" in s.testi())
                // Con la Cerca vuota il titolo c'è solo nella barra del lettore. Il titolo ora porta all'album: la vista si
                // apre dalla copertina accanto (48 dp dal margine di 12 della barra, all'altezza del titolo).
                s.clicIn(Offset(36f, s.centroDi("Frequenza notturna").y))
                s.assesta()
                assertTrue(guscio.inAscolto)
                assertTrue(s.testi().toString(), "IN RIPRODUZIONE" in s.testi())
                s.premi(Key.Escape)
                s.assesta()
                assertFalse("Esc chiude la vista", guscio.inAscolto)

                statoDi(cercaViewModel(s.proprietari)).value = RICERCA_FINTA
                suSwing { guscio.premuto(Key.F11) }
                s.assesta()
                assertTrue("IN RIPRODUZIONE" in s.testi())
                s.clicSu("Chiudi il player")
                s.assesta()
                assertFalse("la freccia giù chiude la vista", guscio.inAscolto)
                assertEquals("la ricerca sotto è rimasta", RICERCA_FINTA, statoDi(cercaViewModel(s.proprietari)).value)
                assertTrue(s.testi().toString(), "segnali lontani" in s.testi())

                // Sopra una pagina aperta Esc chiude prima la vista; l'Audio si apre nella vista, al posto del player (11/12).
                suSwing { guscio.navigazione.apri(PLAYLIST_DI_PROVA); guscio.premuto(Key.F11) }
                s.assesta()
                s.premi(Key.Escape)
                s.assesta()
                assertFalse(guscio.inAscolto)
                assertEquals(PLAYLIST_DI_PROVA, guscio.nav.destinazione)
                suSwing { guscio.apriInAscolto() }
                s.assesta()
                s.clicSu("Audio")
                s.assesta()
                assertTrue("la vista resta aperta", guscio.inAscolto)
                assertTrue(guscio.audio)
                assertTrue(s.testi().toString(), "Torna al player" in s.descrizioni() || "Torna al player" in s.testi())
                assertEquals("il contenuto sotto non cambia", PLAYLIST_DI_PROVA, guscio.nav.destinazione)
                s.premi(Key.Escape)
                s.assesta()
                assertFalse("Esc torna al player", guscio.audio)
                assertTrue(guscio.inAscolto)
                assertTrue("IN RIPRODUZIONE" in s.testi())
                suSwing { guscio.premuto(Key.F11) }
                s.assesta()
                assertFalse("F11 di nuovo la chiude", guscio.inAscolto)
            }
        }
    }

    /**
     * S1: nel player In ascolto (vista e linguetta) la riga sotto il titolo è quella del telefono, carattere per carattere;
     * il titolo porta all'album (e chiude la vista), il nome dell'artista alla sua pagina. Le pagine non si disegnano: niente rete.
     */
    @Test fun nelPlayerInAscoltoTitoloEArtistiApronoLeLoroPagine() {
        val guscio = StatoGuscioPc(Scheda.CERCA).apply { apriInAscolto() }
        SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
            ScenaSenzaSchermo(1000, 750, 1f) { RadicePc(servizi, avvisi, suono = suono.finestra) { GuscioPc(guscio, avvisi, pagina = {}) } }.use { s ->
                s.assesta()
                assertTrue(s.testi().toString(), "I Segnali Lontani · Onde corte" in s.testi())
                // Il titolo della vista è l'ultimo "Frequenza notturna": la vista sta sopra la barra del lettore.
                s.clicIn(s.riquadriDi("Frequenza notturna").last().center)
                s.assesta()
                assertFalse("aprire l'album chiude la vista", guscio.inAscolto)
                assertEquals(Destinazione.DiAlbum("MPREbfinto1"), guscio.nav.destinazione)

                suSwing { guscio.pannello.scegli(Linguetta.IN_ASCOLTO) }
                s.assesta()
                val riga = s.riquadriDi("I Segnali Lontani · Onde corte").last()
                s.clicIn(Offset(riga.left + 8f, riga.center.y))
                s.assesta()
                assertEquals(Destinazione.DiArtista("UCfinto1", "I Segnali Lontani"), guscio.nav.destinazione)
            }
        }
    }

    /**
     * W7c: il tasto Timer del player apre la pagina Timer del comune al posto del player, come sul telefono, nella vista
     * In ascolto e nella linguetta; Esc (nella vista) o la sua freccia tornano al player. La scelta arriva al timer.
     */
    @Test fun ilTimerSiApreDalPlayerAlPostoDelPlayer() {
        val guscio = StatoGuscioPc(Scheda.HOME).apply { apriInAscolto() }
        TimerSpegnimento.annulla()
        try {
            SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
                scenaConSuono(guscio, suono, 1000, 750).use { s ->
                    s.assesta()
                    s.clicSu("Timer")
                    s.assesta()
                    assertTrue(guscio.timer)
                    val t = s.testi()
                    assertTrue(t.toString(), "Nessun timer attivo" in t && "15 minuti" in t && "Alla fine del brano" in t)
                    assertFalse("niente più avviso al posto del timer", "Timer: in arrivo sul PC" in t)
                    s.clicSu("15 minuti")
                    s.assesta()
                    assertEquals(15, TimerSpegnimento.minuti)
                    assertTrue(s.testi().toString(), s.testi().any { it.startsWith("La musica si ferma tra") })
                    s.clicSu("Annulla")
                    s.assesta()
                    assertFalse(TimerSpegnimento.attivo)
                    s.premi(Key.Escape)
                    s.assesta()
                    assertFalse("Esc torna al player", guscio.timer)
                    assertTrue("la vista resta aperta", guscio.inAscolto)
                    assertTrue("IN RIPRODUZIONE" in s.testi())

                    suSwing { guscio.chiudiInAscolto(); guscio.pannello.scegli(Linguetta.IN_ASCOLTO) }
                    s.assesta()
                    s.clicSu("Timer")
                    s.assesta()
                    assertTrue("anche dalla linguetta", guscio.timer)
                    assertTrue("Nessun timer attivo" in s.testi())
                    s.clicSu("Torna al player")
                    s.assesta()
                    assertFalse(guscio.timer)
                    assertTrue("IN RIPRODUZIONE" in s.testi())
                }
            }
        } finally {
            TimerSpegnimento.annulla()
        }
    }

    @Test fun cambiandoLinguettaLaPaginaTimerSiChiude() {
        val guscio = StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.IN_ASCOLTO); apriTimer() }
        assertTrue(guscio.timer)
        guscio.pannello.scegli(Linguetta.CODA)
        assertFalse("un'altra linguetta chiude il Timer", guscio.timer)
        guscio.pannello.scegli(Linguetta.IN_ASCOLTO)
        assertFalse("tornando a In ascolto c'è il player", guscio.timer)
    }

    @Test fun nellaFinestraBassaLaVistaInAscoltoTieneTuttiIComandi() {
        val guscio = StatoGuscioPc(Scheda.HOME).apply { apriInAscolto() }
        SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
            scenaConSuono(guscio, suono, 1000, 460).use { s ->
                s.assesta()
                val t = s.testi()
                assertTrue(t.toString(), t.containsAll(listOf("IN RIPRODUZIONE", "Frequenza notturna", "1:02", "TESTO", "CODA")))
                assertTrue("copertina accanto ai comandi", guscio.formaInAscolto(1000f, 460f).affiancata)
            }
        }
    }

    @Test fun laStrisciaMostraLaRigaCantataEApreLaCoda() {
        val guscio = StatoGuscioPc(Scheda.HOME)
        SuonoDiScena(servizi.cartellaDati, conBrano = true).use { suono ->
            scenaConSuono(guscio, suono, 400, 300).use { s ->
                s.assesta()
                val t = s.testi()
                assertTrue(t.toString(), t.containsAll(listOf("Frequenza notturna", SuonoDiScena.RIGA_CANTATA, "Coda", "Testo")))
                s.clicSu("Coda")
                s.assesta()
                assertEquals(Linguetta.CODA, guscio.pannello.linguetta)
                assertEquals(Parte.PANNELLO, guscio.pannello.ultimoUsato)
            }
        }
    }

    /** W11: la sezione Finestra prima delle Informazioni, le licenze dei caratteri in fondo, le scelte che cambiano la finestra. */
    @Test fun leImpostazioniHannoLaFinestraELeLicenzeDelPc() {
        val finestra = FinestraPc()
        val guscio = StatoGuscioPc(Scheda.HOME).apply { nav.apriImpostazioni() }
        ScenaSenzaSchermo(1000, 4000, 1f) { RadicePc(servizi, avvisi, finestra = finestra) { GuscioPc(guscio, avvisi) } }.use { s ->
            s.assesta()
            val t = s.testi()
            val sezione = t.indexOf(TestiFinestraPc.SEZIONE)
            assertTrue("$t", sezione > 0)
            assertTrue(t.subList(sezione, t.size).containsAll(listOf(TestiFinestraPc.PRIMO_PIANO, TestiFinestraPc.VASSOIO, "Automatico", "OpenGL", "Software")))
            val informazioni = t.indexOf("Informazioni")
            assertTrue(informazioni > sezione)
            assertTrue(t.indexOf(TestiFinestraPc.LICENZE) > informazioni)

            s.clicSu(TestiFinestraPc.PRIMO_PIANO)
            s.clicSu(TestiFinestraPc.VASSOIO)
            s.clicSu("OpenGL")
            s.assesta()
            assertTrue(finestra.sempreInPrimoPiano)
            assertTrue(finestra.chiudiNelVassoio)
            assertEquals(MotoreGrafico.OPENGL, finestra.motoreGrafico)

            s.clicSu(TestiFinestraPc.LICENZE)
            s.assesta()
            val licenze = s.testi().single { "SIL OPEN FONT LICENSE" in it }
            assertTrue(licenze.startsWith("Caratteri incorporati in Brotify"))
            assertFalse("nel PC non compare il vecchio nome", "Fonoteca" in licenze)

            // Y3: sotto i caratteri, l'elenco dei programmi di terzi con le loro licenze.
            assertTrue(TestiFinestraPc.TERZE_PARTI in s.testi())
            s.clicSu(TestiFinestraPc.TERZE_PARTI)
            s.assesta()
            val terze = s.testi().single { "NewPipe Extractor" in it && "LGPL" in it }
            assertTrue("FFmpeg" in terze && "GPL versione 3" in terze && "MIT.txt" in terze)
            assertFalse("niente trattini lunghi nei testi", "—" in terze || "–" in terze)
        }
        // Senza area di notifica (Windows senza vassoio) la X deve poter chiudere: la scelta non c'è.
        ScenaSenzaSchermo(1000, 4000, 1f) { RadicePc(servizi, avvisi, vassoio = false) { GuscioPc(StatoGuscioPc().apply { nav.apriImpostazioni() }, avvisi) } }.use { s ->
            s.assesta()
            assertTrue(TestiFinestraPc.PRIMO_PIANO in s.testi())
            assertFalse(TestiFinestraPc.VASSOIO in s.testi())
        }
    }

    /**
     * W12a: la sezione dei tasti multimediali dopo la Finestra e prima delle Informazioni, con la scelta spenta
     * all'inizio che segue l'interruttore, e l'esito della presa quando un tasto l'ha già un'altra app.
     */
    @Test fun leImpostazioniHannoITastiMultimediali() {
        val finestra = FinestraPc()
        val esito = EsitoTasti(listOf(TastoMedia.PLAY_PAUSA, TastoMedia.SUCCESSIVO, TastoMedia.PRECEDENTE), listOf(TastoMedia.STOP))
        val tasti = TastiMultimediali(smtcAttivo = true, esitoTasti = esito)
        val guscio = StatoGuscioPc(Scheda.HOME).apply { nav.apriImpostazioni() }
        ScenaSenzaSchermo(1000, 4000, 1f) { RadicePc(servizi, avvisi, finestra = finestra, tasti = tasti) { GuscioPc(guscio, avvisi) } }.use { s ->
            s.assesta()
            val t = s.testi()
            val sezione = t.indexOf(TestiTastiPc.SEZIONE)
            assertTrue("$t", sezione > t.indexOf(TestiFinestraPc.SEZIONE) && sezione < t.indexOf("Informazioni"))
            assertTrue(t.containsAll(listOf(TestiTastiPc.stato(true), TestiTastiPc.PRENDI, TestiTastiPc.SPIEGAZIONE_PRENDI)))
            assertFalse("spenta, l'esito non si vede", TestiTastiPc.esito(esito).first in t)
            assertFalse(finestra.prendiTasti)
            s.clicSu(TestiTastiPc.PRENDI)
            s.assesta()
            assertTrue(finestra.prendiTasti)
            assertTrue(TestiTastiPc.esito(esito).first in s.testi())
        }
        ScenaSenzaSchermo(1000, 4000, 1f) { RadicePc(servizi, avvisi) { GuscioPc(StatoGuscioPc().apply { nav.apriImpostazioni() }, avvisi) } }.use { s ->
            s.assesta()
            assertTrue("senza controlli di Windows lo dice", TestiTastiPc.stato(false) in s.testi())
        }
    }

    /** W11: sopra 1560 dp il Testo si stacca e sta accanto alla Coda; stringendo torna una linguetta, e si rimette. */
    @Test fun ilTestoSiStaccaAccantoAllaCoda() {
        val guscio = StatoGuscioPc(Scheda.HOME)
        val misura = mutableStateOf(DpSize(1600.dp, 900.dp))
        scenaRidimensionabile(guscio, misura).use { s ->
            s.assesta()
            suSwing { guscio.pannello.scegli(Linguetta.TESTO) }
            s.assesta()
            assertFalse("Coda vuota" in s.testi())
            s.clicSu("Stacca il testo accanto alla coda")
            s.assesta()
            assertTrue(s.testi().containsAll(listOf("Coda vuota", "Nessun testo", "Ascoltati di recente")))
            assertEquals(Linguetta.CODA, guscio.pannello.visibile(guscio.disposizione!!))
            // Sotto 1560 il Testo torna nel pannello, sulla sua linguetta.
            s.ridimensiona(misura, 1280, 800)
            assertFalse("Coda vuota" in s.testi())
            assertTrue("Nessun testo" in s.testi())
            assertFalse("Stacca il testo accanto alla coda" in s.descrizioni())
            s.ridimensiona(misura, 1600, 900)
            assertTrue(s.testi().containsAll(listOf("Coda vuota", "Nessun testo")))
            s.clicSu("Rimetti il testo nel pannello")
            s.assesta()
            assertFalse("Coda vuota" in s.testi())
            assertTrue("Nessun testo" in s.testi())
            assertFalse(guscio.pannello.testoStaccato)
        }
    }

    /** W11: Esc chiude la vista In ascolto, poi esce dallo schermo intero, poi chiude la pagina della pila. */
    @Test fun escEsceDalloSchermoInteroDopoLaVistaEPrimaDellaPagina() {
        val guscio = StatoGuscioPc(Scheda.HOME)
        val finestra = FinestraFinta()
        ScenaSenzaSchermo(1000, 750, 1f) { RadicePc(servizi, avvisi) { GuscioPc(guscio, avvisi, finestra = finestra) } }.use { s ->
            s.assesta()
            suSwing { guscio.navigazione.apri(PLAYLIST_DI_PROVA) }
            s.assesta()
            suSwing { guscio.apriInAscolto(); finestra.schermoIntero = true }
            s.assesta()
            s.premi(Key.Escape)
            s.assesta()
            assertFalse(guscio.inAscolto)
            assertTrue(finestra.schermoIntero)
            assertEquals(PLAYLIST_DI_PROVA, guscio.nav.destinazione)
            s.premi(Key.Escape)
            s.assesta()
            assertFalse(finestra.schermoIntero)
            assertEquals(PLAYLIST_DI_PROVA, guscio.nav.destinazione)
            s.premi(Key.Escape)
            s.assesta()
            assertNull(guscio.nav.destinazione)
        }
    }

    /** W11: nella colonna la puntina "sempre in primo piano", solo con una finestra vera da tenere sopra. */
    @Test fun laPuntinaNellaColonna() {
        val finestra = FinestraFinta()
        ScenaSenzaSchermo(560, 800, 1f) { RadicePc(servizi, avvisi) { GuscioPc(StatoGuscioPc(), avvisi, finestra = finestra) } }.use { s ->
            s.assesta()
            s.clicSu(TestiFinestraPc.PRIMO_PIANO)
            s.assesta()
            assertTrue(finestra.sempreInPrimoPiano)
            assertTrue("Togli da sempre in primo piano" in s.descrizioni())
        }
        scena(StatoGuscioPc(), 560, 800).use { s ->
            s.assesta()
            assertFalse(TestiFinestraPc.PRIMO_PIANO in s.descrizioni())
        }
    }
}
