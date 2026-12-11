package it.fonoteca.allineamento

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Abbina un PC" sul telefono (Z8): la domanda del codice del protocollo diventa la pagina, ogni esito cambia la pagina.
 * Dopo troppi tentativi nessuna domanda nuova finché non si ricomincia a mano.
 */
class DomandaCodiceTest {
    private suspend fun DomandaCodice.aspettaCampo() = passo.first { it is PassoAbbinamento.ScriviCodice } as PassoAbbinamento.ScriviCodice

    @Test fun codiceGiustoAbbina() = runBlocking {
        val d = DomandaCodice()
        d.apri()
        assertEquals(PassoAbbinamento.AttesaPc(), d.passo.value)
        val risposta = async { d.chiedi("PC di casa") }
        assertEquals("PC di casa", d.aspettaCampo().nomePc)
        d.scrivi("12345")
        assertEquals(TestiAllineamento.SEI_CIFRE, (d.passo.value as PassoAbbinamento.ScriviCodice).errore)
        d.scrivi("123456")
        assertEquals("123456", risposta.await())
        assertTrue((d.passo.value as PassoAbbinamento.ScriviCodice).inProva)
        d.esito(Abbinamento("pc", "PC di casa", ByteArray(32)), null)
        assertEquals(PassoAbbinamento.Riuscito("PC di casa"), d.passo.value)
    }

    @Test fun codiceSbagliatoAspettaIlCodiceNuovoDelPc() = runBlocking {
        val d = DomandaCodice()
        d.apri()
        val prima = async { d.chiedi("PC di casa") }
        d.aspettaCampo()
        d.scrivi("111111")
        prima.await()
        d.esito(null, MotivoAllineamento.CODICE_SBAGLIATO)
        assertEquals(PassoAbbinamento.AttesaPc(TestiAllineamento.CODICE_SBAGLIATO), d.passo.value)
        // Il PC riprova con un codice nuovo: la pagina lo dice insieme al campo.
        val seconda = async { d.chiedi("PC di casa") }
        assertEquals(TestiAllineamento.CODICE_SBAGLIATO, d.aspettaCampo().errore)
        d.scrivi("222222")
        assertEquals("222222", seconda.await())
    }

    @Test fun troppiTentativiFermanoLaPaginaCheNonSiRiapreDaSola() = runBlocking {
        val d = DomandaCodice()
        d.apri()
        d.esito(null, MotivoAllineamento.TROPPI_TENTATIVI)
        assertEquals(PassoAbbinamento.Fermo("Troppi tentativi: ricomincia dall'inizio."), d.passo.value)
        // Un PC che chiama ancora non riceve nessuna domanda: il protocollo lo vede come annullato.
        assertNull(d.chiedi("PC di casa"))
        assertTrue(d.passo.value is PassoAbbinamento.Fermo)
        d.apri()
        assertEquals(PassoAbbinamento.AttesaPc(), d.passo.value)
    }

    @Test fun chiudereLaPaginaAnnullaLaDomanda() = runBlocking {
        val d = DomandaCodice()
        d.apri()
        val risposta = async { d.chiedi("PC di casa") }
        d.aspettaCampo()
        d.chiudi()
        assertNull(risposta.await())
        assertNull(d.passo.value)
        assertNull(d.chiedi("PC di casa"))
    }

    @Test fun lEsitoDiUnTentativoDiPrimaDiAnnullaNonToccaLaPaginaRiaperta() = runBlocking {
        val d = DomandaCodice()
        val vecchia = d.apri()
        val risposta = async { d.chiedi("PC di casa", vecchia) }
        d.aspettaCampo()
        d.scrivi("123456")
        assertEquals("123456", risposta.await())
        // Annulla mentre il PC risponde, poi subito "Abbina un PC".
        d.chiudi()
        val nuova = d.apri()
        assertTrue(nuova != vecchia)
        // L'esito del tentativo vecchio arriva adesso: la pagina riaperta resta in attesa del PC, senza errori.
        d.esito(null, MotivoAllineamento.TROPPI_TENTATIVI, vecchia)
        d.esito(Abbinamento("pc", "PC di casa", ByteArray(32)), null, vecchia)
        assertEquals(PassoAbbinamento.AttesaPc(), d.passo.value)
        // Una domanda dello sportello vecchio non apre il campo; quella del nuovo sì, e il suo esito vale.
        assertNull(d.chiedi("PC di casa", vecchia))
        assertEquals(PassoAbbinamento.AttesaPc(), d.passo.value)
        val seconda = async { d.chiedi("PC di casa", nuova) }
        d.aspettaCampo()
        d.scrivi("654321")
        assertEquals("654321", seconda.await())
        d.esito(null, MotivoAllineamento.CODICE_SBAGLIATO, nuova)
        assertEquals(PassoAbbinamento.AttesaPc(TestiAllineamento.CODICE_SBAGLIATO), d.passo.value)
    }

    @Test fun conTrePcLaPaginaSiApreFermaENessunaDomandaPassa() = runBlocking {
        // 11/12: il telefono ha già 3 PC abbinati, il massimo.
        val d = DomandaCodice()
        val vecchia = d.apri()
        d.ferma(TestiAllineamento.TROPPI_PC)
        assertEquals(PassoAbbinamento.Fermo(TestiAllineamento.TROPPI_PC), d.passo.value)
        assertEquals("una domanda della pagina di prima non passa", null, d.chiedi("PC di casa", vecchia))
        assertEquals("nemmeno una nuova: la pagina è ferma", null, d.chiedi("PC di casa"))
        assertEquals(3, ProtocolloAllineamento.PC_MASSIMI)
    }
}
