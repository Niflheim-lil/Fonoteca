package it.fonoteca.allineamento

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

/** L'archivio delle chiavi del telefono, con una cassaforte finta al posto del Keystore. */
class ArchivioAbbinamentiTelefonoTest {
    @get:Rule val cartelle = TemporaryFolder()

    private val chiave = ByteArray(32) { (it * 3 + 7).toByte() }

    /** Conta le aperture: senza file il Keystore non si tocca. */
    private class Contata : CassaforteTelefono {
        var aperture = 0
        override fun chiudi(dati: ByteArray) = CassaforteRovescia.chiudi(dati)
        override fun apri(dati: ByteArray): ByteArray {
            aperture++
            return CassaforteRovescia.apri(dati)
        }
    }

    @Test fun senzaAbbinamentiNienteFileNienteKeystore() {
        val cartella = cartelle.newFolder()
        val c = Contata()
        val archivio = ArchivioAbbinamentiTelefono(cartella, c)
        assertFalse(archivio.haAbbinamenti())
        assertNull(archivio.trova("abc"))
        assertEquals(0, c.aperture)
        assertTrue(cartella.listFiles().isNullOrEmpty())
    }

    @Test fun salvaERilegge() {
        val cartella = cartelle.newFolder()
        ArchivioAbbinamentiTelefono(cartella, CassaforteRovescia).salva(Abbinamento("pc1", "PC di casa", chiave))
        val riletto = ArchivioAbbinamentiTelefono(cartella, CassaforteRovescia)
        assertTrue(riletto.haAbbinamenti())
        assertArrayEquals(chiave, riletto.trova("pc1")!!.chiave())
        assertEquals("PC di casa", riletto.trova("pc1")!!.nomeAltro)
    }

    @Test fun suDiscoNienteInChiaro() {
        val cartella = cartelle.newFolder()
        ArchivioAbbinamentiTelefono(cartella, Contata()).salva(Abbinamento("pc1", "PC di casa", chiave))
        val suDisco = File(cartella, ArchivioAbbinamentiTelefono.FILE).readBytes()
        val testo = String(suDisco, Charsets.ISO_8859_1)
        // La cassaforte finta rovescia i byte: il JSON non si legge per diritto e la chiave in Base64 nemmeno.
        assertFalse(testo.contains(Base64.getEncoder().encodeToString(chiave)))
        assertFalse(testo.contains("PC di casa"))
        assertFalse(File(cartella, "${ArchivioAbbinamentiTelefono.FILE}.nuovo").exists())
    }

    @Test fun unFileCheNonSiApreValeNessunAbbinamento() {
        val cartella = cartelle.newFolder()
        File(cartella, ArchivioAbbinamentiTelefono.FILE).writeBytes(byteArrayOf(1, 2, 3))
        val archivio = ArchivioAbbinamentiTelefono(cartella, CassaforteRovescia)
        assertFalse(archivio.haAbbinamenti())
        assertNull(archivio.trova("pc1"))
    }

    @Test fun dimenticaTuttiTogliIlFile() {
        val cartella = cartelle.newFolder()
        val archivio = ArchivioAbbinamentiTelefono(cartella, CassaforteRovescia)
        archivio.salva(Abbinamento("pc1", "PC di casa", chiave))
        archivio.dimenticaTutti()
        assertFalse(archivio.haAbbinamenti())
        assertFalse(File(cartella, ArchivioAbbinamentiTelefono.FILE).exists())
        assertFalse(ArchivioAbbinamentiTelefono(cartella, CassaforteRovescia).haAbbinamenti())
    }

    @Test fun elencoSenzaFileNonApreIlKeystore() {
        val c = Contata()
        assertEquals(emptyList<Abbinamento>(), ArchivioAbbinamentiTelefono(cartelle.newFolder(), c).elenco())
        assertEquals(0, c.aperture)
    }

    /** Z8: "Cambia nome" tiene la chiave; "Togli abbinamento" con l'ultimo PC toglie anche il file. */
    @Test fun rinominaETogli() {
        val cartella = cartelle.newFolder()
        val archivio = ArchivioAbbinamentiTelefono(cartella, CassaforteRovescia)
        archivio.salva(Abbinamento("pc1", "PC di casa", chiave))
        archivio.salva(Abbinamento("pc2", "Portatile", chiave))
        archivio.rinomina("pc1", "Studio")
        val riletto = ArchivioAbbinamentiTelefono(cartella, CassaforteRovescia)
        assertEquals(listOf("Studio", "Portatile"), riletto.elenco().map { it.nomeAltro })
        assertArrayEquals(chiave, riletto.trova("pc1")!!.chiave())
        riletto.togli("pc1")
        assertEquals(listOf("pc2"), ArchivioAbbinamentiTelefono(cartella, CassaforteRovescia).elenco().map { it.idAltro })
        riletto.togli("pc2")
        assertFalse(riletto.haAbbinamenti())
        assertFalse(File(cartella, ArchivioAbbinamentiTelefono.FILE).exists())
    }
}
