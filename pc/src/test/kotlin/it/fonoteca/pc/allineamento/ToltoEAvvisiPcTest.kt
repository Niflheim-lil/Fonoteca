package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.Abbinamento
import it.fonoteca.allineamento.ArchivioAbbinamenti
import it.fonoteca.allineamento.AvvisiSessione
import it.fonoteca.allineamento.CicloTelefono
import it.fonoteca.allineamento.CollegamentoRicevuto
import it.fonoteca.allineamento.IdentitaDispositivo
import it.fonoteca.allineamento.MessaggioAllineamento
import it.fonoteca.allineamento.MotoreAllineamento
import it.fonoteca.allineamento.RisponditoreAllineamento
import it.fonoteca.allineamento.SessioneConPc
import it.fonoteca.allineamento.TestiAllineamento
import it.fonoteca.allineamento.TuboSocket
import it.fonoteca.dati.apriDatabasePc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Togliere un abbinamento (Z8, Z8b): solo un rifiuto firmato, cioè [AvvisiSessione.tolto] dentro la sessione cifrata,
 * toglie l'abbinamento sul PC; i rifiuti in chiaro (sconosciuto, versione, occupato) non tolgono mai niente. "Togli" sul
 * PC lo dice subito al telefono collegato, altrimenti alla sessione dopo, e la chiave sparisce solo con la conferma del
 * telefono; lo stesso al contrario. "Allinea adesso" fa un giro subito. Solo porte sul loopback, quelle delle prove.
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

    /** L'archivio del telefono dalla Z8b, in memoria: un PC tolto qui resta, solo per dirglielo, finché non conferma. */
    private class ArchivioTelefonoConTolti : ArchivioAbbinamenti {
        val abbinamenti = ConcurrentHashMap<String, Abbinamento>()
        val tolti: MutableSet<String> = ConcurrentHashMap.newKeySet()
        override fun trova(idAltro: String) = abbinamenti[idAltro]
        override fun tolto(idAltro: String) = idAltro in tolti
        override fun salva(abbinamento: Abbinamento) {
            abbinamenti[abbinamento.idAltro] = abbinamento
            tolti -= abbinamento.idAltro
        }
    }

    /**
     * Il telefono con il ciclo vero ([CicloTelefono] e il motore vero su un database suo), "tolto" come lo fa
     * AllineamentoTelefono: un PC tolto qui si sente dire "tolto" appena si collega e la chiave sparisce con la sua
     * conferma; un "tolto" del PC toglie anche qui, con il messaggio. Con [z7] è un telefono della Z7, che risponde con
     * il motore a ogni messaggio: a "tolto", che non conosce, risponde "ignoto".
     */
    private class TelefonoConCiclo(cartella: File, val archivio: ArchivioTelefonoConTolti, private val z7: Boolean = false) : AutoCloseable {
        private val db = apriDatabasePc(File(cartella, "telefono.db"))
        private val motore = MotoreAllineamento(db, cartella, "prova-Z8b")
        private val ciclo = CicloTelefono(motore, db, alTolto = ::toltoDalPc, daCongedare = archivio::tolto)
        private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val porta: Int get() = server.localPort
        val sessioni = AtomicInteger()
        val messaggio = AtomicReference<String?>(null)

        private val filo = thread(name = "telefono con ciclo") {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: IOException) { break }
                thread(name = "telefono con ciclo, collegamento") {
                    TuboSocket(s).use { tubo ->
                        try {
                            val c = (RisponditoreAllineamento.rispondi(tubo, IdentitaDispositivo(ID_TELEFONO, "Redmi 12"), archivio, null, { null })
                                as CollegamentoRicevuto.Sessione).canale
                            sessioni.incrementAndGet()
                            if (z7) {
                                while (true) c.invia(runBlocking { motore.rispondi(c.idAltro, c.nomeAltro, c.ricevi()) })
                            }
                            ciclo.conversa(object : SessioneConPc {
                                override val idPc = c.idAltro
                                override val nomePc = c.nomeAltro
                                override fun ricevi() = c.ricevi()
                                override fun invia(messaggio: MessaggioAllineamento) = c.invia(messaggio)
                                override fun giroFatto() = Unit
                            })
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

        /** Come AllineamentoTelefono.toltoDalPc. */
        private fun toltoDalPc(idPc: String) {
            val nome = archivio.trova(idPc)?.nomeAltro ?: return
            val confermaDelNostro = archivio.tolto(idPc)
            archivio.abbinamenti.remove(idPc)
            archivio.tolti -= idPc
            if (!confermaDelNostro) messaggio.set(TestiAllineamento.nonRiconosce(nome, sulPc = false))
        }

        override fun close() {
            server.close()
            filo.join(2_000)
            db.close()
        }
    }

    /** Il telefono con il ciclo che conosce il PC dell'[archivioPc] (stessa chiave). */
    private fun telefonoConCiclo(archivioPc: ArchivioAbbinamentiPc, z7: Boolean = false, tolto: Boolean = false): TelefonoConCiclo {
        val archivio = ArchivioTelefonoConTolti().apply {
            archivioPc.identita().let { salva(Abbinamento(it.id, it.nome, CHIAVE_PROVA)) }
            if (tolto) tolti += archivioPc.identita().id
        }
        return TelefonoConCiclo(cartelle.newFolder(), archivio, z7).also { chiusure += it }
    }

    private fun allineamento(archivio: ArchivioAbbinamentiPc, porta: Int, controlloMs: Long = 60_000) =
        AllineamentoPc(archivio, MotoreFinto(), { null }, { null }, InetSocketAddress(loopback, porta), TempiCollegamento(controlloMs = controlloMs), Dispatchers.IO)
            .also { chiusure += it }

    /** Il PC con il motore vero su un database suo; tentativi ravvicinati, così la sessione dopo arriva subito. */
    private fun allineamentoVero(archivio: ArchivioAbbinamentiPc, porta: Int): AllineamentoPc {
        val cartella = cartelle.newFolder()
        val db = apriDatabasePc(File(cartella, "pc.db")).also { db -> chiusure += AutoCloseable { db.close() } }
        val tempi = TempiCollegamento(controlloMs = 60_000, primaAttesaMs = 200, attesaMassimaMs = 400)
        return AllineamentoPc(archivio, MotoreAllineamentoPc(MotoreAllineamento(db, cartella, "prova-Z8b")), { null }, { null },
            InetSocketAddress(loopback, porta), tempi, Dispatchers.IO).also { chiusure += it }
    }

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

    /** Z8b: nemmeno un telefono tolto qui e da avvisare si cancella per un rifiuto in chiaro: resta da avvisare. */
    @Test fun unRifiutoInChiaroNonCancellaUnToltoDaAvvisare() {
        val archivio = archivioPcAbbinato(cartelle.root).apply { segnaTolto(ID_TELEFONO) }
        val rifiuto = RifiutoFinto("sconosciuto").also { chiusure += it }
        val a = allineamento(archivio, rifiuto.porta)
        a.avvia()
        assertTrue(aspetta(10_000) { rifiuto.rifiuti.get() >= 1 })
        Thread.sleep(300)
        assertNotNull(archivio.trova(ID_TELEFONO))
        assertTrue(archivio.tolto(ID_TELEFONO))
        assertTrue(ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta).tolto(ID_TELEFONO))
        assertNull(a.messaggio.value)
        assertTrue(a.telefoni.value.isEmpty())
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
        // Il "tolto" del telefono ha la sua conferma.
        assertTrue(aspetta(5_000) { telefono.toltoRicevuto.get() })
        a.dimenticaMessaggio()
        assertNull(a.messaggio.value)
    }

    @Test fun togliSulPcLoDiceSubitoAlTelefonoCollegato() {
        val archivio = archivioPcAbbinato(cartelle.root)
        val telefono = telefonoConCiclo(archivio)
        val a = allineamentoVero(archivio, telefono.porta)
        a.avvia()
        assertTrue(aspetta(10_000) { a.telefoni.value[ID_TELEFONO]?.stato == "collegato" && (a.telefoni.value[ID_TELEFONO]?.giri ?: 0) >= 1 })
        a.togli(ID_TELEFONO)
        // Subito niente riga; la chiave resta finché il telefono non conferma.
        assertTrue(aspetta(5_000) { a.abbinati.value.isEmpty() && a.telefoni.value.isEmpty() })
        assertTrue(aspetta(10_000) { telefono.archivio.trova(archivio.identita().id) == null })
        assertEquals(TestiAllineamento.nonRiconosce(archivio.identita().nome, sulPc = false), telefono.messaggio.get())
        assertTrue(aspetta(5_000) { archivio.trova(ID_TELEFONO) == null })
        assertNull(ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta).trova(ID_TELEFONO))
        assertNull("chi toglie non riceve il messaggio", a.messaggio.value)
        assertEquals(1, telefono.sessioni.get())
    }

    /** Parte 4 del piano: "altrimenti alla prossima volta". Il telefono non è collegato quando si toglie. */
    @Test fun togliSulPcConIlTelefonoScollegatoArrivaAllaSessioneDopo() {
        val archivio = archivioPcAbbinato(cartelle.root)
        val telefono = telefonoConCiclo(archivio)
        val a = allineamentoVero(archivio, telefono.porta)
        a.togli(ID_TELEFONO)
        assertTrue(aspetta(5_000) { archivio.tolto(ID_TELEFONO) })
        assertTrue(a.abbinati.value.isEmpty())
        assertNotNull("la chiave resta per dirglielo", archivio.trova(ID_TELEFONO))
        // Anche dopo un riavvio del PC.
        val riletto = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta)
        assertTrue(riletto.tolto(ID_TELEFONO))
        assertTrue(riletto.abbinati.value.isEmpty())
        assertEquals(listOf(ID_TELEFONO), riletto.daAvvisare.value.map { it.idAltro })

        // Il telefono torna: la sessione dopo glielo dice, senza giri del motore e senza righe.
        a.avvia()
        assertTrue(aspetta(10_000) { telefono.archivio.trova(archivio.identita().id) == null })
        assertEquals(TestiAllineamento.nonRiconosce(archivio.identita().nome, sulPc = false), telefono.messaggio.get())
        assertTrue(aspetta(5_000) { archivio.trova(ID_TELEFONO) == null && a.stato().telefoni.isEmpty() })
        assertTrue(a.telefoni.value.isEmpty())
        assertNull(a.messaggio.value)
        assertNull(ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta).trova(ID_TELEFONO))
    }

    /** Lo stesso al contrario: tolto sul telefono mentre il PC non c'era. */
    @Test fun toltoSulTelefonoArrivaAlPcAllaSessioneDopo() {
        val archivio = archivioPcAbbinato(cartelle.root)
        val telefono = telefonoConCiclo(archivio, tolto = true)
        val a = allineamentoVero(archivio, telefono.porta)
        a.avvia()
        assertTrue(aspetta(10_000) { a.messaggio.value != null })
        assertEquals(TestiAllineamento.nonRiconosce("Redmi 12", sulPc = true), a.messaggio.value)
        assertNull(archivio.trova(ID_TELEFONO))
        assertTrue(aspetta(5_000) { a.abbinati.value.isEmpty() && a.telefoni.value.isEmpty() })
        // La conferma del PC cancella la chiave anche sul telefono, senza messaggio: l'ha tolto lui.
        assertTrue(aspetta(5_000) { telefono.archivio.trova(archivio.identita().id) == null })
        assertTrue(telefono.archivio.tolti.isEmpty())
        assertNull(telefono.messaggio.get())
    }

    /**
     * Un telefono della Z7 non conosce "tolto" e risponde "ignoto": il PC lo tratta come non ancora avvisato e ci
     * riprova alla sessione dopo. Abbinato di nuovo prima dell'avviso, la voce "tolta" sparisce e vale il nuovo.
     */
    @Test fun unTelefonoCheNonConfermaRestaDaAvvisareFinoAUnAbbinamentoNuovo() {
        val archivio = archivioPcAbbinato(cartelle.root).apply { segnaTolto(ID_TELEFONO) }
        val telefono = telefonoConCiclo(archivio, z7 = true)
        val a = allineamentoVero(archivio, telefono.porta)
        a.avvia()
        assertTrue(aspetta(15_000) { telefono.sessioni.get() >= 2 })
        assertTrue(archivio.tolto(ID_TELEFONO))
        assertNotNull(archivio.trova(ID_TELEFONO))
        assertNotNull(telefono.archivio.trova(archivio.identita().id))
        assertTrue(a.telefoni.value.isEmpty())
        assertTrue(a.abbinati.value.isEmpty())
        assertNull(a.messaggio.value)

        // Riabbinato prima che l'avviso arrivi (qui senza codice: la stessa chiave del telefono): torna a valere.
        archivio.salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        assertFalse(archivio.tolto(ID_TELEFONO))
        assertTrue(aspetta(5_000) { a.abbinati.value.map { it.idAltro } == listOf(ID_TELEFONO) })
        assertTrue(aspetta(10_000) { (a.telefoni.value[ID_TELEFONO]?.giri ?: 0) >= 1 })
        assertNotNull(archivio.trova(ID_TELEFONO))
        assertFalse(ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta).tolto(ID_TELEFONO))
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
