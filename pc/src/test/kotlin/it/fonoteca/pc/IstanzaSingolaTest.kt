package it.fonoteca.pc

import it.fonoteca.pc.allineamento.OrigineStrada
import it.fonoteca.pc.allineamento.StatoAllineamentoPc
import it.fonoteca.pc.allineamento.StatoTelefono
import it.fonoteca.pc.multimedia.TastoMedia
import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.ui.Scheda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.ServerSocketChannel

/** Le azioni finte: contano le chiamate, senza finestra. */
private class AzioniFinte : AzioniFinestra {
    @Volatile var mostrate = 0
    @Volatile var uscite = 0
    @Volatile var scheda = Scheda.HOME
    @Volatile var misura = 1280 to 800
    val copie = mutableListOf<Pair<String, File>>()
    /** L'esito che danno SALVA e RIPRISTINA. */
    var esitoCopia = EsitoCopia(true, "Libreria ripristinata: 1939 brani, 19 playlist, 0 preferiti.")
    override fun mostra() { mostrate++ }
    override fun stato() = StatoFinestra(misura.first, misura.second, scheda.name, listOf("Impostazioni"), layout = "barra", pannello = "coda",
        libreria = NumeriLibreria(1939, 19, 72))
    override fun esci() { uscite++ }
    override fun scegliScheda(scheda: Scheda) { this.scheda = scheda }
    @Volatile var inAscolto = false
    override fun inAscolto(apri: Boolean) { inAscolto = apri }
    override fun misura(larghezza: Int, altezza: Int) { misura = larghezza to altezza }
    override fun salvaCopia(file: File): EsitoCopia { copie += "salva" to file; return esitoCopia }
    override fun ripristinaCopia(file: File): EsitoCopia { copie += "ripristina" to file; return esitoCopia }
    val suonati = mutableListOf<String>()
    @Volatile var pause = 0
    override fun suona(cosa: String): String { suonati += cosa; return if (cosa == "rotto") "ERRORE né una chiave né un file" else "OK" }
    val inCoda = mutableListOf<String>()
    override fun inCoda(cosa: String): String { inCoda += cosa; return "OK" }
    val dissolvenze = mutableListOf<Int>()
    override fun dissolvenza(secondi: Int) { dissolvenze += secondi }
    override fun pausa() { pause++ }
    @Volatile var riduzioni = 0
    override fun riduci() { riduzioni++ }
    @Volatile var nascosta = false
    override fun nascondi() { nascosta = true }
    @Volatile var schermoIntero = false
    override fun schermoIntero(attivo: Boolean) { schermoIntero = attivo }
    val tasti = mutableListOf<TastoMedia>()
    override fun tastoMedia(t: TastoMedia) { tasti += t }
    @Volatile var prendiTasti: Boolean? = null
    override fun prendiTasti(acceso: Boolean) { prendiTasti = acceso }
}

class IstanzaSingolaTest {
    @get:Rule val cartelle = TemporaryFolder()

    private fun cartella(nome: String = "prova") = cartelle.newFolder(nome)

    @Test fun ilSecondoAvvioMandaMostraEdEsceConZero() {
        val dati = cartella()
        val azioni = AzioniFinte()
        val principale = IstanzaSingola.prova(dati)
        assertNotNull(principale)
        principale!!.use {
            it.ascolta(Comandi(azioni, dati, appData = null))
            // Un secondo avvio nello stesso processo: il blocco risulta preso.
            assertNull(IstanzaSingola.prova(dati))
            assertEquals(0, IstanzaSingola.avvioSecondario(dati))
            assertEquals(1, azioni.mostrate)
        }
        assertTrue(File(dati, "registro.txt").readText().contains("istanza secondaria: MOSTRA inviato"))
    }

    /** Con il blocco preso l'avvio secondario non scrive "istanza principale": la prova di fumo non passa per finta. */
    @Test fun ilSecondoAvvioNonScriveIstanzaPrincipale() {
        val dati = cartella()
        IstanzaSingola.prova(dati)!!.use {
            IstanzaSingola.avvioSecondario(dati, attesaMs = 300)
            val registro = File(dati, "registro.txt").readText()
            assertTrue(registro.contains("istanza secondaria"))
            assertFalse(registro.contains("istanza principale"))
        }
    }

    @Test fun dopoSmettiDiAscoltareNessunOkEIlBloccoResta() {
        val dati = cartella()
        val azioni = AzioniFinte()
        IstanzaSingola.prova(dati)!!.use {
            it.ascolta(Comandi(azioni, dati, appData = null))
            it.smettiDiAscoltare()
            assertNull(IstanzaSingola.invia(dati, "MOSTRA", attesaMs = 300))
            assertNull(IstanzaSingola.prova(dati))
        }
    }

    @Test fun senzaPrincipaleIlSecondoAvvioFallisce() {
        val dati = cartella()
        assertEquals(1, IstanzaSingola.avvioSecondario(dati, attesaMs = 300))
        assertTrue(File(dati, "registro.txt").readText().contains("nessuna risposta"))
    }

    @Test fun ilBloccoSiRilasciaChiudendo() {
        val dati = cartella()
        IstanzaSingola.prova(dati)!!.close()
        IstanzaSingola.prova(dati)!!.close()
    }

    @Test fun cartelleDiverseHannoBlocchiDiversi() {
        val a = cartella("a"); val b = cartella("b")
        IstanzaSingola.prova(a)!!.use { IstanzaSingola.prova(b)!!.close() }
    }

    @Test fun unSocketOrfanoSiCancellaEsiRiparte() {
        val dati = cartella()
        // Un file rimasto da un crash, senza nessuno in ascolto.
        IstanzaSingola.fileSocket(dati).writeText("resto di un crash")
        assertNull(IstanzaSingola.invia(dati, "MOSTRA", attesaMs = 300))
        val azioni = AzioniFinte()
        IstanzaSingola.prova(dati)!!.use {
            it.ascolta(Comandi(azioni, dati, appData = null))
            assertEquals("OK", IstanzaSingola.invia(dati, "MOSTRA"))
        }
        assertEquals(1, azioni.mostrate)
    }

    @Test fun unSocketVeroChiusoSenzaPulireSiCancellaEsiRiparte() {
        val dati = cartella()
        val file = IstanzaSingola.fileSocket(dati)
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { it.bind(UnixDomainSocketAddress.of(file.toPath())) }
        assertTrue(file.exists())
        assertNull(IstanzaSingola.invia(dati, "MOSTRA", attesaMs = 300))
        val azioni = AzioniFinte()
        IstanzaSingola.prova(dati)!!.use {
            it.ascolta(Comandi(azioni, dati, appData = null))
            assertEquals("OK", IstanzaSingola.invia(dati, "MOSTRA"))
        }
    }

    @Test fun ilSocketRispondeAiComandiDiProva() {
        val dati = cartella()
        val azioni = AzioniFinte()
        IstanzaSingola.prova(dati)!!.use {
            it.ascolta(Comandi(azioni, dati, appData = null))
            assertEquals("OK", IstanzaSingola.invia(dati, "SCHEDA cerca"))
            assertEquals(Scheda.CERCA, azioni.scheda)
            val stato = IstanzaSingola.invia(dati, "STATO")
            assertEquals("{\"larghezza\":1280,\"altezza\":800,\"layout\":\"barra\",\"pannello\":\"coda\",\"inAscolto\":false,\"scheda\":\"CERCA\",\"pagine\":[\"Impostazioni\"],\"brano\":null,\"coda\":[],\"libreria\":{\"brani\":1939,\"playlist\":19,\"ascolti\":72},\"posizioneMs\":null,\"inPausa\":null,\"inCaricamento\":null,\"livelloDb\":null,\"ferma\":null,\"fotogrammi\":null," +
                "\"visibile\":null,\"sempreInPrimoPiano\":null,\"chiudiNelVassoio\":null,\"x\":null,\"y\":null,\"posizione\":null,\"testoAccanto\":null," +
                "\"smtc\":null,\"tastiPresi\":null,\"ultimoTasto\":null,\"successivoPronto\":null,\"incrocio\":null,\"aperturaMs\":null,\"tabella\":null,\"pannelloAccanto\":null}", stato)
            assertEquals("OK", IstanzaSingola.invia(dati, "MISURA 600 400"))
            assertTrue(IstanzaSingola.invia(dati, "STATO")!!.startsWith("{\"larghezza\":600,\"altezza\":400,"))
            assertEquals("OK", IstanzaSingola.invia(dati, "ESCI"))
            assertEquals(1, azioni.uscite)
        }
    }
}

class ComandiTest {
    @get:Rule val cartelle = TemporaryFolder()

    @Test fun mostraSempreConsentito() {
        val azioni = AzioniFinte()
        val vera = File(cartelle.newFolder("roaming"), "Brotify")
        assertEquals("OK", Comandi(azioni, vera, appData = vera.parent).esegui("MOSTRA"))
        assertEquals(1, azioni.mostrate)
    }

    @Test fun nellaCartellaVeraStatoEsciESchedaSonoRifiutati() {
        val azioni = AzioniFinte()
        val roaming = cartelle.newFolder("roaming")
        val vera = File(roaming, "Brotify").apply { mkdirs() }
        val comandi = Comandi(azioni, vera, appData = roaming.path)
        for (c in listOf("STATO", "ESCI", "SCHEDA cerca", "IN_ASCOLTO apri", "MISURA 600 400", "SALVA C:\\copia.json", "RIPRISTINA C:\\copia.json", "SUONA yt:abc", "PAUSA", "RIDUCI",
            "NASCONDI", "SCHERMO_INTERO apri", "TASTO_MEDIA play", "PRENDI_TASTI si", "IN_CODA yt:abc", "DISSOLVENZA 6", "RIFIUTO_YTM")) {
            assertTrue(c, comandi.esegui(c).startsWith("ERRORE"))
        }
        assertEquals("la coda e le impostazioni di Claudio non si toccano da fuori", emptyList<String>(), azioni.inCoda)
        assertEquals(emptyList<Int>(), azioni.dissolvenze)
        assertEquals("i tasti di Claudio non si premono da fuori", emptyList<TastoMedia>(), azioni.tasti)
        assertNull("né si prendono alle altre app", azioni.prendiTasti)
        assertEquals(0, azioni.uscite)
        assertEquals("la finestra di Claudio non si riduce da fuori", 0, azioni.riduzioni)
        assertFalse("né si nasconde", azioni.nascosta)
        assertFalse(azioni.schermoIntero)
        assertEquals("la libreria vera non si tocca da fuori", emptyList<Any>(), azioni.copie)
        assertEquals(Scheda.HOME, azioni.scheda)
        assertEquals(1280 to 800, azioni.misura)
        assertEquals("niente suono comandato da fuori", emptyList<String>(), azioni.suonati)
        assertEquals(0, azioni.pause)
    }

    /** X2: un rifiuto finto di YouTube Music, senza richieste, arriva a chi Main.kt ha messo in AccountYtm.alRifiuto. */
    @Test fun rifiutoYtmSoloNelleCartelleDiProva() {
        val prima = AccountYtm.alRifiuto
        var rifiuti = 0
        try {
            AccountYtm.alRifiuto = { rifiuti++ }
            val roaming = cartelle.newFolder("roaming")
            assertTrue(Comandi(AzioniFinte(), File(roaming, "Brotify").apply { mkdirs() }, appData = roaming.path).esegui("RIFIUTO_YTM").startsWith("ERRORE"))
            assertEquals("l'account vero non si tocca da fuori", 0, rifiuti)
            assertEquals("OK", Comandi(AzioniFinte(), cartelle.newFolder("p"), appData = null).esegui("RIFIUTO_YTM"))
            assertEquals(1, rifiuti)
            // Senza account impostato il comando non fa niente e non si rompe.
            AccountYtm.alRifiuto = null
            assertEquals("OK", Comandi(AzioniFinte(), cartelle.root, appData = null).esegui("RIFIUTO_YTM"))
        } finally {
            AccountYtm.alRifiuto = prima
        }
    }

    @Test fun suonaEPausaNellaCartellaDiProva() {
        val azioni = AzioniFinte()
        val comandi = Comandi(azioni, cartelle.newFolder("p"), appData = null)
        assertEquals("OK", comandi.esegui("SUONA yt:abc"))
        assertEquals("OK", comandi.esegui("suona \"C:\\toni\\la 440.wav\""))
        assertEquals("vuoto: riprende", "OK", comandi.esegui("SUONA"))
        assertTrue(comandi.esegui("SUONA rotto").startsWith("ERRORE"))
        assertEquals("OK", comandi.esegui("PAUSA"))
        assertEquals(listOf("yt:abc", "C:\\toni\\la 440.wav", "", "rotto"), azioni.suonati)
        assertEquals(1, azioni.pause)
    }

    /** W13: un secondo brano in coda e i secondi della dissolvenza, per provare incrocio e Successivo dal socket. */
    @Test fun inCodaEDissolvenzaNellaCartellaDiProva() {
        val azioni = AzioniFinte()
        val comandi = Comandi(azioni, cartelle.newFolder("p"), appData = null)
        assertEquals("OK", comandi.esegui("IN_CODA \"C:\\toni\\mi 660.wav\""))
        assertEquals("OK", comandi.esegui("in_coda yt:abc"))
        assertTrue(comandi.esegui("IN_CODA").startsWith("ERRORE uso"))
        assertEquals(listOf("C:\\toni\\mi 660.wav", "yt:abc"), azioni.inCoda)
        assertEquals("OK", comandi.esegui("DISSOLVENZA 6"))
        assertEquals("OK", comandi.esegui("dissolvenza 0"))
        for (sbagliato in listOf("DISSOLVENZA", "DISSOLVENZA 11", "DISSOLVENZA -1", "DISSOLVENZA sei")) {
            assertTrue(sbagliato, comandi.esegui(sbagliato).startsWith("ERRORE uso"))
        }
        assertEquals(listOf(6, 0), azioni.dissolvenze)
    }

    @Test fun nellaCartellaDiProvaIComandiFunzionano() {
        val azioni = AzioniFinte()
        val roaming = cartelle.newFolder("roaming")
        val prova = File(roaming, "Brotify-prova").apply { mkdirs() }
        val comandi = Comandi(azioni, prova, appData = roaming.path)
        assertTrue(comandi.esegui("stato").startsWith("{\"larghezza\":1280"))
        assertEquals("OK", comandi.esegui("SCHEDA LIBRERIA"))
        assertEquals(Scheda.LIBRERIA, azioni.scheda)
        assertEquals("OK", comandi.esegui("IN_ASCOLTO apri"))
        assertTrue(azioni.inAscolto)
        assertEquals("OK", comandi.esegui("in_ascolto chiudi"))
        assertFalse(azioni.inAscolto)
        assertTrue(comandi.esegui("IN_ASCOLTO").startsWith("ERRORE uso"))
        assertEquals("OK", comandi.esegui("riduci"))
        assertEquals(1, azioni.riduzioni)
        assertEquals("OK", comandi.esegui("NASCONDI"))
        assertTrue(azioni.nascosta)
        assertEquals("OK", comandi.esegui("SCHERMO_INTERO apri"))
        assertTrue(azioni.schermoIntero)
        assertEquals("OK", comandi.esegui("schermo_intero chiudi"))
        assertFalse(azioni.schermoIntero)
        assertTrue(comandi.esegui("SCHERMO_INTERO").startsWith("ERRORE uso"))
        assertEquals("OK", comandi.esegui("ESCI"))
        assertEquals(1, azioni.uscite)
    }

    /** W12a: i tasti multimediali dal socket, senza tastiera, e la scelta di prenderli alle altre app. */
    @Test fun tastiMultimedialiDalSocket() {
        val azioni = AzioniFinte()
        val comandi = Comandi(azioni, cartelle.newFolder("p"), appData = null)
        for (t in listOf("play", "PAUSA", "successivo", "precedente", "stop", "playpausa")) assertEquals(t, "OK", comandi.esegui("TASTO_MEDIA $t"))
        assertEquals(listOf(TastoMedia.PLAY, TastoMedia.PAUSA, TastoMedia.SUCCESSIVO, TastoMedia.PRECEDENTE, TastoMedia.STOP, TastoMedia.PLAY_PAUSA), azioni.tasti)
        assertTrue(comandi.esegui("TASTO_MEDIA avanti").startsWith("ERRORE uso: TASTO_MEDIA play|pausa|playpausa|successivo|precedente|stop"))
        assertTrue(comandi.esegui("TASTO_MEDIA").startsWith("ERRORE uso"))
        assertEquals("OK", comandi.esegui("PRENDI_TASTI si"))
        assertEquals(true, azioni.prendiTasti)
        assertEquals("OK", comandi.esegui("prendi_tasti NO"))
        assertEquals(false, azioni.prendiTasti)
        assertTrue(comandi.esegui("PRENDI_TASTI forse").startsWith("ERRORE uso"))
    }

    @Test fun comandiSconosciutiESchedeSbagliate() {
        val azioni = AzioniFinte()
        val comandi = Comandi(azioni, cartelle.newFolder("p"), appData = null)
        assertTrue(comandi.esegui("CANCELLA").startsWith("ERRORE"))
        assertTrue(comandi.esegui("SCHEDA altrove").startsWith("ERRORE"))
        assertTrue(comandi.esegui("").startsWith("ERRORE"))
    }

    @Test fun misuraVuoleDueNumeriSensati() {
        val azioni = AzioniFinte()
        val comandi = Comandi(azioni, cartelle.newFolder("p"), appData = null)
        assertEquals("OK", comandi.esegui("misura  1600   900 "))
        assertEquals(1600 to 900, azioni.misura)
        for (c in listOf("MISURA", "MISURA 800", "MISURA 800 600 2", "MISURA 800x600", "MISURA larga 600", "MISURA 0 600", "MISURA 800 99999")) {
            assertTrue(c, comandi.esegui(c).startsWith("ERRORE"))
        }
        assertEquals(1600 to 900, azioni.misura)
    }

    @Test fun salvaERipristinaConIlPercorsoIntero() {
        val azioni = AzioniFinte()
        val comandi = Comandi(azioni, cartelle.newFolder("p"), appData = null)
        assertEquals("OK Libreria ripristinata: 1939 brani, 19 playlist, 0 preferiti.", comandi.esegui("RIPRISTINA C:\\Musica personale\\copia F12.json"))
        assertTrue(comandi.esegui("salva \"D:\\una cartella\\brotify-copia.json\"").startsWith("OK "))
        assertEquals(
            listOf("ripristina" to File("C:\\Musica personale\\copia F12.json"), "salva" to File("D:\\una cartella\\brotify-copia.json")),
            azioni.copie,
        )
        // Un esito non riuscito risponde ERRORE, su una riga sola.
        azioni.esitoCopia = EsitoCopia(false, "Su questo PC c'è già una libreria:\nil ripristino serve al primo avvio.")
        assertEquals("ERRORE Su questo PC c'è già una libreria: il ripristino serve al primo avvio.", comandi.esegui("RIPRISTINA x.json"))
        for (c in listOf("SALVA", "RIPRISTINA   ", "RIPRISTINA \"\"")) assertTrue(c, comandi.esegui(c).startsWith("ERRORE uso"))
        assertEquals(3, azioni.copie.size)
    }

    @Test fun cartellaVeraAncheSeAppDataManca() {
        val azioni = AzioniFinte()
        val vera = File(cartelle.newFolder("x"), "Brotify")
        assertTrue(Comandi(azioni, vera, appData = null).esegui("ESCI").startsWith("ERRORE"))
    }

    @Test fun statoJsonEscapaIlTesto() {
        val json = StatoFinestra(1, 2, "HOME", listOf("a\"b\\c"), brano = "x", coda = listOf("y")).json()
        assertEquals("{\"larghezza\":1,\"altezza\":2,\"layout\":null,\"pannello\":null,\"inAscolto\":false,\"scheda\":\"HOME\",\"pagine\":[\"a\\\"b\\\\c\"],\"brano\":\"x\",\"coda\":[\"y\"],\"libreria\":null," +
            "\"posizioneMs\":null,\"inPausa\":null,\"inCaricamento\":null,\"livelloDb\":null,\"ferma\":null,\"fotogrammi\":null," +
            "\"visibile\":null,\"sempreInPrimoPiano\":null,\"chiudiNelVassoio\":null,\"x\":null,\"y\":null,\"posizione\":null,\"testoAccanto\":null," +
            "\"smtc\":null,\"tastiPresi\":null,\"ultimoTasto\":null,\"successivoPronto\":null,\"incrocio\":null,\"aperturaMs\":null,\"tabella\":null,\"pannelloAccanto\":null}", json)
        val conLettore = StatoFinestra(1, 2, "HOME", emptyList(), brano = "Tono", posizioneMs = 1250, inPausa = false, inCaricamento = false, livelloDb = -9.034).json()
        assertTrue(conLettore, conLettore.contains("\"posizioneMs\":1250,\"inPausa\":false,\"inCaricamento\":false,\"livelloDb\":-9.0,\"ferma\":null,\"fotogrammi\":null,"))
        val ferma = StatoFinestra(1, 2, "HOME", emptyList(), ferma = true, fotogrammi = 1234).json()
        assertTrue(ferma, ferma.contains(",\"ferma\":true,\"fotogrammi\":1234,"))
        val finestra = StatoFinestra(1, 2, "HOME", emptyList(), visibile = false, sempreInPrimoPiano = true, chiudiNelVassoio = true, x = -1910, y = 40,
            posizione = "ingrandita", testoAccanto = false).json()
        assertTrue(finestra, finestra.contains(",\"visibile\":false,\"sempreInPrimoPiano\":true,\"chiudiNelVassoio\":true,\"x\":-1910,\"y\":40," +
            "\"posizione\":\"ingrandita\",\"testoAccanto\":false,"))
        val tasti = StatoFinestra(1, 2, "HOME", emptyList(), smtc = true, tastiPresi = false, ultimoTasto = "successivo (windows)").json()
        assertTrue(tasti, tasti.contains(",\"smtc\":true,\"tastiPresi\":false,\"ultimoTasto\":\"successivo (windows)\","))
        val suono = StatoFinestra(1, 2, "HOME", emptyList(), successivoPronto = true, incrocio = false, aperturaMs = 412).json()
        assertTrue(suono, suono.contains(",\"successivoPronto\":true,\"incrocio\":false,\"aperturaMs\":412,"))
        val tabella = StatoFinestra(1, 2, "HOME", emptyList(), tabella = true, pannelloAccanto = false).json()
        assertTrue(tabella, tabella.endsWith(",\"tabella\":true,\"pannelloAccanto\":false}"))
        val conPannello = StatoFinestra(1, 2, "HOME", emptyList(), layout = "largo", pannello = "in ascolto", inAscolto = true).json()
        assertTrue(conPannello.startsWith("{\"larghezza\":1,\"altezza\":2,\"layout\":\"largo\",\"pannello\":\"in ascolto\",\"inAscolto\":true,"))
    }

    /** Z6: STATO aggiunge lo stato dell'allineamento e l'impronta del motore; senza, il JSON resta quello di prima. */
    @Test fun statoConAllineamentoEImpronta() {
        val senza = Comandi(AzioniFinte(), cartelle.newFolder("p"), appData = null).esegui("STATO")
        assertTrue(senza, senza.endsWith(",\"pannelloAccanto\":null}"))
        val telefono = StatoTelefono("0f1e2d3c4b5a6978", "Redmi \"12\"", "collegato", OrigineStrada.RICERCA, giri = 3)
        val comandi = Comandi(AzioniFinte(), cartelle.newFolder("q"), appData = null) { StatoAllineamentoPc("aperta", listOf(telefono), "finta") }
        val stato = comandi.esegui("STATO")
        assertTrue(stato, stato.endsWith(",\"pannelloAccanto\":null,\"allineamento\":{\"ricerca\":\"aperta\",\"telefoni\":[{\"id\":\"0f1e2d3c\"," +
            "\"nome\":\"Redmi \\\"12\\\"\",\"stato\":\"collegato\",\"strada\":\"ricerca\",\"giri\":3,\"errore\":null}]},\"impronta\":\"finta\"}"))
    }

    /** Z9: ALLINEA passa l'azione alla prova con due istanze, su una riga; mai nella cartella vera, mai senza azione. */
    @Test fun allineaSoloNelleCartelleDiProva() {
        val ricevute = mutableListOf<String>()
        val prova = Comandi(AzioniFinte(), cartelle.newFolder("z9"), appData = null, provaAllineamento = { ricevute += it; "{\"a\":1}\n" })
        assertEquals("{\"a\":1} ", prova.esegui("ALLINEA rinomina Vecchia|Nuova"))
        assertEquals(listOf("rinomina Vecchia|Nuova"), ricevute)
        assertTrue(prova.esegui("ALLINEA").startsWith("ERRORE"))
        assertTrue(Comandi(AzioniFinte(), cartelle.newFolder("z9b"), appData = null).esegui("ALLINEA stato").startsWith("ERRORE"))
        val roaming = cartelle.newFolder("roaming-z9")
        val vera = Comandi(AzioniFinte(), File(roaming, "Brotify").apply { mkdirs() }, appData = roaming.path, provaAllineamento = { ricevute += it; "OK" })
        assertTrue(vera.esegui("ALLINEA cuore").startsWith("ERRORE"))
        assertEquals(1, ricevute.size)
    }

    @Test fun esciDopoSoloNumeriPositivi() {
        assertEquals(20L, esciDopoSecondi("20"))
        assertNull(esciDopoSecondi("0"))
        assertNull(esciDopoSecondi("abc"))
        assertNull(esciDopoSecondi(null))
        assertNull(esciDopoSecondi("-3"))
    }
}
