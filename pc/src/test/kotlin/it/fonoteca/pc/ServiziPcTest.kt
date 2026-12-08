package it.fonoteca.pc

import it.fonoteca.account.StatoSoundCloud
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.pc.ui.AvvisiFinestra
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.ImpostazioniAspetto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class ServiziPcTest {
    @get:Rule val cartelle = TemporaryFolder()

    companion object {
        /** MotoreHome crea il suo YouTubeMusic: la rete si blocca prima, qualunque sia l'ordine delle prove. */
        @BeforeClass @JvmStatic fun bloccaRete() = ReteBloccata.installa()
    }

    @Test fun cartellaPredefinitaBrotifyProvaMaiQuellaVera() {
        assertEquals(File("C:\\Utenti\\x\\AppData\\Roaming", "Brotify-prova"), cartellaDati(null, "C:\\Utenti\\x\\AppData\\Roaming"))
        assertEquals(File("C:\\Utenti\\x\\AppData\\Roaming", "Brotify-prova"), cartellaDati("  ", "C:\\Utenti\\x\\AppData\\Roaming"))
        assertEquals(File("D:\\dati brotify"), cartellaDati("D:\\dati brotify", "C:\\Utenti\\x\\AppData\\Roaming"))
        assertEquals("Brotify-prova", cartellaDati(null, null).name)
    }

    /** Fase 4: Brotify.exe installato usa la cartella vera; -Dbrotify.dati (o --dati=) vince anche lì. */
    @Test fun cartellaDiBrotifyInstallato() {
        val roaming = "C:\\Utenti\\x\\AppData\\Roaming"
        assertEquals(File(roaming, "Brotify"), cartellaDati(null, roaming, installato = true))
        assertEquals(File(roaming, "Brotify"), cartellaDati(" ", roaming, installato = true))
        assertEquals(File("D:\\prova"), cartellaDati("D:\\prova", roaming, installato = true))
        assertEquals(File(roaming, "Brotify-prova"), cartellaDati(null, roaming, installato = false))
        // Le prove non sono mai "installate": senza proprietà la cartella resta quella di prova.
        assertEquals(File(roaming, "Brotify-prova"), cartellaDati(null, roaming))
        assertTrue(eCartellaVera(cartellaDati(null, roaming, installato = true), roaming))
    }

    /** Fase 4: la versione arriva dal build (la stessa del rilascio del telefono), non più scritta a mano. */
    @Test fun versioneDalBuild() {
        assertEquals(System.getenv("FONOTECA_VERSION_NAME") ?: "0.0.0-sviluppo", VERSIONE_PC)
    }

    @Test fun copertineDellaProvaSeparateDaQuelleVere() {
        val cache = File("C:\\Utenti\\x\\AppData\\Local\\Brotify")
        assertEquals(File(cache, "copertine"), cartellaCopertine(File("C:\\Utenti\\x\\AppData\\Roaming\\Brotify"), cache))
        assertEquals(File(cache, "copertine-prova"), cartellaCopertine(File("C:\\Utenti\\x\\AppData\\Roaming\\Brotify-prova"), cache))
        assertEquals(File(cache, "copertine-prova"), cartellaCopertine(File("C:\\Utenti\\x\\AppData\\Roaming\\Brotify-prova\\W1c-1"), cache))
    }

    @Test fun databaseEPreferenzeApertiUnaVoltaNellaCartellaDeiDati() = runBlocking {
        val cartella = cartelle.newFolder("dati")
        ServiziPc(cartella, rete = OsservatoreRete { AutoCloseable {} }).use { s ->
            assertSame(s.db, s.db)
            assertSame(s.preferenze, s.preferenze)
            assertSame(s.temi, s.temi)
            assertSame(s.libreria, s.libreria)
            assertSame(s.home, s.home)
            assertEquals(cartella, s.cartellaDati)
            assertNull(s.scaricamenti)
            // Dalla fase 3 l'importatore dei link è il lavoro dell'importazione del PC.
            assertSame(s.importazione, s.importatoreSpotify)
            assertFalse(s.account.stato.value.collegato)
            assertEquals(VERSIONE_PC, s.versione)

            // Il DataStore scrive e rilegge lo stesso file; un secondo DataStore sullo stesso file si romperebbe qui.
            s.preferenze.salvaAspetto(ImpostazioniAspetto(temaFisso = IdTema.SEGNALE, riduciAnimazioni = true))
            assertEquals(IdTema.SEGNALE, s.preferenze.aspetto.first().temaFisso)
            assertTrue(File(cartella, "impostazioni.preferences_pb").isFile)

            assertEquals(0, s.db.ascolti().quanti())
            assertTrue(File(cartella, "fonoteca.db").isFile)

            // Il tema dell'apertura: senza, la finestra resterebbe sul fondo scuro.
            s.avvia()
            s.temi.pronto.first { it }
            assertEquals(IdTema.SEGNALE, s.temi.tema.value)
        }
    }

    /**
     * W12b: SoundCloud del PC legge e scrive soundcloud.json nella cartella dei dati; Scollega lo toglie, e toglie le
     * playlist arrivate da SoundCloud in un lavoro sul database. Quel lavoro si aspetta prima di chiudere i servizi:
     * chiudendo il database mentre lavora, la sua eccezione arrivava come "non catturata" alla prova dopo (runTest).
     */
    @Test fun soundCloudDalFileDellaCartellaDeiDati() = runBlocking {
        val cartella = cartelle.newFolder("dati")
        ServiziPc(cartella, rete = OsservatoreRete { AutoCloseable {} }).use { s ->
            assertSame(s.soundCloud, s.soundCloud)
            assertEquals(StatoSoundCloud(), s.soundCloud.stato.value)
        }
        val file = File(cartella, "soundcloud.json")
        ArchivioSoundCloudPc(file).apply { salvaProfilo("SoundCloud", "https://soundcloud.com/soundcloud", 193L); salvaConteggi(870, 18) }
        ServiziPc(cartella, rete = OsservatoreRete { AutoCloseable {} }).use { s ->
            assertEquals(StatoSoundCloud("SoundCloud", "https://soundcloud.com/soundcloud", 870, 18), s.soundCloud.stato.value)
            s.db.playlist().crea(PlaylistEntita(nome = "Mi piace su SoundCloud", origine = "soundcloud", creataIl = 1, modificataIl = 1,
                seguita = true, idEsterno = "sc:mi_piace:193"))
            s.soundCloud.scollega()
            assertEquals(StatoSoundCloud(), s.soundCloud.stato.value)
            assertFalse(file.exists())
            withTimeout(10_000) { s.ambito.coroutineContext.job.children.toList().forEach { it.join() } }
            assertNull(s.db.playlist().perIdEsterno("sc:mi_piace:193"))
        }
    }

    /**
     * Un lavoro dei servizi ancora dentro il database quando Brotify si chiude (come la DELETE di Scollega già partita,
     * che l'annullamento non ferma a metà): close() lo aspetta e poi chiude il database, senza "Database is closed".
     */
    @Test fun laChiusuraAspettaIlLavoroInCorsoSulDatabase() {
        val cartella = cartelle.newFolder("dati")
        val s = ServiziPc(cartella, rete = OsservatoreRete { AutoCloseable {} })
        runBlocking {
            s.db.playlist().crea(PlaylistEntita(nome = "Mi piace su SoundCloud", origine = "soundcloud", creataIl = 1, modificataIl = 1,
                seguita = true, idEsterno = "sc:mi_piace:193"))
        }
        val iniziato = CountDownLatch(1)
        val errore = AtomicReference<Throwable?>()
        val lavoro = s.ambito.launch(Dispatchers.IO) {
            withContext(NonCancellable) {
                iniziato.countDown()
                Thread.sleep(500)
                try { s.db.playlist().eliminaDaSoundCloud() } catch (e: Throwable) { errore.set(e) }
            }
        }
        assertTrue(iniziato.await(10, TimeUnit.SECONDS))
        val ms = misuraMs { s.close() }
        assertTrue("il lavoro doveva finire prima della chiusura del database", lavoro.isCompleted)
        assertNull(errore.get())
        assertTrue("chiusura di $ms ms", ms < 3_000)
        ServiziPc(cartella, rete = OsservatoreRete { AutoCloseable {} }).use { r ->
            assertNull(runBlocking { r.db.playlist().perIdEsterno("sc:mi_piace:193") })
        }
    }

    /** Un lavoro che non si ferma non tiene aperto Brotify: passata l'attesa il database si chiude comunque. */
    @Test fun laChiusuraNonAspettaOltreIlLimite() {
        val s = ServiziPc(cartelle.newFolder("dati"), rete = OsservatoreRete { AutoCloseable {} }, attesaChiusuraMs = 200)
        s.db
        val iniziato = CountDownLatch(1)
        val lavoro = s.ambito.launch(Dispatchers.IO) { withContext(NonCancellable) { iniziato.countDown(); Thread.sleep(2_000) } }
        assertTrue(iniziato.await(10, TimeUnit.SECONDS))
        val ms = misuraMs { s.close() }
        assertTrue("chiusura di $ms ms", ms in 150..1_500)
        assertFalse(lavoro.isCompleted)
        runBlocking { lavoro.join() }
    }

    /** Senza lavori lenti (solo quelli che si fermano subito, come il tema dell'apertura) la chiusura non aspetta. */
    @Test fun laChiusuraSenzaLavoriInCorsoNonSiAllunga() = runBlocking {
        val s = ServiziPc(cartelle.newFolder("dati"), rete = OsservatoreRete { AutoCloseable {} })
        s.avvia()
        s.temi.pronto.first { it }
        assertEquals(0, s.db.ascolti().quanti())
        val ms = misuraMs { s.close() }
        assertTrue("chiusura di $ms ms", ms < 1_000)
    }

    private fun misuraMs(azione: () -> Unit): Long {
        val inizio = System.nanoTime()
        azione()
        return (System.nanoTime() - inizio) / 1_000_000
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun reteCheTornaSoloAlPassaggioDaGiuASu() = runTest {
        var attiva = true
        var chiamate = 0
        val osservatore = OsservatoreRetePc(backgroundScope, intervalloMs = 1_000) { attiva }
        val avviso = osservatore.allaRiconnessione { chiamate++ }
        runCurrent()
        advanceTimeBy(3_500)
        assertEquals(0, chiamate)
        attiva = false
        advanceTimeBy(2_000)
        assertEquals(0, chiamate)
        attiva = true
        advanceTimeBy(1_000)
        assertEquals(1, chiamate)
        advanceTimeBy(5_000)
        assertEquals(1, chiamate)
        avviso.close()
        attiva = false; advanceTimeBy(2_000); attiva = true; advanceTimeBy(2_000)
        assertEquals(1, chiamate)
    }

    @Test fun avvisiDellaFinestra() {
        val avvisi = AvvisiFinestra()
        avvisi.avvisa("Aggiunto in coda")
        val primo = avvisi.attuale!!
        avvisi.avvisa("Aggiunto in coda")
        val secondo = avvisi.attuale!!
        assertTrue(primo != secondo)
        // Il tempo del primo che scade non toglie il secondo.
        avvisi.chiudi(primo)
        assertSame(secondo, avvisi.attuale)
        avvisi.chiudi(secondo)
        assertNull(avvisi.attuale)
    }
}
