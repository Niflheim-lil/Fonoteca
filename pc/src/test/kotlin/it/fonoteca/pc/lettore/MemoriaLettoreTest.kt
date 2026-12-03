package it.fonoteca.pc.lettore

import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.Copia
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.pc.CopiaPc
import it.fonoteca.pc.EsitoSalvataggio
import it.fonoteca.pc.VERSIONE_PC
import it.fonoteca.player.StatoCoda
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Rete
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * La memoria del lettore del PC (W7a, L5 della mappa lettore-pc): coda e punto salvati come sul telefono (500 ms dopo
 * l'ultimo cambio, ogni 10 s di ascolto, alla pausa e alla chiusura) nel database e nel DataStore del PC, ripristino
 * senza nessuna richiesta, cronologia con le regole della W5b. LettorePc sopra il Motore finto, il suo thread e i tempi
 * su un dispatcher di prova; database e DataStore veri in una cartella temporanea. Niente rete, niente suono.
 */
class MemoriaLettoreTest {
    @get:Rule val cartella = TemporaryFolder()
    private val tempo = TestCoroutineScheduler()
    private val principale = StandardTestDispatcher(tempo)
    private lateinit var db: FonotecaDb
    private lateinit var preferenze: Preferenze
    private val aperti = mutableListOf<AutoCloseable>()

    /** Un avvio del programma: il Motore, il lettore e la sua memoria, sullo stesso database e DataStore. */
    private inner class Avvio(prefs: Preferenze = preferenze) {
        val motore = MotoreFinto()
        val scritte = mutableListOf<String>()
        val memoria = MemoriaLettore({ db }, prefs, principale, Dispatchers.IO) { synchronized(scritte) { scritte += it } }
        val lettore = LettorePc(motore, principale, object : GanciLettore {
            override fun ascolto(a: Ascolto, brano: Brano) = memoria.registra(a, brano)
        }, Random(7), orologio = { tempo.currentTime })
        private var chiuso = false

        init {
            aperti += AutoCloseable { chiudi() }
            memoria.avvia(lettore)
            // La lettura va su IO, il ripristino torna sul thread del lettore.
            val fine = System.currentTimeMillis() + 10_000
            while (!memoria.segue && System.currentTimeMillis() < fine) { tempo.runCurrent(); Thread.sleep(2) }
            assertTrue("il ripristino non è finito", memoria.segue)
        }

        fun scritte() = memoria.aspettaLeScritture().let { synchronized(scritte) { scritte.toList() } }

        /** Come SuonoPc.close alla chiusura della finestra. */
        fun chiudi() {
            if (chiuso) return
            chiuso = true
            memoria.salvaOra(); lettore.close(); memoria.close()
        }
    }

    @Before fun apri() {
        db = apriDatabasePc(File(cartella.root, "fonoteca.db"))
        preferenze = Preferenze(archivioPreferenzePc(File(cartella.root, "impostazioni.preferences_pb")))
    }

    @After fun chiudi() {
        aperti.reversed().forEach { it.close() }
        db.close()
    }

    private fun b(id: String, secondi: Int = 200) = Brano(Fonte.YOUTUBE_MUSIC, id, "Brano $id", listOf("Artista $id"), null, secondi, null)
    private val A = b("a"); private val B = b("b"); private val C = b("c"); private val D = b("d")
    private val F = Brano(Fonte.YOUTUBE_MUSIC, BraniDiProva.PREFISSO_FILE + "C:\\toni\\la.wav", "la", listOf("File locale"), null, null, null)

    private fun avanti(ms: Long) { tempo.advanceTimeBy(ms); tempo.runCurrent() }
    private fun codaSalvata() = runBlocking { db.coda().voci().map { it.chiaveBrano } }
    private fun puntoSalvato() = runBlocking { preferenze.posizioneCoda() }
    private fun ascolti() = runBlocking { db.copia().ascolti() }

    // ---------------------------------------------------------------- Salvataggio

    @Test fun codaEIndiceSiSalvanoMezzoSecondoDopoLUltimoCambio() {
        val p = Avvio()
        p.lettore.suona(listOf(A, B, C), 1); p.motore.confermaApertura(); tempo.runCurrent()
        avanti(400)
        p.lettore.aggiungiInCoda(D); tempo.runCurrent()
        avanti(499)
        assertEquals("più cambi ravvicinati, ancora niente", emptyList<String>(), p.scritte())
        p.motore.posizione(1_500); tempo.runCurrent()
        avanti(1)
        assertEquals("un solo salvataggio", listOf("coda"), p.scritte())
        assertEquals("«In coda» va subito dopo il brano in ascolto", listOf("yt:a", "yt:b", "yt:d", "yt:c"), codaSalvata())
        assertEquals(1 to 1_500L, puntoSalvato())
        // Anche il solo cambio di brano si salva (sul telefono lo fa Media3 preparando il brano nuovo).
        p.lettore.successivo(); p.motore.confermaApertura(); tempo.runCurrent()
        avanti(500)
        assertEquals(listOf("coda", "coda"), p.scritte())
        assertEquals(2 to 0L, puntoSalvato())
    }

    @Test fun ilPuntoSiSalvaOgniDieciSecondiDiAscoltoEAllaPausa() {
        val p = Avvio()
        p.lettore.suona(listOf(A, B), 0); p.motore.confermaApertura(); tempo.runCurrent()
        avanti(500)
        assertEquals(listOf("coda"), p.scritte())
        p.motore.posizione(9_000); tempo.runCurrent()
        avanti(9_000)
        assertEquals("non ancora 10 s di ascolto", listOf("coda"), p.scritte())
        p.motore.posizione(10_000); tempo.runCurrent()
        avanti(500)
        assertEquals(listOf("coda", "posizione"), p.scritte())
        assertEquals(0 to 10_000L, puntoSalvato())
        p.motore.posizione(12_300); tempo.runCurrent()
        p.lettore.playPausa(); tempo.runCurrent()
        assertEquals("la pausa salva subito il punto", listOf("coda", "posizione", "posizione"), p.scritte())
        assertEquals(0 to 12_300L, puntoSalvato())
        avanti(60_000)
        assertEquals("in pausa non si salva", 3, p.scritte().size)
        // Il conto dei 10 s riprende da dove era: sono di ascolto, non di orologio.
        p.lettore.playPausa(); tempo.runCurrent()
        avanti(250 * 39)
        assertEquals(3, p.scritte().size)
        avanti(250)
        assertEquals(listOf("coda", "posizione", "posizione", "posizione"), p.scritte())
    }

    @Test fun allaChiusuraSiSalvaTuttoPrimaCheIlMotoreSiChiuda() {
        val p = Avvio()
        p.lettore.suona(listOf(A, B, C), 2); p.motore.confermaApertura(); tempo.runCurrent()
        p.motore.posizione(3_200); tempo.runCurrent()
        p.chiudi()
        assertEquals("salvato senza aspettare i 500 ms", listOf("yt:a", "yt:b", "yt:c"), codaSalvata())
        assertEquals(2 to 3_200L, puntoSalvato())
    }

    // ---------------------------------------------------------------- Ripristino

    @Test fun chiusoERiapertoRitrovaCodaBranoEPuntoSenzaNessunaRichiesta() {
        val primo = Avvio()
        primo.lettore.suona(listOf(A, B, C), 1); primo.motore.confermaApertura(); tempo.runCurrent()
        primo.motore.posizione(42_000); tempo.runCurrent()
        primo.chiudi()

        val richiestePrima = Rete.vigile.passate
        val secondo = Avvio()
        assertTrue("niente al Motore, niente indirizzi: ${secondo.motore.comandi}", secondo.motore.comandi.isEmpty())
        assertEquals(richiestePrima, Rete.vigile.passate)
        assertEquals(listOf("a", "b", "c"), secondo.lettore.coda.value.brani.map { it.id })
        assertEquals(1, secondo.lettore.coda.value.indice)
        val s = secondo.lettore.stato.value
        assertEquals(B, s.brano)
        assertEquals(42_000L, s.posizioneMs)
        assertFalse("la barra lo mostra in pausa", s.inRiproduzione)
        avanti(5_000)
        assertTrue("ripristinare non riscrive niente", secondo.scritte().isEmpty())
        // Il brano ripristinato è già quello attivo: toccarlo fa solo play dal punto salvato.
        secondo.lettore.suona(listOf(B))
        assertEquals(listOf("apri b da 42000"), secondo.motore.comandi)
        assertEquals(listOf("a", "b", "c"), secondo.lettore.coda.value.brani.map { it.id })
    }

    @Test fun unSalvataggioRovinatoNonFermaLAvvioENonCancellaLaCoda() {
        runBlocking {
            db.brani().inserisciSeMancano(listOf(A.entita(), B.entita()))
            db.coda().sostituisci(listOf("yt:a", "yt:b"))
        }
        val rovinato = File(cartella.root, "rovinato.preferences_pb").apply { writeBytes(ByteArray(32) { 0xFF.toByte() }) }
        val p = Avvio(Preferenze(archivioPreferenzePc(rovinato)))
        assertTrue("si parte con la coda vuota", p.lettore.coda.value.brani.isEmpty())
        assertNull(p.lettore.stato.value.brano)
        assertTrue(p.motore.comandi.isEmpty())
        p.chiudi()
        assertEquals("la coda che non si è letta resta dov'era", listOf("yt:a", "yt:b"), codaSalvata())
    }

    @Test fun senzaNienteDaRipristinareSiParteVuotiESiSalvaSoloDopoUnCambio() {
        val p = Avvio()
        assertTrue(p.lettore.coda.value.brani.isEmpty())
        avanti(20_000)
        p.chiudi()
        assertTrue(p.scritte().isEmpty())
        assertTrue(codaSalvata().isEmpty())
    }

    @Test fun iBraniSparitiSiScartanoComeSulTelefono() = runBlocking {
        val noti = mapOf("yt:a" to A, "yt:b" to B, "yt:c" to C)
        val r = CodaSalvata.daRipristinare(listOf("yt:a", "yt:x", "yt:b", "yt:y", "yt:c"), { noti[it] }, 4, -5)!!
        assertEquals(listOf(A, B, C), r.brani)
        assertEquals("l'indice salvato riportato dentro la coda, come coerceIn del telefono", 2, r.indice)
        assertEquals(0L, r.posizioneMs)
        assertNull("nessun brano rimasto: coda vuota", CodaSalvata.daRipristinare(listOf("yt:x"), { noti[it] }, 0, 1000))
    }

    @Test fun iBraniFattiDaUnFileNonEntranoNellaCodaSalvata() {
        assertEquals(CodaSalvata.Salvataggio(listOf(A, B), 1, 0), CodaSalvata.daSalvare(StatoCoda(listOf(A, F, B), 1), 7_000))
        assertEquals(CodaSalvata.Salvataggio(listOf(A, B), 1, 7_000), CodaSalvata.daSalvare(StatoCoda(listOf(A, F, B), 2), 7_000))
        assertEquals(CodaSalvata.Salvataggio(listOf(A), 0, 0), CodaSalvata.daSalvare(StatoCoda(listOf(A, F), 1), 7_000))
        assertEquals(CodaSalvata.Salvataggio(emptyList(), 0, 0), CodaSalvata.daSalvare(StatoCoda(listOf(F), 0), 7_000))
    }

    // ---------------------------------------------------------------- Cronologia

    @Test fun gliAscoltiFinisconoNelDatabaseUnaRigaPerAscolto() {
        val p = Avvio()
        p.lettore.suona(listOf(A, B, C, D), 0); p.motore.confermaApertura(); tempo.runCurrent()
        // A: 4,999 s, sotto la soglia.
        p.motore.posizione(4_999); tempo.runCurrent(); avanti(2_000)
        p.lettore.successivo(); p.motore.confermaApertura(); tempo.runCurrent()
        // B: finito da solo a 40 s, completato.
        p.motore.posizione(40_000); tempo.runCurrent(); avanti(2_000)
        p.motore.finisceDaSolo(); tempo.runCurrent()
        // C: Successivo col brano già detto al Motore, che passa anche da solo prima di leggere il comando.
        p.motore.posizione(20_000); tempo.runCurrent(); avanti(2_000)
        p.lettore.successivo(); p.motore.passa(D); p.motore.confermaApertura(); tempo.runCurrent()
        // D: 12 s, in ascolto alla chiusura (come il servizio del telefono che si ferma: non completato).
        p.motore.posizione(12_000); tempo.runCurrent(); avanti(2_000)
        p.chiudi()
        p.lettore.close()
        val righe = ascolti().map { Triple(it.chiaveBrano, it.secondi, it.saltato) }
        assertEquals(listOf(Triple("yt:b", 40, false), Triple("yt:c", 20, true), Triple("yt:d", 12, true)), righe)
    }

    @Test fun saltatoSeLasciatoPrimaDiTrentaSecondiEDiMetaBrano() {
        val p = Avvio()
        val corto = b("corto", 50)
        p.lettore.suona(listOf(corto, A, B), 0); p.motore.confermaApertura(); tempo.runCurrent()
        // 26 s di un brano di 50: oltre metà brano, non saltato anche se sotto i 30 s.
        p.motore.posizione(26_000); tempo.runCurrent(); avanti(2_000)
        p.lettore.successivo(); p.motore.confermaApertura(); tempo.runCurrent()
        // 30 s di un brano di 200: non saltato.
        p.motore.posizione(30_000); tempo.runCurrent(); avanti(2_000)
        p.lettore.successivo(); p.motore.confermaApertura(); tempo.runCurrent()
        // 29 s di un brano di 200: saltato.
        p.motore.posizione(29_000); tempo.runCurrent(); avanti(2_000)
        p.chiudi()
        assertEquals(listOf("yt:corto" to false, "yt:a" to false, "yt:b" to true), ascolti().map { it.chiaveBrano to it.saltato })
    }

    @Test fun laHomeVedeGliAscoltiDelPc() {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val visti = mutableListOf<List<String>>()
            ambito.launch { db.ascolti().recenti(20).collect { r -> synchronized(visti) { visti += r.map { it.chiave } } } }
            val p = Avvio()
            p.lettore.suona(listOf(A, B), 0); p.motore.confermaApertura(); tempo.runCurrent()
            p.motore.posizione(8_000); tempo.runCurrent(); avanti(2_000)
            p.lettore.successivo(); p.motore.confermaApertura(); tempo.runCurrent()
            p.scritte()
            val fine = System.currentTimeMillis() + 10_000
            while (synchronized(visti) { visti.lastOrNull() } != listOf("yt:a") && System.currentTimeMillis() < fine) Thread.sleep(10)
            assertEquals("Ascoltati di recente si aggiorna da solo", listOf("yt:a"), synchronized(visti) { visti.last() })
        } finally {
            ambito.cancel()
        }
    }

    @Test fun iBraniFattiDaUnFileNonEntranoInCronologia() {
        val p = Avvio()
        p.lettore.suona(listOf(F, A), 0); p.motore.confermaApertura(); tempo.runCurrent()
        p.motore.posizione(20_000); tempo.runCurrent(); avanti(2_000)
        p.lettore.successivo(); p.motore.confermaApertura(); tempo.runCurrent()
        p.chiudi()
        assertTrue(ascolti().isEmpty())
        assertEquals(listOf("yt:a"), codaSalvata())
        assertTrue("il file non diventa un brano della libreria", runBlocking { db.brani().trova(F.chiave()) } == null)
    }

    /**
     * Stranezza del telefono, fissata e non corretta (da decidere con Claudio): dopo il ripristino il campione dei 2 s
     * prende come punto più avanti quello salvato, quindi cambiando brano senza aver suonato, o chiudendo il programma,
     * finisce in cronologia un ascolto con quei secondi. Prima del primo campione (2 s) invece niente.
     */
    @Test fun stranezzaDopoIlRipristinoIlPuntoSalvatoContaComeAscoltato() {
        val primo = Avvio()
        primo.lettore.suona(listOf(A, B, C), 1); primo.motore.confermaApertura(); tempo.runCurrent()
        primo.motore.posizione(42_000); tempo.runCurrent()
        primo.chiudi()
        val dopoIlPrimo = ascolti().size

        val secondo = Avvio()
        avanti(2_000)
        secondo.lettore.successivo(); tempo.runCurrent()
        assertTrue("senza play nessuna richiesta", secondo.motore.comandi.isEmpty())
        secondo.scritte()
        val nuovo = ascolti().drop(dopoIlPrimo).single()
        assertEquals("yt:b", nuovo.chiaveBrano)
        assertEquals(42, nuovo.secondi)
        assertFalse(nuovo.saltato)
        // C, appena diventato il brano in ascolto, ha il suo campione a 0: chiudendo non si scrive niente.
        avanti(2_000)
        secondo.chiudi()
        assertEquals(dopoIlPrimo + 1, ascolti().size)
    }

    /** La stessa stranezza alla chiusura: ogni apertura e chiusura senza play aggiunge un ascolto del brano ripristinato. */
    @Test fun stranezzaAprireEChiudereSenzaSuonareScriveUnAscoltoOgniVolta() {
        val primo = Avvio()
        primo.lettore.suona(listOf(A, B), 1); primo.motore.confermaApertura(); tempo.runCurrent()
        primo.motore.posizione(42_000); tempo.runCurrent()
        primo.chiudi()
        assertTrue("al primo giro nessun campione: niente", ascolti().isEmpty())
        repeat(2) { volta ->
            val p = Avvio()
            assertEquals(B, p.lettore.stato.value.brano)
            avanti(2_000)
            p.chiudi()
            assertTrue(p.motore.comandi.isEmpty())
            assertEquals(volta + 1, ascolti().size)
            assertEquals("yt:b" to 42, ascolti().last().let { it.chiaveBrano to it.secondi })
        }
    }

    @Test fun primaDelPrimoCampioneUnRipristinoNonScriveNiente() {
        val primo = Avvio()
        primo.lettore.suona(listOf(A, B), 0); primo.motore.confermaApertura(); tempo.runCurrent()
        primo.motore.posizione(30_000); tempo.runCurrent()
        primo.chiudi()
        val prima = ascolti().size
        val secondo = Avvio()
        avanti(1_999)
        secondo.lettore.successivo(); tempo.runCurrent()
        secondo.chiudi()
        assertEquals(prima, ascolti().size)
    }

    // ---------------------------------------------------------------- Copia di sicurezza

    @Test fun gliAscoltiDelPcEntranoNellaCopia() = runBlocking {
        val p = Avvio()
        p.lettore.suona(listOf(A, B), 0); p.motore.confermaApertura(); tempo.runCurrent()
        p.motore.posizione(65_000); tempo.runCurrent(); avanti(2_000)
        p.lettore.successivo(); p.motore.confermaApertura(); tempo.runCurrent()
        p.scritte()
        val file = File(cartella.root, "copia.json")
        val esito = CopiaPc({ db }, cartella.root, VERSIONE_PC).salva(file)
        assertTrue(esito is EsitoSalvataggio.Fatto)
        val copia = Copia.leggi(file.readText()).first!!
        val a = copia.ascolti.single()
        assertEquals("yt:a", a.chiaveBrano); assertEquals(65, a.secondi); assertFalse(a.saltato)
        assertTrue("con il suo brano fra quelli conosciuti", copia.brani.any { it.chiave == "yt:a" })
    }
}
