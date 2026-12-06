package it.fonoteca.pc.scatti

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import it.fonoteca.home.MotoreHome
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.pc.ArchivioSoundCloudPc
import it.fonoteca.pc.ServiziPc
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.ImpostazioniAspetto
import it.fonoteca.ui.tema.ModoAspetto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

/**
 * I servizi delle foto e delle prove: lo stesso ServiziPc della finestra, ma in una cartella preparata con il
 * database e la Home di prova del comune e senza osservatore della rete. La Home salvata ha la data di adesso, così
 * MotoreHome non la rifà da YouTube.
 */
fun serviziDiProva(cartella: File): ServiziPc {
    cartella.mkdirs()
    for (nome in listOf("fonoteca.db", "fonoteca.db-wal", "fonoteca.db-shm")) copiaRisorsa(nome, File(cartella, nome))
    File(cartella, "home.json").writeText(homeDiAdesso(leggiRisorsa("home.json")))
    return ServiziPc(cartella, rete = SENZA_RETE)
}

private val SENZA_RETE = OsservatoreRete { AutoCloseable {} }

/**
 * Il profilo SoundCloud delle foto: con [collegato] scritto in soundcloud.json (nome e conteggi del profilo pubblico
 * "soundcloud"), senza tolto; poi riletto come a un nuovo avvio. Nessuna richiesta e nessuna playlist toccata.
 */
fun ServiziPc.soundCloudDiProva(collegato: Boolean) {
    val archivio = ArchivioSoundCloudPc(File(cartellaDati, "soundcloud.json"))
    if (collegato) {
        archivio.salvaProfilo("SoundCloud", "https://soundcloud.com/soundcloud", 193L)
        archivio.salvaConteggi(870, 18)
    } else archivio.cancella()
    soundCloud.inizializza()
}

/** Il tema [id] fisso e "Riduci animazioni" acceso, poi la scelta del tema dell'apertura come all'avvio. */
suspend fun ServiziPc.preparaTema(id: IdTema) {
    preferenze.salvaAspetto(ImpostazioniAspetto(modo = ModoAspetto.FISSO, temaFisso = id, riduciAnimazioni = true))
    temi.avvia()
}

/** La Home salvata con la data e la settimana di adesso: per MotoreHome è appena fatta. */
fun homeDiAdesso(testo: String): String {
    val home = Json.parseToJsonElement(testo).jsonObject
    return JsonObject(home + mapOf(
        "generataIl" to JsonPrimitive(System.currentTimeMillis()),
        "settimana" to JsonPrimitive(MotoreHome.settimana()),
    )).toString()
}

private fun leggiRisorsa(nome: String): String = flussoRisorsa(nome).use { it.readBytes().toString(Charsets.UTF_8) }

private fun copiaRisorsa(nome: String, destinazione: File) = flussoRisorsa(nome).use { i -> destinazione.outputStream().use { i.copyTo(it) } }

private fun flussoRisorsa(nome: String) =
    requireNotNull(ReteBloccata::class.java.getResourceAsStream("/$nome")) { "Manca la risorsa di prova $nome (comune/src/jvmTest/resources)" }

/**
 * Nessuna richiesta esce dalle foto e dalle prove: ogni connessione passa da un proxy su una porta chiusa di questo
 * PC e si annota; solo quella verso il proxy stesso va diretta, e fallisce subito. Va installata prima di toccare
 * Rete, che prende il ProxySelector quando crea il client.
 */
object ReteBloccata {
    private val CHIUSO = InetSocketAddress("127.0.0.1", 9)
    val tentativi = CopyOnWriteArrayList<URI>()
    private val selettore = object : ProxySelector() {
        override fun select(uri: URI): List<Proxy> {
            if (uri.host == CHIUSO.hostString) return listOf(Proxy.NO_PROXY)
            tentativi += uri
            return listOf(Proxy(if (uri.scheme == "socket") Proxy.Type.SOCKS else Proxy.Type.HTTP, CHIUSO))
        }
        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: java.io.IOException?) {}
    }

    @Synchronized
    fun installa() {
        if (ProxySelector.getDefault() !== selettore) ProxySelector.setDefault(selettore)
        check(Rete.client.proxySelector === selettore) { "Rete era già pronta prima del blocco: le richieste uscirebbero davvero" }
    }
}

/** Copertine fisse: un riquadro di uno di sei colori con un cerchio chiaro, scelto dall'indirizzo, senza rete e senza cache. */
fun copertineFinte(): ImageLoader = ImageLoader.Builder(PlatformContext.INSTANCE)
    .components { add(Interceptor { catena -> SuccessResult(copertine[Math.floorMod(catena.request.data.hashCode(), copertine.size)].asImage(), catena.request, DataSource.MEMORY) }) }
    .memoryCache(null).diskCache(null)
    .build()

private val copertine: List<Bitmap> = listOf(
    0xFF3B2A6E to 0xFFE06C9F, 0xFF0F4C5C to 0xFF5FD3B5, 0xFF6B2D1A to 0xFFF2A65A,
    0xFF1D2B53 to 0xFF7E9CF5, 0xFF2E3B1F to 0xFFB8D86B, 0xFF4A1F3D to 0xFFF5D76E,
).map { (da, a) ->
    Bitmap().apply {
        allocN32Pixels(96, 96)
        Canvas(this).apply {
            drawRect(Rect.makeWH(96f, 96f), Paint().apply { color = da.toInt() })
            drawCircle(70f, 30f, 38f, Paint().apply { color = a.toInt() })
        }
        setImmutable()
    }
}
