package it.fonoteca.allineamento

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import kotlin.random.Random

/** L'abbinamento con il codice di 6 cifre (Z5), su coppie di socket locali. */
class AbbinamentoAllineamentoTest {
    private class EsitoProva(
        val esitoPc: Result<Abbinamento>,
        val esitoTelefono: Result<CollegamentoRicevuto>,
        val archivioPc: ArchivioInMemoria,
        val archivioTelefono: ArchivioInMemoria,
        val codiciChiesti: Int,
    )

    private fun abbina(
        codicePc: CodiceAbbinamento = codice("042517"),
        codiceTelefono: String? = "042517",
        sportello: SportelloAbbinamento? = SportelloAbbinamento(),
        archivioPc: ArchivioInMemoria = ArchivioInMemoria(),
        archivioTelefono: ArchivioInMemoria = ArchivioInMemoria(),
        tubi: Pair<TuboAllineamento, TuboAllineamento> = coppiaDiTubi(),
        adesso: () -> Long = { 0L },
    ): EsitoProva {
        var chiesti = 0
        val (pc, telefono) = inParallelo(
            tubi.first, tubi.second,
            { AbbinamentoAllineamento.chiama(tubi.first, identitaPc, codicePc, archivioPc, adesso) },
            {
                RisponditoreAllineamento.rispondi(tubi.second, identitaTelefono, archivioTelefono, sportello, { nome ->
                    assertEquals("PC di casa", nome)
                    chiesti++
                    codiceTelefono
                })
            },
        )
        tubi.first.close()
        tubi.second.close()
        return EsitoProva(pc, telefono, archivioPc, archivioTelefono, chiesti)
    }

    @Test
    fun `codice giusto - chiave uguale sui due e salvata`() {
        val prova = abbina()
        val pc = prova.esitoPc.getOrThrow()
        val telefono = (prova.esitoTelefono.getOrThrow() as CollegamentoRicevuto.Abbinato).abbinamento
        assertEquals(32, pc.chiave().size)
        assertArrayEquals(pc.chiave(), telefono.chiave())
        assertEquals(identitaTelefono.id, pc.idAltro)
        assertEquals("Redmi 12", pc.nomeAltro)
        assertEquals(identitaPc.id, telefono.idAltro)
        assertEquals("PC di casa", telefono.nomeAltro)
        assertArrayEquals(pc.chiave(), prova.archivioPc.trova(identitaTelefono.id)!!.chiave())
        assertArrayEquals(pc.chiave(), prova.archivioTelefono.trova(identitaPc.id)!!.chiave())

        // Un secondo abbinamento con lo stesso codice dà un'altra chiave.
        val altra = abbina().esitoPc.getOrThrow()
        assertFalse(altra.chiave().contentEquals(pc.chiave()))
    }

    @Test
    fun `tempo dell'abbinamento sul PC`() {
        abbina()
        val tempi = (1..5).map {
            val inizio = System.nanoTime()
            abbina().esitoPc.getOrThrow()
            (System.nanoTime() - inizio) / 1_000_000
        }
        println("Tempo dell'abbinamento (J-PAKE 3072 bit, due lati nello stesso processo, socket locali): $tempi ms, mediana ${tempi.sorted()[2]} ms")
        assertTrue("abbinamento troppo lento: $tempi", tempi.sorted()[2] < 2_000)
    }

    @Test
    fun `codice sbagliato - nessuna chiave salvata`() {
        val prova = abbina(codiceTelefono = "042518")
        assertEquals(MotivoAllineamento.CODICE_SBAGLIATO, prova.esitoPc.motivo())
        assertEquals(MotivoAllineamento.CODICE_SBAGLIATO, prova.esitoTelefono.motivo())
        assertTrue(prova.archivioPc.abbinamenti.isEmpty())
        assertTrue(prova.archivioTelefono.abbinamenti.isEmpty())
    }

    @Test
    fun `id gia abbinato - abbinarsi di nuovo con il codice sostituisce la chiave vecchia`() {
        // 11/12 (Claudio): prima l'abbinamento si fermava ("l'altro dispositivo ha ancora l'abbinamento") e un PC che non
        // si collegava restava in un vicolo cieco. Il codice giusto basta: la chiave nuova va su tutti e due.
        val vecchiaChiave = ByteArray(32) { 9 }
        // Il PC ha ancora l'abbinamento con il telefono, il telefono no.
        val archivioPc = ArchivioInMemoria().apply { salva(Abbinamento(identitaTelefono.id, "Vecchio telefono", vecchiaChiave)) }
        val sulPc = abbina(archivioPc = archivioPc)
        val nuova = sulPc.esitoPc.getOrThrow()
        assertFalse(nuova.chiave().contentEquals(vecchiaChiave))
        assertArrayEquals(nuova.chiave(), archivioPc.trova(identitaTelefono.id)!!.chiave())
        assertEquals("Redmi 12", archivioPc.trova(identitaTelefono.id)!!.nomeAltro)
        assertArrayEquals(nuova.chiave(), sulPc.archivioTelefono.trova(identitaPc.id)!!.chiave())

        // Tutti e due hanno ancora l'abbinamento (il caso dello screenshot: PC abbinato ma non raggiungibile).
        val archivioPc2 = ArchivioInMemoria().apply { salva(Abbinamento(identitaTelefono.id, "Vecchio telefono", vecchiaChiave)) }
        val archivioTelefono2 = ArchivioInMemoria().apply { salva(Abbinamento(identitaPc.id, "Vecchio PC", vecchiaChiave)) }
        val tutti = abbina(archivioPc = archivioPc2, archivioTelefono = archivioTelefono2)
        val ancora = tutti.esitoPc.getOrThrow()
        assertFalse(ancora.chiave().contentEquals(vecchiaChiave))
        assertArrayEquals(ancora.chiave(), archivioPc2.trova(identitaTelefono.id)!!.chiave())
        assertArrayEquals(ancora.chiave(), archivioTelefono2.trova(identitaPc.id)!!.chiave())
        assertEquals(1, archivioTelefono2.abbinamenti.size)
    }

    @Test
    fun `id gia abbinato ma codice sbagliato - il vecchio resta`() {
        val vecchiaChiave = ByteArray(32) { 9 }
        val archivioPc = ArchivioInMemoria().apply { salva(Abbinamento(identitaTelefono.id, "Vecchio telefono", vecchiaChiave)) }
        val archivioTelefono = ArchivioInMemoria().apply { salva(Abbinamento(identitaPc.id, "Vecchio PC", vecchiaChiave)) }
        val prova = abbina(codiceTelefono = "042518", archivioPc = archivioPc, archivioTelefono = archivioTelefono)
        assertEquals(MotivoAllineamento.CODICE_SBAGLIATO, prova.esitoPc.motivo())
        assertArrayEquals(vecchiaChiave, archivioPc.trova(identitaTelefono.id)!!.chiave())
        assertArrayEquals(vecchiaChiave, archivioTelefono.trova(identitaPc.id)!!.chiave())
        assertEquals("Vecchio PC", archivioTelefono.trova(identitaPc.id)!!.nomeAltro)
    }

    @Test
    fun `tolto e non ancora avvisato - abbinarsi di nuovo sostituisce il vecchio`() {
        val vecchiaChiave = ByteArray(32) { 9 }
        // Tutti e due hanno tolto l'abbinamento senza che l'altro lo sapesse ancora (Z8b).
        val archivioPc = ArchivioInMemoria().apply {
            salva(Abbinamento(identitaTelefono.id, "Vecchio telefono", vecchiaChiave))
            tolti += identitaTelefono.id
        }
        val archivioTelefono = ArchivioInMemoria().apply {
            salva(Abbinamento(identitaPc.id, "Vecchio PC", vecchiaChiave))
            tolti += identitaPc.id
        }
        val prova = abbina(archivioPc = archivioPc, archivioTelefono = archivioTelefono)
        val nuova = prova.esitoPc.getOrThrow()
        assertFalse(nuova.chiave().contentEquals(vecchiaChiave))
        assertArrayEquals(nuova.chiave(), archivioPc.trova(identitaTelefono.id)!!.chiave())
        assertArrayEquals(nuova.chiave(), archivioTelefono.trova(identitaPc.id)!!.chiave())
        assertFalse(archivioPc.tolto(identitaTelefono.id))
        assertFalse(archivioTelefono.tolto(identitaPc.id))
    }

    @Test
    fun `codice scritto male - conta come sbagliato`() {
        val prova = abbina(codiceTelefono = "04251")
        assertEquals(MotivoAllineamento.CODICE_SBAGLIATO, prova.esitoPc.motivo())
        assertTrue(prova.archivioPc.abbinamenti.isEmpty())
        assertTrue(prova.archivioTelefono.abbinamenti.isEmpty())
    }

    @Test
    fun `tre errori - abbinamento chiuso`() {
        val sportello = SportelloAbbinamento()
        val archivioTelefono = ArchivioInMemoria()
        val motivi = listOf("111111", "222222", "333333").map { sbagliato ->
            val prova = abbina(codicePc = codice("042517"), codiceTelefono = sbagliato, sportello = sportello, archivioTelefono = archivioTelefono)
            assertTrue(prova.archivioPc.abbinamenti.isEmpty())
            prova.esitoPc.motivo()
        }
        assertEquals(listOf(MotivoAllineamento.CODICE_SBAGLIATO, MotivoAllineamento.CODICE_SBAGLIATO, MotivoAllineamento.TROPPI_TENTATIVI), motivi)
        assertFalse(sportello.aperto())

        // Anche con il codice giusto ormai non si abbina più, e il telefono non chiede nemmeno il codice.
        val dopo = abbina(sportello = sportello, archivioTelefono = archivioTelefono)
        assertEquals(MotivoAllineamento.ABBINAMENTO_CHIUSO, dopo.esitoPc.motivo())
        assertEquals(0, dopo.codiciChiesti)
        assertTrue(archivioTelefono.abbinamenti.isEmpty())
        assertTrue(dopo.archivioPc.abbinamenti.isEmpty())
    }

    @Test
    fun `telefono che non aspetta un abbinamento - respinto senza chiedere il codice`() {
        val prova = abbina(sportello = null)
        assertEquals(MotivoAllineamento.ABBINAMENTO_CHIUSO, prova.esitoPc.motivo())
        assertEquals(0, prova.codiciChiesti)
    }

    @Test
    fun `abbinamento riuscito chiude lo sportello`() {
        val sportello = SportelloAbbinamento()
        abbina(sportello = sportello).esitoPc.getOrThrow()
        assertFalse(sportello.aperto())
        assertEquals(MotivoAllineamento.ABBINAMENTO_CHIUSO, abbina(sportello = sportello).esitoPc.motivo())
    }

    @Test
    fun `annullato sul telefono`() {
        val prova = abbina(codiceTelefono = null)
        assertEquals(MotivoAllineamento.ANNULLATO, prova.esitoPc.motivo())
        assertTrue(prova.archivioPc.abbinamenti.isEmpty())
        assertTrue(prova.archivioTelefono.abbinamenti.isEmpty())
    }

    @Test
    fun `il codice serve una volta sola - la seconda chiamata e respinta`() {
        val codice = codice("042517")
        assertTrue(abbina(codicePc = codice).esitoPc.isSuccess)
        val seconda = abbina(codicePc = codice)
        assertEquals(MotivoAllineamento.CODICE_SCADUTO, seconda.esitoPc.motivo())
        assertTrue(seconda.archivioPc.abbinamenti.isEmpty())
    }

    @Test
    fun `il codice e bruciato anche se la connessione cade`() {
        val codice = codice("042517")
        val (pc, telefono) = coppiaDiTubi()
        telefono.close()
        assertTrue(runCatching { AbbinamentoAllineamento.chiama(pc, identitaPc, codice, ArchivioInMemoria(), { 0L }) }.isFailure)
        pc.close()
        assertEquals(MotivoAllineamento.CODICE_SCADUTO, abbina(codicePc = codice).esitoPc.motivo())
    }

    @Test
    fun `tempo scaduto in attesa della risposta dopo la fine del codice - codice scaduto`() {
        var scaduto = false
        val ingresso = object : java.io.InputStream() {
            override fun read(): Int {
                scaduto = true
                throw java.net.SocketTimeoutException("tempo scaduto")
            }
        }
        val tubo = TuboAllineamento(ingresso, java.io.ByteArrayOutputStream())
        val esito = runCatching {
            AbbinamentoAllineamento.chiama(tubo, identitaPc, codice("042517"), ArchivioInMemoria(), { if (scaduto) ProtocolloAllineamento.DURATA_CODICE_MS + 1 else 0L })
        }
        assertEquals(MotivoAllineamento.CODICE_SCADUTO, esito.motivo())
    }

    @Test
    fun `codice scaduto mentre si scrive - nessuna chiave`() {
        val codice = CodiceAbbinamento.nuovo(adesso = 0L)
        var chiamate = 0
        // La prima lettura dell'ora è prima del saluto, le altre dopo i 5 minuti.
        val prova = abbina(
            codicePc = codice, codiceTelefono = codice.cifre,
            adesso = { if (chiamate++ < 2) 0L else ProtocolloAllineamento.DURATA_CODICE_MS + 1 },
        )
        assertEquals(MotivoAllineamento.CODICE_SCADUTO, prova.esitoPc.motivo())
        assertEquals(MotivoAllineamento.CODICE_SCADUTO, prova.esitoTelefono.motivo())
        assertTrue(prova.archivioPc.abbinamenti.isEmpty())
        assertTrue(prova.archivioTelefono.abbinamenti.isEmpty())
    }

    @Test
    fun `intermediario che passa senza cambiare - abbinamento riuscito`() {
        Intermediario().use { intermediario ->
            val prova = abbina(tubi = intermediario.tuboPc to intermediario.tuboTelefono)
            assertArrayEquals(prova.esitoPc.getOrThrow().chiave(), prova.archivioTelefono.trova(identitaPc.id)!!.chiave())
            assertEquals(4, intermediario.versoTelefono.size + intermediario.versoPc.size)
        }
    }

    @Test
    fun `intermediario che cambia un byte di qualunque messaggio - il PC non si abbina`() {
        val caso = Random(5)
        for (messaggio in 0 until 4) {
            repeat(12) {
                val verso = if (messaggio % 2 == 0) Verso.VERSO_TELEFONO else Verso.VERSO_PC
                val indice = messaggio / 2
                Intermediario { v, i, pacchetto ->
                    listOf(if (v == verso && i == indice) cambiaUnBit(pacchetto, caso) else pacchetto)
                }.use { intermediario ->
                    val prova = abbina(tubi = intermediario.tuboPc to intermediario.tuboTelefono)
                    assertTrue("messaggio $messaggio cambiato ma il PC si è abbinato", prova.esitoPc.isFailure)
                    assertTrue(prova.archivioPc.abbinamenti.isEmpty())
                    // Il telefono salva solo se l'ultimo messaggio (il suo) è stato cambiato: la sua chiave è comunque
                    // quella vera del PC, l'intermediario non la conosce.
                    if (messaggio < 3) assertTrue(prova.archivioTelefono.abbinamenti.isEmpty())
                }
            }
        }
    }

    @Test
    fun `intermediario che cambia il nome del PC - nessuno si abbina`() {
        Intermediario { verso, indice, pacchetto ->
            listOf(if (verso == Verso.VERSO_TELEFONO && indice == 0) pacchetto.decodeToString().replace("PC di casa", "PC di Mario").encodeToByteArray() else pacchetto)
        }.use { intermediario ->
            var chiesto = ""
            val tubi = intermediario.tuboPc to intermediario.tuboTelefono
            val archivioPc = ArchivioInMemoria()
            val archivioTelefono = ArchivioInMemoria()
            val (pc, telefono) = inParallelo(
                tubi.first, tubi.second,
                { AbbinamentoAllineamento.chiama(tubi.first, identitaPc, codice("042517"), archivioPc, { 0L }) },
                { RisponditoreAllineamento.rispondi(tubi.second, identitaTelefono, archivioTelefono, SportelloAbbinamento(), { chiesto = it; "042517" }) },
            )
            assertEquals("PC di Mario", chiesto)
            assertEquals(MotivoAllineamento.CODICE_SBAGLIATO, pc.motivo())
            assertEquals(MotivoAllineamento.CODICE_SBAGLIATO, telefono.motivo())
            assertTrue(archivioPc.abbinamenti.isEmpty())
            assertTrue(archivioTelefono.abbinamenti.isEmpty())
        }
    }

    @Test
    fun `abbinamento registrato e rimandato al telefono - fallisce anche con il codice giusto`() {
        val registrati = Intermediario().use { intermediario ->
            abbina(tubi = intermediario.tuboPc to intermediario.tuboTelefono).esitoPc.getOrThrow()
            intermediario.versoTelefono.toList()
        }
        val (finto, vero) = coppiaDiTubi()
        val archivioTelefono = ArchivioInMemoria()
        val sportello = SportelloAbbinamento()
        val (_, telefono) = inParallelo(
            finto, vero,
            {
                finto.scriviPacchetto(registrati[0])
                finto.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA)
                finto.scriviPacchetto(registrati[1])
                leggiJson<Prova>(finto.leggiPacchetto(ProtocolloAllineamento.LIMITE_APERTURA))
            },
            { RisponditoreAllineamento.rispondi(vero, identitaTelefono, archivioTelefono, sportello, { "042517" }) },
        )
        // Il secondo giro registrato era legato al primo giro di allora del telefono: la sua prova di Schnorr non torna.
        assertEquals(MotivoAllineamento.ALTERATO, telefono.motivo())
        assertTrue(archivioTelefono.abbinamenti.isEmpty())
        finto.close()
        vero.close()
    }

    @Test
    fun `codice nuovo - sei cifre a caso e il testo non lo mostra`() {
        val random = SecureRandom()
        val codici = (1..200).map { CodiceAbbinamento.nuovo(0L, random) }
        assertTrue(codici.all { CodiceAbbinamento.benFormato(it.cifre) })
        assertTrue(codici.map { it.cifre }.toSet().size > 190)
        val uno = codici.first()
        assertFalse(uno.toString().contains(uno.cifre))
        assertTrue(uno.valido(ProtocolloAllineamento.DURATA_CODICE_MS - 1))
        assertFalse(uno.valido(ProtocolloAllineamento.DURATA_CODICE_MS))
        assertFalse(CodiceAbbinamento.benFormato("12345a"))
        assertFalse(CodiceAbbinamento.benFormato("１２３４５６"))
    }

    @Test
    fun `due PC insieme sullo stesso telefono - il secondo trova lo sportello occupato`() {
        val sportello = SportelloAbbinamento()
        val primoInAttesa = java.util.concurrent.CountDownLatch(1)
        val lasciaAndare = java.util.concurrent.CountDownLatch(1)
        val (pc1, tel1) = coppiaDiTubi()
        val primo = kotlin.concurrent.thread {
            runCatching {
                RisponditoreAllineamento.rispondi(tel1, identitaTelefono, ArchivioInMemoria(), sportello, {
                    primoInAttesa.countDown()
                    lasciaAndare.await()
                    null
                })
            }
        }
        val pcPrimo = kotlin.concurrent.thread { runCatching { AbbinamentoAllineamento.chiama(pc1, identitaPc, codice("042517"), ArchivioInMemoria(), { 0L }) } }
        primoInAttesa.await()
        val secondo = abbina(sportello = sportello)
        assertEquals(MotivoAllineamento.OCCUPATO, secondo.esitoPc.motivo())
        lasciaAndare.countDown()
        primo.join(10_000)
        pcPrimo.join(10_000)
        pc1.close()
        tel1.close()
        // Il primo ha annullato: lo sportello resta aperto per un altro tentativo.
        assertTrue(sportello.aperto())
    }

    private fun codice(cifre: String): CodiceAbbinamento {
        // Il codice vero viene a caso: qui un generatore che dà proprio le cifre volute, per avere prove ripetibili.
        val generatore = object : SecureRandom() {
            override fun nextInt(bound: Int) = cifre.toInt()
        }
        return CodiceAbbinamento.nuovo(0L, generatore)
    }
}
