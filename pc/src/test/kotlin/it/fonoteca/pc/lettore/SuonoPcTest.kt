package it.fonoteca.pc.lettore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.chiave
import it.fonoteca.pc.suono.BancoMotore
import it.fonoteca.pc.suono.LineaFinta
import it.fonoteca.pc.suono.MotivoFermata
import it.fonoteca.pc.suono.Motore
import it.fonoteca.pc.suono.RisolutoreAudio
import it.fonoteca.pc.suono.Sorgente
import it.fonoteca.sorgenti.Brano
import org.junit.Assert.assertFalse
import it.fonoteca.ui.tema.ImpostazioniAspetto
import it.fonoteca.ui.tema.ModoAspetto
import it.fonoteca.ui.tema.MotoreTemi
import it.fonoteca.ui.tema.TipoRotazione
import java.io.File
import java.util.Collections
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import it.fonoteca.sorgenti.ModoRadio
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Il suono della finestra montato come in Main (L4 della mappa lettore-pc): LettorePc sul Motore vero con l'uscita
 * finta e toni WAV locali, un thread "principale" di prova al posto di quello di Swing. Niente rete, niente casse.
 */
class SuonoPcTest {
    @get:Rule val cartella = TemporaryFolder()
    private lateinit var banco: BancoMotore
    private val esecutore = Executors.newSingleThreadExecutor { r -> Thread(r, PRINCIPALE).apply { isDaemon = true } }
    private val principale = esecutore.asCoroutineDispatcher()
    private val ambito = CoroutineScope(SupervisorJob() + principale)

    companion object { private const val PRINCIPALE = "prova-principale" }

    @Before fun prepara() {
        assumeTrue("ffmpeg.exe c'è solo per Windows", System.getProperty("os.name").startsWith("Windows"))
        banco = BancoMotore(cartella)
    }

    @After fun chiudi() {
        ambito.cancel()
        esecutore.shutdownNow()
        if (::banco.isInitialized) banco.close()
    }

    private fun tono(id: String, secondi: Int, hz: Int = 440) =
        BancoMotore.brano(id, secondi).also { banco.suonabile(id, banco.tono(id, hz, secondi), secondi * 1000L) }

    private fun suono(volume: Int = 100, salva: (Int) -> Unit = {}) =
        SuonoPc(Motore({ LineaFinta() }, banco.risolutore, "Brotify-prova", principale), principale, volume, salva)

    private fun <T> sulPrincipale(azione: () -> T): T = esecutore.submit(Callable(azione)).get()

    private fun aspetta(cosa: String, massimoMs: Long = 20_000, condizione: () -> Boolean) {
        val fine = System.currentTimeMillis() + massimoMs
        while (!condizione() && System.currentTimeMillis() < fine) Thread.sleep(20)
        assertTrue("non è successo in tempo: $cosa", condizione())
    }

    // Con le asserzioni accese le coroutine aggiungono " @coroutine#n" al nome del thread.
    private fun sulPrincipale() = Thread.currentThread().name.startsWith(PRINCIPALE)

    @Test fun statoECambiSulThreadPrincipaleLaPosizioneQuattroVolteAlSecondoUnCambioPerBrano() {
        val a = tono("a", 4); val b = tono("b", 2, 550)
        val s = suono()
        val fuori = Collections.synchronizedList(mutableListOf<String>())
        val cambi = Collections.synchronizedList(mutableListOf<String?>())
        val posizioni = Collections.synchronizedList(mutableListOf<Pair<Long, Long>>())
        sulPrincipale { s.lettore.alCambioBrano += { b -> if (!sulPrincipale()) fuori += "cambio"; cambi += b?.id } }
        ambito.launch {
            s.lettore.stato.collect { st ->
                if (!sulPrincipale()) fuori += "stato"
                if (st.brano?.id == "a") posizioni += System.nanoTime() / 1_000_000 to st.posizioneMs
            }
        }
        sulPrincipale { s.lettore.suona(listOf(a, b), 0) }
        aspetta("b suona") { sulPrincipale { s.lettore.stato.value.let { it.brano?.id == "b" && it.posizioneMs > 500 } } }
        assertEquals("un solo cambio per brano", listOf("a", "b"), cambi.toList())
        assertTrue("stato e cambi fuori dal thread principale: $fuori", fuori.isEmpty())
        // Due secondi pieni dentro "a", lontano da apertura e passaggio: la posizione cambia circa 8 volte.
        val inizio = posizioni.first { it.second > 0 }.first
        val finestra = posizioni.filter { it.first in inizio + 500..inizio + 2500 }.map { it.second }.distinct()
        assertTrue("posizioni in 2 s: ${finestra.size} $finestra", finestra.size in 6..10)
        s.close()
    }

    @Test fun ilCambioDellaLinguettaDellaRadioNonRestaSuCerco() {
        val a = tono("a", 6)
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(a), 0) }
        aspetta("a suona") { sulPrincipale { s.lettore.stato.value.brano?.id == "a" } }
        sulPrincipale { s.lettore.cambiaModoRadio(ModoRadio.ARTISTA) }
        aspetta("la ricerca finisce") { sulPrincipale { s.lettore.ricercaRadio.value?.inCorso != true } }
        aspetta("la linguetta resta quella scelta") { runBlocking { s.lettore.modoRadio.first() } == ModoRadio.ARTISTA }
        s.close()
    }

    @Test fun iTemiAOgniBranoCambianoAlSecondoBrano() {
        val a = tono("a", 2); val b = tono("b", 2, 550)
        val ds = PreferenceDataStoreFactory.create(scope = ambito, produceFile = { File(cartella.root, "impostazioni.preferences_pb") })
        val temi = MotoreTemi(Preferenze(ds), ambito)
        val s = suono()
        sulPrincipale {
            temi.aggiorna(ImpostazioniAspetto(modo = ModoAspetto.ROTAZIONE, tipo = TipoRotazione.BRANO))
            s.collegaTemi(temi)
        }
        val primo = temi.tema.value
        sulPrincipale { s.lettore.suona(listOf(a, b), 0) }
        aspetta("a suona") { sulPrincipale { s.lettore.stato.value.posizioneMs } > 300 }
        assertEquals("il primo brano tiene il tema dell'apertura", primo, temi.tema.value)
        aspetta("b in ascolto") { sulPrincipale { s.lettore.stato.value.brano?.id } == "b" }
        aspetta("tema cambiato") { temi.tema.value != primo }
        assertNotEquals(primo, temi.tema.value)
        s.close()
    }

    @Test fun ilVolumeArrivaAlMotoreESiSalva() {
        val salvati = mutableListOf<Int>()
        val s = suono(volume = 47) { salvati += it }
        assertEquals("il volume salvato vale subito, senza riscriverlo", 47, s.motore.volume)
        assertTrue(salvati.isEmpty())
        s.volume.alza()
        assertEquals(50, s.motore.volume)
        s.volume.abbassa(); s.volume.abbassa()
        assertEquals(40, s.motore.volume)
        assertEquals(listOf(50, 45, 40), salvati)
        s.close()
    }

    @Test fun allaChiusuraNonRestaNienteDiVivo() {
        val prima = filiDelSuono()
        val s = suono()
        sulPrincipale { s.lettore.suona(listOf(tono("a", 6)), 0) }
        aspetta("suona") { sulPrincipale { s.lettore.stato.value.posizioneMs } > 500 }
        assertTrue("FFmpeg è partito", banco.ffmpegFigli() > 0)
        assertTrue("il thread dell'audio c'è", filiDelSuono().any { it.name == "brotify-audio" })
        s.close()
        aspetta("thread del suono chiusi", 5_000) { (filiDelSuono() - prima).isEmpty() }
        aspetta("FFmpeg chiuso", 5_000) { banco.ffmpegFigli() == 0L }
    }

    /**
     * W7a dal vivo: un brano della libreria servito da un tono locale suona, alla chiusura coda, punto e ascolto sono
     * scritti; riaperto sulla stessa cartella torna fermo al suo punto senza chiedere nessun indirizzo e senza FFmpeg.
     */
    @Test fun chiusoERiapertoTornaFermoSenzaRichiesteEConLAscoltoInCronologia() {
        val db = apriDatabasePc(File(cartella.root, "fonoteca.db"))
        try {
            val prefs = Preferenze(PreferenceDataStoreFactory.create(scope = ambito, produceFile = { File(cartella.root, "memoria.preferences_pb") }))
            val brano = BancoMotore.brano("dalla-libreria", 12)
            val diProva = BraniDiProva.conFileLocali(banco.risolutore).apply { serviDaFile(brano.chiave(), banco.tono("tono", 440, 12)) }
            val chiesti = Collections.synchronizedList(mutableListOf<String>())
            val contato = object : RisolutoreAudio {
                override fun risolvi(brano: Brano): Sorgente { chiesti += brano.id; return diProva.risolvi(brano) }
                override fun dimentica(brano: Brano) = diProva.dimentica(brano)
            }
            fun avvio() = SuonoPc(Motore({ LineaFinta() }, contato, "Brotify-prova", principale), principale,
                memoria = MemoriaLettore({ db }, prefs, principale))

            val primo = avvio()
            sulPrincipale { primo.lettore.suona(listOf(brano), 0) }
            aspetta("oltre i 6 s") { sulPrincipale { primo.lettore.stato.value.posizioneMs } > 6_000 }
            Thread.sleep(2_100) // almeno un campione della cronologia oltre i 6 s
            val punto = sulPrincipale { primo.lettore.stato.value.posizioneMs }
            primo.close()
            assertEquals(listOf("dalla-libreria"), chiesti.toList())
            val riga = runBlocking { db.copia().ascolti() }.single()
            assertEquals(brano.chiave(), riga.chiaveBrano)
            assertTrue("secondi ${riga.secondi}", riga.secondi in 6..9)

            val ffmpegPrima = banco.ffmpegFigli()
            val secondo = avvio()
            aspetta("coda ripristinata") { sulPrincipale { secondo.lettore.stato.value.brano?.id } == "dalla-libreria" }
            val s = sulPrincipale { secondo.lettore.stato.value }
            assertFalse("in pausa", s.inRiproduzione)
            assertTrue("il punto di prima (${s.posizioneMs} contro $punto)", s.posizioneMs in punto - 1_000..punto + 1_000)
            Thread.sleep(500)
            assertEquals("nessun indirizzo chiesto prima del play", 1, chiesti.size)
            assertEquals("nessun FFmpeg prima del play", ffmpegPrima, banco.ffmpegFigli())
            secondo.close()
        } finally {
            db.close()
        }
    }

    private fun filiDelSuono(): Set<Thread> =
        Thread.getAllStackTraces().keys.filter { it.isAlive && (it.name.startsWith("brotify-") || it.name.startsWith("ffmpeg-")) }.toSet()

    @Test fun lAvvisoDellaFermata() {
        assertEquals("Tre brani di fila non si aprono: mi fermo qui. Premi play per riprovare.", SuonoPc.testoFermata(MotivoFermata.TRE_BRANI_ROTTI, 0, 1000))
        assertEquals("YouTube ha chiesto una pausa a questa rete: riprova fra qualche minuto.", SuonoPc.testoFermata(MotivoFermata.YOUTUBE_IN_PAUSA, 0, 1000))
        val fino = java.util.Calendar.getInstance().apply { set(2026, 11, 3, 21, 7, 0) }.timeInMillis
        assertEquals("YouTube ha chiesto una pausa a questa rete: riprova dopo le 21:07.", SuonoPc.testoFermata(MotivoFermata.YOUTUBE_IN_PAUSA, fino, fino - 60_000))
        assertEquals("Uscita audio non disponibile: controlla cuffie o casse e premi play.", SuonoPc.testoFermata(MotivoFermata.USCITA_AUDIO, 0, 1000))
    }

    @Test fun leCasseVereSoloNellaCartellaVeraOAMano() {
        val roaming = cartella.newFolder("roaming")
        val vera = File(roaming, "Brotify"); val prova = File(roaming, "Brotify-prova")
        assertTrue(SuonoPc.casseVere(vera, null, roaming.path))
        assertTrue(!SuonoPc.casseVere(prova, null, roaming.path))
        assertTrue(SuonoPc.casseVere(prova, "sì", roaming.path))
        assertTrue(!SuonoPc.casseVere(vera, "NO", roaming.path))
        assertTrue("senza casse vere l'uscita è quella finta", SuonoPc.uscita(false)() is LineaFinta)
    }
}
