package it.fonoteca.allineamento

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

/** L'archivio delle prove, in memoria; [tolti] come gli archivi veri dalla Z8b (un abbinamento nuovo li sostituisce). */
class ArchivioInMemoria : ArchivioAbbinamenti {
    val abbinamenti = Collections.synchronizedMap(LinkedHashMap<String, Abbinamento>())
    val tolti: MutableSet<String> = Collections.synchronizedSet(HashSet())
    override fun trova(idAltro: String) = abbinamenti[idAltro]
    override fun tolto(idAltro: String) = idAltro in tolti
    override fun salva(abbinamento: Abbinamento) {
        abbinamenti[abbinamento.idAltro] = abbinamento
        tolti -= abbinamento.idAltro
    }
}

val identitaPc = IdentitaDispositivo("a1b2c3d4e5f60718293a4b5c6d7e8f90", "PC di casa")
val identitaTelefono = IdentitaDispositivo("0f1e2d3c4b5a69788796a5b4c3d2e1f0", "Redmi 12")

/**
 * Due socket collegati su 127.0.0.1, con una porta effimera aperta solo per il tempo della connessione: succede solo
 * nelle prove, il programma del PC non apre mai porte in ascolto.
 */
fun coppiaDiSocket(): Pair<Socket, Socket> =
    ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
        val chiamante = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        chiamante to server.accept()
    }

/** Due tubi collegati: il primo per il PC, il secondo per il telefono. */
fun coppiaDiTubi(): Pair<TuboSocket, TuboSocket> = coppiaDiSocket().let { (a, b) -> TuboSocket(a) to TuboSocket(b) }

/**
 * Fa girare il PC su questo thread e il telefono su un altro. Chi fallisce chiude il suo tubo, così l'altro non resta
 * ad aspettare fino alla scadenza.
 */
fun <A, B> inParallelo(tuboPc: TuboAllineamento, tuboTelefono: TuboAllineamento, pc: () -> A, telefono: () -> B): Pair<Result<A>, Result<B>> {
    var esitoTelefono: Result<B>? = null
    val filo = thread(name = "telefono di prova") {
        esitoTelefono = runCatching(telefono).onFailure { tuboTelefono.close() }
    }
    val esitoPc = runCatching(pc).onFailure { tuboPc.close() }
    filo.join(60_000)
    check(!filo.isAlive) { "il telefono di prova non ha finito" }
    return esitoPc to esitoTelefono!!
}

fun Result<*>.motivo(): MotivoAllineamento? = (exceptionOrNull() as? ErroreAllineamento)?.motivo

enum class Verso { VERSO_TELEFONO, VERSO_PC }

/**
 * Un intermediario sulla rete: riceve i pacchetti da una parte, li registra e passa all'altra quelli che restituisce
 * [cambia] (cambiati, ripetuti, nessuno). Con [cambia] che non tocca niente, i due non si accorgono di lui.
 */
class Intermediario(private val cambia: (Verso, Int, ByteArray) -> List<ByteArray> = { _, _, p -> listOf(p) }) : AutoCloseable {
    val versoTelefono: MutableList<ByteArray> = Collections.synchronizedList(ArrayList())
    val versoPc: MutableList<ByteArray> = Collections.synchronizedList(ArrayList())
    val tuboPc: TuboSocket
    val tuboTelefono: TuboSocket
    private val latoPc: TuboAllineamento
    private val latoTelefono: TuboAllineamento
    private val fili: List<Thread>

    init {
        val (pc, versoIntermediario) = coppiaDiSocket()
        val (intermediarioVersoTelefono, telefono) = coppiaDiSocket()
        tuboPc = TuboSocket(pc)
        tuboTelefono = TuboSocket(telefono)
        latoPc = TuboSocket(versoIntermediario)
        latoTelefono = TuboSocket(intermediarioVersoTelefono)
        fili = listOf(
            passa(latoPc, latoTelefono, Verso.VERSO_TELEFONO, versoTelefono),
            passa(latoTelefono, latoPc, Verso.VERSO_PC, versoPc),
        )
    }

    private fun passa(da: TuboAllineamento, a: TuboAllineamento, verso: Verso, registro: MutableList<ByteArray>) = thread(name = "intermediario $verso") {
        var indice = 0
        try {
            while (true) {
                val pacchetto = da.leggiPacchetto(Int.MAX_VALUE)
                registro += pacchetto
                cambia(verso, indice++, pacchetto).forEach { a.scriviPacchetto(it) }
            }
        } catch (_: IOException) {
            da.close()
            a.close()
        }
    }

    override fun close() {
        latoPc.close()
        latoTelefono.close()
        fili.forEach { it.join(5_000) }
    }
}

/** Una copia di [pacchetto] con un solo bit cambiato, in un punto a caso. */
fun cambiaUnBit(pacchetto: ByteArray, caso: kotlin.random.Random): ByteArray = pacchetto.copyOf().also {
    val punto = caso.nextInt(it.size)
    it[punto] = (it[punto].toInt() xor (1 shl caso.nextInt(8))).toByte()
}
