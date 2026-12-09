package it.fonoteca.allineamento

import java.io.DataInputStream
import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Il collegamento visto come pacchetti: 4 byte con la lunghezza (big-endian), poi il contenuto. La lunghezza si
 * controlla prima di allocare, così byte a caso o un pacchetto finto da 2 GB non consumano memoria.
 */
open class TuboAllineamento(ingresso: InputStream, private val uscita: OutputStream) : AutoCloseable {
    private val lettore = DataInputStream(ingresso)

    /**
     * Legge un pacchetto intero; oltre [limite] byte lo respinge senza leggerlo. Il collegamento chiuso dall'altro fra un
     * pacchetto e l'altro è sempre [MotivoAllineamento.PROTOCOLLO], ma con la causa [FineDelCollegamento]: nel registro
     * è la fine normale, non un pacchetto troncato.
     */
    fun leggiPacchetto(limite: Int): ByteArray {
        val lunghezza = try {
            val primo = lettore.read()
            if (primo < 0) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = FineDelCollegamento())
            (primo shl 24) or (lettore.readUnsignedByte() shl 16) or (lettore.readUnsignedByte() shl 8) or lettore.readUnsignedByte()
        } catch (e: EOFException) {
            throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
        }
        if (lunghezza < 0 || lunghezza > limite) throw ErroreAllineamento(MotivoAllineamento.TROPPO_GRANDE)
        return ByteArray(lunghezza).also {
            try {
                lettore.readFully(it)
            } catch (e: EOFException) {
                throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
            }
        }
    }

    fun scriviPacchetto(contenuto: ByteArray) {
        if (contenuto.size > ProtocolloAllineamento.LIMITE_MESSAGGIO) throw ErroreAllineamento(MotivoAllineamento.TROPPO_GRANDE)
        val testa = ByteArray(4)
        for (i in 0 until 4) testa[i] = (contenuto.size ushr (24 - 8 * i)).toByte()
        uscita.write(testa)
        uscita.write(contenuto)
        uscita.flush()
    }

    /**
     * Da qui in poi ogni lettura deve finire entro [millis] (null: niente limite). Nel tubo in memoria delle prove non
     * fa nulla; [TuboSocket] chiude la lettura allo scadere anche se l'altro manda un byte alla volta.
     */
    open fun fissaScadenza(millis: Long?) = Unit

    override fun close() {
        try { lettore.close() } catch (_: IOException) {}
        try { uscita.close() } catch (_: IOException) {}
    }
}

/** L'altro ha chiuso il collegamento fra un pacchetto e l'altro: la causa di un [ErroreAllineamento] che è la fine normale. */
class FineDelCollegamento : EOFException("collegamento chiuso dall'altro")

/** Vero se [e] è la fine normale del collegamento (l'altro ha chiuso fra un pacchetto e l'altro), non un errore. */
fun fineNormale(e: Throwable): Boolean = e is ErroreAllineamento && e.cause is FineDelCollegamento

/** Il tubo su un socket TCP: la scadenza diventa il tempo di attesa del socket, ricalcolato prima di ogni lettura. */
class TuboSocket private constructor(private val socket: Socket, private val ingresso: IngressoConScadenza) :
    TuboAllineamento(ingresso, socket.getOutputStream().buffered()) {

    constructor(socket: Socket) : this(socket, IngressoConScadenza(socket))

    override fun fissaScadenza(millis: Long?) {
        ingresso.scadenza = millis?.let { System.nanoTime() + it * 1_000_000 }
    }

    override fun close() {
        try { socket.close() } catch (_: IOException) {}
    }
}

/**
 * Il flusso del socket con una scadenza assoluta: prima di ogni lettura il tempo di attesa diventa quello che resta.
 * Senza scadenza resta il tempo di attesa che il socket aveva all'inizio.
 */
private class IngressoConScadenza(private val socket: Socket) : FilterInputStream(socket.getInputStream().buffered()) {
    private val attesaDiBase = socket.soTimeout

    @Volatile
    var scadenza: Long? = null

    private fun preparaAttesa() {
        val fine = scadenza
        if (fine == null) {
            socket.soTimeout = attesaDiBase
            return
        }
        val resta = (fine - System.nanoTime()) / 1_000_000
        if (resta <= 0) throw SocketTimeoutException("tempo scaduto")
        socket.soTimeout = resta.coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
    }

    override fun read(): Int {
        preparaAttesa()
        return super.read()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        preparaAttesa()
        return super.read(b, off, len)
    }
}
