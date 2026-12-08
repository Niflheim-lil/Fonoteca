package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.AbbinamentoAllineamento
import it.fonoteca.allineamento.CodiceAbbinamento
import it.fonoteca.allineamento.TuboSocket
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.Proxy
import java.net.Socket
import java.security.SecureRandom

/**
 * La sessione completa dal PC con il telefono VERO della fetta Z7: la variante misura sull'emulatore, con l'interruttore
 * di prova acceso e `adb forward tcp:47123 tcp:47123`. Gira solo se lo chiede l'ambiente, altrimenti si salta:
 * - BROTIFY_TELEFONO_VERO=127.0.0.1:47123
 * - BROTIFY_TELEFONO_CARTELLA=%APPDATA%\Brotify-prova\<fetta>-<n> (l'archivio del PC, con la cassaforte finta; mai
 *   %APPDATA%\Brotify)
 * Se l'archivio non conosce ancora il telefono si abbina prima con il codice fisso delle prove (sul telefono:
 * `am broadcast ... ProvaAllineamento --es fai sportello`), poi apre la sessione con il collegamento vero della Z6 e il
 * motore finto, come farà il PC: almeno un giro deve riuscire.
 */
class TelefonoVeroTest {
    @Test fun sessioneCompletaConIlTelefonoVero() {
        val indirizzo = System.getenv("BROTIFY_TELEFONO_VERO")?.let(::indirizzoIpv4)
        val cartella = System.getenv("BROTIFY_TELEFONO_CARTELLA")?.let(::File)
        assumeTrue("prova con il telefono vero non richiesta", indirizzo != null && cartella != null)
        indirizzo!!
        require(eCartellaDiProvaAllineamento(cartella!!)) { "solo una cartella di prova (Brotify-prova), mai quella vera" }
        val archivio = ArchivioAbbinamentiPc(cartella, CassaforteFinta)
        if (archivio.abbinati.value.isEmpty()) {
            val codice = CodiceAbbinamento.nuovo(System.currentTimeMillis(), CifreDiProva)
            Socket(Proxy.NO_PROXY).use { s ->
                s.connect(indirizzo, 3_000)
                val a = AbbinamentoAllineamento.chiama(TuboSocket(s), archivio.identita(), codice, archivio)
                println("abbinato con il telefono ${breve(a.idAltro)} «${a.nomeAltro}»")
            }
        }
        assertEquals(1, archivio.abbinati.value.size)
        val allineamento = AllineamentoPc(archivio, MotoreFinto(), { null }, { null }, indirizzo, TempiCollegamento(), Dispatchers.IO)
        allineamento.use {
            it.avvia()
            assertTrue("nessun giro con il telefono vero: ${it.stato().json()}", aspetta(20_000) { it.stato().telefoni.any { t -> t.giri >= 1 } })
            println("stato: ${it.stato().json()}")
        }
    }

    /** Le cifre fisse delle prove (AccensioneAllineamento.CODICE_DI_PROVA del telefono): 246810. */
    private object CifreDiProva : SecureRandom() {
        private fun readResolve(): Any = CifreDiProva
        override fun nextInt(bound: Int) = 246_810
    }
}
