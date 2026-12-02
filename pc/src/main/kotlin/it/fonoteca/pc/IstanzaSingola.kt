package it.fonoteca.pc

import it.fonoteca.Registro
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Una sola Brotify per cartella dei dati. Il blocco è un FileChannel.tryLock su `istanza.lock`: il sistema lo toglie
 * anche se il processo muore, quindi un crash non lascia mai la cartella "occupata". Chi ottiene il blocco è la
 * istanza principale e ascolta su un Unix domain socket (`istanza.sock`, nessuna porta di rete); gli altri avvii
 * mandano un comando a quel socket ed escono. Il file del socket rimasto da un crash non ha nessuno in ascolto: chi
 * ha il blocco lo cancella e lo ricrea.
 */
class IstanzaSingola private constructor(
    private val cartella: File,
    private val canale: FileChannel,
    private val blocco: FileLock,
) : AutoCloseable {
    private var server: ServerSocketChannel? = null

    /** Apre il socket e serve i comandi su un thread suo; un comando alla volta per collegamento. */
    fun ascolta(comandi: Comandi) {
        val file = fileSocket(cartella)
        Files.deleteIfExists(file.toPath())
        val canaleServer = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        try {
            canaleServer.bind(UnixDomainSocketAddress.of(file.toPath()))
        } catch (e: Exception) {
            canaleServer.close()
            throw e
        }
        server = canaleServer
        Thread({
            while (canaleServer.isOpen) {
                val collegamento = try { canaleServer.accept() } catch (_: Exception) { break }
                Thread({ servi(collegamento, comandi) }, "Brotify-comando").apply { isDaemon = true }.start()
            }
        }, "Brotify-socket").apply { isDaemon = true }.start()
    }

    private fun servi(collegamento: SocketChannel, comandi: Comandi) {
        try {
            collegamento.use {
                val lettore = BufferedReader(InputStreamReader(Channels.newInputStream(it), Charsets.UTF_8))
                val riga = lettore.readLine() ?: return
                val risposta = comandi.esegui(riga)
                Channels.newOutputStream(it).apply { write((risposta + "\n").toByteArray(Charsets.UTF_8)); flush() }
            }
        } catch (e: Exception) {
            Registro.w("Brotify", "Comando dal socket non servito", e)
        }
    }

    /** Primo passo della chiusura: chi arriva ora non riceve un OK per finta da una finestra già in smontaggio. */
    fun smettiDiAscoltare() {
        runCatching { server?.close() }
        runCatching { Files.deleteIfExists(fileSocket(cartella).toPath()) }
    }

    override fun close() {
        smettiDiAscoltare()
        runCatching { blocco.release() }
        runCatching { canale.close() }
    }

    companion object {
        fun fileBlocco(cartella: File) = File(cartella, "istanza.lock")
        fun fileSocket(cartella: File) = File(cartella, "istanza.sock")

        /** Il blocco della [cartella], o null se un'altra Brotify (o questo stesso processo) l'ha già preso. */
        fun prova(cartella: File): IstanzaSingola? {
            val canale = FileChannel.open(fileBlocco(cartella).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val blocco = try { canale.tryLock() } catch (_: OverlappingFileLockException) { null }
            if (blocco == null) { canale.close(); return null }
            return IstanzaSingola(cartella, canale, blocco)
        }

        /**
         * Manda [comando] all'istanza principale della [cartella] e restituisce la sua risposta, o null se dopo
         * [attesaMs] nessuno risponde (la principale può essere ancora in avvio: si riprova ogni 200 ms).
         */
        fun invia(cartella: File, comando: String, attesaMs: Long = 3_000): String? {
            val scadenza = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(attesaMs)
            val lavoro = CompletableFuture.supplyAsync {
                var risposta: String? = null
                while (risposta == null && System.nanoTime() < scadenza) {
                    risposta = tenta(cartella, comando)
                    if (risposta == null) Thread.sleep(200)
                }
                risposta
            }
            return try { lavoro.get(attesaMs + 1_000, TimeUnit.MILLISECONDS) } catch (_: Exception) { lavoro.cancel(true); null }
        }

        private fun tenta(cartella: File, comando: String): String? {
            val file = fileSocket(cartella)
            if (!file.exists()) return null
            return try {
                SocketChannel.open(UnixDomainSocketAddress.of(file.toPath())).use {
                    Channels.newOutputStream(it).apply { write((comando + "\n").toByteArray(Charsets.UTF_8)); flush() }
                    BufferedReader(InputStreamReader(Channels.newInputStream(it), Charsets.UTF_8)).readLine()
                }
            } catch (_: Exception) { null }
        }

        /**
         * Il secondo avvio: porta in primo piano la finestra della principale e lascia una riga nel registro (senza
         * ruotarlo: il file è quello della principale). Restituisce il codice di uscita, 0 se la principale ha risposto.
         */
        fun avvioSecondario(cartella: File, attesaMs: Long = 3_000): Int {
            val risposta = invia(cartella, "MOSTRA", attesaMs)
            val riga = if (risposta == "OK") "istanza secondaria: MOSTRA inviato" else "istanza secondaria: nessuna risposta dalla principale (${risposta ?: "socket muto"})"
            runCatching { File(cartella, "registro.txt").appendText("I/Brotify: $riga\n", Charsets.UTF_8) }
            System.err.println("I/Brotify: $riga")
            return if (risposta == "OK") 0 else 1
        }
    }
}
