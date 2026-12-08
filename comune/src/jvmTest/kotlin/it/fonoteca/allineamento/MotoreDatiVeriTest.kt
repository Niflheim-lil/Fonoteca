package it.fonoteca.allineamento

import it.fonoteca.dati.Copia
import it.fonoteca.dati.EsitoRipristino
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.copiaDiProva
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Il motore sui dati veri (fetta Z4): il telefono con il database vero dell'emulatore (dal tar più recente in
 * fase2-strumenti/dati-emulatore, estratto in una cartella temporanea, migrato qui dalla 4 alla 5), il PC con la copia
 * di sicurezza di oggi (copia-F12.json, la stessa libreria) ripristinata e poi cambiata. La prima unione non raddoppia
 * niente: le playlist hanno gli stessi codici. Si accende con -PdbVero=<cartella con fonoteca.db>; mai nel repository.
 */
class MotoreDatiVeriTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    @Test fun laCopiaRipristinataSulPcSiUnisceAlTelefonoVeroSenzaDoppioni() = runBlocking {
        val origine = System.getProperty("brotify.dbVero")
        assumeTrue("serve -PdbVero", origine != null)
        val telefono = DispositivoDiProva("telefono", cartella.root, db = { dati ->
            listOf("fonoteca.db", "fonoteca.db-wal", "fonoteca.db-shm").map { File(origine!!, it) }.filter { it.isFile }
                .forEach { it.copyTo(File(dati, it.name)) }
            apriDatabasePc(File(dati, "fonoteca.db"))
        }).also { aperti += it }
        val pc = DispositivoDiProva("pc", cartella.root).also { aperti += it }
        val esito = Copia.ripristina(pc.db, copiaDiProva("copia-F12.json", cartella.root).readText(), pc.dati)
        assertTrue("$esito", esito is EsitoRipristino.Fatto)

        val playlistTelefono = telefono.db.copia().playlist()
        // Le 19 playlist del telefono vero sono seguite (SoundCloud): con gli stessi codici sul PC, una sola volta.
        // Dopo il ripristino, sul PC: un cuore e una playlist nuova; sul telefono: un altro cuore e un'altra playlist.
        val brani = pc.db.copia().brani().map { it.chiave }.sorted()
        pc.db.preferiti().aggiungiBrano(PreferitoBrano(brani[0], pc.adesso()))
        telefono.db.preferiti().aggiungiBrano(PreferitoBrano(brani[1], telefono.adesso()))
        val dalPc = pc.playlistDi("Dal PC", brani.take(3))
        val dalTelefono = telefono.playlistDi("Dal telefono", brani.takeLast(3))

        val anteprima = unisci(pc, telefono)
        println("Anteprima sui dati veri: $anteprima")
        assertEquals("nessuna playlist unita per nome: hanno gli stessi codici", emptyList<String>(), anteprima.unione.unitePerNome)
        assertEquals(1, anteprima.arrivano.playlist)
        assertEquals(1, anteprima.partono.playlist)
        uguali(pc, telefono)
        val dopo = telefono.db.copia().playlist()
        assertEquals("nessun doppione", playlistTelefono.size + 2, dopo.size)
        assertEquals(dopo.size, dopo.map { it.uid }.toSet().size)
        assertEquals(playlistTelefono.map { it.uid }.toSet() + dalPc + dalTelefono, dopo.map { it.uid }.toSet())
        assertEquals(dopo.map { it.uid }.toSet(), pc.db.copia().playlist().map { it.uid }.toSet())
        assertEquals(brani.take(3), telefono.db.playlist().voci(dopo.single { it.uid == dalPc }.id).map { it.chiaveBrano })
        assertEquals(setOf(brani[0], brani[1]), pc.db.copia().preferitiBrani().map { it.chiaveBrano }.toSet())
        assertEquals(1939, telefono.db.copia().brani().size)
        // Un giro dopo non ha più niente da dire.
        assertEquals(EsitoAllineamento.Allineati(0, 0), allinea(pc, telefono))
    }
}
