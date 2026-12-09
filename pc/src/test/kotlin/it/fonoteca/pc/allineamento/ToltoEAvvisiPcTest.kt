package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.AvvisiSessione
import it.fonoteca.allineamento.CollegamentoRicevuto
import it.fonoteca.allineamento.IdentitaDispositivo
import it.fonoteca.allineamento.MessaggioAllineamento
import it.fonoteca.allineamento.RisponditoreAllineamento
import it.fonoteca.allineamento.TestiAllineamento
import it.fonoteca.allineamento.TuboSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Togliere un abbinamento (Z8): solo un rifiuto firmato, cioè [AvvisiSessione.tolto] dentro la sessione cifrata, toglie
 * l'abbinamento sul PC; i rifiuti in chiaro (sconosciuto, versione, occupato) non tolgono mai niente. "Togli" sul PC lo
 * dice subito al telefono collegato; "Allinea adesso" fa un giro subito. Solo porte sul loopback, quelle delle prove.
 */
class ToltoEAvvisiPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private val chiusure = ArrayList<AutoCloseable>()
    private val loopback = InetAddress.getLoopbackAddress()

    @After fun chiudi() = chiusure.asReversed().forEach { runCatching { it.close() } }

    /**
     * Il telefono abbinato con la sessione vera: risponde ai saluti del motore finto, segna se riceve "tolto" e, con
     * [toglieDopoIlPrimoGiro], dopo il primo giro manda lui "tolto".
     */
    private class TelefonoInSessione(private val archivio: ArchivioTelefono, private val toglieDopoIlPrimoGiro: Boolean = false) : AutoCloseable {
        private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val porta: Int get() = server.localPort
        val saluti = AtomicInteger()
        val toltoRicevuto = AtomicBoolean(false)

        private val filo = thread(name = "telefono in sessione") {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: IOException) { break }
                thread(name = "telefono in sessione, collegamento") {
                    TuboSocket(s).use { tubo ->
                        try {
                            val c = (RisponditoreAllineamento.rispondi(tubo, IdentitaDispositivo(ID_TELEFONO, "Redmi 12"), archivio, null, { null })
                                as CollegamentoRicevuto.Sessione).canale
                            while (true) {
                                val m = c.ricevi()
                                if (AvvisiSessione.eTolto(m)) toltoRicevuto.set(true)
                                if (m.tipo != MotoreFinto.SALUTO) continue
                                c.invia(MessaggioAllineamento(MotoreFinto.SALUTO, JsonPrimitive("ciao dal telefono")))
                                if (saluti.incrementAndGet() == 1 && toglieDopoIlPrimoGiro) {
                                    Thread.sleep(200)
                                    c.invia(AvvisiSessione.tolto())
                                }
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

        override fun close() {
            server.close()
            filo.join(2_000)
        }
    }

    private fun allineamento(archivio: ArchivioAbbinamentiPc, porta: Int, controlloMs: Long = 60_000) =
        AllineamentoPc(archivio, MotoreFinto(), { null }, { null }, InetSocketAddress(loopback, porta), TempiCollegamento(controlloMs = controlloMs), Dispatchers.IO)
            .also { chiusure += it }

    @Test fun iRifiutiInChiaroNonTolgonoNiente() {
        for (parola in listOf("sconosciuto", "versione", "occupato")) {
            val archivio = archivioPcAbbinato(cartelle.newFolder(parola))
            val rifiuto = RifiutoFinto(parola).also { chiusure += it }
            val a = allineamento(archivio, rifiuto.porta)
            a.avvia()
            assertTrue(parola, aspetta(10_000) { rifiuto.rifiuti.get() >= 1 && a.telefoni.value[ID_TELEFONO]?.ultimoErrore != null })
            assertNotNull(parola, archivio.trova(ID_TELEFONO))
            assertEquals(parola, 1, a.abbinati.value.size)
            assertNull(parola, a.messaggio.value)
            a.close()
        }
    }

    @Test fun ilToltoFirmatoTogliEDiceChi() {
        val archivio = archivioPcAbbinato(cartelle.root)
        val telefono = TelefonoInSessione(archivioTelefonoPer(archivio), toglieDopoIlPrimoGiro = true).also { chiusure += it }
        val a = allineamento(archivio, telefono.porta)
        a.avvia()
        assertTrue(aspetta(10_000) { a.messaggio.value != null })
        assertEquals("«Redmi 12» non riconosce più questo PC: abbinamento tolto.", a.messaggio.value)
        assertEquals(TestiAllineamento.nonRiconosce("Redmi 12", sulPc = true), a.messaggio.value)
        assertNull(archivio.trova(ID_TELEFONO))
        assertTrue(aspetta(5_000) { a.abbinati.value.isEmpty() && a.telefoni.value.isEmpty() })
        a.dimenticaMessaggio()
        assertNull(a.messaggio.value)
    }

    @Test fun togliSulPcLoDiceSubitoAlTelefono() {
        val archivio = archivioPcAbbinato(cartelle.root)
        val telefono = TelefonoInSessione(archivioTelefonoPer(archivio)).also { chiusure += it }
        val a = allineamento(archivio, telefono.porta)
        a.avvia()
        assertTrue(aspetta(10_000) { a.telefoni.value[ID_TELEFONO]?.stato == "collegato" && telefono.saluti.get() >= 1 })
        a.togli(ID_TELEFONO)
        assertTrue(aspetta(5_000) { telefono.toltoRicevuto.get() })
        assertTrue(aspetta(5_000) { archivio.trova(ID_TELEFONO) == null && a.abbinati.value.isEmpty() })
    }

    @Test fun allineaAdessoFaUnGiroSubito() {
        val archivio = archivioPcAbbinato(cartelle.root)
        val telefono = TelefonoInSessione(archivioTelefonoPer(archivio)).also { chiusure += it }
        // Il controllo ogni 60 secondi: un secondo giro entro pochi secondi viene solo da "Allinea adesso".
        val a = allineamento(archivio, telefono.porta)
        a.avvia()
        assertTrue(aspetta(10_000) { a.telefoni.value[ID_TELEFONO]?.giri == 1 })
        a.allineaAdesso(ID_TELEFONO)
        assertTrue(aspetta(5_000) { a.telefoni.value[ID_TELEFONO]?.giri == 2 })
        assertEquals(2, telefono.saluti.get())
    }
}
