package it.fonoteca.allineamento

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream
import java.security.SecureRandom
import java.security.Security
import kotlin.concurrent.thread
import kotlin.io.encoding.Base64
import kotlin.random.Random

/** Byte a caso, connessioni mute, registri e provider (Z5). */
class RobustezzaAllineamentoTest {
    private val chiave = ByteArray(32) { (it * 7).toByte() }
    private val archivioTelefono = ArchivioInMemoria().apply { salva(Abbinamento(identitaPc.id, "PC di casa", chiave)) }

    /** Un punto ECDH vero, perché alcuni saluti a caso arrivino fino alla prova. */
    private val puntoVero = CifrarioAllineamento.nuovaChiaveEcdh(SecureRandom()).pubblica

    /** Un pacchetto a caso: byte qualunque, oppure lunghezza giusta con dentro byte qualunque o un saluto quasi giusto. */
    private fun pacchettoACaso(caso: Random): ByteArray = when (caso.nextInt(4)) {
        0 -> caso.nextBytes(caso.nextInt(0, 3000))
        1 -> conLunghezza(caso.nextBytes(caso.nextInt(0, 3000)))
        2 -> conLunghezza(salutoQuasiGiusto(caso).encodeToByteArray())
        else -> conLunghezza(cambiaUnBit(salutoQuasiGiusto(caso).encodeToByteArray(), caso))
    }

    private fun salutoQuasiGiusto(caso: Random): String {
        val scopo = listOf("sessione", "abbina", "altro").random(caso)
        val ecdh = Base64.encode(
            when (caso.nextInt(3)) {
                0 -> puntoVero
                1 -> caso.nextBytes(65).also { it[0] = 4 }
                else -> caso.nextBytes(caso.nextInt(0, 80))
            },
        )
        val casuale = Base64.encode(caso.nextBytes(if (caso.nextBoolean()) 32 else caso.nextInt(0, 40)))
        val giro1 = Base64.encode(caso.nextBytes(caso.nextInt(0, 2000)))
        val id = if (caso.nextBoolean()) identitaPc.id else Base64.encode(caso.nextBytes(caso.nextInt(0, 80)))
        return """{"protocollo":${caso.nextInt(-1, 3)},"scopo":"$scopo","id":"$id","nome":"x","casuale":"$casuale","ecdh":"$ecdh","giro1":"$giro1"}"""
    }

    private fun conLunghezza(contenuto: ByteArray) = ByteArray(4 + contenuto.size).also {
        for (i in 0 until 4) it[i] = (contenuto.size ushr (24 - 8 * i)).toByte()
        contenuto.copyInto(it, 4)
    }

    /** Il telefono risponde a [ingresso]: deve finire con un errore del protocollo o di lettura, mai con altro. */
    private fun rispondiA(ingresso: ByteArray, sportello: SportelloAbbinamento?) {
        val tubo = TuboAllineamento(ByteArrayInputStream(ingresso), ByteArrayOutputStream())
        try {
            RisponditoreAllineamento.rispondi(tubo, identitaTelefono, archivioTelefono, sportello, { "042517" })
            fail("byte a caso accettati")
        } catch (_: IOException) {
        }
    }

    private fun memoriaUsata(): Long {
        repeat(3) { System.gc(); Thread.sleep(50) }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    }

    @Test
    fun `10000 pacchetti di byte a caso - nessun crollo e memoria stabile`() {
        val caso = Random(2026_12_08)
        var dopoIlRiscaldamento = 0L
        for (i in 1..10_000) {
            val pacchetto = pacchettoACaso(caso)
            // All'apertura del telefono, con e senza abbinamento in corso.
            rispondiA(pacchetto, if (i % 2 == 0) SportelloAbbinamento() else null)
            // E dentro una sessione già aperta.
            val canale = CanaleSicuro(
                TuboAllineamento(ByteArrayInputStream(if (i % 2 == 0) conLunghezza(pacchetto) else pacchetto), ByteArrayOutputStream()),
                identitaPc.id, "PC di casa", 1, ByteArray(32), chiave,
            )
            try {
                canale.ricevi()
                fail("byte a caso decifrati")
            } catch (_: IOException) {
            }
            if (i == 1_000) dopoIlRiscaldamento = memoriaUsata()
        }
        val allaFine = memoriaUsata()
        val crescita = (allaFine - dopoIlRiscaldamento) / 1024 / 1024
        println("Memoria dopo 1.000 pacchetti: ${dopoIlRiscaldamento / 1024 / 1024} MB, dopo 10.000: ${allaFine / 1024 / 1024} MB")
        assertTrue("la memoria cresce di $crescita MB", crescita < 16)
        assertTrue(archivioTelefono.abbinamenti.size == 1)
    }

    @Test
    fun `byte a caso su socket veri - il telefono chiude ogni collegamento`() {
        val caso = Random(8)
        repeat(300) {
            val (pc, telefono) = coppiaDiTubi()
            val (_, esito) = inParallelo(pc, telefono, {
                pc.scriviPacchetto(pacchettoACaso(caso))
                pc.close()
            }, { RisponditoreAllineamento.rispondi(telefono, identitaTelefono, archivioTelefono, SportelloAbbinamento(), { "042517" }) })
            assertTrue(esito.exceptionOrNull() is IOException)
            telefono.close()
        }
    }

    @Test
    fun `connessione muta o che manda un byte alla volta - chiusa entro 2 secondi`() {
        for (goccia in listOf(false, true)) {
            val (pc, telefono) = coppiaDiSocket()
            val goccioline = if (goccia) {
                thread {
                    runCatching {
                        // Un pacchetto annunciato da 4 KB, poi un byte ogni 300 ms.
                        pc.getOutputStream().write(byteArrayOf(0, 0, 0x10, 0))
                        repeat(20) {
                            pc.getOutputStream().write(0)
                            Thread.sleep(300)
                        }
                    }
                }
            } else {
                null
            }
            val inizio = System.nanoTime()
            val esito = runCatching {
                RisponditoreAllineamento.rispondi(TuboSocket(telefono), identitaTelefono, archivioTelefono, null, { null })
            }
            val millis = (System.nanoTime() - inizio) / 1_000_000
            assertTrue(esito.exceptionOrNull() is IOException)
            assertTrue("chiusa dopo $millis ms", millis in 1_900..2_600)
            pc.close()
            telefono.close()
            goccioline?.join()
        }
    }

    @Test
    fun `nessuna chiave e nessun codice nei registri`() {
        val vecchio = System.err
        val registro = ByteArrayOutputStream()
        System.setErr(PrintStream(registro, true, "UTF-8"))
        val chiavi = ArrayList<ByteArray>()
        try {
            // Un abbinamento riuscito, uno sbagliato, una sessione con un messaggio e una respinta.
            val archivioPc = ArchivioInMemoria()
            val archivioTel = ArchivioInMemoria()
            val generatore = object : SecureRandom() {
                override fun nextInt(bound: Int) = 42517
            }
            for (codiceTelefono in listOf("042517", "042518")) {
                val (pc, tel) = coppiaDiTubi()
                // Il secondo tentativo, con il codice sbagliato, parte da archivi vuoti: un id già abbinato si ferma prima.
                val (daiPc, daiTel) = if (codiceTelefono == "042517") archivioPc to archivioTel else ArchivioInMemoria() to ArchivioInMemoria()
                inParallelo(
                    pc, tel,
                    { AbbinamentoAllineamento.chiama(pc, identitaPc, CodiceAbbinamento.nuovo(0L, generatore), daiPc, { 0L }) },
                    { RisponditoreAllineamento.rispondi(tel, identitaTelefono, daiTel, SportelloAbbinamento(), { codiceTelefono }) },
                )
                pc.close()
                tel.close()
            }
            chiavi += archivioPc.trova(identitaTelefono.id)!!.chiave()
            val (pc, tel) = coppiaDiTubi()
            val (canalePc, canaleTel) = inParallelo(
                pc, tel,
                { SessioneAllineamento.chiama(pc, identitaPc, archivioPc) },
                { RisponditoreAllineamento.rispondi(tel, identitaTelefono, archivioTel, null, { null }) },
            )
            canalePc.getOrThrow().invia(MessaggioAllineamento("blocco", JsonPrimitive("ciao")))
            (canaleTel.getOrThrow() as CollegamentoRicevuto.Sessione).canale.ricevi()
            canalePc.getOrThrow().close()
            val (pc2, tel2) = coppiaDiTubi()
            inParallelo(
                pc2, tel2,
                { SessioneAllineamento.chiama(pc2, identitaPc, archivioPc) },
                { RisponditoreAllineamento.rispondi(tel2, identitaTelefono, ArchivioInMemoria(), null, { null }) },
            )
            pc2.close()
            tel2.close()
        } finally {
            System.setErr(vecchio)
        }
        val testo = registro.toString("UTF-8")
        assertTrue("il registro non ha catturato niente: $testo", testo.contains("abbinato con «Redmi 12»"))
        assertTrue(testo.contains("abbinamento, esito: codice_sbagliato"))
        assertTrue(testo.contains("sessione, esito: non_abbinato"))
        for (k in chiavi) {
            val forme = listOf(
                k.toHexString(), k.toHexString().uppercase(), Base64.encode(k), java.util.Base64.getUrlEncoder().encodeToString(k),
                k.joinToString(", "), k.contentToString(),
            )
            forme.forEach { assertFalse("chiave nel registro", testo.contains(it)) }
            // Anche solo un pezzo di 8 byte della chiave.
            assertFalse(testo.contains(k.copyOfRange(0, 8).toHexString()))
        }
        assertFalse("codice nel registro", testo.contains("042517") || testo.contains("042518"))
    }

    @Test
    fun `nessun provider di Bouncy Castle registrato`() {
        // Prima un giro completo, poi il controllo.
        val (pc, tel) = coppiaDiTubi()
        inParallelo(
            pc, tel,
            { AbbinamentoAllineamento.chiama(pc, identitaPc, CodiceAbbinamento.nuovo(0L), ArchivioInMemoria(), { 0L }) },
            { RisponditoreAllineamento.rispondi(tel, identitaTelefono, ArchivioInMemoria(), SportelloAbbinamento(), { "000000" }) },
        )
        pc.close()
        tel.close()
        assertTrue(Security.getProviders().none { it.name == "BC" || it.javaClass.name.startsWith("org.bouncycastle") })
    }

    @Test
    fun `testi di abbinamento e codice senza segreti`() {
        val abbinamento = Abbinamento("abc", "Redmi 12", chiave)
        assertFalse(abbinamento.toString().contains(chiave.toHexString()))
        assertFalse(abbinamento.toString().contains(chiave.contentToString()))
        // La chiave data all'abbinamento non si cambia da fuori.
        abbinamento.chiave()[0] = 99
        assertEquals(chiave[0], abbinamento.chiave()[0])
        val errore = ErroreAllineamento(MotivoAllineamento.ALTERATO)
        assertEquals("allineamento: alterato", errore.message)
    }

    @Test
    fun `al massimo 5 tentativi al minuto per indirizzo`() {
        val limite = LimiteTentativi()
        repeat(5) { assertTrue(limite.permesso("192.168.1.20", 1_000L + it)) }
        assertFalse(limite.permesso("192.168.1.20", 2_000L))
        assertTrue(limite.permesso("192.168.1.21", 2_000L))
        assertFalse(limite.permesso("192.168.1.20", 60_999L))
        assertTrue(limite.permesso("192.168.1.20", 61_000L))
    }

    @Test
    fun `decompressione tronca o con byte in piu - respinta`() {
        val compresso = CifrarioAllineamento.comprimi("{\"tipo\":\"blocco\"}".encodeToByteArray())
        assertEquals(MotivoAllineamento.PROTOCOLLO, runCatching { CifrarioAllineamento.decomprimi(compresso.copyOf(compresso.size - 2), 1000) }.motivo())
        assertEquals(MotivoAllineamento.PROTOCOLLO, runCatching { CifrarioAllineamento.decomprimi(compresso + byteArrayOf(1, 2), 1000) }.motivo())
        assertEquals("{\"tipo\":\"blocco\"}", CifrarioAllineamento.decomprimi(compresso, 1000).decodeToString())
    }
}
