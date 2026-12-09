package it.fonoteca.allineamento

import it.fonoteca.dati.CopieAutomatiche
import it.fonoteca.dati.MotivoCopia
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Il ciclo del telefono (fase 5, Z4t) con il motore vero del PC dall'altra parte, due database veri (SQLite incluso) e un
 * collegamento in memoria con lo stesso JSON del canale: il ciclo gira sul suo thread come sul telefono, il PC chiama
 * con [MotoreAllineamento.chiama]. Nessuna prova chiede niente a YouTube.
 */
class CicloTelefonoTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()
    private val collegamenti = mutableListOf<Collegamento>()
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        collegamenti.forEach { it.chiudi() }
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private fun dispositivo(id: String, quanti: Int = MotoreAllineamento.QUANTI_PER_BLOCCO) =
        DispositivoDiProva(id, cartella.root, quantiPerBlocco = quanti).also { aperti += it }

    /** La fine del collegamento vista dal telefono, come il canale vero quando il PC chiude. */
    private object Fine

    /**
     * Il collegamento in memoria: il telefono con il suo [CicloTelefono] su un thread, il PC come [ConversazioneAllineamento].
     * [guastoDopo]: cade al messaggio numero [guastoDopo] del PC (contando da zero), e il telefono vede la fine.
     */
    private inner class Collegamento(
        private val telefono: DispositivoDiProva,
        private val pc: DispositivoDiProva,
        pausaAvvisiMs: Long = 100,
        attesaSpintaMs: Long = 300,
        var guastoDopo: Int? = null,
        /** Il PC tolto sul telefono e non ancora avvisato (Z8b): qui, finché [alTolto] non lo cancella. */
        val tolti: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet(),
    ) : ConversazioneAllineamento {
        private val alTelefono = LinkedBlockingQueue<Any>()
        private val alPc = LinkedBlockingQueue<MessaggioAllineamento>()
        val cancellati = CopyOnWriteArrayList<String>()
        val ciclo = CicloTelefono(
            telefono.motore, telefono.db, pausaAvvisiMs, attesaSpintaMs,
            alTolto = { id -> tolti -= id; cancellati += id },
            daCongedare = { id -> id in tolti },
        )
        val mandatiDalTelefono = CopyOnWriteArrayList<String>()
        val giri = AtomicInteger()
        var errore: Throwable? = null
        private var mandati = 0

        private val sessione = object : SessioneConPc {
            override val idPc = pc.id
            override val nomePc = "PC di casa"
            override fun ricevi(): MessaggioAllineamento {
                val m = alTelefono.take()
                if (m === Fine) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = FineDelCollegamento())
                return m as MessaggioAllineamento
            }
            override fun invia(messaggio: MessaggioAllineamento) {
                mandatiDalTelefono += messaggio.tipo
                alPc.put(viaggia(messaggio))
            }
            override fun giroFatto() {
                giri.incrementAndGet()
            }
        }

        private val filo = thread(name = "telefono di prova") {
            try {
                ciclo.conversa(sessione)
            } catch (e: Throwable) {
                errore = e
            }
        }

        override suspend fun invia(messaggio: MessaggioAllineamento) {
            if (guastoDopo != null && mandati >= guastoDopo!!) {
                chiudi()
                throw IOException("collegamento caduto")
            }
            mandati++
            alTelefono.put(viaggia(messaggio))
        }

        override suspend fun ricevi(lunga: Boolean): MessaggioAllineamento =
            withContext(Dispatchers.IO) { alPc.poll(10, TimeUnit.SECONDS) } ?: throw IOException("nessuna risposta")

        /** Un giro del PC con questo telefono. */
        suspend fun giro(): EsitoAllineamento = pc.motore.chiama(this, telefono.id, "Telefono")

        /** Gli avvisi arrivati al PC fra un giro e l'altro entro [ms]. */
        fun avvisiEntro(ms: Long): Int {
            val fine = System.currentTimeMillis() + ms
            var n = 0
            while (true) {
                val resta = fine - System.currentTimeMillis()
                if (resta <= 0) return n
                val m = alPc.poll(resta, TimeUnit.MILLISECONDS) ?: return n
                assertEquals("fra un giro e l'altro il telefono manda solo avvisi", TipiMotore.NOVITA, m.tipo)
                n++
            }
        }

        /** Un messaggio del PC fuori da un giro, come [AvvisiSessione.tolto]. */
        fun daAlPc(m: MessaggioAllineamento) = alTelefono.put(viaggia(m))

        /** Il prossimo messaggio del telefono al PC entro [ms], o null. */
        fun prossimo(ms: Long): MessaggioAllineamento? = alPc.poll(ms, TimeUnit.MILLISECONDS)

        /** Il filo del telefono è finito entro [ms]. */
        fun finito(ms: Long): Boolean {
            filo.join(ms)
            return !filo.isAlive
        }

        fun chiudi() {
            alTelefono.put(Fine)
            filo.join(5_000)
        }

        private fun viaggia(m: MessaggioAllineamento): MessaggioAllineamento = leggiJson(scriviJson(m))
    }

    private fun collega(telefono: DispositivoDiProva, pc: DispositivoDiProva, guastoDopo: Int? = null, tolti: Set<String> = emptySet()) =
        Collegamento(telefono, pc, guastoDopo = guastoDopo, tolti = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply { addAll(tolti) })
            .also { collegamenti += it }

    private suspend fun riempi(pc: DispositivoDiProva, telefono: DispositivoDiProva) {
        telefono.brani(*(1..20).toList().toIntArray())
        telefono.cuore(1); telefono.cuore(2)
        telefono.playlist("Corsa", 1, 2, 3)
        pc.brani(*(1..10).toList().toIntArray())
        pc.cuore(5)
        pc.playlist("Studio", 6, 7)
    }

    @Test fun ilTelefonoRispondeConIlMotoreVeroDallaPrimaUnioneInPoi() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        riempi(pc, telefono)
        val c = collega(telefono, pc)

        assertTrue(c.giro() is EsitoAllineamento.PrimaUnioneDaConfermare)
        pc.motore.confermaPrimaUnione(telefono.id)
        assertTrue(c.giro() is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
        // La copia automatica della prima unione anche sul telefono, nella sua cartella dei dati (copie-allineamento).
        val copie = CopieAutomatiche(telefono.dati, "0.10.0").elenco()
        assertEquals(listOf(MotivoCopia.PRIMA_UNIONE), copie.map { it.motivo })
        assertEquals(java.io.File(telefono.dati, "copie-allineamento"), copie.single().file.parentFile)

        // Una rinomina e un brano tolto sul PC arrivano al telefono.
        pc.db.playlist().rinomina(pc.idPlaylist("Corsa"), "Corsa lunga", pc.adesso())
        pc.db.playlist().riordina(pc.idPlaylist("Studio"), listOf("yt:id6"), pc.adesso())
        assertTrue(c.giro() is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
        assertEquals(listOf("Corsa lunga", "Studio"), telefono.nomi())
        assertEquals(listOf(6), telefono.braniDi("Studio"))
        assertTrue("la risposta all'ultimo blocco chiude il giro", c.giri.get() >= 1)
    }

    @Test fun unCollegamentoCadutoAMetaNonSpostaNiente() = runBlocking {
        val pc = dispositivo("pc", quanti = 2)
        val telefono = dispositivo("telefono", quanti = 2)
        riempi(pc, telefono)
        unisci(pc, telefono)
        // Un giro intero prima: il telefono non ha più niente da mandare, il guasto cade nei blocchi del PC.
        collega(telefono, pc).apply {
            assertTrue(giro() is EsitoAllineamento.Allineati)
            chiudi()
        }
        uguali(pc, telefono)
        pc.brani(*(11..16).toList().toIntArray())
        (11..16).forEach { pc.cuore(it) }
        val improntaPrima = telefono.impronta()
        val contatorePrima = telefono.contatore()

        // Il PC manda: DAI (0), poi i suoi blocchi da 2 (1, 2, 3...): cade dopo il primo blocco.
        val c = collega(telefono, pc, guastoDopo = 2)
        try {
            c.giro()
            throw AssertionError("il giro doveva fallire")
        } catch (_: IOException) {
        }
        c.chiudi()
        assertTrue("il telefono ha visto la fine normale", c.errore?.let(::fineNormale) == true)
        assertEquals(improntaPrima, telefono.impronta())
        assertEquals(contatorePrima, telefono.contatore())

        // Si ricollega: arriva tutto.
        assertTrue(collega(telefono, pc).giro() is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
        assertEquals((1..2).toSet() + 5 + (11..16), telefono.cuori())
    }

    @Test fun avvisaQuandoCambiaIlTelefonoMaNonPerQuelloCheArriva() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        riempi(pc, telefono)
        unisci(pc, telefono)
        val c = collega(telefono, pc)
        assertTrue(c.giro() is EsitoAllineamento.Allineati)
        assertEquals("niente avvisi senza modifiche", 0, c.avvisiEntro(400))

        // Un cuore sul telefono: un avviso, e il giro che segue lo porta al PC.
        telefono.cuore(9)
        assertEquals(1, c.avvisiEntro(1_000))
        assertTrue(c.giro() is EsitoAllineamento.Allineati)
        assertTrue(9 in pc.cuori())

        // Modifiche del PC applicate dal motore del telefono: nessun avviso (niente eco), né durante il giro né dopo.
        val primaDelGiro = c.mandatiDalTelefono.size
        pc.cuore(8)
        pc.playlist("Notte", 4, 5)
        assertTrue(c.giro() is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
        assertEquals(0, c.avvisiEntro(600))
        assertFalse("avviso durante il giro", TipiMotore.NOVITA in c.mandatiDalTelefono.drop(primaDelGiro))

        // Anche un ascolto fatto sul telefono avvisa.
        telefono.ascolto(3, telefono.adesso() - 60_000)
        assertEquals(1, c.avvisiEntro(1_000))
    }

    @Test fun unaRaffichaDiModificheFaPochiAvvisi() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        riempi(pc, telefono)
        unisci(pc, telefono)
        val c = Collegamento(telefono, pc, pausaAvvisiMs = 3_000).also { collegamenti += it }
        assertTrue(c.giro() is EsitoAllineamento.Allineati)
        // Dieci cuori in mezzo secondo: il primo avvisa subito, gli altri insieme dopo la pausa (in un secondo uno solo).
        (11..20).forEach {
            telefono.cuore(it)
            kotlinx.coroutines.delay(50)
        }
        assertEquals(1, c.avvisiEntro(1_000))
        assertEquals(1, c.avvisiEntro(3_500))
    }

    // ------------------------------------------------------------------------------- togliere alla prossima volta

    @Test fun unPcToltoQuiSiSenteDireToltoESoloLaSuaConfermaCancellaLaChiave() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        riempi(pc, telefono)
        val c = collega(telefono, pc, tolti = setOf(pc.id))
        // Appena si apre la sessione il telefono lo dice, e non risponde più ai giri: niente dati.
        assertEquals(TipiMotore.TOLTO, c.prossimo(5_000)?.tipo)
        c.daAlPc(MessaggioAllineamento(TipiMotore.DAI, VUOTO))
        assertEquals(null, c.prossimo(500))
        assertEquals(emptyList<String>(), c.cancellati)
        // Una risposta che non è la conferma ("ignoto" da una versione vecchia): il PC resta da avvisare.
        c.daAlPc(MessaggioAllineamento(TipiMotore.IGNOTO, VUOTO))
        assertEquals(null, c.prossimo(500))
        assertEquals(emptyList<String>(), c.cancellati)
        // La conferma del PC: chiave cancellata, nessuna risposta, il collegamento finisce.
        c.daAlPc(AvvisiSessione.tolto())
        assertTrue(c.finito(5_000))
        assertTrue("${c.errore}", c.errore is AbbinamentoToltoDallAltro)
        assertEquals(listOf(pc.id), c.cancellati)
        assertEquals(null, c.prossimo(200))
        assertEquals(emptySet<String>(), c.tolti)
    }

    @Test fun ilToltoDelPcSiConfermaESiToglieAncheQui() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        riempi(pc, telefono)
        val c = collega(telefono, pc)
        c.daAlPc(AvvisiSessione.tolto())
        assertEquals(TipiMotore.TOLTO, c.prossimo(5_000)?.tipo)
        assertTrue(c.finito(5_000))
        assertTrue("${c.errore}", c.errore is AbbinamentoToltoDallAltro)
        assertEquals(listOf(pc.id), c.cancellati)
    }

    @Test fun laFineNormaleDelCollegamentoNonEUnPacchettoTroncato() {
        fun errore(byte: ByteArray): Throwable = try {
            TuboAllineamento(ByteArrayInputStream(byte), ByteArrayOutputStream()).leggiPacchetto(1_000)
            throw AssertionError("doveva fallire")
        } catch (e: ErroreAllineamento) {
            e
        }
        assertTrue(fineNormale(errore(ByteArray(0))))
        val troncato = errore(byteArrayOf(0, 0))
        assertFalse(fineNormale(troncato))
        assertEquals(MotivoAllineamento.PROTOCOLLO, (troncato as ErroreAllineamento).motivo)
        assertFalse(fineNormale(errore(byteArrayOf(0, 0, 0, 5, 1))))
        val pacchetto = TuboAllineamento(ByteArrayInputStream(byteArrayOf(0, 0, 0, 2, 7, 8)), ByteArrayOutputStream()).leggiPacchetto(1_000)
        assertEquals(listOf<Byte>(7, 8), pacchetto.toList())
    }
}
