package it.fonoteca.pc

import it.fonoteca.pc.AvvioConWindows.Companion.CHIAVE_APPROVATI
import it.fonoteca.pc.AvvioConWindows.Companion.CHIAVE_RUN
import it.fonoteca.pc.AvvioConWindows.Companion.NOME
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Un registro di Windows finto, in memoria. */
private class RegistroFinto : RegistroUtente {
    val testi = mutableMapOf<Pair<String, String>, String>()
    val binari = mutableMapOf<Pair<String, String>, ByteArray>()
    var rifiuta = false

    override fun leggiTesto(chiave: String, nome: String) = testi[chiave to nome]
    override fun scriviTesto(chiave: String, nome: String, valore: String) {
        if (rifiuta) error("accesso negato")
        testi[chiave to nome] = valore
    }
    override fun leggiBinario(chiave: String, nome: String) = binari[chiave to nome]
    override fun cancella(chiave: String, nome: String) {
        if (rifiuta) error("accesso negato")
        testi.remove(chiave to nome); binari.remove(chiave to nome)
    }
}

class AvvioConWindowsTest {
    private val exe = File("C:\\Users\\x\\AppData\\Local\\Programs\\Brotify\\Brotify.exe")

    @Test
    fun accendereScriveLaVoceConPercorsoTraVirgoletteEModo() {
        val r = RegistroFinto()
        val avvio = AvvioConWindows(r, exe)
        assertNull(avvio.modo())
        assertTrue(avvio.imposta(ModoAvvio.NASCOSTO))
        assertEquals("\"${exe.absolutePath}\" --all-avvio=nascosto", r.testi[CHIAVE_RUN to NOME])
        assertEquals(ModoAvvio.NASCOSTO, avvio.modo())
        assertTrue(avvio.imposta(ModoAvvio.FINESTRA))
        assertEquals(ModoAvvio.FINESTRA, avvio.modo())
    }

    @Test
    fun spegnereTogliLaVoce() {
        val r = RegistroFinto()
        val avvio = AvvioConWindows(r, exe)
        avvio.imposta(ModoAvvio.FINESTRA)
        assertTrue(avvio.imposta(null))
        assertNull(r.testi[CHIAVE_RUN to NOME])
        assertNull(avvio.modo())
    }

    @Test
    fun lospentoDiWindowsVinceERiaccendereLoToglie() {
        val r = RegistroFinto()
        val avvio = AvvioConWindows(r, exe)
        avvio.imposta(ModoAvvio.NASCOSTO)
        r.binari[CHIAVE_APPROVATI to NOME] = byteArrayOf(3, 0, 0, 0)
        assertNull("spento da Impostazioni di Windows > App > Avvio", avvio.modo())
        r.binari[CHIAVE_APPROVATI to NOME] = byteArrayOf(2, 0, 0, 0)
        assertEquals("riacceso da Windows", ModoAvvio.NASCOSTO, avvio.modo())
        r.binari[CHIAVE_APPROVATI to NOME] = byteArrayOf(3, 0, 0, 0)
        avvio.imposta(ModoAvvio.NASCOSTO)
        assertNull(r.binari[CHIAVE_APPROVATI to NOME])
        assertEquals(ModoAvvio.NASCOSTO, avvio.modo())
    }

    @Test
    fun senzaProgrammaInstallatoNonSiOffreENonSiScrive() {
        val r = RegistroFinto()
        val avvio = AvvioConWindows(r, null)
        assertFalse(avvio.disponibile)
        assertFalse(avvio.imposta(ModoAvvio.NASCOSTO))
        assertTrue(r.testi.isEmpty())
    }

    @Test
    fun registroCheRifiutaDiceFalse() {
        val r = RegistroFinto().apply { rifiuta = true }
        assertFalse(AvvioConWindows(r, exe).imposta(ModoAvvio.NASCOSTO))
    }

    @Test
    fun riallineaSegueIlProgrammaSpostatoTenendoIlModo() {
        val r = RegistroFinto()
        r.testi[CHIAVE_RUN to NOME] = "\"D:\\Vecchia\\Brotify.exe\" --all-avvio=finestra"
        AvvioConWindows(r, exe).riallinea()
        assertEquals("\"${exe.absolutePath}\" --all-avvio=finestra", r.testi[CHIAVE_RUN to NOME])
        // Senza voce non accende nulla.
        val vuoto = RegistroFinto()
        AvvioConWindows(vuoto, exe).riallinea()
        assertTrue(vuoto.testi.isEmpty())
    }

    @Test
    fun voceScrittaAManoSenzaModoValeNascosto() {
        val r = RegistroFinto()
        r.testi[CHIAVE_RUN to NOME] = "\"${exe.absolutePath}\""
        assertEquals(ModoAvvio.NASCOSTO, AvvioConWindows(r, exe).modo())
    }

    @Test
    fun eseguibileSoloNelProgrammaInstallato() {
        val p = "C:\\Programmi\\Brotify\\Brotify.exe"
        assertEquals(File(p), AvvioConWindows.eseguibileInstallato(true, p))
        assertNull(AvvioConWindows.eseguibileInstallato(false, p))
        assertNull(AvvioConWindows.eseguibileInstallato(true, "C:\\jdk\\bin\\java.exe"))
        assertNull(AvvioConWindows.eseguibileInstallato(true, "C:\\jdk\\bin\\javaw.exe"))
        assertNull(AvvioConWindows.eseguibileInstallato(true, null))
    }

    @Test
    fun argomentoDellAvvioRiconosciuto() {
        val nascosto = ArgomentiExe.leggi(arrayOf("--all-avvio=nascosto"))
        assertTrue(nascosto.nascostoAllAvvio)
        assertTrue(nascosto.sconosciuti.isEmpty())
        assertFalse(ArgomentiExe.leggi(arrayOf("--all-avvio=finestra")).nascostoAllAvvio)
        assertFalse(ArgomentiExe.leggi(arrayOf()).nascostoAllAvvio)
        assertTrue(ArgomentiExe.leggi(arrayOf("--all-avvio=nascosto")).rifiutati.isEmpty())
    }
}
