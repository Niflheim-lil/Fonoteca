package it.fonoteca.allineamento

import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * La porta del telefono su 127.0.0.1 (mai su tutte le reti del PC), con il PC della Z5 dall'altra parte: limite dei
 * tentativi prima del protocollo, abbinamento con lo sportello, sessione con il motore finto, chiusura da un altro thread.
 */
class PortaAllineamentoTest {
    @get:Rule val cartelle = TemporaryFolder()

    private val loopback = InetAddress.getLoopbackAddress()
    private val telefono = IdentitaDispositivo(IdentitaDispositivo.nuovoId(), "Redmi 12")
    private val pc = IdentitaDispositivo(IdentitaDispositivo.nuovoId(), "PC di casa")
    private val chiave = ByteArray(32) { (it * 5 + 1).toByte() }
    private val porte = ArrayList<PortaAllineamento>()

    /** L'archivio del PC, in memoria. */
    private class ArchivioMemoria : ArchivioAbbinamenti {
        val abbinamenti: MutableMap<String, Abbinamento> = Collections.synchronizedMap(HashMap())
        override fun trova(idAltro: String) = abbinamenti[idAltro]
        override fun salva(abbinamento: Abbinamento) {
            abbinamenti[abbinamento.idAltro] = abbinamento
        }
    }

    private fun archivioTelefono() = ArchivioAbbinamentiTelefono(cartelle.newFolder(), CassaforteRovescia)

    private val giri = AtomicInteger()
    private val esiti = CopyOnWriteArrayList<Abbinamento?>()

    /** Z8: il motivo di ogni tentativo andato male, per la pagina "Abbina un PC". */
    private val motivi = CopyOnWriteArrayList<MotivoAllineamento?>()

    private fun apri(
        archivio: ArchivioAbbinamenti,
        sportello: () -> SportelloTelefono? = { null },
        limite: LimiteTentativi = LimiteTentativi(),
        durataCodiceMs: Long = ProtocolloAllineamento.DURATA_CODICE_MS,
    ): Pair<PortaAllineamento, Int> {
        val p = PortaAllineamento(telefono, archivio, MotoreTelefonoFinto(), sportello, { _, a, m -> motivi += m; esiti += a }, { giri.incrementAndGet() }, limite, durataCodiceMs = durataCodiceMs)
        porte += p
        return p to (p.apri(listOf(0), loopback) ?: error("porta non aperta"))
    }

    @After fun chiudi() = porte.forEach { it.chiudi() }

    private fun collega(porta: Int) = Socket().apply {
        connect(InetSocketAddress(loopback, porta), 2_000)
        soTimeout = 5_000
    }

    private fun aspetta(ms: Long, condizione: () -> Boolean): Boolean {
        val fine = System.nanoTime() + ms * 1_000_000
        while (System.nanoTime() < fine) {
            if (condizione()) return true
            Thread.sleep(20)
        }
        return condizione()
    }

    private fun pcAbbinato(): ArchivioMemoria = ArchivioMemoria().apply { salva(Abbinamento(telefono.id, telefono.nome, chiave)) }

    @Test fun sessioneCompletaConIlMotoreFinto() {
        val archivio = archivioTelefono().apply { salva(Abbinamento(pc.id, pc.nome, chiave)) }
        val (p, porta) = apri(archivio)
        collega(porta).use { s ->
            val canale = SessioneAllineamento.chiama(TuboSocket(s), pc, pcAbbinato(), idAtteso = telefono.id)
            repeat(3) {
                canale.invia(MessaggioAllineamento(MotoreTelefonoFinto.SALUTO, JsonPrimitive("ciao")))
                assertEquals(MotoreTelefonoFinto.SALUTO, canale.ricevi().tipo)
            }
            assertEquals(telefono.id, canale.idAltro)
            // Z8: la sessione aperta si vede per id del PC ("adesso" nella sezione, "Allinea adesso", "Togli").
            assertEquals(setOf(pc.id), p.idCollegati)
            assertEquals(pc.id, p.sessione(pc.id)?.idPc)
        }
        assertTrue(aspetta(2_000) { giri.get() == 3 })
        assertTrue(aspetta(2_000) { p.idCollegati.isEmpty() })
    }

    @Test fun unPcNonAbbinatoNonPassa() {
        val (_, porta) = apri(archivioTelefono())
        collega(porta).use { s ->
            try {
                SessioneAllineamento.chiama(TuboSocket(s), pc, pcAbbinato(), idAtteso = telefono.id)
                fail("sessione aperta senza abbinamento")
            } catch (e: ErroreAllineamento) {
                assertEquals(MotivoAllineamento.NON_ABBINATO, e.motivo)
            }
        }
        assertEquals(0, giri.get())
    }

    @Test fun oltreIlLimiteNonArrivaNemmenoUnByte() {
        val archivio = archivioTelefono().apply { salva(Abbinamento(pc.id, pc.nome, chiave)) }
        val (_, porta) = apri(archivio, limite = LimiteTentativi(quanti = 2))
        repeat(2) {
            collega(porta).use { s -> SessioneAllineamento.chiama(TuboSocket(s), pc, pcAbbinato(), idAtteso = telefono.id).close() }
        }
        // Il terzo: chiuso prima del protocollo, anche con la chiave giusta.
        collega(porta).use { s ->
            try {
                SessioneAllineamento.chiama(TuboSocket(s), pc, pcAbbinato(), idAtteso = telefono.id)
                fail("il limite non ha fermato il terzo collegamento")
            } catch (_: IOException) {
            }
        }
    }

    @Test fun abbinamentoConLoSportello() {
        val archivio = archivioTelefono()
        val sportello = SportelloTelefono(SportelloAbbinamento()) { "246810" }
        val (_, porta) = apri(archivio, sportello = { sportello })
        val archivioPc = ArchivioMemoria()
        val codice = CodiceAbbinamento.nuovo(System.currentTimeMillis(), CifreFisse(246810))
        collega(porta).use { s -> AbbinamentoAllineamento.chiama(TuboSocket(s), pc, codice, archivioPc) }
        val sulTelefono = archivio.trova(pc.id)
        assertNotNull(sulTelefono)
        assertArrayEquals(archivioPc.trova(telefono.id)!!.chiave(), sulTelefono!!.chiave())
        assertTrue(aspetta(2_000) { esiti.size == 1 })
        assertEquals(pc.id, esiti.single()?.idAltro)
        // Riuscito: lo sportello è chiuso e non si riapre da solo.
        assertFalse(sportello.sportello.aperto())
        // E con la chiave appena salvata la sessione si apre.
        collega(porta).use { s -> SessioneAllineamento.chiama(TuboSocket(s), pc, archivioPc, idAtteso = telefono.id).close() }
    }

    @Test fun laDomandaDelCodiceHaUnTempoMassimo() {
        val sportello = SportelloTelefono(SportelloAbbinamento()) { awaitCancellation() }
        val (_, porta) = apri(archivioTelefono(), sportello = { sportello }, durataCodiceMs = 300)
        val codice = CodiceAbbinamento.nuovo(System.currentTimeMillis(), CifreFisse(246810))
        collega(porta).use { s ->
            try {
                AbbinamentoAllineamento.chiama(TuboSocket(s), pc, codice, ArchivioMemoria())
                fail("abbinato senza codice")
            } catch (e: ErroreAllineamento) {
                assertEquals(MotivoAllineamento.ANNULLATO, e.motivo)
            }
        }
        // La domanda è tornata: lo sportello è libero e ancora aperto (annullare non conta come errore).
        assertTrue(aspetta(2_000) { esiti.size == 1 })
        assertNull(esiti.single())
        assertTrue(sportello.sportello.aperto())
        val secondo = CodiceAbbinamento.nuovo(System.currentTimeMillis(), CifreFisse(246810))
        collega(porta).use { s ->
            try {
                AbbinamentoAllineamento.chiama(TuboSocket(s), pc, secondo, ArchivioMemoria())
                fail("abbinato senza codice")
            } catch (e: ErroreAllineamento) {
                assertEquals("lo sportello non era più occupato", MotivoAllineamento.ANNULLATO, e.motivo)
            }
        }
    }

    @Test fun treCodiciSbagliatiChiudonoLoSportello() {
        val sportello = SportelloTelefono(SportelloAbbinamento()) { "111111" }
        val (_, porta) = apri(archivioTelefono(), sportello = { sportello })
        val motivi = (1..3).map {
            val codice = CodiceAbbinamento.nuovo(System.currentTimeMillis(), CifreFisse(246810))
            collega(porta).use { s ->
                try {
                    AbbinamentoAllineamento.chiama(TuboSocket(s), pc, codice, ArchivioMemoria())
                    null
                } catch (e: ErroreAllineamento) {
                    e.motivo
                }
            }
        }
        assertEquals(MotivoAllineamento.TROPPI_TENTATIVI, motivi.last())
        assertFalse(sportello.sportello.aperto())
        assertTrue(aspetta(2_000) { esiti.size == 3 && esiti.all { it == null } })
        assertEquals(listOf(MotivoAllineamento.CODICE_SBAGLIATO, MotivoAllineamento.CODICE_SBAGLIATO, MotivoAllineamento.TROPPI_TENTATIVI), motivi.toList())
    }

    @Test fun chiudereAnnullaLaDomandaDelCodice() {
        val sportello = SportelloTelefono(SportelloAbbinamento()) { awaitCancellation() }
        val (p, porta) = apri(archivioTelefono(), sportello = { sportello })
        val codice = CodiceAbbinamento.nuovo(System.currentTimeMillis(), CifreFisse(246810))
        val pcFermo = Thread {
            try {
                collega(porta).use { s -> AbbinamentoAllineamento.chiama(TuboSocket(s), pc, codice, ArchivioMemoria()) }
            } catch (_: IOException) {
            }
        }.apply { start() }
        assertTrue(aspetta(2_000) { p.collegati == 1 })
        Thread.sleep(200)
        p.chiudi()
        // La domanda (che da sola durerebbe 5 minuti) torna subito e lo sportello si libera.
        assertTrue(aspetta(2_000) { esiti.size == 1 })
        assertNull(esiti.single())
        pcFermo.join(3_000)
        assertFalse(pcFermo.isAlive)
    }

    @Test fun chiudereDaUnAltroThreadFermaLaSessione() {
        val archivio = archivioTelefono().apply { salva(Abbinamento(pc.id, pc.nome, chiave)) }
        val (p, porta) = apri(archivio)
        val errore = AtomicReference<Throwable?>()
        collega(porta).use { s ->
            s.soTimeout = 0
            val canale = SessioneAllineamento.chiama(TuboSocket(s), pc, pcAbbinato(), idAtteso = telefono.id)
            assertTrue(aspetta(2_000) { p.collegati == 1 })
            val lettore = Thread {
                try {
                    canale.ricevi()
                } catch (e: Throwable) {
                    errore.set(e)
                }
            }.apply { start() }
            Thread.sleep(200)
            p.chiudi()
            lettore.join(3_000)
            assertFalse("la lettura del PC è rimasta appesa", lettore.isAlive)
        }
        assertTrue(errore.get() is IOException)
        assertEquals(0, p.collegati)
        // La porta è chiusa davvero: nessuno accetta più.
        try {
            collega(porta).use { s -> SessioneAllineamento.chiama(TuboSocket(s), pc, pcAbbinato(), idAtteso = telefono.id) }
            fail("la porta accetta ancora")
        } catch (_: IOException) {
        }
    }

    /** Un SecureRandom che dà sempre le stesse cifre: il codice fisso delle prove. */
    private class CifreFisse(private val n: Int) : SecureRandom() {
        override fun nextInt(bound: Int) = n
    }
}

/** Una cassaforte che rovescia i byte: per le prove che non riguardano il Keystore. */
object CassaforteRovescia : CassaforteTelefono {
    override fun chiudi(dati: ByteArray) = dati.reversedArray()
    override fun apri(dati: ByteArray) = dati.reversedArray()
}
