package it.fonoteca.pc.allineamento

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress

/** Le parti senza rete della Z6: unione dei record DNS-SD, strade di riserva in ordine, indirizzo fisso, attese. */
class StradeERicercaTest {
    @get:Rule val cartelle = TemporaryFolder()

    /** 0.10.1: l'indirizzo scritto a mano, solo IPv4 locale con la porta, mai un nome (niente DNS). */
    @Test fun indirizzoScrittoAMano() {
        assertEquals(InetSocketAddress(ip("192.168.1.23"), 41234), indirizzoScritto("192.168.1.23:41234"))
        assertEquals(InetSocketAddress(ip("192.168.1.23"), 41234), indirizzoScritto(" 192.168.1.23 : 41234 "))
        assertEquals(InetSocketAddress(ip("10.0.0.5"), 47123), indirizzoScritto("10.0.0.5:47123"))
        assertEquals(InetSocketAddress(ip("172.20.1.2"), 5000), indirizzoScritto("172.20.1.2:5000"))
        assertEquals(InetSocketAddress(ip("192.168.42.129"), 41234), indirizzoScritto("192.168.42.129:41234"))
        assertEquals(InetSocketAddress(ip("127.0.0.1"), 47123), indirizzoScritto("127.0.0.1:47123"))
        listOf(
            "", "192.168.1.23", "192.168.1.23:", "192.168.1.23:80", "192.168.1.23:70000", "192.168.1.256:41234",
            "8.8.8.8:41234", "172.32.0.1:41234", "telefono.local:41234", "localhost:41234", "[fe80::1]:41234",
            "192.168.1:41234", "192.168.1.23.4:41234", "192.168.1.23:4a",
        ).forEach { assertNull(it, indirizzoScritto(it)) }
    }

    /** 0.10.1: l'indirizzo scritto per un telefono abbinato si prova per primo, come ULTIMA (se va, diventa l'ultimo buono). */
    @Test fun indirizzoScrittoPerPrimo() {
        val scritta = InetSocketAddress(ip("192.168.1.50"), 41234)
        val ultima = InetSocketAddress(ip("192.168.1.23"), 41234)
        val strade = stradeDaProvare(null, ultima, emptyList(), ip("192.168.1.1"), scritta)
        assertEquals(listOf(scritta, ultima, InetSocketAddress(ip("192.168.1.1"), 41234)), strade.map { it.indirizzo })
        assertEquals(listOf(OrigineStrada.ULTIMA, OrigineStrada.ULTIMA, OrigineStrada.GATEWAY), strade.map { it.origine })
        // Uguale all'ultima: una volta sola.
        assertEquals(1, stradeDaProvare(null, ultima, emptyList(), null, ultima).size)
    }

    private fun ip(testo: String) = InetAddress.getByName(testo) as Inet4Address
    private val istanza = "redmi-12-a1b2._brotify._tcp.local"

    private fun recordTelefono(indirizzo: String = "10.132.20.157", porta: Int = 47123, id: String = ID_TELEFONO) = listOf(
        RecordPtr(TIPO_SERVIZIO, 4500, istanza),
        RecordSrv(istanza, 120, "Android-7.local", porta),
        RecordTxt(istanza, 4500, listOf("id=$id", "v=1")),
        RecordA("Android-7.local", 120, ip(indirizzo)),
    )

    @Test fun doppioniPerInterfacciaUniti() {
        val elenco = ElencoServizi()
        // Lo stesso telefono da cinque interfacce (Wi-Fi, vEthernet di Hyper-V...) e con le maiuscole cambiate.
        val primo = elenco.aggiungi(recordTelefono())
        assertEquals(setOf(ID_TELEFONO), primo.nuovi)
        repeat(4) { assertTrue(elenco.aggiungi(recordTelefono()).nuovi.isEmpty()) }
        assertTrue(elenco.aggiungi(listOf(RecordPtr("_BROTIFY._tcp.local.", 4500, istanza.uppercase() + "."))).nuovi.isEmpty())
        val visti = elenco.perId(ID_TELEFONO)
        assertEquals(1, visti.size)
        assertEquals(47123, visti[0].porta)
        assertEquals(listOf(ip("10.132.20.157")), visti[0].indirizzi)
        // Un secondo indirizzo dello stesso host si aggiunge e sveglia il collegamento.
        val altro = elenco.aggiungi(listOf(RecordA("android-7.local", 120, ip("192.168.1.20"))))
        assertEquals(setOf(ID_TELEFONO), altro.nuovi)
        assertEquals(listOf(ip("10.132.20.157"), ip("192.168.1.20")), elenco.perId(ID_TELEFONO)[0].indirizzi)
    }

    @Test fun addioConTtlZero() {
        val elenco = ElencoServizi()
        elenco.aggiungi(recordTelefono())
        val addio = elenco.aggiungi(listOf(RecordPtr(TIPO_SERVIZIO, 0, istanza)))
        assertEquals(setOf(ID_TELEFONO), addio.andati)
        assertTrue(elenco.perId(ID_TELEFONO).isEmpty())
        // Torna: è di nuovo "nuovo".
        assertEquals(setOf(ID_TELEFONO), elenco.aggiungi(recordTelefono()).nuovi)
    }

    @Test fun indirizziPieniFaccioUscireIlPiuVecchio() {
        val elenco = ElencoServizi()
        elenco.aggiungi(recordTelefono())
        (1..9).forEach { elenco.aggiungi(listOf(RecordA("Android-7.local", 120, ip("172.20.$it.1")))) }
        val indirizzi = elenco.perId(ID_TELEFONO).single().indirizzi
        assertEquals(8, indirizzi.size)
        assertEquals(ip("172.20.9.1"), indirizzi.last())
        assertFalse(ip("10.132.20.157") in indirizzi)
        // Tanti host: entra sempre l'ultimo, esce il più vecchio.
        val piccolo = ElencoServizi(voceMassime = 2)
        (1..6).forEach { piccolo.aggiungi(listOf(RecordA("h$it.local", 120, ip("10.1.$it.1")))) }
        piccolo.aggiungi(listOf(RecordPtr(TIPO_SERVIZIO, 4500, "x._brotify._tcp.local"), RecordSrv("x._brotify._tcp.local", 120, "h6.local", 80)))
        assertEquals(listOf(ip("10.1.6.1")), piccolo.tutti().single().indirizzi)
    }

    @Test fun addioTogliAncheGliIndirizziDelloHost() {
        val elenco = ElencoServizi()
        elenco.aggiungi(recordTelefono())
        elenco.aggiungi(listOf(RecordPtr(TIPO_SERVIZIO, 0, istanza)))
        // Il telefono torna con un nome senza record A: l'indirizzo vecchio non rispunta.
        elenco.aggiungi(listOf(RecordPtr(TIPO_SERVIZIO, 4500, istanza), RecordSrv(istanza, 120, "Android-7.local", 47123), RecordTxt(istanza, 4500, listOf("id=$ID_TELEFONO"))))
        assertTrue(elenco.perId(ID_TELEFONO).single().indirizzi.isEmpty())
    }

    @Test fun risoluzioneSoloSeMancaQualcosa() {
        val elenco = ElencoServizi()
        assertEquals(setOf(istanza), elenco.aggiungi(listOf(RecordPtr(TIPO_SERVIZIO, 4500, istanza))).daRisolvere)
        // SRV e TXT senza record A: ancora da risolvere, e nessun collegamento si sveglia.
        val senzaA = elenco.aggiungi(recordTelefono().dropLast(1))
        assertEquals(setOf(istanza), senzaA.daRisolvere)
        assertTrue(senzaA.nuovi.isEmpty())
        val completo = elenco.aggiungi(recordTelefono())
        assertTrue(completo.daRisolvere.isEmpty())
        assertEquals(setOf(ID_TELEFONO), completo.nuovi)
    }

    @Test fun altriServiziIdStraniETettoIgnorati() {
        val elenco = ElencoServizi(voceMassime = 3)
        elenco.aggiungi(listOf(RecordPtr("_altro._tcp.local", 4500, "x._altro._tcp.local"), RecordSrv("x._altro._tcp.local", 120, "h.local", 80)))
        assertTrue(elenco.tutti().isEmpty())
        elenco.aggiungi(recordTelefono(id = "non va bene!"))
        assertNull(elenco.tutti().single().id)
        (1..10).forEach { elenco.aggiungi(listOf(RecordPtr(TIPO_SERVIZIO, 4500, "t$it._brotify._tcp.local"))) }
        assertEquals(3, elenco.tutti().size)
    }

    @Test fun stradeNellOrdineDelPiano() {
        val ultima = InetSocketAddress(ip("10.0.0.1"), 47123)
        val trovato = ServizioVisto(istanza, ID_TELEFONO, "android-7.local", 47200, listOf(ip("10.0.0.2"), ip("10.0.0.1")))
        val strade = stradeDaProvare(null, ultima, listOf(trovato), ip("10.0.0.3"))
        assertEquals(
            listOf("ultima 10.0.0.1:47123", "ricerca 10.0.0.2:47200", "ricerca 10.0.0.1:47200", "gateway 10.0.0.3:47123"),
            strade.map { "${it.origine.parola} ${it.indirizzo.inTesto()}" },
        )
        // Lo stesso indirizzo una volta sola; il gateway prende la porta trovata se non c'è un ultimo indirizzo.
        assertEquals(
            listOf("ricerca 10.0.0.3:47200"),
            stradeDaProvare(null, null, listOf(trovato.copy(indirizzi = listOf(ip("10.0.0.3")))), ip("10.0.0.3")).map { "${it.origine.parola} ${it.indirizzo.inTesto()}" },
        )
        // Senza nessuna porta conosciuta il gateway non si prova.
        assertTrue(stradeDaProvare(null, null, emptyList(), ip("10.0.0.3")).isEmpty())
        // L'indirizzo fisso delle prove esclude tutto il resto.
        val fissa = InetSocketAddress(InetAddress.getLoopbackAddress(), 5000)
        assertEquals(listOf(Strada(fissa, OrigineStrada.FISSA)), stradeDaProvare(fissa, ultima, listOf(trovato), ip("10.0.0.3")))
    }

    @Test fun indirizziScrittiNellArchivio() {
        assertEquals(InetSocketAddress(ip("10.132.20.157"), 47123), indirizzoIpv4("10.132.20.157:47123"))
        for (sbagliato in listOf(null, "", "telefono.local:47123", "10.0.0.1", "10.0.0.256:1", "10.0.0.1:0", "10.0.0.1:70000", "1.2.3:4", "1.2.3.4.5:6", "[::1]:5")) {
            assertNull(sbagliato, indirizzoIpv4(sbagliato))
        }
    }

    @Test fun indirizzoFissoSoloNelleCartelleDiProva() {
        val roaming = cartelle.newFolder("Roaming")
        val prova = File(File(roaming, "Brotify-prova"), "Z6-1").apply { mkdirs() }
        val vera = File(roaming, "Brotify").apply { mkdirs() }
        val altra = cartelle.newFolder("dati")
        assertTrue(eCartellaDiProvaAllineamento(prova, roaming.path))
        assertTrue(eCartellaDiProvaAllineamento(File(roaming, "Brotify-prova"), roaming.path))
        assertFalse(eCartellaDiProvaAllineamento(vera, roaming.path))
        assertFalse(eCartellaDiProvaAllineamento(altra, roaming.path))
        assertEquals(InetSocketAddress("127.0.0.1", 47123), indirizzoFisso(prova, "127.0.0.1:47123", roaming.path))
        assertNull(indirizzoFisso(vera, "127.0.0.1:47123", roaming.path))
        assertNull(indirizzoFisso(altra, "127.0.0.1:47123", roaming.path))
        assertNull(indirizzoFisso(prova, null, roaming.path))
        assertNull(indirizzoFisso(prova, "127.0.0.1", roaming.path))
        assertNull(indirizzoFisso(prova, "127.0.0.1:0", roaming.path))
    }

    @Test fun tempiBreviEAtteseCrescenti() {
        val t = TempiCollegamento()
        assertEquals(3_000L, t.connessioneMs)
        assertEquals(5_000L, t.rispostaMs)
        assertEquals(30_000L, t.controlloMs)
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L), (1..7).map(t::attesa))
        assertEquals(60_000L, t.attesa(1_000))
    }
}
