package it.fonoteca.pc.aggiornamenti

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * L'aggiornatore del PC contro un GitHub finto: un server HTTP locale del JDK (com.sun.net.httpserver), mai GitHub
 * vero, mai un installatore vero (il lancio si annota e basta). I casi del piano: versione più nuova, uguale, più
 * vecchia, anteprima, rilascio senza .exe, impronta sbagliata o assente, file che non è un programma, download
 * interrotto, GitHub che risponde 403 o 500, nessuna richiesta se il programma non è installato.
 */
class AggiornatorePcTest {
    @get:Rule val cartelle = TemporaryFolder()

    private lateinit var server: HttpServer
    private lateinit var base: String
    /** Le richieste arrivate al server, "GET /percorso". */
    private val richieste = CopyOnWriteArrayList<String>()
    /** Cosa risponde il server: percorso -> (codice, corpo, byte dichiarati; null = quelli del corpo). */
    private val risposte = ConcurrentHashMap<String, Triple<Int, ByteArray, Long?>>()

    /** Senza proxy: se un'altra prova ha messo il blocco della rete come ProxySelector, il server locale va raggiunto lo stesso. */
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).readTimeout(5, TimeUnit.SECONDS).build()

    private val lanciati = mutableListOf<List<String>>()
    private var chiusure = 0
    private var ultimo = 0L
    private var adesso = 1_000_000_000L
    private lateinit var cartella: File

    /** Un "installatore" finto: comincia con MZ come un programma di Windows, poi byte qualunque. */
    private val installatore = byteArrayOf('M'.code.toByte(), 'Z'.code.toByte()) + ByteArray(300_000) { (it % 251).toByte() }

    @Before fun avvia() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { e -> rispondi(e) }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
        cartella = File(cartelle.root, "aggiornamenti")
    }

    @After fun ferma() = server.stop(0)

    private fun rispondi(e: HttpExchange) {
        richieste += "${e.requestMethod} ${e.requestURI.path}"
        val (codice, corpo, dichiarati) = risposte[e.requestURI.path] ?: Triple(404, ByteArray(0), null)
        runCatching {
            e.sendResponseHeaders(codice, dichiarati ?: corpo.size.toLong().takeIf { it > 0 } ?: -1)
            e.responseBody.write(corpo)
        }
        // Con meno byte dei dichiarati la chiusura fallisce e la connessione si interrompe: è il download interrotto.
        runCatching { e.close() }
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** La risposta di releases/latest con l'installatore [nome] di [byte] byte e impronta [digest]. */
    private fun pubblica(versione: String, nome: String = "Brotify-Setup-$versione.exe", byte: Long = installatore.size.toLong(),
                         digest: String? = "sha256:${sha(installatore)}", prerelease: Boolean = false) {
        val d = digest?.let { ""","digest":"$it"""" } ?: ""
        val json = """{"tag_name":"v$versione","body":"Novità della $versione","prerelease":$prerelease,"assets":[
            {"name":"brotify-$versione.apk","browser_download_url":"$base/scarica/brotify.apk","size":10},
            {"name":"$nome","browser_download_url":"$base/scarica/$nome","size":$byte$d}]}"""
        risposte["/latest"] = Triple(200, json.toByteArray(), null)
        risposte["/scarica/$nome"] = Triple(200, installatore, null)
    }

    /** [installato] false: spento, come lo sceglie [sceltaSorgente] senza brotify.installato (provato a parte). */
    private fun aggiornatore(installata: String = "0.10.0", installato: Boolean = true) = AggiornatorePc(
        installata, if (installato) SorgenteGitHub("$base/latest", client) else null,
        cartella, { ultimo }, { ultimo = it }, lancia = { lanciati += it }, chiudi = { chiusure++ }, orologio = { adesso },
    )

    @Test fun oraDelControlloNonSalvataNonFaCadereIlControllo() = runBlocking {
        pubblica("0.11.0")
        val a = AggiornatorePc(
            "0.10.0", SorgenteGitHub("$base/latest", client), cartella, { ultimo }, { throw java.io.IOException("disco pieno") },
            lancia = { lanciati += it }, chiudi = { chiusure++ }, orologio = { adesso },
        )
        assertEquals("0.11.0", a.controlla()?.versione)
    }

    @Test fun versionePiuNuovaArrivaSiControllaESiLancia() = runBlocking {
        pubblica("0.11.0")
        val a = aggiornatore()
        val r = a.controlla()
        assertEquals("0.11.0", r?.versione)
        assertEquals(r, a.trovato.value)
        assertEquals(adesso, ultimo)
        val avanzamenti = mutableListOf<Float>()
        val esito = a.prepara(r!!) { avanzamenti += it }
        assertTrue("$esito", esito is EsitoPreparazione.Pronto)
        val f = (esito as EsitoPreparazione.Pronto).installatore
        assertEquals("Brotify-Setup-0.11.0.exe", f.name)
        assertTrue(installatore.contentEquals(f.readBytes()))
        assertEquals(listOf(f.name), cartella.list()!!.toList())
        assertEquals(1f, avanzamenti.last())
        assertTrue(avanzamenti.zipWithNext().all { (x, y) -> y >= x })
        a.installaERiavvia(f)
        assertEquals(listOf(RegoleAggiornamenti.comando(f)), lanciati)
        assertTrue(lanciati.single().containsAll(listOf("/CLOSEAPPLICATIONS", "/RIAPRI=1")))
        assertEquals(1, chiusure)
        assertEquals(listOf("GET /latest", "GET /scarica/Brotify-Setup-0.11.0.exe"), richieste.toList())
    }

    @Test fun versioneUgualeOPiuVecchiaNienteAvviso() = runBlocking {
        pubblica("0.10.0")
        assertNull(aggiornatore("0.10.0").controlla())
        assertEquals(Result.success(null), aggiornatore("0.10.0").cercaAdesso())
        pubblica("0.9.5")
        assertNull(aggiornatore("0.10.0").controlla(forza = true))
        // Il controllo è riuscito: l'ora resta segnata, anche se non c'è niente.
        assertEquals(adesso, ultimo)
        assertFalse(richieste.any { it.contains("/scarica/") })
    }

    @Test fun anteprima() = runBlocking {
        // Chi ha l'anteprima riceve la versione vera; un'anteprima pubblicata (prerelease) non arriva a nessuno.
        pubblica("0.11.0")
        assertEquals("0.11.0", aggiornatore("0.11.0-anteprima2").controlla()?.versione)
        pubblica("0.12.0-anteprima1", prerelease = true)
        assertNull(aggiornatore("0.11.0").controlla(forza = true))
    }

    @Test fun rilascioSenzaExeNienteAvviso() = runBlocking {
        pubblica("0.11.0", nome = "Brotify-0.11.0.zip")
        val a = aggiornatore()
        assertEquals(Result.success(null), a.cercaAdesso())
        assertNull(a.trovato.value)
    }

    @Test fun improntaSbagliataNonSiInstalla() = runBlocking {
        pubblica("0.11.0", digest = "sha256:${"0".repeat(64)}")
        val a = aggiornatore()
        val esito = a.prepara(a.controlla()!!) {}
        assertEquals(EsitoPreparazione.Scartato(TestiAggiornamentiPc.IMPRONTA_DIVERSA), esito)
        assertEquals(emptyList<String>(), cartella.list()!!.toList())
        assertTrue(lanciati.isEmpty())
        assertEquals(0, chiusure)
    }

    @Test fun senzaImprontaNonSiInstalla() = runBlocking {
        pubblica("0.11.0", digest = null)
        val a = aggiornatore()
        assertEquals(EsitoPreparazione.Scartato(TestiAggiornamentiPc.SENZA_IMPRONTA), a.prepara(a.controlla()!!) {})
        assertEquals(emptyList<String>(), cartella.list()!!.toList())
    }

    @Test fun fileCheNonEUnProgrammaNonSiInstalla() = runBlocking {
        val zip = "PK".toByteArray() + ByteArray(1000)
        pubblica("0.11.0", byte = zip.size.toLong(), digest = "sha256:${sha(zip)}")
        risposte["/scarica/Brotify-Setup-0.11.0.exe"] = Triple(200, zip, null)
        val a = aggiornatore()
        assertEquals(EsitoPreparazione.Scartato(TestiAggiornamentiPc.NON_PROGRAMMA), a.prepara(a.controlla()!!) {})
    }

    @Test fun downloadInterrotto() = runBlocking {
        pubblica("0.11.0")
        val a = aggiornatore()
        val r = a.controlla()!!
        // La connessione si chiude a metà: errore di rete, nessun file (né .parziale) resta.
        risposte["/scarica/Brotify-Setup-0.11.0.exe"] = Triple(200, installatore.copyOf(100_000), installatore.size.toLong())
        assertTrue(a.prepara(r) {} is EsitoPreparazione.NonRiuscito)
        assertEquals(emptyList<String>(), cartella.list()!!.toList())
        // Il server manda meno byte di quelli pubblicati, ma dichiara giusto: la dimensione non torna.
        risposte["/scarica/Brotify-Setup-0.11.0.exe"] = Triple(200, installatore.copyOf(100_000), null)
        val scartato = a.prepara(r) {}
        assertTrue("$scartato", scartato is EsitoPreparazione.Scartato && scartato.motivo.contains("interrotto"))
        assertEquals(emptyList<String>(), cartella.list()!!.toList())
        assertTrue(lanciati.isEmpty())
    }

    @Test fun gitHubCheRifiutaOSiRompe() = runBlocking {
        for (codice in listOf(403, 500)) {
            risposte["/latest"] = Triple(codice, """{"message":"no"}""".toByteArray(), null)
            val a = aggiornatore()
            val esito = a.cercaAdesso()
            assertTrue(esito.isFailure)
            assertTrue("${esito.exceptionOrNull()}", esito.exceptionOrNull()!!.message!!.contains("$codice"))
            assertNull(a.controlla(forza = true))
            assertNull(a.trovato.value)
        }
        // Un controllo non riuscito non conta: all'apertura dopo si riprova.
        assertEquals(0L, ultimo)
        pubblica("0.11.0")
        risposte["/scarica/Brotify-Setup-0.11.0.exe"] = Triple(500, ByteArray(0), null)
        val a = aggiornatore()
        assertTrue(a.prepara(a.controlla()!!) {} is EsitoPreparazione.NonRiuscito)
    }

    @Test fun nonInstallatoNessunaRichiesta() = runBlocking {
        pubblica("0.11.0")
        val a = aggiornatore(installato = false)
        assertFalse(a.acceso)
        assertNull(a.controlla(forza = true))
        assertEquals(Result.success(null), a.cercaAdesso())
        assertTrue(a.prepara(RilascioPc("0.11.0", "", "$base/scarica/Brotify-Setup-0.11.0.exe", 1, null)) {} is EsitoPreparazione.NonRiuscito)
        assertEquals(emptyList<String>(), richieste.toList())
        assertFalse(cartella.exists())
        // Né con l'indirizzo di GitHub: senza brotify.installato la sorgente non c'è proprio.
        assertNull(sceltaSorgente(false, "$base/latest", null, cartelle.root).sorgente)
        assertNull(sceltaSorgente(true, "", null, cartelle.root).sorgente)
        assertTrue(sceltaSorgente(true, "$base/latest", null, cartelle.root).sorgente is SorgenteGitHub)
    }

    @Test fun alMassimoOgniSeiOre() = runBlocking {
        pubblica("0.10.0")
        val a = aggiornatore()
        a.controlla()
        adesso += RegoleAggiornamenti.OGNI_MS - 1
        a.controlla()
        assertEquals(1, richieste.size)
        a.controlla(forza = true)
        assertEquals(2, richieste.size)
        adesso += RegoleAggiornamenti.OGNI_MS
        a.controlla()
        assertEquals(3, richieste.size)
    }

    @Test fun cartellaDiProvaSoloConDatiDiProva() = runBlocking {
        val prova = cartelle.newFolder("prova")
        File(prova, "Brotify-Setup-0.11.0.exe").writeBytes(installatore)
        File(prova, "latest.json").writeText("""{"tag_name":"v0.11.0","assets":[{"name":"Brotify-Setup-0.11.0.exe",
            "browser_download_url":"https://github.com/u/f/releases/download/v0.11.0/Brotify-Setup-0.11.0.exe","size":${installatore.size},
            "digest":"sha256:${sha(installatore)}"}]}""")
        val dati = cartelle.newFolder("Brotify-prova-Y5")
        val scelta = sceltaSorgente(true, "", prova.path, dati)
        assertTrue(scelta.sorgente is SorgenteCartella)
        val a = AggiornatorePc("0.10.0", scelta.sorgente, cartella, { 0L }, {}, lancia = { lanciati += it })
        val esito = a.prepara(a.controlla()!!) {}
        assertTrue("$esito", esito is EsitoPreparazione.Pronto)
        // Con la cartella dei dati veri (si chiama Brotify) la cartella di prova non vale.
        val vera = cartelle.newFolder("Brotify")
        assertNull(sceltaSorgente(true, "", prova.path, vera).sorgente)
        assertTrue(richieste.isEmpty())
    }

    @Test fun laCartellaDiProvaNonEsceDallaCartella() {
        val prova = cartelle.newFolder("prova2")
        File(cartelle.root, "fuori.exe").writeBytes(installatore)
        val s = SorgenteCartella(prova)
        assertTrue(runCatching { s.apri("../fuori.exe").close() }.isFailure)
        assertTrue(runCatching { s.apri("..\\fuori.exe").close() }.isFailure)
    }

    @Test fun siLanciaSoloUnInstallatoreDellaCartella() {
        val a = aggiornatore()
        cartella.mkdirs()
        val altro = cartelle.newFile("altro.exe")
        assertTrue(runCatching { a.installaERiavvia(altro) }.isFailure)
        assertTrue(lanciati.isEmpty())
        assertEquals(0, chiusure)
    }

    @Test fun gliInstallatoriRimastiSiTolgono() = runBlocking {
        pubblica("0.11.0")
        cartella.mkdirs()
        File(cartella, "Brotify-Setup-0.10.0.exe").writeBytes(installatore)
        File(cartella, "Brotify-Setup-0.10.5.exe.parziale").writeBytes(installatore)
        val a = aggiornatore()
        a.pulisci()
        assertEquals(emptyList<String>(), cartella.list()!!.toList())
        val esito = a.prepara(a.controlla()!!) {}
        assertNotNull((esito as EsitoPreparazione.Pronto).installatore)
        assertEquals(listOf("Brotify-Setup-0.11.0.exe"), cartella.list()!!.toList())
    }
}
