package it.fonoteca.pc.accesso

import it.fonoteca.account.ControlloAccessoYtm
import it.fonoteca.sorgenti.AccountYtm
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

private const val GOOGLE = "https://accounts.google.com/v3/signin/identifier?continue=https%3A%2F%2Fwww.youtube.com&flowName=GlifWebSignIn"
private const val YOUTUBE = "https://www.youtube.com/?themeRefresh=1"
private const val MUSIC = "https://music.youtube.com/"
private const val SEGRETO = "VALORE-SEGRETO-43"

/**
 * Il controllo a tempo della finestra comandata (la finestra di Brotify, strada B) con un finto browser DevTools: la
 * chiave che arriva, YouTube senza chiave e il ripasso, il fermo, la pagina di rifiuto di Google (ACC), la finestra
 * chiusa, il tetto, le prove degli agenti che si fermano a Google. Le prove erano della strada A fino all'ACC.
 */
class AttendiChiaveTest {
    private val diario = CopyOnWriteArrayList<String>()
    private val chiave = listOf(CookieFinto("SAPISID", "$SEGRETO-sapisid"), CookieFinto("HSID", "$SEGRETO-hsid", httpOnly = true))
    private val senzaChiave = listOf(CookieFinto("YSC", "$SEGRETO-ysc"), CookieFinto("VISITOR_INFO1_LIVE", "$SEGRETO-v"))

    private fun attendi(
        finto: FintoDevTools,
        vivo: () -> Boolean = { true },
        tettoMs: Long = 20_000,
        finoA: ((String) -> Boolean)? = null,
    ): EsitoAccesso = runBlocking {
        ClientDevTools.collega(finto.porta, "/devtools/browser/finto-1").use { d ->
            // Il finto browser chiude il collegamento solo con Browser.close: senza, il server finto non si spegne.
            attendiChiave(d, vivo, { diario += it }, "nella finestra di Brotify", intervalloMs = 20, tettoMs = tettoMs, finoA = finoA)
                .also { d.chiudiBrowser() }
        }
    }

    @Test
    fun `la chiave arriva su music youtube com`() {
        FintoDevTools(listOf(Passo(GOOGLE), Passo(GOOGLE), Passo(MUSIC, chiave))).use { finto ->
            val esito = attendi(finto)
            assertTrue("$esito", esito is EsitoAccesso.ChiaveArrivata)
            assertEquals("SAPISID=$SEGRETO-sapisid; HSID=$SEGRETO-hsid", (esito as EsitoAccesso.ChiaveArrivata).cookie)
            assertEquals(listOf("accounts.google.com/v3/signin/identifier", "music.youtube.com/ (chiave: sì)", ControlloAccessoYtm.Mossa.COLLEGA.tappa), diario)
            diario.forEach { assertFalse(it, SEGRETO in it) }
        }
    }

    @Test
    fun `la pagina di rifiuto di Google ferma il controllo`() {
        FintoDevTools(listOf(Passo(GOOGLE), Passo("https://accounts.google.com/v3/signin/rejected?continue=x"))).use { finto ->
            assertEquals(EsitoAccesso.Rifiutato(pagina = true), attendi(finto))
            assertEquals(listOf("accounts.google.com/v3/signin/identifier", "accounts.google.com/v3/signin/rejected",
                "Google ha rifiutato l'accesso nella finestra di Brotify"), diario)
            assertFalse("nessun cookie letto", "Storage.getCookies" in finto.metodi)
        }
    }

    @Test
    fun `su YouTube senza chiave ripassa una volta dall'accesso di YouTube Music, poi la chiave arriva`() {
        val passi = listOf(Passo(GOOGLE), Passo(YOUTUBE, senzaChiave), Passo(YOUTUBE, senzaChiave), Passo(YOUTUBE, senzaChiave), Passo(MUSIC, chiave))
        FintoDevTools(passi).use { finto ->
            assertTrue(attendi(finto) is EsitoAccesso.ChiaveArrivata)
            assertEquals(listOf(AccountYtm.INDIRIZZO_ACCESSO), finto.navigazioni)
            assertTrue("ripasso dall'accesso di YouTube Music" in diario)
            assertEquals("una sola riga per controllo, senza doppioni", 1, diario.count { it == "www.youtube.com/ (chiave: no)" })
        }
    }

    @Test
    fun `fermo su YouTube senza chiave anche dopo il ripasso`() {
        FintoDevTools(listOf(Passo(YOUTUBE, senzaChiave))).use { finto ->
            assertEquals(EsitoAccesso.FermoSuYouTube, attendi(finto))
            assertEquals(1, finto.navigazioni.size)
            // tre controlli, il ripasso, poi quattro controlli
            assertEquals(7, finto.metodi.count { it == "Target.getTargets" })
            assertEquals("fermo su YouTube senza chiave", diario.last())
        }
    }

    @Test
    fun `finestra chiusa - nessuna scheda, o il processo esce`() {
        FintoDevTools(listOf(Passo(GOOGLE), Passo(null))).use { finto -> assertEquals(EsitoAccesso.FinestraChiusa, attendi(finto)) }
        val viva = AtomicBoolean(true)
        FintoDevTools(listOf(Passo(GOOGLE))).use { finto ->
            Thread { Thread.sleep(150); viva.set(false) }.start()
            assertEquals(EsitoAccesso.FinestraChiusa, attendi(finto, vivo = viva::get))
        }
    }

    @Test
    fun `tetto di tempo`() {
        FintoDevTools(listOf(Passo(GOOGLE))).use { finto ->
            assertEquals(EsitoAccesso.TempoScaduto, attendi(finto, tettoMs = 300))
            assertEquals("tempo scaduto senza chiave: chiudo", diario.last())
        }
    }

    @Test
    fun `fino alla pagina di Google per le prove senza accesso`() {
        FintoDevTools(listOf(Passo("about:blank"), Passo(GOOGLE))).use { finto ->
            assertEquals(EsitoAccesso.PaginaRaggiunta("accounts.google.com/v3/signin/identifier"), attendi(finto, finoA = ::paginaGoogle))
            assertFalse("nessun cookie letto", "Storage.getCookies" in finto.metodi)
        }
    }
}
