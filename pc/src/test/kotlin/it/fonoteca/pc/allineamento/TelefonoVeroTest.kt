package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.AbbinamentoAllineamento
import it.fonoteca.allineamento.CodiceAbbinamento
import it.fonoteca.allineamento.EsitoAllineamento
import it.fonoteca.allineamento.MotoreAllineamento
import it.fonoteca.allineamento.TuboSocket
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.ModoAspetto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Le prove dal PC con il telefono VERO: la variante misura sull'emulatore, con l'interruttore di prova acceso e
 * `adb forward tcp:47123 tcp:47123`. Girano solo se lo chiede l'ambiente, altrimenti si saltano:
 * - BROTIFY_TELEFONO_VERO=127.0.0.1:47123
 * - BROTIFY_TELEFONO_CARTELLA=%APPDATA%\Brotify-prova\<fetta>-<n> (l'archivio del PC, con la cassaforte finta; mai
 *   %APPDATA%\Brotify)
 * Se l'archivio non conosce ancora il telefono si abbina prima con il codice fisso delle prove (sul telefono:
 * `am broadcast ... ProvaAllineamento --es fai sportello`).
 */
class TelefonoVeroTest {
    /** Z7: il collegamento vero della Z6 con il motore finto, come farà il PC: almeno un giro deve riuscire. */
    @Test fun sessioneCompletaConIlTelefonoVero() {
        val (indirizzo, cartella) = ambiente()
        val archivio = abbinato(indirizzo, cartella)
        val allineamento = AllineamentoPc(archivio, MotoreFinto(), { null }, { null }, indirizzo, TempiCollegamento(), Dispatchers.IO)
        allineamento.use {
            it.avvia()
            assertTrue("nessun giro con il telefono vero: ${it.stato().json()}", aspetta(20_000) { it.stato().telefoni.any { t -> t.giri >= 1 } })
            println("stato: ${it.stato().json()}")
        }
    }

    /**
     * Z4t, da capo a fondo con il motore vero su tutti e due: prima unione confermata, poi (a) un cuore e una playlist
     * creati sul telefono arrivano sul PC; (b) una playlist rinominata sul PC e un suo brano tolto arrivano sul telefono;
     * (c) il tema cambiato sul telefono arriva sul PC e quello del PC si vede sul telefono senza riavvio; (d) impronte
     * uguali; (e) nessuna richiesta a YouTube, né qui né sul telefono. Le azioni sul telefono passano da adb, solo sulla
     * variante misura e mai su emulator-5554: in più BROTIFY_ADB (adb.exe) e BROTIFY_ADB_SERIALE (emulator-5556).
     */
    @Test fun allineamentoVeroDaCapoAFondo() = runBlocking {
        val (indirizzo, cartella) = ambiente()
        val adb = System.getenv("BROTIFY_ADB")
        val seriale = System.getenv("BROTIFY_ADB_SERIALE")
        assumeTrue("prova da capo a fondo non richiesta", adb != null && seriale != null)
        require(seriale != "emulator-5554") { "mai l'emulatore con i dati veri" }
        val telefono = Telefono(adb!!, seriale!!)
        val passatePc = Rete.vigile.passate
        val archivio = abbinato(indirizzo, cartella)
        val idTelefono = archivio.abbinati.value.single().idAltro
        val db = apriDatabasePc(File(cartella, "fonoteca.db"))
        val preferenze = Preferenze(archivioPreferenzePc(File(cartella, "impostazioni.preferences_pb"))) { g, v -> db.allineamento().cambiaImpostazione(g, v) }
        val motore = MotoreAllineamento(db, cartella, "prova-Z4t", preferenze)
        val allineamento = AllineamentoPc(archivio, MotoreAllineamentoPc(motore), { null }, { null }, indirizzo, TempiCollegamento(controlloMs = 3_000), Dispatchers.IO)
        try {
            allineamento.avvia()
            // Prima unione: l'anteprima, "Unisci", poi l'unione al giro dopo.
            if (db.allineamento().dispositivo(idTelefono)?.primaUnioneIl == null) {
                assertTrue("nessuna anteprima: ${motore.esiti.value}", aspetta(60_000) { motore.esiti.value[idTelefono] is EsitoAllineamento.PrimaUnioneDaConfermare })
                println("anteprima: ${motore.esiti.value[idTelefono]}")
                motore.confermaPrimaUnione(idTelefono)
                assertTrue("prima unione non fatta: ${motore.esiti.value}", aspetta(120_000) { runBlocking { db.allineamento().dispositivo(idTelefono)?.primaUnioneIl != null } })
            }
            assertTrue("dopo la prima unione: ${motore.esiti.value}", aspetta(60_000) { runBlocking { uguali(motore, telefono) } })
            val passateTelefono = telefono.dati().vigile
            println("dopo la prima unione: ${telefono.dati()}")

            // (a) Un cuore e una playlist sul telefono.
            val cuoriPrima = db.copia().preferitiBrani().size
            var t = System.currentTimeMillis()
            telefono.comanda("cuore")
            telefono.comanda("playlist", "nome" to DAL_TELEFONO)
            assertTrue("cuore e playlist non arrivati", aspetta(30_000) { runBlocking {
                db.copia().preferitiBrani().size == cuoriPrima + 1 && db.copia().playlist().any { it.nome == DAL_TELEFONO }
            } })
            println("(a) cuore e playlist dal telefono al PC in ${System.currentTimeMillis() - t} ms")

            // (b) Rinominata sul PC e un brano tolto.
            val p = db.copia().playlist().single { it.nome == DAL_TELEFONO }
            val voci = db.playlist().voci(p.id).map { it.chiaveBrano }
            t = System.currentTimeMillis()
            db.playlist().rinomina(p.id, RINOMINATA, System.currentTimeMillis())
            db.playlist().riordina(p.id, voci.drop(1), System.currentTimeMillis())
            assertTrue("rinomina e brano tolto non arrivati", aspetta(30_000) { telefono.playlist(RINOMINATA) == voci.drop(1) })
            println("(b) rinomina e brano tolto dal PC al telefono in ${System.currentTimeMillis() - t} ms")

            // (c) Il tema: dal telefono al PC, poi dal PC al telefono, che lo mostra senza riavvio.
            t = System.currentTimeMillis()
            telefono.comanda("tema", "tema" to IdTema.SEGNALE.name)
            assertTrue("tema del telefono non arrivato", aspetta(30_000) { runBlocking {
                preferenze.aspetto.first().let { it.modo == ModoAspetto.FISSO && it.temaFisso == IdTema.SEGNALE }
            } })
            println("(c) tema dal telefono al PC in ${System.currentTimeMillis() - t} ms")
            t = System.currentTimeMillis()
            preferenze.salvaAspetto(preferenze.aspetto.first().copy(temaFisso = IdTema.CROMO))
            assertTrue("tema del PC non mostrato sul telefono", aspetta(30_000) { telefono.dati().let { it.mostrato == IdTema.CROMO.name && it.aspetto == "FISSO CROMO" } })
            println("(c) tema dal PC mostrato sul telefono in ${System.currentTimeMillis() - t} ms")

            // (d) Impronte uguali; (e) nessuna richiesta a YouTube.
            assertTrue("impronte diverse", aspetta(30_000) { runBlocking { uguali(motore, telefono) } })
            val finale = telefono.dati()
            println("(d) impronta ${finale.impronta} su tutti e due; telefono: $finale")
            assertEquals("richieste a YouTube dal telefono", passateTelefono, finale.vigile)
            assertEquals("richieste a YouTube dal PC", passatePc, Rete.vigile.passate)
            println("(e) Vigile: telefono ${finale.vigile} come prima, PC ${Rete.vigile.passate}")
        } finally {
            allineamento.close()
            db.close()
        }
    }

    private suspend fun uguali(motore: MotoreAllineamento, telefono: Telefono) = motore.impronta() == telefono.dati().impronta

    private fun ambiente(): Pair<InetSocketAddress, File> {
        val indirizzo = System.getenv("BROTIFY_TELEFONO_VERO")?.let(::indirizzoIpv4)
        val cartella = System.getenv("BROTIFY_TELEFONO_CARTELLA")?.let(::File)
        assumeTrue("prova con il telefono vero non richiesta", indirizzo != null && cartella != null)
        require(eCartellaDiProvaAllineamento(cartella!!)) { "solo una cartella di prova (Brotify-prova), mai quella vera" }
        return indirizzo!! to cartella
    }

    private fun abbinato(indirizzo: InetSocketAddress, cartella: File): ArchivioAbbinamentiPc {
        val archivio = ArchivioAbbinamentiPc(cartella, CassaforteFinta)
        if (archivio.abbinati.value.isEmpty()) {
            val codice = CodiceAbbinamento.nuovo(System.currentTimeMillis(), CifreDiProva)
            Socket(Proxy.NO_PROXY).use { s ->
                s.connect(indirizzo, 3_000)
                val a = AbbinamentoAllineamento.chiama(TuboSocket(s), archivio.identita(), codice, archivio)
                println("abbinato con il telefono ${breve(a.idAltro)} «${a.nomeAltro}»")
            }
        }
        assertEquals(1, archivio.abbinati.value.size)
        return archivio
    }

    /** La riga "Dati" del telefono (ProvaAllineamento della variante misura). */
    private data class DatiTelefono(val impronta: String, val mostrato: String, val aspetto: String, val vigile: Int, val riga: String) {
        override fun toString() = riga
    }

    /** Il telefono di prova: solo la variante misura, solo attraverso il ricevitore di prova. */
    private class Telefono(private val adb: String, private val seriale: String) {
        fun comanda(fai: String, vararg extra: Pair<String, String>) {
            val argomenti = listOf("shell", "am", "broadcast", "-n", RICEVITORE, "--es", "fai", fai) + extra.flatMap { (k, v) -> listOf("--es", k, v) }
            esegui(argomenti)
        }

        fun dati(): DatiTelefono {
            val righe = statoConRighe()
            val riga = righe.last { "Dati:" in it }.substringAfter("Dati:").trim()
            fun campo(nome: String) = Regex("$nome ([^,]+)").find(riga)?.groupValues?.get(1)?.trim().orEmpty()
            return DatiTelefono(campo("impronta"), campo("tema mostrato"), campo("aspetto"), campo("vigile").toInt(), riga)
        }

        /** I brani della playlist [nome] sul telefono, null se non c'è. */
        fun playlist(nome: String): List<String>? {
            val riga = statoConRighe("nome" to nome).last { "Playlist «$nome»" in it }
            val dopo = riga.substringAfter("»:").trim()
            if (dopo.startsWith("assente")) return null
            return dopo.substringAfter('[').substringBeforeLast(']').split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }

        private fun statoConRighe(vararg extra: Pair<String, String>): List<String> {
            esegui(listOf("logcat", "-c"))
            comanda("stato", *extra)
            Thread.sleep(800)
            return esegui(listOf("logcat", "-d", "-s", "ProvaAllineamento:I")).lines()
        }

        private fun esegui(argomenti: List<String>): String {
            val p = ProcessBuilder(listOf(adb, "-s", seriale) + argomenti).redirectErrorStream(true).start()
            val testo = p.inputStream.bufferedReader().readText()
            check(p.waitFor(30, TimeUnit.SECONDS) && p.exitValue() == 0) { "adb non riuscito: $testo" }
            return testo
        }
    }

    /** Le cifre fisse delle prove (AccensioneAllineamento.CODICE_DI_PROVA del telefono): 246810. */
    private object CifreDiProva : SecureRandom() {
        private fun readResolve(): Any = CifreDiProva
        override fun nextInt(bound: Int) = 246_810
    }

    private companion object {
        const val RICEVITORE = "it.fonoteca.misura/it.fonoteca.misura.ProvaAllineamento"
        const val DAL_TELEFONO = "DalTelefonoZ4t"
        const val RINOMINATA = "RinominataSulPcZ4t"
    }
}
