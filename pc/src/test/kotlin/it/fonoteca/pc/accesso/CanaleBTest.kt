package it.fonoteca.pc.accesso

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Il canale della finestra B (strada WebView2) verso Brotify, e il resoconto della prova di ProvaAccesso. */
class CanaleBTest {
    @Test
    fun `ogni esito passa dal canale e torna uguale`() {
        val esiti = listOf(
            EsitoAccesso.FinestraChiusa, EsitoAccesso.TempoScaduto, EsitoAccesso.FermoSuYouTube, EsitoAccesso.NessunBrowser,
            EsitoAccesso.NonParte("WebView2 non disponibile"), EsitoAccesso.PaginaRaggiunta("accounts.google.com/v3/signin/identifier"),
            EsitoAccesso.Rifiutato(pagina = true), EsitoAccesso.Rifiutato(pagina = false),
        )
        for (e in esiti) assertEquals(e, CanaleB.leggi(CanaleB.esito(e).asSequence()) {})
        val chiave = CanaleB.leggi(CanaleB.esito(EsitoAccesso.ChiaveArrivata("SAPISID=a; HSID=b")).asSequence()) {}
        assertTrue(chiave is EsitoAccesso.ChiaveArrivata)
        assertEquals("SAPISID=a; HSID=b", (chiave as EsitoAccesso.ChiaveArrivata).cookie)
    }

    @Test
    fun `tappe al diario, righe sconosciute ignorate, fine senza esito`() {
        val diario = mutableListOf<String>()
        val righe = sequenceOf("WebView2: avviso qualunque SAPISID=x", CanaleB.tappa("accounts.google.com/v3\nsignin"), "TAPPA music.youtube.com/")
        assertEquals(EsitoAccesso.NonParte("la finestra di accesso si è chiusa senza dire com'è andata"), CanaleB.leggi(righe) { diario += it })
        assertEquals(listOf("accounts.google.com/v3 signin", "music.youtube.com/"), diario)
        assertEquals(EsitoAccesso.NonParte("chiave annunciata ma non arrivata"), CanaleB.leggi(sequenceOf("ESITO chiave")) {})
    }

    @Test
    fun `il resoconto - sì o no, nomi, tempo, account, tappe`() {
        assertEquals(listOf(
            "Strada A (Edge)",
            "  chiave arrivata: sì (chiave arrivata)",
            "  tempo: 48 s",
            "  cookie ricevuti (solo i nomi): SAPISID, HSID",
            "  account: Claudio",
            "  tappe: accounts.google.com/v3/signin/identifier | music.youtube.com/ (chiave: sì)",
        ), resocontoProva("A", "Edge", EsitoAccesso.ChiaveArrivata("SAPISID=s1; HSID=s2"), 48, listOf("accounts.google.com/v3/signin/identifier", "music.youtube.com/ (chiave: sì)"), "Claudio"))
        assertEquals(listOf(
            "Strada B (WebView2)",
            "  chiave arrivata: no (finestra chiusa prima della chiave)",
            "  tempo: 12 s",
            "  tappe: nessuna",
        ), resocontoProva("B", "WebView2", EsitoAccesso.FinestraChiusa, 12, emptyList(), null))
    }

    @Test
    fun `la pagina di Google delle prove degli agenti`() {
        assertTrue(paginaGoogle("https://accounts.google.com/v3/signin/identifier?x=1"))
        assertTrue(!paginaGoogle("https://www.youtube.com/") && !paginaGoogle("about:blank"))
    }
}
