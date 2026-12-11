package it.fonoteca.pc.ui

import it.fonoteca.pc.CopiaPc
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.importa.TestiImportaPc
import it.fonoteca.pc.scatti.ALBUM_FINTO
import it.fonoteca.pc.scatti.AccessoDiScena
import it.fonoteca.pc.scatti.PLAYLIST_DI_PROVA
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.scatti.ScenaSenzaSchermo
import it.fonoteca.pc.scatti.accountDiProva
import it.fonoteca.pc.scatti.fissateDiProva
import it.fonoteca.pc.scatti.SchermataScatto
import it.fonoteca.pc.scatti.SuonoDiScena
import it.fonoteca.pc.scatti.copertineFinte
import it.fonoteca.pc.scatti.preparaTema
import it.fonoteca.pc.scatti.serviziDiProva
import it.fonoteca.pc.scatti.soundCloudDiProva
import it.fonoteca.pc.scatti.suSwing
import it.fonoteca.player.audio.TimerSpegnimento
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
import java.io.File

/**
 * La prova ampia dei testi del PC (W15, Claudio: "fai una prova ampia di verifica"): tutte le schermate delle foto e
 * gli stati con testi (pagine vuote, menu, finestre di dialogo, Impostazioni intere, pannelli, striscia) composti come
 * nella finestra, e in nessun testo né descrizione una parola del telefono ([PAROLE_DEL_TELEFONO]). Le Impostazioni e
 * le pagine si compongono alte, così ci sono anche le righe in fondo.
 */
class TestiVisibiliPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private lateinit var servizi: ServiziPc
    private lateinit var cartella: File
    private val avvisi = AvvisiFinestra()

    companion object {
        @BeforeClass @JvmStatic fun bloccaRete() {
            ReteBloccata.installa()
            @OptIn(coil3.annotation.DelicateCoilApi::class)
            coil3.SingletonImageLoader.setUnsafe(copertineFinte())
        }

        @AfterClass @JvmStatic fun nessunaRichiesta() = assertEquals(emptyList<Any>(), ReteBloccata.tentativi.toList())

        /**
         * I testi con una di quelle parole che sul PC vanno bene: l'archivio dei testi delle canzoni e, nella pagina
         * Importa (fase 3), i nomi delle voci della pagina di Spotify ("Scarica i tuoi dati", "Dati dell'account") e
         * l'avviso di non importare insieme sul telefono e sul PC.
         */
        val AMMESSI = setOf(
            "Per questo brano non c'è un testo nell'archivio di lrclib.",
            TestiImportaPc.PASSI[0],
            TestiImportaPc.PASSI[1],
            TestiImportaPc.UNA_ALLA_VOLTA,
        )
    }

    @Before fun prepara() {
        cartella = cartelle.newFolder("dati")
        servizi = serviziDiProva(cartella)
        runBlocking { servizi.preparaTema(IdTema.CROMO) }
    }

    @After fun chiudi() {
        TimerSpegnimento.annulla()
        AccessoDiScena.chiudi()
        servizi.close()
    }

    /** Le frasi con parole del telefono in vista in [scena], con [dove] davanti. */
    private fun parole(scena: ScenaSenzaSchermo, dove: String): List<String> =
        (scena.testi() + scena.descrizioni()).filter { it !in AMMESSI && PAROLE_DEL_TELEFONO.containsMatchIn(it) }.map { "$dove: $it" }

    @Test fun nessunaParolaDelTelefonoNelleSchermateDelleFoto() {
        val trovate = mutableListOf<String>()
        val copia = CopiaFinestra(CopiaPc(servizi), avvisi)
        var viste = 0
        for (s in SchermataScatto.entries) for ((l, a) in listOf(1280 to 2400, 400 to 300)) {
            servizi.soundCloudDiProva(s.soundCloudCollegato)
            servizi.accountDiProva(s.account)
            SuonoDiScena(cartella, s.conBrano).use { suono ->
                ScenaSenzaSchermo(l, a, 1f) {
                    RadicePc(servizi, avvisi, copia, suono.finestra, finestra = s.finestraPc(), tasti = s.tasti(),
                        aggiornatore = s.aggiornatore(servizi.versione), contenuto = s.contenuto(avvisi))
                }.use { scena ->
                    s.prepara(scena, copia, cartella)
                    scena.assesta()
                    trovate += parole(scena, "${s.nome} ${l}x$a")
                    viste += scena.testi().size
                }
            }
            suSwing { avvisi.attuale?.let(avvisi::chiudi) }
            TimerSpegnimento.annulla()
        }
        assertTrue("qualcosa si è letto: $viste testi", viste > 1000)
        assertEquals(trovate.joinToString("\n"), emptyList<String>(), trovate)
    }

    /**
     * Uno stato con testi che le foto non hanno: [guscio] alla misura data (con le pagine senza rete delle foto), poi
     * [azioni] (clic) prima di leggere; [atteso] è un testo che dice che lo stato è proprio quello.
     */
    private fun stato(nome: String, atteso: String, guscio: StatoGuscioPc, larghezza: Int = 1280, altezza: Int = 800,
                      conBrano: Boolean = false, azioni: (ScenaSenzaSchermo) -> Unit = {}): List<String> =
        SuonoDiScena(cartella, conBrano).use { suono ->
            val contenuto = SchermataScatto.HOME.contenuto(avvisi, guscio)
            ScenaSenzaSchermo(larghezza, altezza, 1f) { RadicePc(servizi, avvisi, suono = suono.finestra, contenuto = contenuto) }.use { scena ->
                scena.assesta()
                runCatching { azioni(scena) }.onFailure { throw AssertionError("$nome: ${scena.testi()}", it) }
                scena.assesta()
                assertTrue("$nome: manca «$atteso» in ${scena.testi()}", atteso in scena.testi() + scena.descrizioni())
                parole(scena, nome).also { suSwing { avvisi.attuale?.let(avvisi::chiudi) } }
            }
        }

    @Test fun nessunaParolaDelTelefonoNegliStatiConTesti() {
        val trovate = mutableListOf<String>()
        // Pannelli vuoti, senza niente in ascolto.
        for (l in Linguetta.entries) {
            trovate += stato("${l.nome} senza brano", l.spiegazioneVuota, StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(l) })
        }
        // Le sezioni della Libreria, con le loro righe vuote o piene, e la finestra "Nuova playlist". A 1000 la barra
        // laterale è a icone: il primo testo in vista con quel nome è la scelta della sezione.
        trovate += stato("libreria album preferiti", "Album di prova", StatoGuscioPc(Scheda.LIBRERIA), 1000, 2400) { it.clicSu("Album preferiti") }
        trovate += stato("libreria playlist", "Nuova", StatoGuscioPc(Scheda.LIBRERIA), 1000, 2400) { it.clicSu("Playlist") }
        trovate += stato("nuova playlist", "Crea", StatoGuscioPc(Scheda.LIBRERIA), 1000) { s ->
            s.clicSu("Playlist"); s.assesta(); s.clicSu("Nuova")
        }
        // La playlist propria: Rinomina ed Elimina con la sua conferma.
        trovate += stato("rinomina playlist", "Salva", StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(PLAYLIST_DI_PROVA) }) { it.clicSu("Rinomina") }
        trovate += stato("elimina playlist", "Eliminare «Prova riordinata»?", StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(PLAYLIST_DI_PROVA) }) { it.clicSu("Elimina") }
        // Il menu di un brano col tasto destro e, da lì, la finestra delle playlist.
        trovate += stato("menu di un brano", "Aggiungi a playlist", StatoGuscioPc(Scheda.HOME).apply { nav.navigazione.apri(ALBUM_FINTO) }) { it.clicDestroSu("Accensione") }
        trovate += stato("aggiungi a playlist", "Nuova playlist", StatoGuscioPc(Scheda.HOME).apply { nav.navigazione.apri(ALBUM_FINTO) }) { s ->
            s.clicDestroSu("Accensione"); s.assesta(); s.clicSu("Aggiungi a playlist")
        }
        // La Coda piena dopo "In coda" (con la scelta della radio) e la striscia senza brano.
        trovate += stato("coda piena", "Poi continua con",StatoGuscioPc(Scheda.HOME).apply { nav.navigazione.apri(ALBUM_FINTO) }, conBrano = true) { it.clicSu("In coda") }
        trovate += stato("striscia senza brano", "Allarga la finestra per scegliere la musica.", StatoGuscioPc(Scheda.HOME), 700, 240)
        assertEquals(trovate.joinToString("\n"), emptyList<String>(), trovate)
    }
}
