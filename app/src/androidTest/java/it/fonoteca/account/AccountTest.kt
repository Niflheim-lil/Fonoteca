package it.fonoteca.account

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.fonoteca.FonotecaApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** Compito 18 senza un account vero: cifratura dei cookie con il Keystore, rifiuto di cookie non validi, uscita. */
@RunWith(AndroidJUnit4::class)
class AccountTest {
    private val app = ApplicationProvider.getApplicationContext<FonotecaApp>()

    @Test fun cookieCifratiConIlKeystore() {
        val cookie = "SID=segreto; SAPISID=abc123/XYZ; __Secure-3PAPISID=abc123/XYZ"
        val cifrati = Account.cifra(cookie)
        assertFalse("i cookie non devono restare leggibili", String(cifrati, Charsets.ISO_8859_1).contains("SAPISID"))
        assertEquals(cookie, Account.decifra(cifrati))
        // Ogni cifratura usa un vettore nuovo: due copie dello stesso testo non sono uguali.
        assertNotEquals(cifrati.toList(), Account.cifra(cookie).toList())
    }

    @Test fun cookieSenzaSapisidRifiutati() = runBlocking {
        assertNotNull("senza SAPISID non si collega", Account.collega(app, "SID=x; HSID=y"))
        assertFalse(Account.stato.value.collegato)
    }

    @Test fun esciDimenticaTutto() {
        Account.esci(app)
        assertFalse(Account.stato.value.collegato)
        assertFalse(java.io.File(app.filesDir, "account_ytm.bin").exists())
    }
}
