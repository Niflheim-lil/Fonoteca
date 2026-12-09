package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.Abbinamento
import it.fonoteca.allineamento.MessaggioAllineamento
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Il PC chiama un telefono finto su 127.0.0.1 con la sessione vera della Z5 e il motore finto. Il PC non apre mai porte
 * in ascolto: l'unica è quella del telefono finto, solo sul loopback.
 */
class CollegamentoTelefonoTest {
    @get:Rule val cartelle = TemporaryFolder()

    private val loopback = InetAddress.getLoopbackAddress()

    /** Tutti gli allineamenti creati: si chiudono anche quando una prova cade, così nessuno riprova in sottofondo durante le prove dopo. */
    private val creati = ArrayList<AllineamentoPc>()

    @After fun chiudiTutti() = creati.forEach { it.close() }

    private fun allineamento(
        archivio: ArchivioAbbinamentiPc,
        fissa: InetSocketAddress? = null,
        tempi: TempiCollegamento = TempiCollegamento(),
        creaRicerca: ((List<RecordDns>) -> Unit) -> RicercaTelefoni? = { null },
        gateway: () -> InetAddress? = { null },
        connetti: (Socket, InetSocketAddress, Int) -> Unit = { s, a, ms -> s.connect(a, ms) },
        motore: MotoreSessione = MotoreFinto(),
    ) = AllineamentoPc(archivio, motore, creaRicerca, gateway, fissa, tempi, Dispatchers.IO, connetti).also { creati += it }

    @Test fun collegatoAlTelefonoFintoConGiriEChiusuraOrdinata() {
        val archivio = archivioPcAbbinato(cartelle.root)
        TelefonoFinto(archivioTelefonoPer(archivio)).use { telefono ->
            val a = allineamento(archivio, InetSocketAddress(loopback, telefono.porta), TempiCollegamento(controlloMs = 200))
            a.avvia()
            // Un giro subito, poi uno a ogni controllo.
            assertTrue(aspetta(10_000) { (a.stato().telefoni.singleOrNull()?.giri ?: 0) >= 3 })
            val stato = a.stato()
            assertEquals("indirizzo fisso", stato.ricerca)
            assertEquals("collegato", stato.telefoni.single().stato)
            assertEquals(OrigineStrada.FISSA, stato.telefoni.single().strada)
            assertEquals(MotoreFinto.IMPRONTA, stato.impronta)
            assertEquals(1, telefono.sessioni.get())
            assertTrue(telefono.salutiRicevuti.get() >= 3)
            assertTrue(stato.json(), stato.json().startsWith("{\"ricerca\":\"indirizzo fisso\",\"telefoni\":[{\"id\":\"0f1e2d3c\",\"nome\":\"Redmi 12\",\"stato\":\"collegato\",\"strada\":\"fissa\","))
            a.close()
            // All'uscita il PC chiude il collegamento: il telefono lo vede subito.
            assertTrue(aspetta(3_000) { telefono.chiusi.get() == 1 })
        }
        // L'indirizzo fisso delle prove non diventa l'"ultimo indirizzo" del telefono.
        assertEquals(null, archivio.ultima(ID_TELEFONO))
    }

    @Test fun stradeDiRiservaProvateInOrdine() {
        val archivio = archivioPcAbbinato(cartelle.root)
        TelefonoFinto(archivioTelefonoPer(archivio)).use { telefono ->
            val porta = telefono.porta
            archivio.salvaUltima(ID_TELEFONO, InetSocketAddress(InetAddress.getByName("10.0.0.1"), porta))
            val tentativi = Collections.synchronizedList(ArrayList<String>())
            val ricerca = AtomicReference<RicercaFinta>()
            val trovato = AtomicBoolean(false)
            val a = allineamento(
                archivio,
                creaRicerca = { cb -> RicercaFinta(cb).also(ricerca::set) },
                gateway = { if (trovato.get()) InetAddress.getByName("10.0.0.3") else null },
                connetti = { s, indirizzo, ms ->
                    tentativi += indirizzo.inTesto()
                    // Solo il "gateway" porta al telefono finto; ultimo indirizzo e ricerca non rispondono.
                    if (indirizzo.address.hostAddress != "10.0.0.3") throw ConnectException("finto: nessuno risponde")
                    s.connect(InetSocketAddress(loopback, porta), ms)
                },
            )
            a.avvia()
            assertTrue(aspetta(5_000) { ricerca.get() != null && a.stato().ricerca == "aperta" })
            ricerca.get().alRecord(listOf(
                RecordPtr(TIPO_SERVIZIO, 4500, "redmi._brotify._tcp.local"),
                RecordSrv("redmi._brotify._tcp.local", 120, "android.local", porta + 1),
                RecordTxt("redmi._brotify._tcp.local", 4500, listOf("id=$ID_TELEFONO")),
                RecordA("android.local", 120, InetAddress.getByName("10.0.0.2") as java.net.Inet4Address),
            ))
            // Il gateway dopo la ricerca: comunque cadano i giri, l'ultimo prova le tre strade nell'ordine.
            trovato.set(true)
            assertTrue(aspetta(10_000) { a.stato().telefoni.singleOrNull()?.stato == "collegato" })
            assertEquals(listOf("10.0.0.1:$porta", "10.0.0.2:${porta + 1}", "10.0.0.3:$porta"), tentativi.takeLast(3))
            assertEquals(OrigineStrada.GATEWAY, a.stato().telefoni.single().strada)
            // La strada che ha funzionato diventa la prima della volta dopo.
            assertEquals(InetSocketAddress(InetAddress.getByName("10.0.0.3"), porta), archivio.ultima(ID_TELEFONO))
            a.close()
            assertTrue(ricerca.get().chiusure.get() >= 1)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun atteseCrescentiFinoA60SecondiESveglia() = runTest {
        val archivio = archivioPcAbbinato(cartelle.root)
        val tempi = Collections.synchronizedList(ArrayList<Long>())
        val io = StandardTestDispatcher(testScheduler)
        val c = CollegamentoTelefono(
            ID_TELEFONO, "Redmi 12", archivio.identita(), archivio, MotoreFinto(), TempiCollegamento(),
            strade = { listOf(Strada(InetSocketAddress(loopback, 9), OrigineStrada.ULTIMA)) },
            alCollegato = {},
            dispatcherIo = io,
            connetti = { _, _, _ ->
                tempi += testScheduler.currentTime
                throw ConnectException("finto")
            },
        )
        backgroundScope.launch(io) { c.esegui() }
        advanceTimeBy(182_001)
        runCurrent()
        assertEquals(listOf(0L, 2_000L, 6_000L, 14_000L, 30_000L, 62_000L, 122_000L, 182_000L), tempi.toList())
        assertEquals("in attesa", c.stato.stato)
        assertEquals("ConnectException", c.stato.ultimoErrore)
        // Il telefono appena comparso nella ricerca: si riprova subito, senza aspettare i 60 s.
        advanceTimeBy(10_000)
        c.sveglia()
        runCurrent()
        assertEquals(192_001L, tempi.last())
    }

    @Test fun telefonoCongelatoChiusoEntroIlTempo() {
        // Accetta la connessione ma non risponde mai, come un'app Android congelata (prova Z0c+d).
        val server = ServerSocket(0, 5, loopback)
        val accettati = Collections.synchronizedList(ArrayList<Pair<Socket, Long>>())
        val fili = thread(name = "telefono congelato") {
            while (!server.isClosed) accettati += (runCatching { server.accept() }.getOrNull() ?: break) to System.nanoTime()
        }
        server.use {
            val archivio = archivioPcAbbinato(cartelle.root)
            val a = allineamento(archivio, InetSocketAddress(loopback, server.localPort))
            a.avvia()
            assertTrue(aspetta(5_000) { accettati.isNotEmpty() })
            val (socket, accettato) = accettati.first()
            // Il PC chiude lui: la lettura del telefono arriva a fine entro i 2 s dell'apertura della sessione.
            // Arriva il saluto del PC, poi la fine del flusso (se il PC non chiudesse, scadrebbero i 5 s e la prova cadrebbe).
            socket.soTimeout = 5_000
            val ingresso = socket.getInputStream()
            while (ingresso.read() >= 0) Unit
            val durata = (System.nanoTime() - accettato) / 1_000_000
            assertTrue("chiuso dopo $durata ms", durata < 3_500)
            assertTrue(aspetta(2_000) { a.stato().telefoni.singleOrNull()?.ultimoErrore == "SocketTimeoutException" })
            a.close()
            accettati.forEach { it.first.close() }
        }
        fili.join(2_000)
    }

    @Test fun telefonoCheSiCongelaDopoLaSessione() {
        val archivio = archivioPcAbbinato(cartelle.root)
        TelefonoFinto(archivioTelefonoPer(archivio), rispondeAiSaluti = false).use { telefono ->
            val a = allineamento(archivio, InetSocketAddress(loopback, telefono.porta), TempiCollegamento(rispostaMs = 500, primaAttesaMs = 10_000))
            val inizio = System.nanoTime()
            a.avvia()
            assertTrue(aspetta(5_000) { telefono.chiusi.get() >= 1 })
            assertTrue((System.nanoTime() - inizio) / 1_000_000 < 3_000)
            assertEquals(1, telefono.salutiRicevuti.get())
            val stato = a.stato().telefoni.single()
            assertEquals(0, stato.giri)
            assertEquals("IOException", stato.ultimoErrore)
            a.close()
        }
    }

    @Test fun telefonoMutoDopoLaProvaChiusoAlControllo() {
        // Dopo la prova il canale non ha scadenza: il lettore del PC resta in una lettura senza fine. Il controllo dei
        // 30 s (qui 300 ms) non riceve risposta e chiude il socket da un altro thread.
        val archivio = archivioPcAbbinato(cartelle.root)
        TelefonoFinto(archivioTelefonoPer(archivio), mutoDopo = 1).use { telefono ->
            val a = allineamento(
                archivio, InetSocketAddress(loopback, telefono.porta),
                TempiCollegamento(controlloMs = 300, rispostaMs = 500, primaAttesaMs = 60_000),
            )
            a.avvia()
            // "In attesa" vuol dire che la conversazione è finita, e finisce solo quando il lettore bloccato è uscito.
            assertTrue(aspetta(10_000) { a.stato().telefoni.singleOrNull()?.let { it.giri == 1 && it.stato == "in attesa" } == true })
            assertEquals("IOException", a.stato().telefoni.single().ultimoErrore)
            assertEquals(1, telefono.salutiRicevuti.get())
            // Il telefono torna a leggere e trova il collegamento chiuso dal PC.
            telefono.riprendi()
            assertTrue(aspetta(5_000) { telefono.chiusi.get() == 1 })
            assertEquals(1, telefono.sessioni.get())
            a.close()
        }
    }

    @Test fun scritturaBloccataChiusaDaUnAltroThread() {
        // Il telefono dopo la prova non legge più: i blocchi grandi riempiono i buffer e la scrittura del PC si ferma.
        val archivio = archivioPcAbbinato(cartelle.root)
        TelefonoFinto(archivioTelefonoPer(archivio), mutoDopo = 0).use { telefono ->
            val motore = MotoreCheScriveTanto()
            val a = allineamento(
                archivio, InetSocketAddress(loopback, telefono.porta),
                TempiCollegamento(invioMs = 500, rispostaMs = 60_000, primaAttesaMs = 60_000), motore = motore,
            )
            a.avvia()
            assertTrue(aspetta(15_000) { a.stato().telefoni.singleOrNull()?.stato == "in attesa" })
            // La scrittura bloccata cade perché la guardia ha chiuso il socket, non per la risposta mancata.
            assertEquals("SocketException", a.stato().telefoni.single().ultimoErrore)
            assertTrue("blocchi mandati ${motore.mandati.get()}", motore.mandati.get() < MotoreCheScriveTanto.BLOCCHI)
            telefono.riprendi()
            assertTrue(aspetta(10_000) { telefono.chiusi.get() == 1 })
            a.close()
        }
    }

    @Test fun rispondeUnAltroTelefonoAbbinatoConLoStessoNome() {
        // Due telefoni abbinati con lo stesso nome; all'indirizzo risponde solo il secondo. Conta l'id, mai il nome.
        val archivio = archivioPcAbbinato(cartelle.root)
        archivio.salva(Abbinamento(ID_ALTRO_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        TelefonoFinto(archivioTelefonoPer(archivio), id = ID_ALTRO_TELEFONO).use { telefono ->
            val a = allineamento(archivio, InetSocketAddress(loopback, telefono.porta), TempiCollegamento(controlloMs = 200, primaAttesaMs = 200))
            a.avvia()
            fun di(id: String) = a.stato().telefoni.firstOrNull { it.id == id }
            assertTrue(aspetta(10_000) { (di(ID_ALTRO_TELEFONO)?.giri ?: 0) >= 1 && di(ID_TELEFONO)?.ultimoErrore == "non_abbinato" })
            assertEquals(0, di(ID_TELEFONO)!!.giri)
            a.close()
        }
        // Il telefono sbagliato all'indirizzo non toglie niente.
        assertNotNull(archivio.trova(ID_TELEFONO))
        assertNotNull(archivio.trova(ID_ALTRO_TELEFONO))
    }

    @Test fun rifiutiNonFirmatiNonTolgonoLAbbinamento() {
        // Prima della prova chiunque sulla rete può rispondere così: è solo uno stato da mostrare, e il PC riprova.
        val casi = listOf("sconosciuto" to "non_abbinato", "versione" to "versione", "occupato" to "occupato", "gia" to "id_gia_abbinato")
        for ((parola, motivo) in casi) {
            val cartella = cartelle.newFolder()
            val archivio = archivioPcAbbinato(cartella)
            RifiutoFinto(parola).use { rifiuto ->
                val a = allineamento(archivio, InetSocketAddress(loopback, rifiuto.porta), TempiCollegamento(primaAttesaMs = 100))
                a.avvia()
                assertTrue(parola, aspetta(5_000) { rifiuto.rifiuti.get() >= 3 })
                val stato = a.stato().telefoni.single()
                assertEquals(parola, motivo, stato.ultimoErrore)
                assertEquals(parola, 0, stato.giri)
                a.close()
            }
            assertNotNull(parola, archivio.trova(ID_TELEFONO))
            assertNotNull(parola, ArchivioAbbinamentiPc(cartella, CassaforteFinta).trova(ID_TELEFONO))
        }
    }

    /** Manda blocchi da 4 MB che non si comprimono, senza aspettare risposte: con un telefono che non legge la scrittura si blocca. */
    private class MotoreCheScriveTanto : MotoreSessione {
        private val dati = JsonPrimitive(Base64.getEncoder().encodeToString(Random(1).nextBytes(3 * 1024 * 1024)))
        val mandati = AtomicInteger()

        override suspend fun giro(conversazione: ConversazioneTelefono, arrivato: MessaggioAllineamento?) {
            repeat(BLOCCHI) {
                conversazione.invia(MessaggioAllineamento(MessaggioAllineamento.BLOCCO, dati))
                mandati.incrementAndGet()
            }
            conversazione.ricevi()
        }

        override fun impronta() = "tanto"

        companion object {
            const val BLOCCHI = 30
        }
    }

    @Test fun sessioneCheCadeSubitoNonAzzeraLeAttese() {
        val archivio = archivioPcAbbinato(cartelle.root)
        TelefonoFinto(archivioTelefonoPer(archivio), rispondeAiSaluti = false).use { telefono ->
            val a = allineamento(archivio, InetSocketAddress(loopback, telefono.porta), TempiCollegamento(rispostaMs = 200, primaAttesaMs = 300))
            a.avvia()
            Thread.sleep(3_500)
            // Attese 300, 600, 1200, 2400 ms dopo ogni giro fallito: circa 4 sessioni (con l'attesa sempre a 300 sarebbero 7 o più).
            val sessioni = telefono.sessioni.get()
            assertTrue("sessioni $sessioni", sessioni in 3..5)
            a.close()
        }
    }

    @Test fun ricercaRifiutataDaWindowsSiRiprova() {
        val archivio = archivioPcAbbinato(cartelle.root)
        val ricerca = AtomicReference<RicercaFinta>()
        val a = allineamento(
            archivio,
            tempi = TempiCollegamento(rinnovoRicercaMs = 100),
            creaRicerca = { cb -> RicercaFinta(cb, rifiutaLePrime = 2).also(ricerca::set) },
            connetti = { _, _, _ -> throw ConnectException("finto") },
        )
        a.avvia()
        assertTrue(aspetta(5_000) { a.stato().ricerca == "aperta" })
        assertTrue(ricerca.get().aperture.get() >= 3)
        a.close()
    }

    @Test fun ricercaNonDisponibileSenzaLibreria() {
        val archivio = archivioPcAbbinato(cartelle.root)
        val a = allineamento(archivio, creaRicerca = { null }, connetti = { _, _, _ -> throw ConnectException("finto") })
        a.avvia()
        assertTrue(aspetta(5_000) { a.stato().ricerca == "non disponibile" })
        a.close()
    }

    @Test fun regoleDelFirewallUgualiPrimaEDopoUnaCorsa() {
        val prima = regoleFirewall()
        assumeTrue("serve Windows con Get-NetFirewallApplicationFilter", prima != null)
        val archivio = archivioPcAbbinato(cartelle.root)
        TelefonoFinto(archivioTelefonoPer(archivio)).use { telefono ->
            val a = allineamento(archivio, InetSocketAddress(loopback, telefono.porta), TempiCollegamento(controlloMs = 200))
            a.avvia()
            assertTrue(aspetta(10_000) { (a.stato().telefoni.singleOrNull()?.giri ?: 0) >= 2 })
            a.close()
        }
        assertEquals(prima, regoleFirewall())
    }

    /** Quante regole del firewall di Windows riguardano java o brotify (per programma, non per nome); null se non si può contare. */
    private fun regoleFirewall(): Int? {
        if (!System.getProperty("os.name").startsWith("Windows")) return null
        return try {
            val comando = "(Get-NetFirewallApplicationFilter | Where-Object { \$_.Program -match 'java|brotify' } | Measure-Object).Count"
            val processo = ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", comando).redirectErrorStream(true).start()
            val uscita = processo.inputStream.bufferedReader().readText().trim()
            if (!processo.waitFor(60, java.util.concurrent.TimeUnit.SECONDS) || processo.exitValue() != 0) null else uscita.toIntOrNull()
        } catch (_: java.io.IOException) {
            null
        }
    }

    @Test fun senzaAbbinamentiNienteInRete() {
        val archivio = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta)
        val ricerca = AtomicReference<RicercaFinta>()
        val tentativi = Collections.synchronizedList(ArrayList<String>())
        val a = allineamento(
            archivio,
            creaRicerca = { cb -> RicercaFinta(cb).also(ricerca::set) },
            gateway = { InetAddress.getByName("10.0.0.3") },
            connetti = { _, indirizzo, _ -> tentativi += indirizzo.inTesto(); throw ConnectException("finto") },
        )
        a.avvia()
        Thread.sleep(500)
        // Nessuna ricerca creata, nessun collegamento, nessun file scritto.
        assertEquals(null, ricerca.get())
        assertEquals("spenta", a.stato().ricerca)
        assertTrue(a.stato().telefoni.isEmpty())
        assertTrue(tentativi.isEmpty())
        assertTrue(cartelle.root.list()!!.isEmpty())
        // Il primo abbinamento (Z8) accende la ricerca e il collegamento.
        archivio.salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        assertTrue(aspetta(5_000) { a.stato().ricerca == "aperta" && a.stato().telefoni.size == 1 })
        assertNotNull(ricerca.get())
        assertEquals(1, ricerca.get().aperture.get())
        a.close()
        assertEquals("spenta", a.stato().ricerca)
        assertEquals(1, ricerca.get().chiusure.get())
    }

    @Test fun chiusuraSenzaAvvioEDoppia() {
        val a = allineamento(ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta))
        a.close()
        a.close()
        assertEquals("spenta", a.stato().ricerca)
    }
}
