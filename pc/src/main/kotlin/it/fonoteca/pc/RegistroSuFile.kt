package it.fonoteca.pc

import it.fonoteca.Registro
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.PrintStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Il registro del PC su file, per il programma senza console: tutto ciò che va su System.err e System.out (le righe
 * di Registro del comune, le tracce degli errori, le eccezioni di Compose e di AWT) finisce anche in [file]. Il
 * registro dell'avvio prima resta accanto, come registro-precedente.txt, per capire una chiusura improvvisa.
 */
object RegistroSuFile {
    fun apri(file: File) {
        if (file.exists()) {
            val precedente = File(file.parentFile, file.nameWithoutExtension + "-precedente." + file.extension)
            precedente.delete()
            file.renameTo(precedente)
        }
        val uscita = FileOutputStream(file, true)
        System.setErr(PrintStream(Doppia(System.err, uscita), true, Charsets.UTF_8))
        System.setOut(PrintStream(Doppia(System.out, uscita), true, Charsets.UTF_8))
        Thread.setDefaultUncaughtExceptionHandler { filo, e -> Registro.w("Brotify", "Eccezione non gestita nel thread ${filo.name}", e) }
        Registro.i("Brotify", "Avvio del ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))}")
    }

    /** Scrive sulla console di prima e sul file; il file è condiviso fra err e out, quindi un blocco solo. */
    private class Doppia(private val console: OutputStream, private val file: OutputStream) : OutputStream() {
        override fun write(b: Int) = synchronized(file) { console.write(b); file.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = synchronized(file) { console.write(b, off, len); file.write(b, off, len) }
        override fun flush() = synchronized(file) { console.flush(); file.flush() }
    }
}
