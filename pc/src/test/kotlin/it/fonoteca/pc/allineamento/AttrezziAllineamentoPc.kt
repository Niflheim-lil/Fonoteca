package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.Abbinamento
import it.fonoteca.allineamento.ArchivioAbbinamenti
import it.fonoteca.allineamento.CollegamentoRicevuto
import it.fonoteca.allineamento.IdentitaDispositivo
import it.fonoteca.allineamento.MessaggioAllineamento
import it.fonoteca.allineamento.RisponditoreAllineamento
import it.fonoteca.allineamento.TuboSocket
import it.fonoteca.pc.Cassaforte
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

val ID_TELEFONO = "0f1e2d3c4b5a69788796a5b4c3d2e1f0"
val CHIAVE_PROVA = ByteArray(32) { (it * 7 + 3).toByte() }

/** Una cassaforte che rovescia i byte: per le prove che non riguardano DPAPI. */
object CassaforteFinta : Cassaforte {
    override fun chiudi(dati: ByteArray) = dati.reversedArray()
    override fun apri(dati: ByteArray) = dati.reversedArray()
}

/** L'archivio del telefono finto, in memoria. */
class ArchivioTelefono : ArchivioAbbinamenti {
    private val abbinamenti = Collections.synchronizedMap(HashMap<String, Abbinamento>())
    override fun trova(idAltro: String) = abbinamenti[idAltro]
    override fun salva(abbinamento: Abbinamento) {
        abbinamenti[abbinamento.idAltro] = abbinamento
    }
}

/** Un PC con il telefono di prova già abbinato, archivio nella [cartella] con la cassaforte finta. */
fun archivioPcAbbinato(cartella: java.io.File): ArchivioAbbinamentiPc =
    ArchivioAbbinamentiPc(cartella, CassaforteFinta).apply { salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA)) }

/** Il telefono che conosce il PC dell'[archivioPc]. */
fun archivioTelefonoPer(archivioPc: ArchivioAbbinamentiPc): ArchivioTelefono =
    ArchivioTelefono().apply { archivioPc.identita().let { salva(Abbinamento(it.id, it.nome, CHIAVE_PROVA)) } }

/**
 * Un telefono finto su 127.0.0.1 con il risponditore vero della Z5: la porta in ascolto esiste solo nelle prove e solo
 * sull'indirizzo di loopback, mai su tutte le reti. Con [rispondeAiSaluti] falso fa da telefono congelato dopo la
 * sessione: legge ma non risponde.
 */
class TelefonoFinto(
    private val archivio: ArchivioAbbinamenti,
    private val rispondeAiSaluti: Boolean = true,
) : AutoCloseable {
    private val io = IdentitaDispositivo(ID_TELEFONO, "Redmi 12")
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val aperti: MutableList<Socket> = Collections.synchronizedList(ArrayList())
    val porta: Int get() = server.localPort
    val sessioni = AtomicInteger()
    val salutiRicevuti = AtomicInteger()

    /** Collegamenti finiti perché il PC ha chiuso (o il canale è caduto). */
    val chiusi = AtomicInteger()

    private val filo = thread(name = "telefono finto") {
        while (!server.isClosed) {
            val s = try { server.accept() } catch (_: IOException) { break }
            aperti += s
            thread(name = "telefono finto, collegamento") { servi(s) }
        }
    }

    private fun servi(s: Socket) {
        val tubo = TuboSocket(s)
        try {
            val canale = (RisponditoreAllineamento.rispondi(tubo, io, archivio, null, { null }) as CollegamentoRicevuto.Sessione).canale
            sessioni.incrementAndGet()
            while (true) {
                if (canale.ricevi().tipo != MotoreFinto.SALUTO) continue
                salutiRicevuti.incrementAndGet()
                if (rispondeAiSaluti) canale.invia(MessaggioAllineamento(MotoreFinto.SALUTO, JsonPrimitive("ciao dal telefono")))
            }
        } catch (_: IOException) {
            chiusi.incrementAndGet()
        } finally {
            tubo.close()
        }
    }

    override fun close() {
        server.close()
        synchronized(aperti) { aperti.forEach { runCatching { it.close() } } }
        filo.join(2_000)
    }
}

/** Aspetta che [condizione] sia vera, al massimo [ms]; restituisce l'ultimo esito. */
fun aspetta(ms: Long, condizione: () -> Boolean): Boolean {
    val fine = System.nanoTime() + ms * 1_000_000
    while (System.nanoTime() < fine) {
        if (condizione()) return true
        Thread.sleep(20)
    }
    return condizione()
}

/** Una ricerca finta: conta aperture e chiusure; i record li manda la prova con [alRecord]. */
internal class RicercaFinta(val alRecord: (List<RecordDns>) -> Unit, private val rifiutaLePrime: Int = 0) : RicercaTelefoni {
    val aperture = AtomicInteger()
    val chiusure = AtomicInteger()
    override fun apri(): Boolean {
        return aperture.incrementAndGet() > rifiutaLePrime
    }
    override fun chiudi() {
        chiusure.incrementAndGet()
    }
    override fun risolvi(istanza: String, attesaMs: Long): List<RecordDns>? = null
}
