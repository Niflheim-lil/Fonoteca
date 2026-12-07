package it.fonoteca.pc.multimedia

import com.sun.jna.Native
import com.sun.jna.WString
import it.fonoteca.player.StatoPlayer
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList

/** SMTCAdapter.dll costruita da pc/nativo/smtc: risorse, impronta, nomi esportati, estrazione, init che non riesce. */
class DllSmtcTest {
    @get:Rule val cartelle = TemporaryFolder()

    private fun risorsa(nome: String): ByteArray? = javaClass.classLoader.getResourceAsStream(nome)?.use { it.readBytes() }
    private val dll: ByteArray get() = risorsa(DllSmtc.RISORSA)!!
    private val attesa: String get() = risorsa(DllSmtc.RISORSA + ".sha256")!!.toString(Charsets.US_ASCII).trim()

    @Test fun laDllDelleRisorseHaLImprontaScrittaAccanto() {
        assertTrue("impronta di 64 cifre esadecimali", Regex("^[0-9a-f]{64}$").matches(attesa))
        assertEquals(attesa, DllSmtc.impronta(dll))
    }

    @Test fun laDllHaGliStessiNomiEsportatiDiJmtcESenzaRedistributable() {
        val (esportati, importate) = leggiPe(dll)
        // L'elenco della DLL di JMTC 0.0.3 (lo stesso che il workflow controlla con dumpbin).
        val attesi = File("nativo/smtc/esportati-attesi.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(55, attesi.size)
        assertEquals(attesi.sorted(), esportati.sorted())
        // /MT: la libreria C++ è dentro la DLL, chi installa Brotify non ha bisogno del Visual C++ Redistributable.
        val crt = importate.filter { it.startsWith("MSVCP", ignoreCase = true) || it.startsWith("VCRUNTIME", ignoreCase = true) }
        assertEquals(emptyList<String>(), crt)
    }

    @Test fun siEstraeUnaVoltaESiRiscriveSeQualcunoLaCambia() {
        val cartella = cartelle.newFolder("nativo")
        val file = DllSmtc.estrai(cartella)
        assertEquals(File(File(cartella, attesa), DllSmtc.NOME), file)
        assertArrayEquals(dll, file.readBytes())
        assertEquals("nessun file temporaneo rimasto", listOf(DllSmtc.NOME), file.parentFile.list()!!.toList())

        val prima = file.lastModified() - 10_000
        file.setLastModified(prima)
        DllSmtc.estrai(cartella)
        assertEquals("già giusta: non si riscrive", prima, file.lastModified())

        file.writeBytes(dll.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        DllSmtc.estrai(cartella)
        assertArrayEquals("cambiata da fuori: si rimette quella delle risorse", dll, file.readBytes())
    }

    @Test fun unaDllConUnImprontaDiversaNonSiEstrae() {
        val cartella = cartelle.newFolder("nativo")
        val cambiata = dll.copyOf().also { it[100] = (it[100] + 1).toByte() }
        val errore = runCatching {
            DllSmtc.estrai(cartella) { nome -> if (nome == DllSmtc.RISORSA) cambiata else risorsa(nome) }
        }.exceptionOrNull()
        assertTrue(errore is IllegalStateException)
        assertEquals("niente su disco", 0, cartella.list()!!.size)
        val senzaImpronta = runCatching {
            DllSmtc.estrai(cartella) { nome -> if (nome == DllSmtc.RISORSA) dll else "non è un'impronta".toByteArray() }
        }.exceptionOrNull()
        assertTrue(senzaImpronta is IllegalStateException)
    }

    /** SMTCAdapter.dll finta: init restituisce [esito]; annota le chiamate. */
    private class DllFinta(val esito: Int) {
        val chiamate = CopyOnWriteArrayList<String>()
        val dll: AdattatoreSmtc = java.lang.reflect.Proxy.newProxyInstance(
            AdattatoreSmtc::class.java.classLoader, arrayOf(AdattatoreSmtc::class.java),
        ) { _, m, a ->
            chiamate += m.name + (a?.joinToString(prefix = "(", postfix = ")") ?: "()")
            when (m.returnType) {
                Integer.TYPE -> esito
                java.lang.Byte.TYPE -> 0.toByte()
                else -> null
            }
        } as AdattatoreSmtc
    }

    @Test fun seInitNonRiesceBrotifyVaAvantiSenzaControlli() {
        val finta = DllFinta(0x80004005.toInt())
        val diario = CopyOnWriteArrayList<String>()
        val controlli = ControlliSmtc.apri({}, { diario += it }, carica = { finta.dll }, windows = true)
        assertEquals(ControlliVuoti, controlli)
        assertEquals("dopo un init non riuscito la DLL non si usa più", listOf("init()"), finta.chiamate.toList())
        assertTrue(diario.joinToString(), diario.single().contains("init della DLL non riuscito (HRESULT 0x80004005)"))
        controlli.mostra(infoMultimediali(StatoPlayer(BRANO), null))
        controlli.close()
    }

    @Test fun seLaDllNonSiCaricaBrotifyVaAvantiSenzaControlli() {
        val diario = CopyOnWriteArrayList<String>()
        val controlli = ControlliSmtc.apri({}, { diario += it }, carica = { throw UnsatisfiedLinkError("SMTCAdapter.dll assente") }, windows = true)
        assertEquals(ControlliVuoti, controlli)
        assertTrue(diario.joinToString(), diario.single().contains("SMTCAdapter.dll assente"))
    }

    @Test fun conInitRiuscitoIPulsantiSiCollegano() {
        val finta = DllFinta(0)
        val controlli = ControlliSmtc.apri({}, {}, carica = { finta.dll }, windows = true)
        try {
            assertTrue(controlli is ControlliSmtc)
            val chiamate = finta.chiamate.map { it.substringBefore('(') }
            assertEquals("init", chiamate.first())
            assertTrue(chiamate.containsAll(listOf("setOnPlay", "setOnPause", "setOnStop", "setOnNext", "setOnPrevious")))
            assertTrue("setEnabled(true)" in finta.chiamate)
        } finally {
            controlli.close()
        }
        assertTrue("all'uscita la sessione si spegne", "setEnabled(false)" in finta.chiamate)
    }

    /**
     * La DLL vera su Windows: prima di init le funzioni non fanno niente (niente accessi non validi), init risponde 0 e
     * i controlli mostrano un brano e si chiudono senza errori. La sessione resta nel riquadro del volume per un attimo.
     */
    @Test fun laDllVeraRispondeAncheSenzaInit() {
        Assume.assumeTrue(System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val diario = CopyOnWriteArrayList<String>()
        val controlli = ControlliSmtc.apri({}, { diario += it }, carica = {
            Native.load(DllSmtc.estrai(cartelle.newFolder("nativo")).absolutePath, AdattatoreSmtc::class.java).also {
                it.setMusicTitle(WString("prima di init"))
                it.update()
                it.setPlaybackState(3)
                assertEquals(0.toByte(), it.thumbnailLoaded())
            }
        })
        try {
            assertTrue(diario.joinToString(), controlli is ControlliSmtc)
            controlli.mostra(infoMultimediali(StatoPlayer(BRANO, durataMs = 200_000), null))
        } finally {
            controlli.close()
        }
        assertFalse(diario.joinToString(), diario.any { "non" in it })
    }

    private companion object {
        val BRANO = Brano(Fonte.YOUTUBE_MUSIC, "x", "Onde corte", listOf("I Segnali Lontani"), "Notturni", 200, null)

        /** Nomi esportati e DLL importate di un file PE a 64 bit: le stesse letture di dumpbin /exports e /dependents. */
        fun leggiPe(b: ByteArray): Pair<List<String>, List<String>> {
            val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            val pe = buf.getInt(0x3C)
            assertEquals("firma PE", 0x00004550, buf.getInt(pe))
            assertEquals("Windows x64", 0x8664, buf.getShort(pe + 4).toInt() and 0xFFFF)
            val opzionale = pe + 24
            assertEquals("PE32+", 0x20B, buf.getShort(opzionale).toInt())
            val cartelle = opzionale + 112
            val sezioni = (0 until buf.getShort(pe + 6).toInt()).map { i ->
                val s = opzionale + buf.getShort(pe + 20).toInt() + i * 40
                Triple(buf.getInt(s + 12), maxOf(buf.getInt(s + 8), buf.getInt(s + 16)), buf.getInt(s + 20))
            }
            fun posizione(rva: Int) = sezioni.first { (va, dim) -> rva >= va && rva < va + dim }.let { (va, _, inizio) -> rva - va + inizio }
            fun testo(rva: Int): String {
                val inizio = posizione(rva)
                var fine = inizio
                while (b[fine] != 0.toByte()) fine++
                return String(b, inizio, fine - inizio, Charsets.US_ASCII)
            }
            val esportazioni = posizione(buf.getInt(cartelle))
            val nomi = (0 until buf.getInt(esportazioni + 24)).map { testo(buf.getInt(posizione(buf.getInt(esportazioni + 32)) + 4 * it)) }
            val importate = generateSequence(posizione(buf.getInt(cartelle + 8))) { it + 20 }
                .map { buf.getInt(it + 12) }.takeWhile { it != 0 }.map(::testo).toList()
            return nomi to importate
        }
    }
}
