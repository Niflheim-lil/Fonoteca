package it.fonoteca.account

import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.PlaylistSc
import it.fonoteca.sorgenti.ProfiloSc
import it.fonoteca.sorgenti.SorgenteException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * La logica di SoundCloud spostata nel comune (W12b), senza rete: le risposte arrivano da un lettore finto, il
 * profilo da un archivio in memoria con le stesse chiavi del telefono, il database è quello vero del PC.
 */
class CollegamentoSoundCloudTest {
    @get:Rule val cartella = TemporaryFolder()
    private val lavori = SupervisorJob()
    private val ambito = CoroutineScope(lavori + Dispatchers.IO)
    private lateinit var db: FonotecaDb
    private val archivio = ArchivioInMemoria()
    private val rete = LettoreFinto()

    @After fun chiudi() { lavori.cancel(); if (::db.isInitialized) db.close() }

    private fun collegamento(): CollegamentoSoundCloud {
        db = apriDatabasePc(cartella.root.resolve("fonoteca.db"))
        return CollegamentoSoundCloud(archivio, { db }, ambito, rete)
    }

    /** Aspetta che i lavori lanciati (importazione, scollegamento) finiscano. */
    private fun aspetta() = runBlocking { withTimeout(10_000) { lavori.children.toList().forEach { it.join() } } }

    private fun playlistSc() = runBlocking { db.playlist().tutte().first().filter { it.idEsterno?.startsWith("sc:") == true } }

    @Test fun loStatoArrivaDalProfiloSalvato() {
        archivio.valori += mapOf("nome" to "SoundCloud", "link" to "https://soundcloud.com/soundcloud", "id" to 193L, "mi_piace" to 870, "playlist" to 18)
        val sc = collegamento()
        assertFalse(sc.stato.value.collegato)
        sc.inizializza()
        assertEquals(StatoSoundCloud("SoundCloud", "https://soundcloud.com/soundcloud", 870, 18), sc.stato.value)
        assertTrue(sc.stato.value.collegato)
    }

    @Test fun senzaProfiloSalvatoNonECollegato() {
        val sc = collegamento()
        sc.inizializza()
        assertEquals(StatoSoundCloud(), sc.stato.value)
        // Aggiorna senza id non fa niente: nessuna richiesta.
        sc.aggiorna()
        aspetta()
        assertEquals(0, rete.richieste.size)
    }

    @Test fun collegaImportaMiPiaceEPlaylist() {
        val sc = collegamento()
        sc.inizializza()
        sc.collega("soundcloud")
        aspetta()
        assertEquals(StatoSoundCloud("SoundCloud", "https://soundcloud.com/soundcloud", miPiace = 3, playlist = 2), sc.stato.value)
        // Le stesse chiavi e gli stessi tipi del telefono: id Long, conteggi Int.
        assertEquals(mapOf("nome" to "SoundCloud", "link" to "https://soundcloud.com/soundcloud", "id" to 193L, "mi_piace" to 3, "playlist" to 2), archivio.valori)
        assertEquals(listOf("profilo soundcloud", "mi piace 193", "playlist 193", "brani 11", "brani 12"), rete.richieste)

        val playlist = playlistSc().sortedBy { it.idEsterno }
        assertEquals(listOf("sc:mi_piace:193", "sc:pl:11", "sc:pl:12"), playlist.map { it.idEsterno })
        val miPiace = playlist.first()
        assertEquals("Mi piace su SoundCloud", miPiace.nome)
        assertEquals("soundcloud", miPiace.origine)
        assertTrue(miPiace.seguita)
        assertEquals("SoundCloud", miPiace.autore)
        assertEquals("https://i1.sndcdn.com/1-t500x500.jpg", miPiace.copertina)
        assertEquals("https://i1.sndcdn.com/pl11-t500x500.jpg", playlist[1].copertina)
        runBlocking {
            assertEquals(listOf("sc:https://soundcloud.com/a/1", "sc:https://soundcloud.com/a/2", "sc:https://soundcloud.com/a/3"),
                db.playlist().voci(miPiace.id).map { it.chiaveBrano })
            assertEquals(listOf("sc:https://soundcloud.com/a/3", "sc:https://soundcloud.com/a/4"), db.playlist().voci(playlist[1].id).map { it.chiaveBrano })
            assertNotNull(db.brani().trova("sc:https://soundcloud.com/a/4"))
        }
    }

    @Test fun unaPlaylistCheNonSiLeggeNonFermaLeAltre() {
        rete.rotte += 11L
        val sc = collegamento()
        sc.collega("soundcloud")
        aspetta()
        // Come sul telefono: il conteggio è quello dell'elenco, anche se una playlist non si è letta.
        assertEquals(2, sc.stato.value.playlist)
        assertNull(sc.stato.value.errore)
        assertEquals(listOf("sc:mi_piace:193", "sc:pl:12"), playlistSc().mapNotNull { it.idEsterno }.sorted())
    }

    @Test fun collegaConUnNomeSbagliato() {
        val sc = collegamento()
        sc.inizializza()
        sc.collega("nessuno-con-questo-nome")
        aspetta()
        val stato = sc.stato.value
        assertEquals("Profilo non trovato: controlla il nome o incolla il link del profilo.", stato.errore)
        assertNull(stato.inCorso)
        assertFalse(stato.collegato)
        assertTrue(archivio.valori.isEmpty())
        assertTrue(playlistSc().isEmpty())
    }

    @Test fun gliAltriErroriConLeFrasiDiSempre() {
        val sc = collegamento()
        sc.collega("due parole")
        aspetta()
        assertEquals("Scrivi il nome del profilo o incolla il suo link", sc.stato.value.errore)
        sc.collega("https://soundcloud.com/brano/singolo")
        aspetta()
        assertEquals("Non è un profilo di SoundCloud", sc.stato.value.errore)
        sc.collega("senza-rete")
        aspetta()
        assertEquals("SoundCloud non risponde. Controlla la connessione e riprova.", sc.stato.value.errore)
        assertNull(sc.stato.value.inCorso)
    }

    @Test fun aggiornaRileggeSenzaDoppioni() {
        val sc = collegamento()
        sc.collega("soundcloud")
        aspetta()
        val prima = playlistSc().associate { it.idEsterno to it.id }
        rete.miPiace = rete.miPiace.take(1)
        // Un'altra sessione: lo stato si rilegge dall'archivio, l'id serve solo ad Aggiorna.
        val dopo = CollegamentoSoundCloud(archivio, { db }, ambito, rete).apply { inizializza() }
        dopo.aggiorna()
        aspetta()
        assertEquals(1, dopo.stato.value.miPiace)
        assertEquals(1, archivio.valori["mi_piace"])
        assertEquals(prima, playlistSc().associate { it.idEsterno to it.id })
        runBlocking { assertEquals(1, db.playlist().voci(prima.getValue("sc:mi_piace:193")).size) }
    }

    @Test fun scollegaPulisceStatoEPlaylistMaNonIBrani() {
        val sc = collegamento()
        sc.collega("soundcloud")
        aspetta()
        val mia = runBlocking { db.playlist().crea(PlaylistEntita(nome = "Mia", origine = "fonoteca", creataIl = 1, modificataIl = 1)) }
        sc.scollega()
        assertEquals(StatoSoundCloud(), sc.stato.value)
        assertTrue(archivio.valori.isEmpty())
        aspetta()
        assertTrue(playlistSc().isEmpty())
        runBlocking {
            assertEquals(listOf(mia), db.playlist().tutte().first().map { it.id })
            // I brani arrivati da SoundCloud restano nella tabella dei brani (e quelli scaricati nell'archivio).
            assertNotNull(db.brani().trova("sc:https://soundcloud.com/a/1"))
        }
    }

    @Test fun conUnLavoroInCorsoUnSecondoCollegaNonParte() {
        val sc = collegamento()
        rete.attesa = CountDownLatch(1)
        sc.collega("soundcloud")
        runBlocking { withTimeout(10_000) { sc.stato.first { it.inCorso == "Cerco il profilo…" } } }
        sc.collega("un-altro")
        sc.aggiorna()
        rete.attesa!!.countDown()
        aspetta()
        assertEquals(listOf("profilo soundcloud", "mi piace 193", "playlist 193", "brani 11", "brani 12"), rete.richieste)
        assertEquals("SoundCloud", sc.stato.value.nome)
    }

    /** Le SharedPreferences "soundcloud" in memoria: gli stessi tipi che il telefono scrive. */
    private class ArchivioInMemoria : ArchivioSoundCloud {
        val valori = mutableMapOf<String, Any>()
        override fun leggi() = ProfiloSoundCloudSalvato(valori["nome"] as String?, valori["link"] as String?, valori["mi_piace"] as Int? ?: 0, valori["playlist"] as Int? ?: 0)
        override fun id() = valori["id"] as Long? ?: 0L
        override fun salvaProfilo(nome: String, link: String, id: Long) { valori += mapOf("nome" to nome, "link" to link, "id" to id) }
        override fun salvaConteggi(miPiace: Int, playlist: Int) { valori += mapOf("mi_piace" to miPiace, "playlist" to playlist) }
        override fun cancella() = valori.clear()
    }

    /** Le risposte di SoundCloud con gli errori di ProfiloSoundCloud; [richieste] in ordine. */
    private class LettoreFinto : LettoreSoundCloud {
        val richieste = java.util.Collections.synchronizedList(mutableListOf<String>())
        var miPiace = (1..3).map(::brano)
        val rotte = mutableSetOf<Long>()
        var attesa: CountDownLatch? = null

        override fun profilo(testo: String): ProfiloSc {
            richieste += "profilo $testo"
            attesa?.await(10, TimeUnit.SECONDS)
            return when (testo) {
                "soundcloud" -> ProfiloSc(193, "SoundCloud", "https://soundcloud.com/soundcloud", null, 870, 18)
                "due parole" -> throw SorgenteException("Scrivi il nome del profilo o incolla il suo link", definitivo = true)
                "https://soundcloud.com/brano/singolo" -> throw SorgenteException("Non è un profilo di SoundCloud", definitivo = true)
                "senza-rete" -> throw SorgenteException("SoundCloud non risponde", java.io.IOException("rete"))
                else -> throw SorgenteException("Profilo non trovato su SoundCloud", definitivo = true)
            }
        }

        override fun miPiace(id: Long): List<Brano> { richieste += "mi piace $id"; return miPiace }

        override fun playlist(id: Long): List<PlaylistSc> {
            richieste += "playlist $id"
            return listOf(PlaylistSc(11, "Notte", "https://i1.sndcdn.com/pl11-t500x500.jpg", 2, "https://soundcloud.com/a/sets/notte", false),
                PlaylistSc(12, "Giorno", null, 1, "https://soundcloud.com/a/sets/giorno", true))
        }

        override fun braniPlaylist(id: Long): List<Brano> {
            richieste += "brani $id"
            if (id in rotte) throw SorgenteException("SoundCloud ha risposto 500")
            return if (id == 11L) listOf(brano(3), brano(4)) else listOf(brano(2))
        }

        private fun brano(n: Int) = Brano(Fonte.SOUNDCLOUD, "https://soundcloud.com/a/$n", "Brano $n", listOf("A"), null, 200, "https://i1.sndcdn.com/$n-t500x500.jpg")
    }
}
