package it.fonoteca.pc.lettore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.stringPreferencesKey
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Rete
import java.io.File
import java.util.Collections
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * La sorgente della radio finta: conta le chiamate e risponde con [brani], subito o, se c'è un [cancello], quando la
 * prova lo apre. Niente rete.
 */
class SorgenteRadioFinta(@Volatile var brani: List<Brano> = emptyList()) : SorgenteRadio {
    class Chiamata(val seme: Brano, val presenti: List<Brano>, val modo: ModoRadio)

    val chiamate: MutableList<Chiamata> = Collections.synchronizedList(mutableListOf())
    @Volatile var cancello: CompletableDeferred<Unit>? = null

    override suspend fun brani(seme: Brano, presenti: List<Brano>, modo: ModoRadio): List<Brano> {
        chiamate += Chiamata(seme, presenti, modo)
        cancello?.await()
        return brani
    }

    fun semi() = chiamate.map { it.seme.id }
}

/**
 * La radio del PC (W7b, L6 della mappa lettore-pc) sopra il Motore finto: i ganci veri della finestra, la [RadioPc] con
 * una sorgente finta che conta le chiamate, tutto su un dispatcher di prova. Il tetto delle richieste: una ricerca per
 * seme, nessun giro dopo una lista vuota, niente col Vigile in pausa, niente senza play. Le prove con i toni e il Motore
 * vero stanno in SuonoPcTest.
 */
class RadioPcTest {
    @get:Rule val cartella = TemporaryFolder()
    private val tempo = TestCoroutineScheduler()
    private val disp = StandardTestDispatcher(tempo)
    private val motore = MotoreFinto()
    private val sorgente = SorgenteRadioFinta()
    private val salvato = MutableStateFlow(ModoRadio.GENERE)
    private var inPausa = false
    private val radio = RadioPc(sorgente, salvato, { salvato.value = it }, disp, vigileInPausa = { inPausa })
    private val l = LettorePc(motore, disp, SuonoPc.GanciFinestra(null, { 0L }, null, radio), Random(7), orologio = { tempo.currentTime })

    @After fun chiudi() { l.close(); chiudiRadio(radio) }

    /** close() aspetta la scrittura, che qui gira sul dispatcher di prova: lo si fa avanzare finché la chiusura finisce. */
    private fun chiudiRadio(r: RadioPc) {
        val t = kotlin.concurrent.thread { r.close() }
        while (t.isAlive) { eventi(); t.join(5) }
    }

    private fun b(id: String) = Brano(Fonte.YOUTUBE_MUSIC, id, "Brano $id", listOf("Artista $id"), null, 200, null)
    private val A = b("a"); private val B = b("b"); private val C = b("c"); private val D = b("d"); private val E = b("e")
    private val R1 = b("r1"); private val R2 = b("r2"); private val R3 = b("r3")

    /** Esegue gli eventi e le ricerche arrivati (sul PC il thread di Swing e quelli di IO). */
    private fun eventi() = tempo.runCurrent()

    private fun suonaEConferma(brani: List<Brano>, indice: Int = 0) {
        l.suona(brani, indice); motore.confermaApertura(); eventi()
    }

    /** Il brano finisce e il Motore passa al successivo (o la coda finisce). */
    private fun finisce() { motore.finisceDaSolo(); eventi() }

    private fun ids() = l.coda.value.brani.map { it.id }

    @Test fun laRadioArrivaSulPenultimoUnaVoltaSolaESenzaDoppioni() {
        sorgente.brani = listOf(A, R1, R2)
        suonaEConferma(listOf(A, B))
        assertEquals("sul penultimo, dall'ultimo brano", listOf("b"), sorgente.semi())
        assertEquals("il brano già in coda non torna", listOf("a", "b", "r1", "r2"), ids())
        assertEquals(listOf(false, false, true, true), l.coda.value.daRadio)
        assertEquals("il Motore sa già il successivo", B, motore.successivo)
        finisce()
        assertEquals("b", l.stato.value.brano?.id)
        assertEquals("una sola ricerca", 1, sorgente.chiamate.size)
    }

    @Test fun aCodaFinitaSiRiparteDalPrimoNuovoConLEntrataLunga() {
        sorgente.brani = listOf(R1, R2)
        sorgente.cancello = CompletableDeferred()
        suonaEConferma(listOf(A, B))
        finisce(); finisce()
        assertFalse("coda finita", l.stato.value.inRiproduzione)
        assertEquals("la ricerca in volo basta: niente seconda richiesta", listOf("b"), sorgente.semi())
        motore.comandi.clear()
        sorgente.cancello!!.complete(Unit); eventi()
        assertEquals(listOf("apri r1 da 0 lunga"), motore.comandi)
        assertEquals(listOf("a", "b", "r1", "r2"), ids())
        assertEquals(R1, l.stato.value.brano)
        assertTrue(l.stato.value.inRiproduzione)
    }

    @Test fun aCodaFinitaConUnBranoGiaDopoSiRiparteDaQuelloConLEntrataLunga() {
        sorgente.brani = listOf(R1, R2)
        sorgente.cancello = CompletableDeferred()
        suonaEConferma(listOf(A, B))
        finisce(); finisce()
        // A coda finita si mette un brano in coda: la radio che arriva dopo non si aggiunge, la musica riparte da lì.
        l.aggiungiInCoda(C); eventi()
        motore.comandi.clear()
        val inVolo = sorgente.cancello!!
        sorgente.cancello = null
        inVolo.complete(Unit); eventi()
        assertEquals(listOf("apri c da 0 lunga"), motore.comandi.filter { it.startsWith("apri") })
        assertEquals(C, l.stato.value.brano)
        assertTrue(l.stato.value.inRiproduzione)
        assertEquals("il brano nuovo, ultimo, chiede la sua radio", listOf("b", "c"), sorgente.semi())
        assertEquals(listOf("a", "b", "c", "r1", "r2"), ids())
    }

    @Test fun unaRispostaArrivataDopoUnaCodaNuovaSiScarta() {
        sorgente.brani = listOf(R1, R2)
        sorgente.cancello = CompletableDeferred()
        suonaEConferma(listOf(A, B))
        suonaEConferma(listOf(C, D, E))
        sorgente.cancello!!.complete(Unit); eventi()
        assertEquals("niente brani della coda di prima", listOf("c", "d", "e"), ids())
        sorgente.cancello = null
        finisce()
        assertEquals("la coda nuova ha la sua radio", listOf("b", "e"), sorgente.semi())
        assertEquals(listOf("c", "d", "e", "r1", "r2"), ids())
    }

    @Test fun unaListaVuotaNonFaGiriDiRichieste() {
        suonaEConferma(listOf(A, B))
        assertEquals(1, sorgente.chiamate.size)
        tempo.advanceTimeBy(10 * 60_000L); eventi()
        assertEquals("si riprova solo al prossimo cambio di brano", 1, sorgente.chiamate.size)
        finisce()
        assertEquals(2, sorgente.chiamate.size)
        finisce()
        assertEquals("a coda finita una volta", 3, sorgente.chiamate.size)
        tempo.advanceTimeBy(10 * 60_000L); eventi()
        assertEquals(3, sorgente.chiamate.size)
        assertEquals(listOf("a", "b"), ids())
    }

    @Test fun colVigileInPausaLaRadioNonChiedeNiente() {
        inPausa = true
        sorgente.brani = listOf(R1)
        suonaEConferma(listOf(A, B))
        finisce(); finisce()
        l.cambiaModoRadio(ModoRadio.ARTISTA); eventi()
        assertEquals("nessuna chiamata", 0, sorgente.chiamate.size)
        assertEquals("la Coda non resta su \"Cerco…\"", false, l.ricercaRadio.value?.inCorso)
        assertEquals(listOf("a", "b"), ids())
        // "Dai preferiti" non usa la rete: vale anche con YouTube in pausa.
        l.cambiaModoRadio(ModoRadio.PREFERITI); eventi()
        assertEquals(listOf(ModoRadio.PREFERITI), sorgente.chiamate.map { it.modo })
    }

    @Test fun iBraniFattiDaUnFileNonChiedonoLaRadioAYouTube() {
        // SUONA di un file nelle cartelle di prova (W15): id "file:<percorso>", che YouTube non conosce.
        val file = Brano(Fonte.YOUTUBE_MUSIC, BraniDiProva.PREFISSO_FILE + "C:/prove/tono.wav", "tono", listOf("File locale"), null, 4, null)
        suonaEConferma(listOf(file))
        finisce()
        l.cambiaModoRadio(ModoRadio.ARTISTA); eventi()
        assertEquals("nessuna richiesta di \"next\"", 0, sorgente.chiamate.size)
        assertEquals("la Coda non resta su \"Cerco…\"", false, l.ricercaRadio.value?.inCorso)
        assertEquals(listOf(file.id), ids())
        // "Dai preferiti" non usa la rete: per lui il seme non conta.
        l.cambiaModoRadio(ModoRadio.PREFERITI); eventi()
        assertEquals(listOf(ModoRadio.PREFERITI), sorgente.chiamate.map { it.modo })
        // Un brano vero dopo il file chiede la sua radio come sempre.
        l.cambiaModoRadio(ModoRadio.GENERE); eventi()
        sorgente.chiamate.clear()
        suonaEConferma(listOf(A))
        assertEquals(listOf("a"), sorgente.semi())
    }

    @Test fun nessunaRicercaSenzaPlay() {
        l.ripristina(listOf(A, B), 1, 30_000)
        l.aggiungiInCoda(C)
        eventi()
        val altro = LettorePc(MotoreFinto(), disp, SuonoPc.GanciFinestra(null, { 0L }, null, radio))
        altro.aggiungiInCoda(listOf(D, E)); eventi()
        altro.close()
        assertEquals("ripristino e \"In coda\" su coda vuota restano senza radio", 0, sorgente.chiamate.size)
        l.playPausa(); eventi()
        assertEquals("col play sì", listOf("c"), sorgente.semi())
    }

    @Test fun ilCambioDiModoRifaLaRadioESalvaLaScelta() {
        sorgente.brani = listOf(R1, R2)
        suonaEConferma(listOf(A, B, C), 1)
        sorgente.brani = listOf(R3, C)
        l.cambiaModoRadio(ModoRadio.ARTISTA)
        assertEquals("Cerco…", true, l.ricercaRadio.value?.inCorso)
        eventi()
        assertEquals(ModoRadio.ARTISTA, salvato.value)
        val ultima = sorgente.chiamate.last()
        assertEquals("b", ultima.seme.id); assertEquals(ModoRadio.ARTISTA, ultima.modo)
        assertEquals("la radio di prima via, quella nuova senza doppioni", listOf("a", "b", "c", "r3"), ids())
        assertNull("la riga dell'attesa sparisce", l.ricercaRadio.value)
    }

    @Test fun radioDaQuestoBrano() {
        sorgente.brani = listOf(R1, R2)
        suonaEConferma(listOf(A, B, C))
        l.avviaRadio(D, ModoRadio.SCOPERTE); motore.confermaApertura(); eventi()
        assertEquals(ModoRadio.SCOPERTE, salvato.value)
        assertEquals(listOf("d"), sorgente.semi())
        assertEquals(ModoRadio.SCOPERTE, sorgente.chiamate.single().modo)
        assertEquals(listOf("d", "r1", "r2"), ids())
        assertEquals(D, l.stato.value.brano)
    }

    @Test fun senzaUnaSceltaNuovaValeQuellaSalvata() {
        salvato.value = ModoRadio.PREFERITI
        suonaEConferma(listOf(A))
        assertEquals(ModoRadio.PREFERITI, sorgente.chiamate.single().modo)
    }

    @Test fun unErroreDellaSorgenteDaUnaListaVuota() {
        val rotta = RadioPc({ _, _, _ -> error("rete giù") }, salvato, {}, disp, vigileInPausa = { false })
        var risposta: List<Brano>? = null
        rotta.aFineCoda(A, listOf(A), ModoRadio.GENERE) { risposta = it }
        eventi()
        assertEquals(emptyList<Brano>(), risposta)
        chiudiRadio(rotta)
    }

    @Test fun seLaSceltaSalvataNonSiLeggeSiRispondeVuoto() {
        val guasta = kotlinx.coroutines.flow.flow<ModoRadio> { throw java.io.IOException("file in uso") }
        val r = RadioPc(sorgente, guasta, {}, disp, vigileInPausa = { false })
        var risposta: List<Brano>? = null
        r.aFineCoda(A, listOf(A), null) { risposta = it }
        eventi()
        assertEquals(emptyList<Brano>(), risposta)
        assertTrue("nessuna ricerca", sorgente.chiamate.isEmpty())
        chiudiRadio(r)
    }

    @Test fun laChiusuraScriveLUltimaSceltaPrimaDiFinire() {
        val scritte = Collections.synchronizedList(mutableListOf<ModoRadio>())
        val r = RadioPc(sorgente, salvato, { scritte += it }, disp, vigileInPausa = { false })
        r.salvaModo(ModoRadio.PREFERITI)
        chiudiRadio(r)
        assertEquals(listOf(ModoRadio.PREFERITI), scritte)
    }

    /**
     * La radio vera del PC, senza rete: da un seme SoundCloud CostruttoreRadio dà vuoto come sul telefono; la scelta
     * va nelle Preferenze con la chiave del telefono.
     */
    @Test fun laRadioVeraDaUnSemeSoundCloudDaVuotoELaSceltaStaNellePreferenze() {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds = PreferenceDataStoreFactory.create(scope = ambito, produceFile = { File(cartella.root, "radio.preferences_pb") })
        val db = apriDatabasePc(File(cartella.root, "fonoteca.db"))
        val vera = RadioPc.delPc({ db }, Preferenze(ds))
        try {
            val prima = Rete.vigile.passate
            val seme = Brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/x/y", "Da SoundCloud", listOf("Qualcuno"), null, 200, null)
            val arrivati = CompletableDeferred<List<Brano>>()
            vera.aFineCoda(seme, listOf(seme), ModoRadio.GENERE) { arrivati.complete(it) }
            assertEquals(emptyList<Brano>(), runBlocking { withTimeout(10_000) { arrivati.await() } })
            assertEquals("nessuna richiesta a YouTube", prima, Rete.vigile.passate)
            // Prima la lettura, poi la scrittura: su Windows la prima lettura di DataStore insieme alla prima scrittura
            // può trovare il file aperto dall'altra ("utilizzato da un altro processo").
            assertEquals(ModoRadio.GENERE, runBlocking { vera.modoRadio.first() })
            vera.salvaModo(ModoRadio.ARTISTA)
            runBlocking {
                withTimeout(10_000) { vera.modoRadio.first { it == ModoRadio.ARTISTA } }
                assertEquals("ARTISTA", ds.data.first()[stringPreferencesKey("coda_modo_radio")])
            }
        } finally {
            vera.close(); db.close(); ambito.cancel()
        }
    }
}
