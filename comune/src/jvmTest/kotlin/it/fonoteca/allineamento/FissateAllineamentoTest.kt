package it.fonoteca.allineamento

import it.fonoteca.dati.Copia
import it.fonoteca.dati.EsitoFissa
import it.fonoteca.dati.EsitoRipristino
import it.fonoteca.dati.Libreria
import it.fonoteca.dati.RegoleLibreria
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Le fissate in cima e l'ordine personalizzato dei preferiti (11/12/2026) passano fra telefono e PC come i preferiti:
 * fissata da una parte compare dall'altra nello stesso ordine, tolta sparisce; il riordino dei preferiti fatto sul
 * telefono si vede uguale sul PC. Il massimo di dieci vale nella Libreria; tornano con la copia di sicurezza.
 */
class FissateAllineamentoTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        ambito.cancel()
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private fun dispositivo(id: String) = DispositivoDiProva(id, cartella.root).also { aperti += it }
    private fun libreria(d: DispositivoDiProva) = Libreria(d.db, ambito, d.dati) { false }

    private suspend fun allineati(pc: DispositivoDiProva, telefono: DispositivoDiProva) {
        val esito = allinea(pc, telefono)
        assertTrue("$esito", esito is EsitoAllineamento.Allineati)
        uguali(pc, telefono)
    }

    private suspend fun uid(d: DispositivoDiProva, nome: String) = d.db.copia().playlist().single { it.nome == nome }.uid!!
    private suspend fun fissate(d: DispositivoDiProva) = libreria(d).fissate().first().map { it.chiave }

    @Test fun fissateSulTelefonoArrivanoSulPcNelloStessoOrdineETolteSpariscono() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        telefono.brani(1, 2)
        telefono.playlist("Sera", 1)
        telefono.playlist("Mattina", 2)
        libreria(telefono).cambiaAlbumPreferito(Album("MPREb_1", "Mina 25", "Mina", null, null, "Album"), true).join()
        unisci(pc, telefono)

        val mattina = chiaveFissata(TipoElemento.PLAYLIST, uid(telefono, "Mattina"))
        val sera = chiaveFissata(TipoElemento.PLAYLIST, uid(telefono, "Sera"))
        val album = chiaveFissata(TipoElemento.PREFERITO_ALBUM, "MPREb_1")
        assertEquals(EsitoFissa.FISSATA, libreria(telefono).fissa(mattina))
        Thread.sleep(2)
        assertEquals(EsitoFissa.FISSATA, libreria(telefono).fissa(album))
        Thread.sleep(2)
        assertEquals(EsitoFissa.FISSATA, libreria(telefono).fissa(sera))
        assertEquals(EsitoFissa.GIA_FISSATA, libreria(telefono).fissa(sera))
        allineati(pc, telefono)
        assertEquals(listOf(mattina, album, sera), fissate(pc))

        // Tolta sul PC, sparisce dal telefono; l'album tolto dai preferiti non resta fissato.
        libreria(pc).togliDaInCima(mattina).join()
        libreria(pc).cambiaAlbumPreferito(Album("MPREb_1", "Mina 25", "Mina", null, null, "Album"), false).join()
        allineati(pc, telefono)
        assertEquals(listOf(sera), fissate(telefono))

        // Eliminata la playlist, non resta fissata.
        libreria(telefono).elimina(telefono.idPlaylist("Sera")).join()
        allineati(pc, telefono)
        assertEquals(emptyList<String>(), fissate(pc))
    }

    @Test fun oltreDieciNo() = runBlocking {
        val telefono = dispositivo("telefono")
        val l = libreria(telefono)
        for (n in 1..11) telefono.playlist("P$n")
        for (n in 1..10) assertEquals(EsitoFissa.FISSATA, l.fissa(chiaveFissata(TipoElemento.PLAYLIST, uid(telefono, "P$n"))))
        assertEquals(EsitoFissa.TROPPE, l.fissa(chiaveFissata(TipoElemento.PLAYLIST, uid(telefono, "P11"))))
        assertEquals(RegoleLibreria.MASSIMO_FISSATE, fissate(telefono).size)
    }

    @Test fun lOrdinePersonalizzatoDeiPreferitiViaggiaETornaConLaCopia() = runBlocking {
        val pc = dispositivo("pc")
        val telefono = dispositivo("telefono")
        telefono.brani(1, 2, 3)
        telefono.cuore(1); telefono.cuore(2); telefono.cuore(3)
        unisci(pc, telefono)
        assertNull(libreria(pc).ordinePreferiti().first())

        libreria(telefono).riordinaPreferiti(listOf("yt:id2", "yt:id3", "yt:id1")).join()
        allineati(pc, telefono)
        val arrivato = libreria(pc).ordinePreferiti().first()!!
        assertEquals(listOf("yt:id2", "yt:id3", "yt:id1"), braniDiTesto(arrivato.chiavi))
        assertEquals(libreria(telefono).ordinePreferiti().first(), arrivato)

        // Riordinato poi sul PC: vince l'ultimo riordino, intero.
        libreria(pc).riordinaPreferiti(listOf("yt:id3", "yt:id1", "yt:id2")).join()
        allineati(pc, telefono)
        assertEquals(listOf("yt:id3", "yt:id1", "yt:id2"), braniDiTesto(libreria(telefono).ordinePreferiti().first()!!.chiavi))

        // La copia di sicurezza porta con sé ordine e fissate.
        telefono.playlist("Sera", 1)
        assertEquals(EsitoFissa.FISSATA, libreria(telefono).fissa(chiaveFissata(TipoElemento.PLAYLIST, uid(telefono, "Sera"))))
        val testo = Copia.esporta(telefono.db, "0.12.0", telefono.dati)
        val nuovo = dispositivo("nuovo")
        assertTrue(Copia.ripristina(nuovo.db, testo, nuovo.dati) is EsitoRipristino.Fatto)
        assertEquals(listOf("yt:id3", "yt:id1", "yt:id2"), braniDiTesto(libreria(nuovo).ordinePreferiti().first()!!.chiavi))
        assertEquals(fissate(telefono), fissate(nuovo))
        // Le copie di prima (senza i campi) si leggono ancora.
        val vecchia = Copia.leggi(testo.replace("\"fissate\"", "\"campoIgnoto1\"").replace("\"ordiniPersonali\"", "\"campoIgnoto2\"")).first!!
        assertTrue(vecchia.fissate.isEmpty() && vecchia.ordiniPersonali.isEmpty())
    }
}
