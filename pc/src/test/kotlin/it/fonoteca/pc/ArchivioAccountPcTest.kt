package it.fonoteca.pc

import it.fonoteca.account.AccountYtmSalvato
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * L'account di YouTube Music del PC su disco (X2): DPAPI vero di Windows, file rovinati o troncati che valgono come
 * "nessun account" senza eccezioni, scrittura interrotta che lascia il file di prima. Cookie inventati.
 */
class ArchivioAccountPcTest {
    @get:Rule val cartelle = TemporaryFolder()

    private fun fileCookie() = File(cartelle.root, ArchivioAccountPc.FILE_COOKIE)
    private fun fileAccount() = File(cartelle.root, ArchivioAccountPc.FILE_ACCOUNT)

    @Test fun senzaFileNessunAccount() {
        val a = ArchivioAccountPc(cartelle.root)
        assertNull(a.cookie())
        assertEquals(AccountYtmSalvato(), a.leggi())
        a.cancella()
        assertEquals(emptyList<String>(), cartelle.root.list()!!.toList())
    }

    @Test fun andataERitornoConDpapiENienteInChiaro() {
        val a = ArchivioAccountPc(cartelle.root)
        a.salvaCookie(COOKIE)
        a.salva(AccountYtmSalvato("Mario Rossi", daRicollegare = true, diario = "10:00 ricomincio\n10:00:02 accounts.google.com/"))
        // Un altro avvio rilegge lo stesso account.
        val b = ArchivioAccountPc(cartelle.root)
        assertEquals(COOKIE, b.cookie())
        assertEquals(AccountYtmSalvato("Mario Rossi", true, "10:00 ricomincio\n10:00:02 accounts.google.com/"), b.leggi())
        // Su disco solo i due file, senza temporanei, e nessun testo leggibile: né cookie, né nomi, né il nome dell'account.
        assertEquals(listOf(ArchivioAccountPc.FILE_ACCOUNT, ArchivioAccountPc.FILE_COOKIE), cartelle.root.list()!!.sorted())
        for (f in listOf(fileCookie(), fileAccount())) {
            val grezzo = f.readBytes().toString(Charsets.ISO_8859_1)
            for (parola in listOf("SAPISID", "__Secure", "inventato", "Mario", "ricollegare", "accounts.google")) {
                assertFalse("$parola in chiaro in ${f.name}", grezzo.contains(parola))
            }
            assertFalse(f.readBytes().toString(Charsets.UTF_16LE).contains("SAPISID"))
        }
        // La cassaforte è DPAPI con l'entropia di Brotify: senza entropia il file non si apre.
        assertArrayEquals(COOKIE.toByteArray(), CassaforteDpapi.apri(fileCookie().readBytes()))
        try {
            com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(fileCookie().readBytes())
            fail("aperto senza l'entropia di Brotify")
        } catch (_: Exception) {}
    }

    @Test fun fileTroncatoNessunAccountSenzaEccezioni() {
        val a = ArchivioAccountPc(cartelle.root)
        a.salvaCookie(COOKIE)
        a.salva(AccountYtmSalvato("Mario Rossi"))
        fileCookie().writeBytes(fileCookie().readBytes().copyOf(40))
        fileAccount().writeBytes(fileAccount().readBytes().copyOf(fileAccount().length().toInt() - 1))
        assertNull(a.cookie())
        assertEquals(AccountYtmSalvato(), a.leggi())
        // I file restano lì finché non si ricollega o si esce.
        assertTrue(fileCookie().exists() && fileAccount().exists())
        // Ricollegando tornano buoni.
        a.salvaCookie(COOKIE)
        assertEquals(COOKIE, a.cookie())
    }

    @Test fun fileRovinatoVuotoOInChiaroNessunAccount() {
        val a = ArchivioAccountPc(cartelle.root)
        a.salvaCookie(COOKIE)
        val buono = fileCookie().readBytes()
        // Un byte cambiato a metà: il controllo di DPAPI non passa.
        fileCookie().writeBytes(buono.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })
        assertNull(a.cookie())
        fileCookie().writeBytes(ByteArray(0))
        assertNull(a.cookie())
        fileCookie().writeText(COOKIE)
        assertNull("un file in chiaro non vale", a.cookie())
        fileAccount().writeText("{\"nome\":\"Mario Rossi\",\"ricollegare\":true}")
        assertEquals(AccountYtmSalvato(), a.leggi())
        // Un file cifrato bene ma che non è JSON: nessun nome, nessuna eccezione.
        fileAccount().writeBytes(CassaforteDpapi.chiudi("non è json".toByteArray()))
        assertEquals(AccountYtmSalvato(), a.leggi())
        // Campi di tipo sbagliato: si ignorano.
        fileAccount().writeBytes(CassaforteDpapi.chiudi("{\"nome\":3,\"ricollegare\":\"forse\",\"diario\":null}".toByteArray()))
        assertEquals(AccountYtmSalvato(), a.leggi())
        // Una cartella al posto del file.
        fileCookie().delete(); fileCookie().mkdir()
        assertNull(a.cookie())
    }

    @Test fun scritturaInterrottaLasciaIlFileDiPrima() {
        val rotta = CassaforteRotta()
        val a = ArchivioAccountPc(cartelle.root, rotta)
        a.salvaCookie(COOKIE)
        a.salva(AccountYtmSalvato("Mario Rossi"))
        val primaCookie = fileCookie().readBytes()
        val primaAccount = fileAccount().readBytes()
        rotta.rotta = true
        assertLancia { a.salvaCookie("SAPISID=altroInventato") }
        assertLancia { a.salva(AccountYtmSalvato("Altro")) }
        assertArrayEquals(primaCookie, fileCookie().readBytes())
        assertArrayEquals(primaAccount, fileAccount().readBytes())
        assertEquals("nessun temporaneo resta accanto", listOf(ArchivioAccountPc.FILE_ACCOUNT, ArchivioAccountPc.FILE_COOKIE), cartelle.root.list()!!.sorted())
        rotta.rotta = false
        assertEquals(COOKIE, a.cookie())
        assertEquals("Mario Rossi", a.leggi().nome)
    }

    @Test fun cancellaTogliEntrambiIFile() {
        val a = ArchivioAccountPc(cartelle.root)
        a.salvaCookie(COOKIE)
        a.salva(AccountYtmSalvato("Mario Rossi"))
        a.cancella()
        assertFalse(fileCookie().exists())
        assertFalse(fileAccount().exists())
        assertNull(a.cookie())
        assertEquals(AccountYtmSalvato(), a.leggi())
    }

    @Test fun cartellaCheNonCeSiCrea() {
        val dentro = File(cartelle.root, "nuova")
        ArchivioAccountPc(dentro).salvaCookie(COOKIE)
        assertEquals(COOKIE, ArchivioAccountPc(dentro).cookie())
    }

    private fun assertLancia(azione: () -> Unit) {
        try { azione(); fail("doveva lanciare") } catch (_: IOException) {}
    }

    /** DPAPI vera, che a comando si ferma a metà della scrittura (come un disco pieno). */
    private class CassaforteRotta : Cassaforte {
        var rotta = false
        override fun chiudi(dati: ByteArray): ByteArray = if (rotta) throw IOException("disco pieno") else CassaforteDpapi.chiudi(dati)
        override fun apri(dati: ByteArray): ByteArray = CassaforteDpapi.apri(dati)
    }

    private companion object {
        const val COOKIE = "SAPISID=abcDEF123/inventato; HSID=hsidInventato9; __Secure-3PSID=terzoInventato77"
    }
}
