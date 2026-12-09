package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.CanaleSicuro
import it.fonoteca.allineamento.CollegamentoRicevuto
import it.fonoteca.allineamento.EsitoAllineamento
import it.fonoteca.allineamento.IdentitaDispositivo
import it.fonoteca.allineamento.MotoreAllineamento
import it.fonoteca.allineamento.RisponditoreAllineamento
import it.fonoteca.allineamento.TuboSocket
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.apriDatabasePc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * Il motore vero (Z4) dietro il collegamento del PC (Z6), con la sessione vera della Z5 su 127.0.0.1: il telefono di
 * prova risponde con lo stesso motore, nel ciclo che la Z7 userà sul telefono. La sola porta in ascolto è quella del
 * telefono di prova, sul loopback.
 */
class MotoreAllineamentoPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private val chiusure = ArrayList<AutoCloseable>()

    @After fun chiudi() = chiusure.asReversed().forEach { runCatching { it.close() } }

    private fun database(nome: String): Pair<FonotecaDb, File> {
        val dati = cartelle.newFolder(nome)
        val db = apriDatabasePc(File(dati, "fonoteca.db"))
        chiusure += AutoCloseable { db.close() }
        return db to dati
    }

    private fun brano(n: Int) = BranoEntita(
        chiave = "yt:id$n", fonte = "YOUTUBE_MUSIC", idFonte = "id$n", titolo = "Brano $n", artisti = "Artista",
        artistaPrincipale = "Artista", album = "Album", albumId = null, anno = null, genere = null, durataSecondi = 200,
        copertina = null, loudnessDb = null, aggiuntoIl = n.toLong(),
    )

    /** Il telefono di prova: risponditore della Z5, poi un messaggio alla volta al motore, come farà la Z7. */
    private inner class TelefonoConMotore(archivio: ArchivioTelefono, val motore: MotoreAllineamento) : AutoCloseable {
        private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val porta: Int get() = server.localPort
        @Volatile var canale: CanaleSicuro? = null

        private val filo = thread(name = "telefono con motore") {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: IOException) { break }
                thread(name = "telefono con motore, collegamento") {
                    val tubo = TuboSocket(s)
                    val ricevuto = RisponditoreAllineamento.rispondi(tubo, IdentitaDispositivo(ID_TELEFONO, "Redmi 12"), archivio, null, { null })
                    val c = (ricevuto as CollegamentoRicevuto.Sessione).canale
                    canale = c
                    try {
                        runBlocking { while (true) c.invia(motore.rispondi(c.idAltro, c.nomeAltro, c.ricevi())) }
                    } catch (_: IOException) {
                    } finally {
                        motore.chiuso(c.idAltro)
                        c.close()
                    }
                }
            }
        }

        override fun close() {
            server.close()
            canale?.close()
            filo.join(2_000)
        }
    }

    @Test fun ilMotoreVeroAllineaIlTelefonoAttraversoLaSessione() = runBlocking {
        val (dbPc, datiPc) = database("pc")
        val (dbTelefono, datiTelefono) = database("telefono")
        dbTelefono.brani().salvaTutti((1..5).map(::brano))
        dbTelefono.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1))
        val motorePc = MotoreAllineamento(dbPc, datiPc, "0.10.0")
        val motoreTelefono = MotoreAllineamento(dbTelefono, datiTelefono, "0.10.0")
        val archivio = archivioPcAbbinato(cartelle.newFolder("archivio"))
        val telefono = TelefonoConMotore(archivioTelefonoPer(archivio), motoreTelefono).also { chiusure += it }
        val a = AllineamentoPc(archivio, MotoreAllineamentoPc(motorePc), { null }, { null },
            InetSocketAddress(InetAddress.getLoopbackAddress(), telefono.porta), TempiCollegamento(controlloMs = 200), Dispatchers.IO)
        chiusure += a
        a.avvia()

        // Il primo giro porta l'anteprima della prima unione; l'impronta di STATO è quella vera del database del PC.
        assertTrue(aspetta(10_000) { motorePc.esiti.value[ID_TELEFONO] is EsitoAllineamento.PrimaUnioneDaConfermare })
        val impronta = a.stato().impronta
        assertNotEquals("finta", impronta)
        assertEquals(motorePc.impronta(), impronta)
        assertNotEquals(motoreTelefono.impronta(), impronta)

        motorePc.confermaPrimaUnione(ID_TELEFONO)
        assertTrue(aspetta(10_000) { motorePc.esiti.value[ID_TELEFONO] is EsitoAllineamento.Allineati })
        assertEquals(motoreTelefono.impronta(), a.stato().impronta)
        assertEquals(listOf("yt:id1"), dbPc.copia().preferitiBrani().map { it.chiaveBrano })

        // Un cuore sul telefono e il suo avviso: il PC fa un giro e lo prende.
        dbTelefono.preferiti().aggiungiBrano(PreferitoBrano("yt:id2", 2))
        telefono.canale!!.invia(motoreTelefono.avviso())
        assertTrue(aspetta(10_000) { runBlocking { dbPc.copia().preferitiBrani().size == 2 } })
        assertTrue(aspetta(10_000) { runBlocking { motorePc.impronta() == motoreTelefono.impronta() } })
    }

    /**
     * Z8: con il controllo ogni 60 secondi, un cuore messo sul PC arriva al telefono in pochi secondi (giro subito per la
     * modifica del PC); quello che il giro scrive sul PC (il cuore arrivato dal telefono) non fa partire un altro giro.
     */
    @Test fun unaModificaDelPcFaUnGiroSubitoSenzaEco() = runBlocking {
        val (dbPc, datiPc) = database("pc")
        val (dbTelefono, datiTelefono) = database("telefono")
        dbTelefono.brani().salvaTutti((1..5).map(::brano))
        dbPc.brani().salvaTutti((1..5).map(::brano))
        val motorePc = MotoreAllineamento(dbPc, datiPc, "0.10.0")
        val motoreTelefono = MotoreAllineamento(dbTelefono, datiTelefono, "0.10.0")
        val archivio = archivioPcAbbinato(cartelle.newFolder("archivio"))
        val telefono = TelefonoConMotore(archivioTelefonoPer(archivio), motoreTelefono).also { chiusure += it }
        val a = AllineamentoPc(archivio, MotoreAllineamentoPc(motorePc), { null }, { null },
            InetSocketAddress(InetAddress.getLoopbackAddress(), telefono.porta), TempiCollegamento(controlloMs = 60_000), Dispatchers.IO,
            modifiche = ModificheDelPc.di(dbPc))
        chiusure += a
        a.avvia()
        assertTrue(aspetta(10_000) { motorePc.esiti.value[ID_TELEFONO] is EsitoAllineamento.PrimaUnioneDaConfermare })
        motorePc.confermaPrimaUnione(ID_TELEFONO)
        a.allineaAdesso(ID_TELEFONO)
        assertTrue(aspetta(10_000) { motorePc.esiti.value[ID_TELEFONO] is EsitoAllineamento.Allineati })
        // Il giro della prima unione ha scritto sul PC: passata la pausa, nessun giro in più.
        Thread.sleep(3_000)
        val giriDopoLUnione = a.telefoni.value.getValue(ID_TELEFONO).giri

        dbPc.preferiti().aggiungiBrano(PreferitoBrano("yt:id3", 3))
        assertTrue(aspetta(5_000) { runBlocking { dbTelefono.copia().preferitiBrani().any { it.chiaveBrano == "yt:id3" } } })
        assertTrue(aspetta(2_000) { a.telefoni.value.getValue(ID_TELEFONO).giri == giriDopoLUnione + 1 })

        // Dal telefono: un cuore e il suo avviso, un giro che lo scrive sul PC. Niente eco: nessun giro dopo.
        dbTelefono.preferiti().aggiungiBrano(PreferitoBrano("yt:id4", 4))
        telefono.canale!!.invia(motoreTelefono.avviso())
        assertTrue(aspetta(5_000) { runBlocking { dbPc.copia().preferitiBrani().any { it.chiaveBrano == "yt:id4" } } })
        assertTrue(aspetta(2_000) { a.telefoni.value.getValue(ID_TELEFONO).giri == giriDopoLUnione + 2 })
        Thread.sleep(3_000)
        assertEquals(giriDopoLUnione + 2, a.telefoni.value.getValue(ID_TELEFONO).giri)
        assertEquals(motorePc.impronta(), motoreTelefono.impronta())
    }
}
