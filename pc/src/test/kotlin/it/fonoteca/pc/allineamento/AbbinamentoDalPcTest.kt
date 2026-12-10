package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.CollegamentoRicevuto
import it.fonoteca.allineamento.ErroreAllineamento
import it.fonoteca.allineamento.IdentitaDispositivo
import it.fonoteca.allineamento.MotivoAllineamento
import it.fonoteca.allineamento.PassoAbbinamento
import it.fonoteca.allineamento.RisponditoreAllineamento
import it.fonoteca.allineamento.SportelloAbbinamento
import it.fonoteca.allineamento.TelefonoPronto
import it.fonoteca.allineamento.TestiAllineamento
import it.fonoteca.allineamento.TuboSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * "Abbina un telefono" sul PC (Z8) con il protocollo vero della Z5: il telefono finto, solo sul loopback, ha lo
 * sportello aperto e la ricerca finta lo annuncia con `abbina=1`. Codice giusto, codice sbagliato (un codice nuovo, con
 * cifre diverse), troppi tentativi.
 */
class AbbinamentoDalPcTest {
    @get:Rule val cartelle = TemporaryFolder()
    private val chiusure = ArrayList<AutoCloseable>()

    @After fun chiudi() = chiusure.asReversed().forEach { runCatching { it.close() } }

    /**
     * Il telefono con "Abbina un PC" aperto: [scrivi] riceve le cifre che il PC mostra adesso e l'errore mostrato, e
     * restituisce quelle "scritte". Dopo l'abbinamento risponde anche alle sessioni (e le chiude subito).
     */
    private class TelefonoCheAbbina(private val scrivi: (mostrate: PassoAbbinamento.MostraCodice) -> String, private val passo: () -> PassoAbbinamento?) : AutoCloseable {
        val archivio = ArchivioTelefono()
        val sportello = SportelloAbbinamento()
        val mostrati: MutableList<PassoAbbinamento.MostraCodice> = Collections.synchronizedList(ArrayList())
        private val io = IdentitaDispositivo(ID_TELEFONO, "Redmi 12")
        private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
        val porta: Int get() = server.localPort

        private val filo = thread(name = "telefono che abbina") {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: IOException) { break }
                thread(name = "telefono che abbina, collegamento") {
                    TuboSocket(s).use { tubo ->
                        try {
                            val r = RisponditoreAllineamento.rispondi(tubo, io, archivio, sportello, { _ ->
                                val m = passo() as PassoAbbinamento.MostraCodice
                                mostrati += m
                                scrivi(m)
                            })
                            if (r is CollegamentoRicevuto.Sessione) r.canale.close()
                        } catch (_: ErroreAllineamento) {
                        } catch (_: IOException) {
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

    private fun sbagliato(cifre: String) = cifre.map { '0' + (it - '0' + 1) % 10 }.joinToString("")

    /** Il PC senza abbinamenti, la pagina aperta e il telefono annunciato dalla ricerca finta: "Scegli". */
    private fun abbinaCon(sbagliati: Int): Triple<AllineamentoPc, ArchivioAbbinamentiPc, TelefonoCheAbbina> {
        val archivio = ArchivioAbbinamentiPc(cartelle.newFolder("pc"), CassaforteFinta)
        val ricerca = AtomicReference<RicercaFinta>()
        val a = AllineamentoPc(archivio, MotoreFinto(), { cb -> RicercaFinta(cb).also(ricerca::set) }, { null }, null, TempiCollegamento(), Dispatchers.IO)
        chiusure += a
        var tentativi = 0
        val telefono = TelefonoCheAbbina({ m -> if (++tentativi <= sbagliati) sbagliato(m.cifre) else m.cifre }, { a.abbinamento.passo.value })
        chiusure += telefono
        a.avvia()
        a.abbinamento.apri()
        assertTrue(aspetta(5_000) { ricerca.get() != null })
        val istanza = "redmi._brotify._tcp.local"
        ricerca.get().alRecord(listOf(
            RecordPtr(TIPO_SERVIZIO, 4500, istanza),
            RecordSrv(istanza, 120, "android.local", telefono.porta),
            RecordTxt(istanza, 4500, listOf("id=$ID_TELEFONO", "v=1", "abbina=1", "modello=Redmi 12")),
            RecordA("android.local", 120, InetAddress.getByName("127.0.0.1") as Inet4Address),
        ))
        assertTrue(aspetta(5_000) { a.abbinamento.passo.value == PassoAbbinamento.CercaTelefoni(listOf(TelefonoPronto(ID_TELEFONO, "Redmi 12"))) })
        a.abbinamento.scegli(ID_TELEFONO)
        return Triple(a, archivio, telefono)
    }

    /**
     * 0.10.1, la rete che blocca la ricerca: nessun record DNS-SD, il telefono (il risponditore di sempre, come la 0.10.0)
     * all'indirizzo scritto a mano. Stesso abbinamento con il codice; poi quell'indirizzo è l'ultimo buono e il
     * collegamento lo usa (strada "ultima").
     */
    @Test fun abbinamentoAllIndirizzoScrittoAMano() {
        val archivio = ArchivioAbbinamentiPc(cartelle.newFolder("pc"), CassaforteFinta)
        val a = AllineamentoPc(archivio, MotoreFinto(), { cb -> RicercaFinta(cb) }, { null }, null, TempiCollegamento(), Dispatchers.IO)
        chiusure += a
        val telefono = TelefonoCheAbbina({ m -> m.cifre }, { a.abbinamento.passo.value })
        chiusure += telefono
        a.avvia()
        a.abbinamento.apri()
        assertTrue(aspetta(5_000) { a.abbinamento.passo.value == PassoAbbinamento.CercaTelefoni(emptyList()) })
        // Un nome o un indirizzo pubblico non partono: il passo resta quello di prima.
        assertEquals(TestiAllineamento.INDIRIZZO_NON_VALIDO, a.abbinaAllIndirizzo("telefono.local:${telefono.porta}"))
        assertEquals(TestiAllineamento.INDIRIZZO_NON_VALIDO, a.abbinaAllIndirizzo("8.8.8.8:${telefono.porta}"))
        assertEquals(PassoAbbinamento.CercaTelefoni(emptyList()), a.abbinamento.passo.value)
        assertNull(a.abbinaAllIndirizzo("127.0.0.1:${telefono.porta}"))
        assertTrue(aspetta(20_000) { a.abbinamento.passo.value is PassoAbbinamento.Riuscito })
        assertEquals(PassoAbbinamento.Riuscito("Redmi 12"), a.abbinamento.passo.value)
        assertNotNull(archivio.trova(ID_TELEFONO))
        assertNotNull(telefono.archivio.trova(archivio.identita().id))
        assertEquals("127.0.0.1:${telefono.porta}", archivio.ultima(ID_TELEFONO)?.inTesto())
        assertTrue(aspetta(10_000) { a.telefoni.value[ID_TELEFONO]?.strada == OrigineStrada.ULTIMA })
    }

    /** 0.10.1: all'indirizzo scritto non risponde nessuno: il messaggio dice di controllare "Abbina un PC". */
    @Test fun indirizzoScrittoSenzaTelefono() {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val abbinamento = AbbinamentoDalPc(ambito, MutableStateFlow(emptyList()), {}, { _, _ -> throw IOException("finto: rifiutato") }, { null })
            abbinamento.apri()
            abbinamento.collegaA(indirizzoScritto("192.168.1.23:41234")!!)
            assertTrue(aspetta(5_000) { abbinamento.passo.value == PassoAbbinamento.Fermo(TestiAllineamento.NON_RISPONDE_ALL_INDIRIZZO) })
        } finally {
            ambito.cancel()
        }
    }

    /** 0.10.1: lo sportello chiuso sul telefono all'indirizzo scritto dà il testo di sempre. */
    @Test fun indirizzoScrittoConLoSportelloChiuso() {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val abbinamento = AbbinamentoDalPc(
                ambito, MutableStateFlow(emptyList()), {}, { _, _ -> throw ErroreAllineamento(MotivoAllineamento.ABBINAMENTO_CHIUSO) }, { null },
            )
            abbinamento.apri()
            abbinamento.collegaA(indirizzoScritto("192.168.1.23:41234")!!)
            assertTrue(aspetta(5_000) { abbinamento.passo.value == PassoAbbinamento.Fermo(TestiAllineamento.SPORTELLO_CHIUSO) })
        } finally {
            ambito.cancel()
        }
    }

    @Test fun codiceGiusto() {
        val (a, archivio, telefono) = abbinaCon(sbagliati = 0)
        assertTrue(aspetta(20_000) { a.abbinamento.passo.value is PassoAbbinamento.Riuscito })
        assertEquals(PassoAbbinamento.Riuscito("Redmi 12"), a.abbinamento.passo.value)
        assertNotNull(archivio.trova(ID_TELEFONO))
        assertNotNull(telefono.archivio.trova(archivio.identita().id))
        assertNull(telefono.mostrati.single().errore)
        a.abbinamento.chiudi()
        assertNull(a.abbinamento.passo.value)
    }

    @Test fun codiceSbagliatoDaUnCodiceNuovo() {
        val (a, archivio, telefono) = abbinaCon(sbagliati = 1)
        assertTrue(aspetta(30_000) { a.abbinamento.passo.value is PassoAbbinamento.Riuscito })
        val (primo, secondo) = telefono.mostrati.toList()
        assertNull(primo.errore)
        assertEquals("Codice sbagliato. Ecco un codice nuovo: scrivilo sul telefono.", secondo.errore)
        assertTrue("${primo.cifre} ${secondo.cifre}", primo.cifre != secondo.cifre)
        assertNotNull(archivio.trova(ID_TELEFONO))
    }

    @Test fun troppiTentativiRicominciaDallInizio() {
        val (a, archivio, telefono) = abbinaCon(sbagliati = 3)
        assertTrue(aspetta(40_000) { a.abbinamento.passo.value is PassoAbbinamento.Fermo })
        assertEquals(PassoAbbinamento.Fermo(TestiAllineamento.TROPPI_TENTATIVI), a.abbinamento.passo.value)
        val cifre = telefono.mostrati.map { it.cifre }
        assertEquals(3, cifre.size)
        assertTrue("$cifre", cifre.zipWithNext().all { (x, y) -> x != y })
        assertFalse(telefono.sportello.aperto())
        assertNull(archivio.trova(ID_TELEFONO))
        assertTrue(a.abbinati.value.isEmpty())
    }

    @Test fun unRifiutoInChiaroDuranteLAbbinamentoFermaSoltanto() {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val abbinamento = AbbinamentoDalPc(
                ambito, MutableStateFlow(listOf(TelefonoPronto(ID_TELEFONO, "Redmi 12"))), {},
                { _, _ -> throw ErroreAllineamento(MotivoAllineamento.OCCUPATO) }, { null },
            )
            abbinamento.apri()
            abbinamento.scegli(ID_TELEFONO)
            assertTrue(aspetta(5_000) { abbinamento.passo.value == PassoAbbinamento.Fermo(TestiAllineamento.OCCUPATO) })
        } finally {
            ambito.cancel()
        }
    }

    @Test fun ilTelefonoNonRaggiungibileDaIlMessaggioDellaRete() {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val abbinamento = AbbinamentoDalPc(
                ambito, MutableStateFlow(listOf(TelefonoPronto(ID_TELEFONO, "Redmi 12"))), {},
                { _, _ -> throw IOException("finto: nessuno risponde") }, { null },
            )
            abbinamento.apri()
            abbinamento.scegli(ID_TELEFONO)
            assertTrue(aspetta(5_000) { abbinamento.passo.value == PassoAbbinamento.Fermo(TestiAllineamento.RETE) })
        } finally {
            ambito.cancel()
        }
    }

    @Test fun annullareDuranteLaProvaNonLasciaUnPassoVecchio() {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val inProva = java.util.concurrent.CountDownLatch(1)
            val abbinamento = AbbinamentoDalPc(
                ambito, MutableStateFlow(listOf(TelefonoPronto(ID_TELEFONO, "Redmi 12"))), {},
                // Come il socket chiuso da Annulla: l'annullamento esce con una IOException.
                { _, _ ->
                    try {
                        inProva.countDown()
                        kotlinx.coroutines.awaitCancellation()
                    } finally {
                        @Suppress("ThrowInsideFinallyBlock")
                        throw IOException("finto: socket chiuso")
                    }
                },
                { null },
            )
            abbinamento.apri()
            abbinamento.scegli(ID_TELEFONO)
            assertTrue(inProva.await(5, java.util.concurrent.TimeUnit.SECONDS))
            abbinamento.chiudi()
            Thread.sleep(500)
            assertNull(abbinamento.passo.value)
        } finally {
            ambito.cancel()
        }
    }
}
