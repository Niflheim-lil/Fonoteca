package it.fonoteca.pc

import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.account.StatoAccount
import it.fonoteca.account.VerificaYtm
import it.fonoteca.home.OsservatoreRete
import it.fonoteca.pc.scatti.ReteBloccata
import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.sorgenti.SorgenteException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

/**
 * L'account del PC (X2) con la cassaforte vera e YouTube Music finto: collegamento, rifiuto, uscita, avvio successivo,
 * e un registro senza cookie né intestazioni. Cookie inventati, cartelle temporanee.
 */
class AccountPcTest {
    @get:Rule val cartelle = TemporaryFolder()

    companion object {
        /** ServiziPc crea la Home e la sua YouTubeMusic: la rete si blocca prima, qualunque sia l'ordine delle prove. */
        @BeforeClass @JvmStatic fun bloccaRete() = ReteBloccata.installa()

        const val COOKIE = "SAPISID=abcDEF123/inventato; HSID=hsidInventato9; __Secure-3PSID=terzoInventato77"
        val SEGRETI = listOf("abcDEF123/inventato", "hsidInventato9", "terzoInventato77")
    }

    private fun account(cartella: File, verifica: VerificaFinta) =
        AccountPc(CollegamentoYtm(ArchivioAccountPc(cartella), verifica)).also { verifica.cookieInUso = it::cookie }

    @Test fun collegaEsciERiavvio() = runBlocking {
        val cartella = cartelle.newFolder("dati")
        val verifica = VerificaFinta { "Mario Rossi" }
        val a = account(cartella, verifica)
        assertEquals(StatoAccount(), a.stato.value)
        assertNull(a.cookie())

        a.collegamento.nuovoTentativo()
        a.collegamento.tappa("apro l'accesso di Google")
        assertNull(a.collega(COOKIE))
        a.collegamento.tappa("collegato")
        a.collegamento.salvaDiario()
        assertEquals(StatoAccount(true, "Mario Rossi", false), a.stato.value)
        assertEquals("la verifica usa i cookie nuovi", COOKIE, verifica.vistiDurante)
        assertTrue(File(cartella, ArchivioAccountPc.FILE_COOKIE).isFile)

        // Un altro avvio del programma: stesso account, stesso diario.
        val dopo = account(cartella, verifica)
        assertEquals(StatoAccount(true, "Mario Rossi", false), dopo.stato.value)
        assertEquals(COOKIE, dopo.cookie())
        assertTrue(dopo.diario.value!!.endsWith("collegato"))

        // Esci cancella i file: al prossimo avvio nessun account.
        dopo.esci()
        assertEquals(StatoAccount(), dopo.stato.value)
        assertNull(dopo.cookie())
        assertFalse(File(cartella, ArchivioAccountPc.FILE_COOKIE).exists())
        assertFalse(File(cartella, ArchivioAccountPc.FILE_ACCOUNT).exists())
        assertEquals(StatoAccount(), account(cartella, verifica).stato.value)
    }

    @Test fun ilRifiutoDiYouTubeRestaDaRicollegare() = runBlocking {
        val cartella = cartelle.newFolder("dati")
        val a = account(cartella, VerificaFinta { "Mario Rossi" })
        assertNull(a.collega(COOKIE))
        // Come Main.kt: un 401 di YouTube Music ai cookie dell'account chiama AccountYtm.alRifiuto.
        val prima = AccountYtm.alRifiuto
        try {
            AccountYtm.alRifiuto = a::alRifiuto
            AccountYtm.alRifiuto?.invoke()
        } finally {
            AccountYtm.alRifiuto = prima
        }
        assertEquals(StatoAccount(true, "Mario Rossi", true), a.stato.value)
        assertEquals(StatoAccount(true, "Mario Rossi", true), account(cartella, VerificaFinta { null }).stato.value)
        // Ricollegando sparisce.
        assertNull(a.collega(COOKIE))
        assertEquals(StatoAccount(true, "Mario Rossi", false), account(cartella, VerificaFinta { null }).stato.value)
    }

    @Test fun nessunCookieNelRegistro() = runBlocking {
        val cartella = cartelle.newFolder("dati")
        val registro = ByteArrayOutputStream()
        val err = System.err
        System.setErr(PrintStream(registro, true, Charsets.UTF_8))
        try {
            // Un errore che ripete la riga dei cookie, un 401, un rifiuto, un file rovinato, un collegamento, un'uscita.
            val a = account(cartella, VerificaFinta { throw SorgenteException("risposta strana a $COOKIE") })
            a.collega(COOKIE)
            assertNull(account(cartella, VerificaFinta { "Mario Rossi" }).collega(COOKIE))
            File(cartella, ArchivioAccountPc.FILE_COOKIE).writeText(COOKIE)
            val b = account(cartella, VerificaFinta { throw SorgenteException("YouTube Music ha risposto 401") })
            b.collega(COOKIE)
            b.alRifiuto()
            b.esci()
        } finally {
            System.setErr(err)
        }
        val testo = registro.toString(Charsets.UTF_8)
        assertTrue("il registro dice qualcosa: $testo", testo.contains("W/Account"))
        for (parola in SEGRETI + listOf("SAPISID", "__Secure", "Cookie:")) assertFalse("$parola nel registro:\n$testo", testo.contains(parola))
    }

    /** I servizi del PC leggono l'account dalla cartella dei dati, una volta sola. */
    @Test fun serviziDelPcConLAccountDellaCartella() = runBlocking {
        val cartella = cartelle.newFolder("dati")
        assertNull(account(cartella, VerificaFinta { "Mario Rossi" }).collega(COOKIE))
        ServiziPc(cartella, rete = OsservatoreRete { AutoCloseable {} }).use { s ->
            assertSame(s.account, s.account)
            assertEquals(StatoAccount(true, "Mario Rossi", false), s.account.stato.value)
            assertEquals(COOKIE, s.account.cookie())
            s.account.esci()
            assertFalse(File(cartella, ArchivioAccountPc.FILE_COOKIE).exists())
        }
    }

    /** YouTube Music finto: [nome] risponde al menu dell'account; annota i cookie che AccountYtm darebbe durante la verifica. */
    private class VerificaFinta(private val nome: () -> String?) : VerificaYtm {
        var vistiDurante: String? = null
        /** Quello che Main.kt mette in AccountYtm.cookie, cioè ciò che YouTubeMusic manderebbe. */
        var cookieInUso: () -> String? = { null }
        override fun nomeAccount(): String? {
            vistiDurante = cookieInUso()
            return nome()
        }
        override fun playlistAccount() { nome() }
    }
}
