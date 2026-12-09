package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.Abbinamento
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Base64

/** Le chiavi di abbinamento del PC su disco, chiuse con DPAPI vero di Windows; chiavi inventate. */
class ArchivioAbbinamentiPcTest {
    @get:Rule val cartelle = TemporaryFolder()

    private fun file() = File(cartelle.root, ArchivioAbbinamentiPc.FILE)

    @Test fun senzaFileNessunAbbinamentoENessunFileCreato() {
        val a = ArchivioAbbinamentiPc(cartelle.root)
        assertTrue(a.abbinati.value.isEmpty())
        assertNull(a.trova(ID_TELEFONO))
        assertNull(a.ultima(ID_TELEFONO))
        a.salvaUltima(ID_TELEFONO, InetSocketAddress(InetAddress.getByName("10.0.0.1"), 47123))
        assertTrue(cartelle.root.list()!!.isEmpty())
    }

    @Test fun andataERitornoConDpapiENienteInChiaro() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val a = ArchivioAbbinamentiPc(cartelle.root)
        a.salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        val io = a.identita()
        a.salvaUltima(ID_TELEFONO, InetSocketAddress(InetAddress.getByName("10.132.20.157"), 47123))
        assertEquals(listOf(ID_TELEFONO), a.abbinati.value.map { it.idAltro })
        // Su disco né la chiave (in byte o in Base64), né gli id, né l'indirizzo.
        val suDisco = file().readBytes()
        val testo = String(suDisco, Charsets.ISO_8859_1)
        for (cosa in listOf(Base64.getEncoder().encodeToString(CHIAVE_PROVA), ID_TELEFONO, io.id, "10.132.20.157", "Redmi")) assertFalse(cosa, testo.contains(cosa))
        assertFalse(testo.contains(String(CHIAVE_PROVA, Charsets.ISO_8859_1)))
        // Un altro avvio rilegge tutto.
        val b = ArchivioAbbinamentiPc(cartelle.root)
        assertArrayEquals(CHIAVE_PROVA, b.trova(ID_TELEFONO)!!.chiave())
        assertEquals("Redmi 12", b.trova(ID_TELEFONO)!!.nomeAltro)
        assertEquals(io.id, b.identita().id)
        assertEquals(io.nome, b.identita().nome)
        assertEquals(InetSocketAddress(InetAddress.getByName("10.132.20.157"), 47123), b.ultima(ID_TELEFONO))
        // Il testo dell'abbinamento non mostra mai la chiave (può finire nel registro).
        assertFalse(b.trova(ID_TELEFONO).toString().contains(Base64.getEncoder().encodeToString(CHIAVE_PROVA)))
    }

    @Test fun fileRovinatoValeComeNessunAbbinamento() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        ArchivioAbbinamentiPc(cartelle.root).salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        val buono = file().readBytes()
        // Un byte cambiato: DPAPI se ne accorge.
        file().writeBytes(buono.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() })
        assertTrue(ArchivioAbbinamentiPc(cartelle.root).abbinati.value.isEmpty())
        // Troncato.
        file().writeBytes(buono.copyOf(buono.size / 3))
        assertNull(ArchivioAbbinamentiPc(cartelle.root).trova(ID_TELEFONO))
        // Aperto ma non è il JSON giusto, oppure con una chiave della lunghezza sbagliata.
        file().writeBytes(CassaforteAllineamento.chiudi("non json".toByteArray()))
        assertTrue(ArchivioAbbinamentiPc(cartelle.root).abbinati.value.isEmpty())
        file().writeBytes(CassaforteAllineamento.chiudi("""{"id":"ab","nome":"PC","abbinati":[{"id":"cd","nome":"x","chiave":"AAAA"}]}""".toByteArray()))
        assertNull(ArchivioAbbinamentiPc(cartelle.root).trova("cd"))
    }

    @Test fun ultimoIndirizzoSoloSeCambiaESoloIpv4() {
        val a = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta)
        a.salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        val indirizzo = InetSocketAddress(InetAddress.getByName("10.0.0.1"), 47123)
        a.salvaUltima(ID_TELEFONO, indirizzo)
        val scritto = file().lastModified()
        val contenuto = file().readBytes()
        Thread.sleep(20)
        a.salvaUltima(ID_TELEFONO, indirizzo)
        assertArrayEquals(contenuto, file().readBytes())
        assertEquals(scritto, file().lastModified())
        a.salvaUltima(ID_TELEFONO, InetSocketAddress(InetAddress.getByName("::1"), 47123))
        assertEquals(indirizzo, a.ultima(ID_TELEFONO))
        // Un nuovo abbinamento con lo stesso telefono tiene l'ultimo indirizzo.
        a.salva(Abbinamento(ID_TELEFONO, "Redmi 12 di Claudio", ByteArray(32) { 1 }))
        assertEquals(indirizzo, ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta).ultima(ID_TELEFONO))
    }

    @Test fun toltoERimandataRestanoDopoUnRiavvio() {
        val a = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta)
        a.salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        a.salva(Abbinamento("pixel-8", "Pixel 8", CHIAVE_PROVA))
        a.rimanda("pixel-8", true)
        a.segnaTolto(ID_TELEFONO)
        assertEquals(listOf("pixel-8"), a.abbinati.value.map { it.idAltro })
        assertEquals(listOf(ID_TELEFONO), a.daAvvisare.value.map { it.idAltro })
        assertEquals(a.abbinati.value to a.daAvvisare.value, a.tuttiDaChiamare.value)

        val riletto = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta)
        assertTrue(riletto.tolto(ID_TELEFONO))
        assertArrayEquals(CHIAVE_PROVA, riletto.trova(ID_TELEFONO)!!.chiave())
        assertNull("un tolto non conta per Abbina un telefono", riletto.nomeAbbinato(ID_TELEFONO))
        assertEquals(setOf("pixel-8"), riletto.rimandate.value)
        assertEquals(listOf("pixel-8"), riletto.abbinati.value.map { it.idAltro })
        assertEquals(listOf(ID_TELEFONO), riletto.daAvvisare.value.map { it.idAltro })
        riletto.rimanda("pixel-8", false)
        assertTrue(ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta).rimandate.value.isEmpty())
    }

    @Test fun unAbbinamentoNuovoPrendeIlPostoDelTolto() {
        val a = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta)
        a.salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        a.segnaTolto(ID_TELEFONO)
        val nuova = ByteArray(32) { 9 }
        a.salva(Abbinamento(ID_TELEFONO, "Redmi 12", nuova))
        assertFalse(a.tolto(ID_TELEFONO))
        assertEquals(listOf(ID_TELEFONO), a.abbinati.value.map { it.idAltro })
        assertTrue(a.daAvvisare.value.isEmpty())
        val riletto = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta)
        assertFalse(riletto.tolto(ID_TELEFONO))
        assertArrayEquals(nuova, riletto.trova(ID_TELEFONO)!!.chiave())
    }

    @Test fun unToltoMaiAvvisatoSiCancellaDopoTrentaGiorni() {
        var adesso = 1_000_000_000_000L
        val a = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta) { adesso }
        a.salva(Abbinamento(ID_TELEFONO, "Redmi 12", CHIAVE_PROVA))
        a.segnaTolto(ID_TELEFONO)
        adesso += ArchivioAbbinamentiPc.SCADENZA_TOLTI_MS - 1
        assertTrue(ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta) { adesso }.tolto(ID_TELEFONO))
        adesso += 2
        val scaduto = ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta) { adesso }
        assertNull(scaduto.trova(ID_TELEFONO))
        assertTrue(scaduto.daAvvisare.value.isEmpty())
        assertNull(ArchivioAbbinamentiPc(cartelle.root, CassaforteFinta) { adesso }.trova(ID_TELEFONO))
    }

    @Test fun nomePredefinitoDelPc() {
        assertEquals("DESKTOP-ABC", ArchivioAbbinamentiPc.nomePredefinito("DESKTOP-ABC"))
        assertEquals("PC", ArchivioAbbinamentiPc.nomePredefinito(null))
        assertEquals("PC", ArchivioAbbinamentiPc.nomePredefinito(" \u0007 "))
        assertEquals(64, ArchivioAbbinamentiPc.nomePredefinito("x".repeat(100)).length)
    }
}
