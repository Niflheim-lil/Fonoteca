package it.fonoteca.allineamento

import it.fonoteca.dati.CopieAutomatiche
import it.fonoteca.dati.ImmaginiPlaylist
import it.fonoteca.dati.MotivoCopia
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/**
 * Il motore dell'allineamento (fase 5, Z4) fra database veri, senza rete: il PC chiama, il telefono risponde, i
 * messaggi passano dallo stesso JSON del canale. Dopo ogni allineamento i dispositivi hanno la stessa impronta e le
 * tabelle che chi usa l'app vede sono quelle dei segni. Nessuna prova chiede niente a YouTube.
 */
class MotoreAllineamentoTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private fun dispositivo(id: String, freno: Freno = Freno(), quanti: Int = MotoreAllineamento.QUANTI_PER_BLOCCO, conPreferenze: Boolean = false) =
        DispositivoDiProva(id, cartella.root, freno = freno, quantiPerBlocco = quanti, conPreferenze = conPreferenze).also { aperti += it }

    private fun copie(d: DispositivoDiProva) = CopieAutomatiche(d.dati, "0.10.0").elenco()

    /** Telefono e PC con librerie diverse, una playlist con lo stesso nome; brani in comune solo 1..10. */
    private suspend fun riempi(pc: DispositivoDiProva, telefono: DispositivoDiProva) {
        telefono.brani(*(1..30).toList().toIntArray())
        telefono.cuore(1); telefono.cuore(2); telefono.cuore(3)
        telefono.playlist("Corsa", 1, 2, 3)
        telefono.playlist("Sera", 4, 5)
        pc.brani(*((1..10) + (31..40)).toIntArray())
        pc.cuore(3); pc.cuore(31)
        pc.playlist("Corsa", 3, 31)
        pc.playlist("Studio", 32)
    }

    private suspend fun coppiaUnita(quanti: Int = MotoreAllineamento.QUANTI_PER_BLOCCO): Pair<DispositivoDiProva, DispositivoDiProva> {
        val pc = dispositivo("pc", quanti = quanti)
        val telefono = dispositivo("telefono", quanti = quanti)
        riempi(pc, telefono)
        unisci(pc, telefono)
        uguali(pc, telefono)
        return pc to telefono
    }

    private suspend fun allineati(pc: DispositivoDiProva, telefono: DispositivoDiProva): EsitoAllineamento.Allineati {
        val esito = allinea(pc, telefono)
        assertTrue("$esito", esito is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
        return esito as EsitoAllineamento.Allineati
    }

    // ------------------------------------------------------------------------------------------------- prima unione

    @Test fun laPrimaUnioneMostraLAnteprimaENonToccaNienteFinoAllaConferma() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        riempi(pc, telefono)
        val primaPc = pc.impronta() to pc.contatore()
        val primaTelefono = telefono.impronta() to telefono.contatore()

        val esito = allinea(pc, telefono)
        assertTrue("$esito", esito is EsitoAllineamento.PrimaUnioneDaConfermare)
        val anteprima = (esito as EsitoAllineamento.PrimaUnioneDaConfermare).anteprima
        assertEquals(listOf("Corsa"), anteprima.unione.unitePerNome)
        assertEquals(2, anteprima.unione.locale.playlist)
        assertEquals(2, anteprima.unione.remoto.playlist)
        assertEquals(3, anteprima.unione.dopo.playlist)
        assertEquals(4, anteprima.unione.dopo.preferitiBrani)
        assertEquals("arrivano sul PC i cuori 1 e 2", 2, anteprima.arrivano.preferitiBrani)
        assertEquals("parte verso il telefono il cuore 31", 1, anteprima.partono.preferitiBrani)
        assertEquals(primaPc, pc.impronta() to pc.contatore())
        assertEquals(primaTelefono, telefono.impronta() to telefono.contatore())
        assertTrue("nessuna copia prima della conferma", copie(pc).isEmpty() && copie(telefono).isEmpty())

        // Senza risposta il giro dopo è solo il controllo che il telefono c'è.
        val conversazione = ConversazioneDiProva(telefono, pc)
        assertEquals(esito, pc.motore.chiama(conversazione, telefono.id, "Telefono"))
        assertEquals(listOf(TipiMotore.PING, TipiMotore.PONG), conversazione.tipi)

        pc.motore.confermaPrimaUnione(telefono.id)
        val unione = allinea(pc, telefono)
        assertTrue("$unione", unione is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
        assertEquals(listOf("Corsa", "Sera", "Studio"), pc.nomi())
        assertEquals(setOf(1, 2, 3, 31), pc.cuori())
        assertEquals(setOf(1, 2, 3, 31), telefono.braniDi("Corsa").toSet())
        assertEquals(MotivoCopia.PRIMA_UNIONE, copie(pc).single().motivo)
        assertEquals(MotivoCopia.PRIMA_UNIONE, copie(telefono).single().motivo)
        assertNotNull(pc.db.allineamento().dispositivo(telefono.id)!!.primaUnioneIl)
        assertNotNull(telefono.db.allineamento().dispositivo(pc.id)!!.primaUnioneIl)
        // Il giro dopo non ha niente da dire: un messaggio per verso.
        val vuota = ConversazioneDiProva(telefono, pc)
        assertEquals(EsitoAllineamento.Allineati(0, 0), pc.motore.chiama(vuota, telefono.id, "Telefono"))
        assertEquals(listOf(TipiMotore.DAI, MessaggioAllineamento.BLOCCO), vuota.tipi)
    }

    @Test fun unaPrimaUnioneInterrottaNonLasciaNienteAMeta() = runBlocking {
        val pc = dispositivo("pc", quanti = 3)
        val telefono = dispositivo("telefono", quanti = 3)
        riempi(pc, telefono)
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        pc.motore.confermaPrimaUnione(telefono.id)
        val primaPc = pc.impronta()
        val primaTelefono = telefono.impronta()
        var k = 0
        while (true) {
            val esito = try { allinea(pc, telefono, guastoDopo = k) } catch (_: IOException) { null }
            if (esito != null) break
            // O tutta la prima unione o niente, su tutti e due.
            assertTrue(pc.impronta() == primaPc || pc.db.allineamento().dispositivo(telefono.id)!!.primaUnioneIl != null)
            controllaTabelle(pc.db)
            assertEquals(primaTelefono.takeIf { telefono.db.allineamento().dispositivo(pc.id)?.primaUnioneIl == null } ?: telefono.impronta(), telefono.impronta())
            controllaTabelle(telefono.db)
            k++
        }
        assertTrue("almeno un guasto prima di finire", k > 3)
        uguali(pc, telefono)
    }

    @Test fun laStessaPlaylistCreataSuTuttiEDueDopoLUnioneRestaDoppiaSenzaPerdereBrani() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        pc.playlist("Mix", 31, 32)
        telefono.playlist("Mix", 1, 2)
        allineati(pc, telefono)
        val mix = pc.db.copia().playlist().filter { it.nome == "Mix" }
        assertEquals(2, mix.size)
        assertEquals(setOf(listOf(31, 32), listOf(1, 2)), mix.map { p -> pc.db.playlist().voci(p.id).map { it.chiaveBrano.removePrefix("yt:id").toInt() } }.toSet())
    }

    // ---------------------------------------------------------------------------------------------- dopo l'unione

    @Test fun modificheLontaneSuTuttiEDue() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        telefono.cuore(7)
        telefono.playlist("Nuova", 8, 9)
        telefono.ascolto(9, 1_000_000)
        pc.togliCuore(31)
        pc.aggiungi("Studio", 33)
        pc.ascolto(33, 2_000_000)
        val esito = allineati(pc, telefono)
        assertTrue(esito.ricevuti > 0 && esito.mandati > 0)
        assertEquals(setOf(1, 2, 3, 7), telefono.cuori())
        assertEquals(listOf(32, 33), telefono.braniDi("Studio"))
        assertEquals(listOf(8, 9), pc.braniDi("Nuova"))
        assertEquals(2, pc.db.copia().ascolti().size)
        // I dati dei brani che il PC non aveva sono arrivati con il blocco.
        assertEquals("Brano 9", pc.db.allineamento().brani(listOf("yt:id9")).single().titolo)
    }

    @Test fun cancellazioniERiaggiunte() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        telefono.togliCuore(1)
        pc.togliCuore(2)
        pc.cuore(2)
        telefono.db.playlist().elimina(telefono.idPlaylist("Sera"))
        allineati(pc, telefono)
        assertEquals(setOf(2, 3, 31), pc.cuori())
        assertEquals(listOf("Corsa", "Studio"), pc.nomi())
        // Il cuore tolto torna dal PC, la playlist cancellata si ricrea sul PC con lo stesso nome.
        pc.cuore(1)
        pc.playlist("Sera", 4)
        allineati(pc, telefono)
        assertEquals(setOf(1, 2, 3, 31), telefono.cuori())
        assertEquals(listOf(4), telefono.braniDi("Sera"))
        // Una playlist cancellata sul telefono a cui poi il PC aggiunge un brano torna, con il brano.
        telefono.db.playlist().elimina(telefono.idPlaylist("Studio"))
        Thread.sleep(2)
        pc.aggiungi("Studio", 34)
        allineati(pc, telefono)
        assertEquals(listOf(32, 34), telefono.braniDi("Studio"))
    }

    @Test fun rinominaSulPcEBranoAggiuntoSulTelefono() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        pc.db.playlist().rinomina(pc.idPlaylist("Sera"), "Notte", pc.adesso())
        telefono.aggiungi("Sera", 6)
        allineati(pc, telefono)
        assertEquals(listOf(4, 5, 6), pc.braniDi("Notte"))
        assertEquals(listOf(4, 5, 6), telefono.braniDi("Notte"))
    }

    @Test fun riordinoSulPcEBranoToltoSulTelefono() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        val ordine = pc.braniDi("Corsa")
        assertEquals(4, ordine.size)
        // Il telefono toglie il brano 2, poi il PC (che non lo sa) gira la playlist: l'ordine è quello del PC, il
        // brano tolto non torna.
        telefono.db.playlist().riordina(telefono.idPlaylist("Corsa"), ordine.filter { it != 2 }.map { "yt:id$it" }, telefono.adesso())
        Thread.sleep(2)
        pc.db.playlist().riordina(pc.idPlaylist("Corsa"), ordine.reversed().map { "yt:id$it" }, pc.adesso())
        allineati(pc, telefono)
        assertEquals(ordine.reversed().filter { it != 2 }, telefono.braniDi("Corsa"))
        // Al contrario: il PC gira di nuovo, poi il telefono toglie un altro brano dal suo ordine vecchio.
        pc.db.playlist().riordina(pc.idPlaylist("Corsa"), ordine.filter { it != 2 }.map { "yt:id$it" }, pc.adesso())
        Thread.sleep(2)
        val vecchio = telefono.braniDi("Corsa")
        telefono.db.playlist().riordina(telefono.idPlaylist("Corsa"), vecchio.filter { it != 31 }.map { "yt:id$it" }, telefono.adesso())
        allineati(pc, telefono)
        assertEquals(vecchio.filter { it != 31 }, pc.braniDi("Corsa"))
    }

    @Test fun unOrdineSenzaValoreDellImportazioneArrivaConLeVociDiAdesso() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        telefono.brani(*(41..340).toList().toIntArray())
        val id = telefono.db.playlist().crea(PlaylistEntita(nome = "Da Spotify", origine = "spotify", creataIl = 5, modificataIl = 5))
        val brani = (41..340).shuffled(kotlin.random.Random(7))
        telefono.db.playlist().impostaBrani(id, brani.map { "yt:id$it" }, telefono.adesso())
        val uid = telefono.db.copia().playlist().single { it.id == id }.uid!!
        assertNull("l'innesco segna l'ordine senza valore", telefono.db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, uid)!!.valore)
        allineati(pc, telefono)
        assertEquals(brani, pc.braniDi("Da Spotify"))
        // Il segno arrivato porta il suo valore: il PC lo rimanda uguale anche se le voci cambiano dopo.
        assertNotNull(pc.db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, uid)!!.valore)
    }

    @Test fun ilRipristinoDiUnaCopiaPoiSiAllinea() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        val copieDelPc = CopieAutomatiche(pc.dati, "0.10.0")
        val c0 = copieDelPc.fai(pc.db, MotivoCopia.TORNA)
        Thread.sleep(2)
        pc.cuore(33)
        pc.db.playlist().rinomina(pc.idPlaylist("Studio"), "Lavoro", pc.adesso())
        allineati(pc, telefono)
        assertEquals(listOf("Corsa", "Lavoro", "Sera"), telefono.nomi())
        assertTrue("${copieDelPc.tornaAQuesta(pc.db, c0)}", pc.nomi() == listOf("Corsa", "Sera", "Studio"))
        allineati(pc, telefono)
        assertEquals(listOf("Corsa", "Sera", "Studio"), telefono.nomi())
        assertEquals(setOf(1, 2, 3, 31), telefono.cuori())
    }

    // -------------------------------------------------------------------------------------------------------- freno

    @Test fun ilFrenoSulPcAspettaLaRispostaETieniliRimetteTutto() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        (11..30).forEach { telefono.cuore(it) }
        allineati(pc, telefono)
        (11..16).forEach { telefono.togliCuore(it) }
        val prima = pc.impronta()

        val esito = allinea(pc, telefono)
        assertTrue("$esito", esito is EsitoAllineamento.FrenoDaConfermare)
        val domanda = (esito as EsitoAllineamento.FrenoDaConfermare).domanda
        assertEquals((11..16).map { "yt:id$it" }.toSet(), domanda.cancellazioni.chiavi.getValue(TipoElemento.PREFERITO_BRANO).toSet())
        assertEquals(prima, pc.impronta())
        assertEquals(esito, allinea(pc, telefono))
        assertEquals(esito, pc.motore.esiti.value[telefono.id])

        pc.motore.rispondiFreno(telefono.id, togli = false)
        allineati(pc, telefono)
        assertEquals((1..3).toSet() + (11..30) + 31, telefono.cuori())
        assertEquals(MotivoCopia.FRENO, copie(pc).first().motivo)

        (11..16).forEach { telefono.togliCuore(it) }
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.FrenoDaConfermare)
        pc.motore.rispondiFreno(telefono.id, togli = true)
        allineati(pc, telefono)
        assertEquals((1..3).toSet() + (17..30) + 31, pc.cuori())
    }

    @Test fun ilFrenoSulTelefonoFermaIlPcFinoAllaRisposta() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        (11..30).forEach { telefono.cuore(it) }
        allineati(pc, telefono)
        (11..16).forEach { pc.togliCuore(it) }
        val prima = telefono.impronta()
        assertEquals(EsitoAllineamento.FermoDallAltro(Esito.FRENO), allinea(pc, telefono))
        assertTrue(telefono.motore.esiti.value[pc.id] is EsitoAllineamento.FrenoDaConfermare)
        assertEquals(prima, telefono.impronta())
        // Finché il telefono non risponde il PC non manda più niente.
        val conversazione = ConversazioneDiProva(telefono, pc)
        assertEquals(EsitoAllineamento.FermoDallAltro(Esito.FRENO), pc.motore.chiama(conversazione, telefono.id, "Telefono"))
        assertFalse(MessaggioAllineamento.BLOCCO in conversazione.tipi.filterIndexed { i, _ -> i % 2 == 0 })

        telefono.motore.rispondiFreno(pc.id, togli = true)
        allineati(pc, telefono)
        assertEquals((1..3).toSet() + (17..30) + 31, telefono.cuori())
        assertEquals(MotivoCopia.FRENO, copie(telefono).first().motivo)
    }

    // ----------------------------------------------------------------------------------------------------- orologi

    @Test fun unOrologioAvantiDiTreOreAvvisaEUnaModificaDopoVinceLoStesso() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        telefono.scarto = 3 * 3_600_000L
        telefono.spostaOrologio()
        telefono.db.playlist().rinomina(telefono.idPlaylist("Sera"), "Notte", telefono.adesso())
        val esito = allineati(pc, telefono)
        val differenza = requireNotNull(esito.differenzaOrologiMs) { "atteso l'avviso degli orologi" }
        assertTrue("$differenza", differenza in 3 * 3_600_000L - 60_000..3 * 3_600_000L + 60_000)
        // L'orologio del PC è andato oltre la versione arrivata: la sua rinomina di adesso vince.
        pc.db.playlist().rinomina(pc.idPlaylist("Notte"), "Alba", pc.adesso())
        allineati(pc, telefono)
        assertEquals(listOf("Alba", "Corsa", "Studio"), telefono.nomi())
    }

    @Test fun unOrologioAvantiDiDueGiorniFermaTutto() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        telefono.scarto = 2 * 86_400_000L
        telefono.spostaOrologio()
        telefono.cuore(9)
        val prima = pc.impronta() to telefono.impronta()
        val esito = allinea(pc, telefono)
        assertTrue("$esito", esito is EsitoAllineamento.OrologiDiversi)
        assertEquals(prima, pc.impronta() to telefono.impronta())
        // Rimesso l'orologio resta il segno nel futuro: ancora fermo, e lo dice.
        telefono.scarto = 0
        val ancora = allinea(pc, telefono)
        assertTrue("$ancora", ancora is EsitoAllineamento.OrologiDiversi && ancora.modificaNelFuturo != null)
        assertEquals(prima, pc.impronta() to telefono.impronta())
    }

    @Test fun unAscoltoNelFuturoFermaTuttoComeUnSegno() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        telefono.ascolto(3, telefono.adesso() + 400 * 86_400_000L)
        val prima = pc.impronta() to telefono.impronta()
        val esito = allinea(pc, telefono)
        assertTrue("$esito", esito is EsitoAllineamento.OrologiDiversi && esito.modificaNelFuturo != null)
        assertEquals(prima, pc.impronta() to telefono.impronta())
    }

    // ---------------------------------------------------------------------------------------- interruzioni e blocchi

    @Test fun unCollegamentoCheCadeDopoOgniBloccoRiprendeEArrivaUguale() = runBlocking {
        val (pc, telefono) = coppiaUnita(quanti = 5)
        telefono.brani(*(41..80).toList().toIntArray())
        (41..80).forEach { telefono.cuore(it) }
        telefono.playlist("Lunga", *(41..70).toList().toIntArray())
        (1..25).forEach { telefono.ascolto(41 + it, it * 10_000L) }
        (31..40).forEach { pc.cuore(it) }
        pc.aggiungi("Studio", 33, 34, 35)
        var k = 0
        while (true) {
            val esito = try { allinea(pc, telefono, guastoDopo = k) } catch (_: IOException) { null }
            controllaTabelle(pc.db)
            controllaTabelle(telefono.db)
            if (esito != null) {
                assertTrue("$esito", esito is EsitoAllineamento.Allineati)
                break
            }
            k++
        }
        assertTrue("più blocchi, più guasti: $k", k > 10)
        uguali(pc, telefono)
        assertEquals((1..3).toSet() + (31..80), telefono.cuori())
    }

    @Test fun rifareGliStessiBlocchiNonCambiaNiente() = runBlocking {
        val (pc, telefono) = coppiaUnita(quanti = 4)
        telefono.cuore(7)
        pc.cuore(33)
        telefono.ascolto(7, 50_000)
        allineati(pc, telefono)
        val prima = listOf(pc.impronta(), telefono.impronta(), pc.contatore(), telefono.contatore())
        // Tutti e due dimenticano fin dove sono arrivati: i blocchi ritornano tutti.
        pc.db.allineamento().segnaRicevuto(telefono.id, -1, 0, 0)
        telefono.db.allineamento().segnaRicevuto(pc.id, -1, 0, 0)
        val esito = allineati(pc, telefono)
        assertEquals(0, esito.ricevuti)
        assertTrue(esito.mandati > 0)
        assertEquals(prima, listOf(pc.impronta(), telefono.impronta(), pc.contatore(), telefono.contatore()))
        assertEquals(1, pc.db.copia().ascolti().size)
    }

    @Test fun iBlocchiStannoSottoIlTettoAncheConUnaPlaylistEnorme() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        telefono.brani(*(1..3000).toList().toIntArray())
        telefono.playlist("Enorme", *(1..3000).toList().toIntArray())
        (1..1500).forEach { telefono.ascolto(it, it * 1000L) }
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        pc.motore.confermaPrimaUnione(telefono.id)
        val conversazione = ConversazioneDiProva(telefono, pc)
        assertTrue(pc.motore.chiama(conversazione, telefono.id, "Telefono") is EsitoAllineamento.Allineati)
        assertTrue("${conversazione.byteMassimi}", conversazione.byteMassimi <= MotoreAllineamento.TETTO_BLOCCO)
        uguali(pc, telefono)
        assertEquals((1..3000).toList(), pc.braniDi("Enorme"))
        assertEquals(1500, pc.db.copia().ascolti().size)
    }

    @Test fun treDispositiviInCatena() = runBlocking {
        val pc = dispositivo("pc")
        val uno = dispositivo("telefono-1")
        val due = dispositivo("telefono-2")
        riempi(pc, uno)
        due.brani(*(50..60).toList().toIntArray())
        due.cuore(50)
        due.playlist("Corsa", 51)
        unisci(pc, uno)
        unisci(pc, due)
        allineati(pc, uno)
        uguali(pc, uno, due)
        uno.cuore(7)
        uno.db.playlist().rinomina(uno.idPlaylist("Sera"), "Notte", uno.adesso())
        allinea(pc, uno)
        allinea(pc, due)
        assertTrue(7 in due.cuori())
        due.togliCuore(7)
        due.aggiungi("Notte", 55)
        allinea(pc, due)
        allinea(pc, uno)
        uguali(pc, uno, due)
        assertFalse(7 in uno.cuori())
        assertEquals(listOf(4, 5, 55), uno.braniDi("Notte"))
    }

    // ------------------------------------------------------------------------------------------ immagini e impostazioni

    @Test fun lImmagineSceltaAManoViaggiaEFinisceNellaCartellaDiChiRiceve() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)
        val id = telefono.idPlaylist("Sera")
        telefono.db.playlist().cambiaCopertina(id, ImmaginiPlaylist.scrivi(telefono.dati, id, jpeg), telefono.adesso())
        allineati(pc, telefono)
        val copertina = pc.db.copia().playlist().single { it.nome == "Sera" }.copertina
        val file = requireNotNull(ImmaginiPlaylist.file(copertina, pc.dati)) { "copertina $copertina" }
        assertTrue(file.path, file.canonicalPath.startsWith(ImmaginiPlaylist.cartella(pc.dati).canonicalPath))
        assertTrue(jpeg.contentEquals(file.readBytes()))

        // Un'immagine nuova sostituisce quella di prima; la playlist cancellata si porta via la sua.
        val altra = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 9)
        telefono.db.playlist().cambiaCopertina(id, ImmaginiPlaylist.scrivi(telefono.dati, id, altra), telefono.adesso())
        allineati(pc, telefono)
        val nuovo = ImmaginiPlaylist.file(pc.db.copia().playlist().single { it.nome == "Sera" }.copertina, pc.dati)!!
        assertTrue(altra.contentEquals(nuovo.readBytes()))
        assertFalse("l'immagine di prima è tolta", file.exists())
        telefono.db.playlist().elimina(id)
        allineati(pc, telefono)
        assertFalse(nuovo.exists())
    }

    @Test fun leImpostazioniDelTelefonoVinconoNellaPrimaUnionePoiVaLUltimaModifica() = runBlocking {
        val pc = dispositivo("pc", conPreferenze = true)
        val telefono = dispositivo("telefono", conPreferenze = true)
        riempi(pc, telefono)
        telefono.preferenze!!.salvaModoRadio(ModoRadio.ARTISTA)
        unisci(pc, telefono)
        uguali(pc, telefono)
        assertEquals(ModoRadio.ARTISTA, pc.preferenze!!.modoRadio.first())
        val audio = pc.preferenze.audio.first().copy(dissolvenzaSecondi = 6, eqAttivo = true)
        pc.preferenze.salvaAudio(audio)
        allineati(pc, telefono)
        val arrivato = telefono.preferenze.audio.first()
        assertEquals(6, arrivato.dissolvenzaSecondi)
        assertFalse("l'equalizzatore resta del dispositivo", arrivato.eqAttivo)
    }

    // ------------------------------------------------------------------------------------------------------- limiti

    @Test fun iValoriSiContanoFuoriDalleStringhe() {
        assertTrue(valoriEntro("""{"a":[1,2,3]}""".encodeToByteArray(), 6))
        assertFalse(valoriEntro("""{"a":[1,2,3]}""".encodeToByteArray(), 5))
        assertTrue("virgole e graffe nelle stringhe non contano", valoriEntro("""{"a":"[,{:\",}]"}""".encodeToByteArray(), 3))
        assertFalse(valoriEntro("[" + "[],".repeat(10) + "1]", 10))
    }

    @Test fun unTelefonoCheRispondeConUnTipoSbagliatoFermaIlGiroConUnErrore() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        val strana = object : ConversazioneAllineamento {
            override suspend fun invia(messaggio: MessaggioAllineamento) = Unit
            override suspend fun ricevi(lunga: Boolean) = MessaggioAllineamento(TipiMotore.IGNOTO)
        }
        try {
            pc.motore.chiama(strana, telefono.id, "Telefono")
            fail("atteso un errore di protocollo")
        } catch (e: ErroreAllineamento) {
            assertEquals(MotivoAllineamento.PROTOCOLLO, e.motivo)
        }
        uguali(pc, telefono)
    }

    // ------------------------------------------------------------------------------------------- riga del telefono

    @Test fun unGiroSenzaNovitaSegnaAllineatoAncheIlTelefono() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        // Il primo giro dopo l'unione riporta al PC i segni che il telefono ha scritto applicando i suoi blocchi.
        allineati(pc, telefono)
        telefono.db.allineamento().segnaAllineato(pc.id, 1L)
        val prima = System.currentTimeMillis()
        val conversazione = ConversazioneDiProva(telefono, pc)
        assertTrue(pc.motore.chiama(conversazione, telefono.id, "Telefono") is EsitoAllineamento.Allineati)
        assertEquals("nessun blocco dal PC", listOf(TipiMotore.DAI, MessaggioAllineamento.BLOCCO), conversazione.tipi)
        val ultimo = telefono.db.allineamento().dispositivo(pc.id)?.ultimoAllineamento
        assertTrue("ultimo allineamento del telefono: $ultimo", ultimo != null && ultimo >= prima)
    }

    @Test fun conNovitaDelPcIlTelefonoSiSegnaAllineatoSoloDopoLUltimoBlocco() = runBlocking {
        val (pc, telefono) = coppiaUnita()
        allineati(pc, telefono)
        pc.cuore(5)
        telefono.db.allineamento().segnaAllineato(pc.id, 1L)
        // Il collegamento cade quando il PC manda il suo blocco (messaggio 1, dopo DAI): il cuore non è arrivato.
        try {
            allinea(pc, telefono, guastoDopo = 1)
            fail("atteso il collegamento caduto")
        } catch (_: IOException) {
        }
        assertEquals("il telefono non ha ancora quello che il PC ha", 1L, telefono.db.allineamento().dispositivo(pc.id)?.ultimoAllineamento)
        val prima = System.currentTimeMillis()
        allineati(pc, telefono)
        val ultimo = telefono.db.allineamento().dispositivo(pc.id)?.ultimoAllineamento
        assertTrue("dopo l'ultimo blocco: $ultimo", ultimo != null && ultimo >= prima)
    }

    @Test fun unBloccoVuotoInFondoAUnFlussoNonSegnaAllineatoIlTelefono() = runBlocking {
        val (pc, telefono) = coppiaUnita(quanti = 2)
        allineati(pc, telefono)
        allineati(pc, telefono)
        // Esattamente un blocco pieno: il secondo DAI riceve un blocco vuoto, ma il PC deve ancora applicare il primo.
        telefono.cuore(11); telefono.cuore(12)
        telefono.db.allineamento().segnaAllineato(pc.id, 1L)
        val conversazione = ConversazioneDiProva(telefono, pc, guastoDopo = 2)
        try {
            pc.motore.chiama(conversazione, telefono.id, "Telefono")
            fail("atteso il collegamento caduto")
        } catch (_: IOException) {
        }
        assertEquals(listOf(TipiMotore.DAI, MessaggioAllineamento.BLOCCO, TipiMotore.DAI, MessaggioAllineamento.BLOCCO), conversazione.tipi)
        assertEquals(1L, telefono.db.allineamento().dispositivo(pc.id)?.ultimoAllineamento)
    }

    @Test fun conLaPrimaUnioneInAttesaIlTelefonoNonSiSegnaAllineato() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        riempi(pc, telefono)
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        assertTrue(allinea(pc, telefono) is EsitoAllineamento.PrimaUnioneDaConfermare)
        assertNull(telefono.db.allineamento().dispositivo(pc.id)?.ultimoAllineamento)
    }

    private fun valoriEntro(testo: String, massimo: Int) = valoriEntro(testo.encodeToByteArray(), massimo)
}
