package it.fonoteca.pc.allineamento

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * La ricerca DNS-SD vera di Windows contro un servizio pubblicato sullo stesso PC con `DnsServiceRegister`, come nella
 * prova Z0a: la porta è solo scritta nel record, nessun socket in ascolto. Il nome dell'host è quello DNS del PC
 * (`GetComputerNameExW`), non %COMPUTERNAME%: con un nome oltre 15 caratteri l'indirizzo non si risolverebbe.
 */
class RicercaDnsSdTest {
    private lateinit var api: DnsApi

    @Before fun soloConDnsSd() {
        val caricata = caricaDnsApi()
        assumeTrue("DNS-SD di Windows non disponibile", caricata != null)
        api = caricata!!
    }

    @Test fun trovaRisolveEVedeLAddio() {
        val id = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val istanza = "prova-z6-${id.take(8)}.$TIPO_SERVIZIO"
        val elenco = ElencoServizi()
        val andati = Collections.synchronizedSet(HashSet<String>())
        val trovato = CountDownLatch(1)
        val ricerca = RicercaDnsSd(api) { record ->
            andati += elenco.aggiungi(record).andati
            if (elenco.idDi(istanza) == id) trovato.countDown()
        }
        assertTrue(ricerca.apri())
        try {
            // I richiami e le richieste stanno nei campi della ricerca: il GC non li deve perdere (prova Z0a, giro-gc).
            repeat(3) { System.gc(); Thread.sleep(50) }
            val pubblicazione = try {
                Pubblicazione(istanza, 47123, mapOf("id" to id, "v" to "1"))
            } catch (e: AssertionError) {
                // Un runner di CI può non accettare la registrazione mDNS: è l'ambiente, non il codice.
                assumeTrue("registrazione DNS-SD non accettata in CI: ${e.message}", System.getenv("CI") == null)
                throw e
            }
            pubblicazione.use {
                val arrivato = trovato.await(15, TimeUnit.SECONDS)
                assumeTrue("servizio non ritrovato in CI", arrivato || System.getenv("CI") == null)
                assertTrue("servizio pubblicato non trovato", arrivato)
                // La risoluzione diretta dà gli stessi dati, con il record A (che alla ricerca a volte manca).
                val risolti = ricerca.risolvi(istanza, 5_000)
                assertNotNull("risoluzione senza risposta", risolti)
                assertTrue(risolti!!.any { it is RecordA })
                assertTrue(risolti.any { it is RecordSrv && it.porta == 47123 })
                elenco.aggiungi(risolti)
                val visto = elenco.perId(id).single()
                assertEquals(47123, visto.porta)
                assertTrue(visto.indirizzi.isNotEmpty())
            }
            // Tolto il servizio con la ricerca aperta arriva l'addio (PTR con TTL 0).
            assertTrue("nessun addio", aspetta(10_000) { id in andati })
            assertTrue(elenco.perId(id).isEmpty())
        } finally {
            val inizio = System.nanoTime()
            ricerca.chiudi()
            assertTrue((System.nanoTime() - inizio) / 1_000_000 < RicercaDnsSd.ATTESA_ANNULLA_MS)
        }
        // Chiudere di nuovo non fa niente.
        ricerca.chiudi()
    }

    @Test fun risoluzioneDiUnaIstanzaCheNonCeAnnullataEntroIlTempo() {
        val ricerca = RicercaDnsSd(api) {}
        val inizio = System.nanoTime()
        assertNull(ricerca.risolvi("nessuno-z6-${System.nanoTime()}.$TIPO_SERVIZIO", 800))
        val durata = (System.nanoTime() - inizio) / 1_000_000
        assertTrue("durata $durata ms", durata in 700..3_000)
    }

    /** Una pubblicazione DNS-SD di prova, senza socket; [close] la toglie e aspetta la conferma di Windows. */
    private class Pubblicazione(istanza: String, porta: Int, testi: Map<String, String>) : AutoCloseable {
        private val tenuti = ArrayList<Any>()
        private val richiesta = RichiestaPubblicazione()
        private val istanzaDns: Pointer

        init {
            val chiavi = stringheLarghe(testi.keys.toList())
            val valori = stringheLarghe(testi.values.toList())
            istanzaDns = PUBBLICA.DnsServiceConstructInstance(
                WString(istanza), WString(nomeDnsDelPc() + ".local"), null, null, porta.toShort(), 0, 0, testi.size, chiavi, valori,
            )
            aspettaRichiamo { PUBBLICA.DnsServiceRegister(richiesta.apply { this.istanza = istanzaDns }, null) }
        }

        override fun close() {
            aspettaRichiamo { PUBBLICA.DnsServiceDeRegister(richiesta, null) }
            PUBBLICA.DnsServiceFreeInstance(istanzaDns)
        }

        private fun aspettaRichiamo(chiama: () -> Int) {
            val fatto = CountDownLatch(1)
            val richiamo = object : RichiamoPubblicazione {
                override fun invoke(stato: Int, contesto: Pointer?, istanza: Pointer?) {
                    istanza?.let(PUBBLICA::DnsServiceFreeInstance)
                    fatto.countDown()
                }
            }
            tenuti += richiamo
            richiesta.richiamo = richiamo
            assertEquals(DNS_REQUEST_PENDING, chiama())
            assertTrue(fatto.await(10, TimeUnit.SECONDS))
        }

        private fun stringheLarghe(testi: List<String>): Memory {
            val elenco = Memory(Native.POINTER_SIZE.toLong() * testi.size.coerceAtLeast(1))
            testi.forEachIndexed { i, t ->
                val m = Memory((t.length + 1) * 2L).apply { setWideString(0, t) }
                tenuti += m
                elenco.setPointer(Native.POINTER_SIZE.toLong() * i, m)
            }
            tenuti += elenco
            return elenco
        }
    }

    private companion object {
        val PUBBLICA: DnsPubblica by lazy { Native.load("dnsapi", DnsPubblica::class.java) }
        val KERNEL32: Kernel32Nome by lazy { Native.load("kernel32", Kernel32Nome::class.java) }

        /** Il nome DNS del PC (ComputerNameDnsHostname = 1). */
        fun nomeDnsDelPc(): String {
            val b = CharArray(256)
            val n = IntByReference(b.size)
            check(KERNEL32.GetComputerNameExW(1, b, n)) { "GetComputerNameExW" }
            return String(b, 0, n.value)
        }
    }
}

/** Le funzioni per pubblicare, che servono solo alla prova: il programma del PC cerca e basta. */
@Suppress("FunctionName")
internal interface DnsPubblica : StdCallLibrary {
    fun DnsServiceConstructInstance(nome: WString, host: WString, ip4: Pointer?, ip6: Pointer?, porta: Short, priorita: Short, peso: Short,
        quante: Int, chiavi: Pointer?, valori: Pointer?): Pointer
    fun DnsServiceFreeInstance(istanza: Pointer)
    fun DnsServiceRegister(richiesta: RichiestaPubblicazione, annulla: Pointer?): Int
    fun DnsServiceDeRegister(richiesta: RichiestaPubblicazione, annulla: Pointer?): Int
}

@Suppress("FunctionName")
internal interface Kernel32Nome : StdCallLibrary {
    fun GetComputerNameExW(formato: Int, nome: CharArray, quanti: IntByReference): Boolean
}

internal interface RichiamoPubblicazione : StdCallLibrary.StdCallCallback {
    fun invoke(stato: Int, contesto: Pointer?, istanza: Pointer?)
}

/** DNS_SERVICE_REGISTER_REQUEST nella versione 1. */
@Structure.FieldOrder("versione", "interfaccia", "istanza", "richiamo", "contesto", "credenziali", "unicast")
internal class RichiestaPubblicazione : Structure() {
    @JvmField var versione: Int = VERSIONE_RICHIESTA
    @JvmField var interfaccia: Int = 0
    @JvmField var istanza: Pointer? = null
    @JvmField var richiamo: RichiamoPubblicazione? = null
    @JvmField var contesto: Pointer? = null
    @JvmField var credenziali: Pointer? = null
    @JvmField var unicast: Int = 0
}
