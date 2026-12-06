package it.fonoteca.account

import it.fonoteca.account.ControlloAccessoYtm.Mossa
import it.fonoteca.sorgenti.SorgenteException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.LocalTime

/**
 * La logica dell'account di YouTube Music del telefono portata nel comune (X2), senza rete: YouTube Music finto,
 * archivio in memoria con le chiavi del telefono. I cookie sono inventati.
 */
class CollegamentoYtmTest {
    private val archivio = ArchivioFinto()
    private val ytm = YtmFinto()
    private var adesso = LocalTime.of(10, 0, 0)

    private fun collegamento() = CollegamentoYtm(archivio, ytm, Dispatchers.Unconfined) { adesso }
        .apply { inizializza(); ytm.cookieInUso = this::cookie }

    @Test fun senzaArchivioScollegato() {
        val c = collegamento()
        assertEquals(StatoAccount(), c.stato.value)
        assertNull(c.cookie())
        assertNull(c.diario.value)
    }

    @Test fun loStatoArrivaDallArchivio() {
        archivio.cookie = COOKIE
        archivio.salvato = AccountYtmSalvato("Mario Rossi", daRicollegare = true, diario = "10:00:00 ricomincio")
        val c = collegamento()
        assertEquals(StatoAccount(true, "Mario Rossi", true), c.stato.value)
        assertEquals(COOKIE, c.cookie())
        assertEquals("10:00:00 ricomincio", c.diario.value)
    }

    @Test fun cookieSenzaChiaveValgonoComeScollegato() {
        archivio.cookie = "PREF=f6=40000000; YSC=abcdef"
        val c = collegamento()
        assertFalse(c.stato.value.collegato)
        assertNull(c.cookie())
    }

    @Test fun verificaRiuscitaConIlNome() = runBlocking {
        val c = collegamento()
        ytm.nome = { "Mario Rossi" }
        assertNull(c.collega(COOKIE))
        assertEquals(StatoAccount(true, "Mario Rossi", false), c.stato.value)
        assertEquals(COOKIE, archivio.cookie)
        assertEquals(AccountYtmSalvato("Mario Rossi", false), archivio.salvato)
        assertEquals(COOKIE, c.cookie())
        // YouTube Music è stato chiamato con i cookie nuovi.
        assertEquals(listOf(COOKIE), ytm.cookieVisti)
    }

    @Test fun nomeAssenteMaLibreriaCheRisponde() = runBlocking {
        val c = collegamento()
        ytm.nome = { null }
        assertNull(c.collega(COOKIE))
        assertEquals(StatoAccount(true, null, false), c.stato.value)
        assertEquals(COOKIE, archivio.cookie)
        assertEquals(1, ytm.playlistChieste)
        // Anche un nome vuoto vale come assente.
        ytm.nome = { "  " }
        assertNull(c.collega(COOKIE))
        assertNull(c.stato.value.nome)
    }

    @Test fun nomeCheNonSiLeggeEPlaylistCheRispondono() = runBlocking {
        val c = collegamento()
        ytm.nome = { throw SorgenteException("risposta strana") }
        assertNull(c.collega(COOKIE))
        assertTrue(c.stato.value.collegato)
    }

    @Test fun ricollegareTogliePrimaDaRicollegare() = runBlocking {
        archivio.cookie = VECCHI
        archivio.salvato = AccountYtmSalvato("Mario Rossi", daRicollegare = true)
        val c = collegamento()
        ytm.nome = { "Mario Rossi" }
        assertNull(c.collega(COOKIE))
        assertEquals(StatoAccount(true, "Mario Rossi", false), c.stato.value)
        assertEquals(AccountYtmSalvato("Mario Rossi", false), archivio.salvato)
        assertEquals(COOKIE, c.cookie())
    }

    @Test fun cookieSenzaChiaveNonSiProvano() = runBlocking {
        val c = collegamento()
        assertEquals("Google non ha dato a YouTube la chiave di accesso.", c.collega("PREF=f6=40000000; YSC=abcdef"))
        assertEquals(0, ytm.cookieVisti.size)
        assertFalse(c.stato.value.collegato)
        assertNull(archivio.cookie)
    }

    @Test fun motivo401E403() = runBlocking {
        val c = collegamento()
        ytm.errore = SorgenteException("YouTube Music ha risposto 401")
        assertEquals("YouTube Music non accetta l'accesso (401).", c.collega(COOKIE))
        ytm.errore = SorgenteException("YouTube Music ha risposto 403")
        assertEquals("YouTube Music non accetta l'accesso (403).", c.collega(COOKIE))
    }

    @Test fun motivoRete() = runBlocking {
        val c = collegamento()
        ytm.errore = SocketTimeoutException("timeout")
        assertEquals("Connessione interrotta durante la verifica.", c.collega(COOKIE))
        // Come sul telefono anche un errore che porta dentro quello di rete.
        ytm.errore = SorgenteException("richiesta non riuscita", IOException("connessione chiusa"))
        assertEquals("Connessione interrotta durante la verifica.", c.collega(COOKIE))
    }

    @Test fun motivoRispostaSconosciuta() = runBlocking {
        val c = collegamento()
        ytm.errore = SorgenteException("YouTube Music ha risposto 500")
        assertEquals("YouTube Music ha risposto in un modo che non conosco (YouTube Music ha risposto 500).", c.collega(COOKIE))
        ytm.errore = IllegalStateException()
        assertEquals("YouTube Music ha risposto in un modo che non conosco (?).", c.collega(COOKIE))
    }

    @Test fun verificaFallitaLasciaTuttoComEra() = runBlocking {
        // Non collegato: resta non collegato, senza "da ricollegare" anche se YouTube ha chiamato il rifiuto.
        val c = collegamento()
        ytm.errore = SorgenteException("YouTube Music ha risposto 401")
        ytm.alRifiuto = { c.rifiutato() }
        assertEquals("YouTube Music non accetta l'accesso (401).", c.collega(COOKIE))
        assertEquals(StatoAccount(), c.stato.value)
        assertNull(c.cookie())
        assertNull(archivio.cookie)
        assertFalse(archivio.salvato.daRicollegare)
    }

    @Test fun verificaFallitaTieneIlVecchioAccountEDaRicollegare() = runBlocking {
        archivio.cookie = VECCHI
        archivio.salvato = AccountYtmSalvato("Mario Rossi", daRicollegare = true)
        val c = collegamento()
        ytm.errore = SocketTimeoutException()
        assertEquals("Connessione interrotta durante la verifica.", c.collega(COOKIE))
        assertEquals(StatoAccount(true, "Mario Rossi", true), c.stato.value)
        assertEquals(VECCHI, c.cookie())
        assertEquals(VECCHI, archivio.cookie)
        assertEquals(AccountYtmSalvato("Mario Rossi", daRicollegare = true), archivio.salvato)
    }

    @Test fun rifiutoDiYouTubePortaADaRicollegare() {
        archivio.cookie = VECCHI
        archivio.salvato = AccountYtmSalvato("Mario Rossi")
        val c = collegamento()
        c.rifiutato()
        assertEquals(StatoAccount(true, "Mario Rossi", true), c.stato.value)
        assertTrue(archivio.salvato.daRicollegare)
        // Un secondo rifiuto non riscrive l'archivio.
        val scritture = archivio.scritture
        c.rifiutato()
        assertEquals(scritture, archivio.scritture)
        // Al prossimo avvio resta da ricollegare.
        assertTrue(collegamento().stato.value.daRicollegare)
    }

    @Test fun rifiutoDopoEsciNonFaTornareDaRicollegare() {
        archivio.cookie = VECCHI
        archivio.salvato = AccountYtmSalvato("Mario Rossi", daRicollegare = true)
        val c = collegamento()
        c.esci()
        c.rifiutato()
        assertEquals(StatoAccount(), c.stato.value)
        assertNull(archivio.cookie)
        assertEquals(AccountYtmSalvato(), archivio.salvato)
    }

    @Test fun discoCheNonScriveNonFermaNienteENonCollega() = runBlocking {
        archivio.cookie = VECCHI
        archivio.salvato = AccountYtmSalvato("Mario Rossi")
        val c = collegamento()
        archivio.rotto = true
        // Il rifiuto arriva da una richiesta di rete: non deve lanciare al suo posto.
        c.rifiutato()
        assertTrue(c.stato.value.daRicollegare)
        assertEquals("Non riesco a salvare la chiave di accesso.", c.collega(COOKIE))
        assertEquals(VECCHI, c.cookie())
        assertEquals(StatoAccount(true, "Mario Rossi", true), c.stato.value)
        c.nuovoTentativo(); c.tappa("ricomincio"); c.salvaDiario()
        assertTrue(c.diario.value!!.endsWith("ricomincio"))
    }

    @Test fun esciDimenticaTutto() = runBlocking {
        val c = collegamento()
        ytm.nome = { "Mario Rossi" }
        c.nuovoTentativo(); c.tappa("ricomincio"); c.salvaDiario()
        assertNull(c.collega(COOKIE))
        c.esci()
        assertEquals(StatoAccount(), c.stato.value)
        assertNull(c.cookie())
        assertNull(c.diario.value)
        assertTrue(archivio.cancellato)
        assertNull(archivio.cookie)
    }

    @Test fun diarioConLOraESenzaDoppioniDiFila() {
        val c = collegamento()
        c.nuovoTentativo()
        c.tappa("apro l'accesso di Google")
        adesso = adesso.plusSeconds(2).withNano(500_000_000)
        c.tappa("accounts.google.com/ServiceLogin")
        c.tappa("accounts.google.com/ServiceLogin")
        adesso = adesso.plusSeconds(1)
        c.tappa("music.youtube.com/ (chiave: no)")
        c.tappa("accounts.google.com/ServiceLogin")
        assertNull("il diario si salva solo quando lo si chiede", c.diario.value)
        c.salvaDiario()
        val atteso = "10:00 apro l'accesso di Google\n10:00:02 accounts.google.com/ServiceLogin\n" +
            "10:00:03 music.youtube.com/ (chiave: no)\n10:00:03 accounts.google.com/ServiceLogin"
        assertEquals(atteso, c.diario.value)
        assertEquals(atteso, archivio.salvato.diario)
        // Un tentativo nuovo senza tappe non cancella il diario salvato.
        c.nuovoTentativo()
        c.salvaDiario()
        assertEquals(atteso, c.diario.value)
    }

    @Test fun diarioAlMassimoQuarantaTappe() {
        val c = collegamento()
        c.nuovoTentativo()
        repeat(55) { c.tappa("tappa $it") }
        c.salvaDiario()
        val righe = c.diario.value!!.lines()
        assertEquals(CollegamentoYtm.MASSIMO_TAPPE, righe.size)
        assertTrue(righe.first().endsWith("tappa 15"))
        assertTrue(righe.last().endsWith("tappa 54"))
    }

    @Test fun nessunValoreDeiCookieNelDiarioONeiMotivi() = runBlocking {
        val c = collegamento()
        // Un errore che (per sbaglio) ripete i cookie: né il motivo né il diario li portano.
        ytm.errore = SorgenteException("risposta con $COOKIE")
        c.nuovoTentativo()
        val motivo = c.collega(COOKIE)!!
        c.tappa("non collegato: $motivo")
        ytm.errore = null; ytm.nome = { "Mario Rossi" }
        assertNull(c.collega(COOKIE))
        c.tappa("collegato, cookie $COOKIE")
        c.salvaDiario()
        val testi = listOf(motivo, c.diario.value!!, archivio.salvato.toString(), c.stato.value.toString())
        for (t in testi) for (valore in VALORI) assertFalse("valore di un cookie in: $t", valore in t)
        assertEquals("YouTube Music ha risposto in un modo che non conosco (risposta con …; …; …; …).", motivo)
    }

    @Test fun senzaCookieTogliCoppieEValori() {
        val riga = "SAPISID=abcdEFGH/123; HSID=zyxwvut; X=0"
        assertEquals("riga: …; …; …", senzaCookie("riga: $riga", riga))
        assertEquals("valori da soli: … e …; X vale 0", senzaCookie("valori da soli: abcdEFGH/123 e zyxwvut; X vale 0", riga))
        assertEquals("niente da togliere", senzaCookie("niente da togliere", null))
    }

    @Test fun tappaSoloHostEPercorso() {
        assertEquals("accounts.google.com/ServiceLogin", tappaAccesso("https://accounts.google.com/ServiceLogin?hl=it&continue=segreto"))
        assertEquals("music.youtube.com/ (chiave: sì)", tappaAccesso("https://music.youtube.com/?code=x", chiave = true))
        assertEquals("www.youtube.com/ (chiave: no)", tappaAccesso("https://www.youtube.com/", chiave = false))
        assertEquals("pagina sconosciuta", tappaAccesso(null))
        assertEquals("pagina sconosciuta", tappaAccesso("non un indirizzo"))
        assertEquals("esempio.it/" + "a".repeat(39), tappaAccesso("https://esempio.it/" + "a".repeat(80)))
    }

    // ---------------------------------------------------------------- Controllo a tempo (Accesso.kt:83-106)

    private val google = "https://accounts.google.com/ServiceLogin"
    private val youtube = "https://www.youtube.com/"
    private val music = "https://music.youtube.com/"

    @Test fun controlloConLaChiaveSiCollegaSubito() {
        val r = ControlloAccessoYtm()
        assertEquals(Mossa.ASPETTA, r.passo(google, false))
        assertEquals(Mossa.ASPETTA, r.passo(null, false))
        // Fuori da YouTube la chiave non conta (cookie rimasti di un accesso a metà).
        assertEquals(Mossa.ASPETTA, r.passo(google, true))
        assertEquals(Mossa.ASPETTA, r.passo("http://music.youtube.com/", true))
        assertEquals(Mossa.COLLEGA, r.passo(music, true))
        assertEquals(Mossa.COLLEGA, r.passo(youtube, true))
    }

    @Test fun controlloLaTabellaDelTelefono() {
        val r = ControlloAccessoYtm()
        // Tre controlli su YouTube senza chiave: ripasso dall'accesso di YouTube Music (una volta).
        assertEquals(listOf(Mossa.ASPETTA, Mossa.ASPETTA, Mossa.RIPASSA), List(3) { r.passo(youtube, false) })
        // Di nuovo su YouTube senza chiave: tre controlli di attesa, al quarto ci si ferma.
        assertEquals(listOf(Mossa.ASPETTA, Mossa.ASPETTA, Mossa.ASPETTA, Mossa.FERMO), List(4) { r.passo(music, false) })
        assertEquals("fermo su YouTube senza chiave", Mossa.FERMO.tappa)
        assertEquals("ripasso dall'accesso di YouTube Music", Mossa.RIPASSA.tappa)
        assertEquals("chiave trovata, verifico con YouTube Music", Mossa.COLLEGA.tappa)
    }

    @Test fun controlloFuoriDaYouTubeIlContoRiparte() {
        val r = ControlloAccessoYtm()
        r.passo(youtube, false); r.passo(youtube, false)
        assertEquals(Mossa.ASPETTA, r.passo(google, false))
        assertEquals(listOf(Mossa.ASPETTA, Mossa.ASPETTA, Mossa.RIPASSA), List(3) { r.passo(youtube, false) })
        // Dopo il ripasso la pagina torna su Google: il conto riparte, il ripasso non si ripete.
        assertEquals(Mossa.ASPETTA, r.passo(google, false))
        assertEquals(listOf(Mossa.ASPETTA, Mossa.ASPETTA, Mossa.ASPETTA, Mossa.FERMO), List(4) { r.passo(youtube, false) })
        // La chiave arrivata dopo il ripasso collega comunque.
        assertEquals(Mossa.COLLEGA, r.passo(youtube, true))
    }

    @Test fun controlloRiprovaRidaIlRipasso() {
        val r = ControlloAccessoYtm()
        repeat(3) { r.passo(youtube, false) }
        repeat(4) { r.passo(youtube, false) }
        r.ricomincia()
        assertEquals(listOf(Mossa.ASPETTA, Mossa.ASPETTA, Mossa.RIPASSA), List(3) { r.passo(youtube, false) })
    }

    private companion object {
        const val COOKIE = "SAPISID=abcDEF123/inventato; HSID=hsidInventato9; __Secure-3PSID=terzoInventato77; PREF=f6=40000000"
        const val VECCHI = "SAPISID=vecchioInventato1; HSID=vecchioHsid22"
        val VALORI = listOf("abcDEF123/inventato", "hsidInventato9", "terzoInventato77", "f6=40000000")
    }
}

/** L'archivio in memoria, con le chiavi del telefono e il conto delle scritture. */
private class ArchivioFinto : ArchivioAccount {
    var cookie: String? = null
    var salvato = AccountYtmSalvato()
    var scritture = 0
    var cancellato = false
    /** Disco che non scrive: ogni scrittura lancia. */
    var rotto = false
    override fun cookie() = cookie
    override fun leggi() = salvato
    override fun salvaCookie(cookie: String) { if (rotto) throw IOException("disco pieno"); this.cookie = cookie; scritture++ }
    override fun salva(account: AccountYtmSalvato) { if (rotto) throw IOException("disco pieno"); salvato = account; scritture++ }
    override fun cancella() { cookie = null; salvato = AccountYtmSalvato(); cancellato = true }
}

/**
 * YouTube Music finto: [nome] risponde al menu dell'account, [errore] fa fallire entrambe le letture; prima di
 * fallire chiama [alRifiuto] come YouTubeMusic alla risposta 401. Annota i cookie che il collegamento gli passa.
 */
private class YtmFinto : VerificaYtm {
    var nome: () -> String? = { "Mario Rossi" }
    var errore: Exception? = null
    var alRifiuto: () -> Unit = {}
    var playlistChieste = 0
    val cookieVisti = mutableListOf<String?>()
    /** I cookie che YouTubeMusic manderebbe, cioè quelli che AccountYtm.cookie dà in quel momento. */
    var cookieInUso: () -> String? = { null }

    override fun nomeAccount(): String? {
        cookieVisti += cookieInUso()
        errore?.let { alRifiuto(); throw it }
        return nome()
    }
    override fun playlistAccount() {
        playlistChieste++
        errore?.let { alRifiuto(); throw it }
    }
}
