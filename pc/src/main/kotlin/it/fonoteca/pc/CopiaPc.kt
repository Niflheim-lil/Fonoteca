package it.fonoteca.pc

import it.fonoteca.Marchio
import it.fonoteca.Registro
import it.fonoteca.ServiziApp
import it.fonoteca.conNumero
import it.fonoteca.dati.Copia
import it.fonoteca.dati.EsitoRipristino
import it.fonoteca.dati.FonotecaDb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * La copia di sicurezza sul PC, senza interfaccia: la stessa Copia del comune (lo stesso file del telefono, la stessa
 * transazione "tutto o niente"), letta e scritta in un file scelto da chi usa il programma. Le immagini delle playlist
 * scelte a mano vanno in [cartellaDati], dove le cerca la Libreria del PC. I brani che altrove erano scaricati tornano
 * nel catalogo con il loro numero e senza file: sul PC si ascoltano in streaming e non si riscaricano.
 * [db] si apre solo quando serve, come in ServiziPc.
 */
class CopiaPc(private val db: () -> FonotecaDb, private val cartellaDati: File, private val versione: String) {
    constructor(servizi: ServiziApp) : this({ servizi.db }, servizi.cartellaDati, servizi.versione)

    /** Salva la copia in [file]. Il file che c'era resta intatto se qualcosa va storto (vedi [scriviSicuro]). */
    suspend fun salva(file: File): EsitoSalvataggio = withContext(Dispatchers.IO) {
        try {
            val testo = Copia.esporta(db(), versione, cartellaDati)
            scriviSicuro(file) { it.write(testo.encodeToByteArray()) }
            EsitoSalvataggio.Fatto(file)
        } catch (e: Exception) {
            // Room chiuso risponde con una CancellationException: è un errore, salvo quando a fermarsi è chi salva.
            if (e is CancellationException) ensureActive()
            Registro.w("Copia", "Copia non salvata in ${file.absolutePath}", e)
            EsitoSalvataggio.NonRiuscito(e.message ?: e::class.simpleName ?: "errore")
        }
    }

    /**
     * Ripristina la copia in [file] come sul telefono: solo su una libreria vuota, tutto o niente. Un file che non si
     * legge, o troppo grande per essere una copia, è un file non valido.
     */
    suspend fun ripristina(file: File): EsitoRipristino = withContext(Dispatchers.IO) {
        val testo = try {
            if (file.length() > MASSIMO_BYTE) return@withContext EsitoRipristino.FileNonValido(NON_UNA_COPIA)
            file.readText()
        } catch (e: Exception) {
            // Un file sbagliato è una scelta di chi usa il programma, non un guasto: una riga senza la pila.
            Registro.w("Copia", "Copia non letta da ${file.absolutePath}: ${e.message}")
            return@withContext EsitoRipristino.FileNonValido(NON_LEGGIBILE)
        }
        Copia.ripristina(db(), testo, cartellaDati)
    }

    /**
     * Quanti brani conosciuti e quante playlist ha la libreria (per STATO del socket e per le prove). Legge le righe
     * per contarle: il costo si accetta perché serve solo alle prove, e una COUNT toccherebbe il DAO del telefono. Gli
     * ascolti in cronologia hanno già la loro COUNT nel DAO comune.
     */
    suspend fun numeri(): NumeriLibreria = withContext(Dispatchers.IO) {
        val d = db().copia()
        NumeriLibreria(d.brani().size, d.playlist().size, db().ascolti().quanti())
    }

    private companion object {
        /** La copia di 1939 brani pesa circa 1 MB; anche con molte immagini delle playlist resta molto sotto. */
        const val MASSIMO_BYTE = 256L * 1024 * 1024
        const val NON_LEGGIBILE = "Non riesco a leggere il file."
        /** Lo stesso testo del comune per un file che non è una copia (il JSON vuoto non si legge mai). */
        val NON_UNA_COPIA: String = Copia.leggi("").second!!
    }
}

/** Com'è andato un salvataggio della copia. */
sealed interface EsitoSalvataggio {
    data class Fatto(val file: File) : EsitoSalvataggio
    data class NonRiuscito(val motivo: String) : EsitoSalvataggio
}

/** Quanti brani conosciuti, quante playlist e quanti ascolti in cronologia ci sono nella libreria. */
data class NumeriLibreria(val brani: Int, val playlist: Int, val ascolti: Int)

/** Com'è andata un'operazione della copia, già nelle parole della finestra: lo mostrano la sezione, l'avviso e il socket. */
data class EsitoCopia(val riuscita: Boolean, val testo: String)

/** Le parole della sezione del PC: quelle del telefono dove valgono anche qui, senza telefono, tocchi e scaricamenti. */
object TestiCopiaPc {
    val NOTA = "Un file con preferiti, playlist e cronologia (la musica no: sul PC si ascolta in streaming). " +
        "Con «Ripristina» porti qui una copia salvata da ${Marchio.NOME}, anche su un altro dispositivo, e ritrovi tutto."
    const val LIBRERIA_NON_VUOTA = "Su questo PC c'è già una libreria: il ripristino serve al primo avvio, quando la libreria è ancora vuota."
    const val IN_CORSO = "C'è già una copia in corso: aspetta che finisca."

    fun salvataggio(e: EsitoSalvataggio): EsitoCopia = when (e) {
        is EsitoSalvataggio.Fatto -> EsitoCopia(true, "Copia salvata in ${e.file.name}: tienila al sicuro, serve per ritrovare tutto su un altro computer.")
        is EsitoSalvataggio.NonRiuscito -> EsitoCopia(false, "Copia non salvata: ${e.motivo}.")
    }

    /** Come sul telefono, ma senza la parte dei brani da riscaricare: sul PC non si scarica. */
    fun ripristino(e: EsitoRipristino): EsitoCopia = when (e) {
        is EsitoRipristino.Fatto -> EsitoCopia(true, "Libreria ripristinata: ${conNumero(e.brani, "brano", "brani")}, ${e.playlist} playlist, ${e.preferiti} preferiti.")
        EsitoRipristino.LibreriaNonVuota -> EsitoCopia(false, LIBRERIA_NON_VUOTA)
        // Il motivo viene dal comune, scritto per il telefono ("sul telefono non è cambiato niente").
        is EsitoRipristino.FileNonValido -> EsitoCopia(false, e.motivo.replace("sul telefono", "sul PC"))
    }
}

/**
 * Scrive [file] passando da un file temporaneo nella stessa cartella e lo mette al suo posto con una rinomina: se la
 * scrittura si interrompe (errore, disco pieno) il file che c'era resta com'era e il temporaneo si cancella. Se il
 * programma muore a metà resta solo un file ".parziale" accanto.
 */
fun scriviSicuro(file: File, scrivi: (OutputStream) -> Unit) {
    val destinazione = file.absoluteFile
    val temporaneo = File.createTempFile(".${destinazione.name}.", ".parziale", destinazione.parentFile)
    try {
        FileOutputStream(temporaneo).use { uscita ->
            scrivi(uscita)
            uscita.flush()
            uscita.fd.sync()
        }
        try {
            Files.move(temporaneo.toPath(), destinazione.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporaneo.toPath(), destinazione.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        // Dopo la rinomina il temporaneo non c'è più; dopo un errore si toglie.
        temporaneo.delete()
    }
}
