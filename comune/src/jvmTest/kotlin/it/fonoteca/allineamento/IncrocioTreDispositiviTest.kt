package it.fonoteca.allineamento

import it.fonoteca.dati.AlbumEntita
import it.fonoteca.dati.ArtistaSeguito
import it.fonoteca.dati.PreferitoAlbum
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Rete
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * L'allineamento incrociato (11/12/2026, la richiesta di Claudio: "che lo scambio di dati sia un incrocio di quello che
 * c'è tra un dispositivo e l'altro"): il telefono al centro e due PC, A (il fisso) e B (il portatile), che parlano solo
 * con il telefono. Quello che cambia su A arriva su B al suo giro dopo passando dal telefono, e al contrario; i
 * conflitti fra A e B si risolvono con le stesse regole di due dispositivi; niente rimbalza all'infinito; il freno
 * vale anche per le cancellazioni arrivate dall'altro PC. Database veri, nessuna rete.
 */
class IncrocioTreDispositiviTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<DispositivoDiProva>()
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private fun dispositivo(id: String, radice: java.io.File) = DispositivoDiProva(id, radice, conPreferenze = true).also { aperti += it }

    private class Tre(val telefono: DispositivoDiProva, val a: DispositivoDiProva, val b: DispositivoDiProva)

    /** Telefono, PC A e PC B con librerie diverse, uniti al telefono uno dopo l'altro e poi tutti uguali. */
    private suspend fun treUniti(radice: java.io.File = cartella.root): Tre {
        val telefono = dispositivo("telefono", radice)
        val a = dispositivo("pc-fisso", radice)
        val b = dispositivo("pc-portatile", radice)
        telefono.brani(*(1..30).toList().toIntArray())
        telefono.cuore(1); telefono.cuore(2); telefono.cuore(3)
        telefono.playlist("Corsa", 1, 2, 3)
        telefono.playlist("Sera", 4, 5)
        a.brani(*((1..10) + (31..35)).toIntArray())
        a.cuore(31)
        a.playlist("Studio", 31, 32)
        b.brani(*((1..10) + (41..45)).toIntArray())
        b.cuore(41)
        b.playlist("Viaggio", 41, 42)
        unisci(a, telefono)
        unisci(b, telefono)
        // A non ha ancora visto quello che è arrivato da B.
        giro(a, telefono)
        uguali(telefono, a, b)
        assertEquals(listOf("Corsa", "Sera", "Studio", "Viaggio"), b.nomi())
        assertEquals(setOf(1, 2, 3, 31, 41), a.cuori())
        return Tre(telefono, a, b)
    }

    private suspend fun giro(pc: DispositivoDiProva, telefono: DispositivoDiProva): EsitoAllineamento.Allineati {
        val esito = allinea(pc, telefono)
        assertTrue("${pc.id}: $esito", esito is EsitoAllineamento.Allineati)
        return esito as EsitoAllineamento.Allineati
    }

    /** Il giro di ognuno dei due PC, prima A poi B, come fanno da soli ogni 30 secondi. */
    private suspend fun ungiroATesta(t: Tre) {
        giro(t.a, t.telefono)
        giro(t.b, t.telefono)
    }

    // --------------------------------------------------------------------------------------------- da A arriva su B

    @Test fun tuttoQuelloCheCambiaSulFissoArrivaSulPortatilePassandoDalTelefono() = runBlocking {
        val t = treUniti()
        val a = t.a
        // Aggiunte.
        a.cuore(5)
        a.db.preferiti().salvaAlbum(AlbumEntita("MPREb_fisso", "Album del fisso", "Artista", null, "2024", "Album", null))
        a.db.preferiti().aggiungiAlbum(PreferitoAlbum("MPREb_fisso", a.adesso()))
        a.db.preferiti().segui(ArtistaSeguito("UCfisso", "Artista del fisso", null, a.adesso()))
        a.playlist("Del fisso", 33, 34)
        a.ascolto(5, a.adesso() - 60_000)
        // Modifiche: nome, ordine, brano aggiunto, impostazione allineata.
        a.db.playlist().rinomina(a.idPlaylist("Sera"), "Notte", a.adesso())
        a.db.playlist().riordina(a.idPlaylist("Corsa"), listOf("yt:id3", "yt:id2", "yt:id1"), a.adesso())
        a.aggiungi("Viaggio", 35)
        a.preferenze!!.salvaModoRadio(ModoRadio.ARTISTA)
        // Cancellazioni (sotto la soglia del freno).
        a.togliCuore(1)
        a.db.playlist().elimina(a.idPlaylist("Studio"))

        giro(a, t.telefono)
        val esito = giro(t.b, t.telefono)
        assertTrue("B ha ricevuto le novità di A: $esito", esito.ricevuti > 0)
        val b = t.b
        assertEquals(setOf(2, 3, 5, 31, 41), b.cuori())
        assertEquals(setOf("MPREb_fisso"), b.db.copia().preferitiAlbum().map { it.albumId }.toSet())
        assertEquals(listOf("UCfisso"), b.db.copia().artistiSeguiti().map { it.id })
        assertEquals(listOf("Corsa", "Del fisso", "Notte", "Viaggio"), b.nomi())
        assertEquals(listOf(3, 2, 1), b.braniDi("Corsa"))
        assertEquals(listOf(41, 42, 35), b.braniDi("Viaggio"))
        assertEquals(listOf(33, 34), b.braniDi("Del fisso"))
        assertEquals(1, b.db.copia().ascolti().count { it.chiaveBrano == "yt:id5" })
        assertEquals(ModoRadio.ARTISTA, b.preferenze!!.modoRadio.first())
        // I dati dei brani che B non aveva sono passati dal telefono.
        assertEquals("Brano 34", b.db.allineamento().brani(listOf("yt:id34")).single().titolo)
        uguali(t.telefono, a, b)
    }

    @Test fun eQuelloCheCambiaSulPortatileArrivaSulFisso() = runBlocking {
        val t = treUniti()
        t.b.togliCuore(41)
        t.b.cuore(9)
        t.b.db.playlist().riordina(t.b.idPlaylist("Studio"), listOf("yt:id32", "yt:id31"), t.b.adesso())
        t.b.preferenze!!.salvaModoRadio(ModoRadio.ARTISTA)
        giro(t.b, t.telefono)
        giro(t.a, t.telefono)
        assertEquals(setOf(1, 2, 3, 9, 31), t.a.cuori())
        assertEquals(listOf(32, 31), t.a.braniDi("Studio"))
        assertEquals(ModoRadio.ARTISTA, t.a.preferenze!!.modoRadio.first())
        uguali(t.telefono, t.a, t.b)
    }

    // ---------------------------------------------------------------------------------------------------- conflitti

    @Test fun unConflittoFraIDuePcSiRisolveConLeRegoleInQualunqueOrdineDeiGiri() = runBlocking {
        for (primaB in listOf(false, true)) {
            // Tre dispositivi nuovi per ogni ordine dei giri, in una cartella loro (un DataStore per file).
            val t = treUniti(cartella.newFolder("primaB-$primaB"))
            // A rinomina e toglie un brano, B poi (più tardi) rinomina e aggiunge un brano: vince il nome più recente,
            // tutte e due le modifiche delle voci restano. A toglie un cuore che B, dopo, rimette: il cuore resta.
            t.a.db.playlist().rinomina(t.a.idPlaylist("Corsa"), "Alba", t.a.adesso())
            t.a.db.playlist().riordina(t.a.idPlaylist("Alba"), listOf("yt:id1", "yt:id3"), t.a.adesso())
            t.a.togliCuore(3)
            Thread.sleep(5)
            t.b.spostaOrologio()
            t.b.db.playlist().rinomina(t.b.idPlaylist("Corsa"), "Notte", t.b.adesso())
            t.b.aggiungi("Notte", 9)
            t.b.togliCuore(3)
            t.b.cuore(3)
            if (primaB) { giro(t.b, t.telefono); giro(t.a, t.telefono) } else ungiroATesta(t)
            ungiroATesta(t)
            uguali(t.telefono, t.a, t.b)
            assertEquals("ordine dei giri: B prima = $primaB", listOf("Notte", "Sera", "Studio", "Viaggio"), t.a.nomi())
            assertEquals(listOf(1, 3, 9), t.a.braniDi("Notte"))
            assertTrue(3 in t.a.cuori())
        }
    }

    // ------------------------------------------------------------------------------------------- niente rimbalzi

    @Test fun nienteRimbalziQuelloCheArrivaTornaIndietroUnaVoltaSolaESenzaCambiareNiente() = runBlocking {
        val t = treUniti()
        // Tutto fermo: un giro di ognuno non manda e non riceve niente, un messaggio per verso.
        repeat(2) { ungiroATesta(t) }
        val fermi = listOf(t.telefono.contatore(), t.a.contatore(), t.b.contatore())

        t.a.cuore(7)
        t.a.db.playlist().rinomina(t.a.idPlaylist("Sera"), "Notte", t.a.adesso())
        val primo = giro(t.a, t.telefono)
        assertEquals(0, primo.ricevuti)
        assertTrue(primo.mandati > 0)
        val dopoA = t.telefono.contatore()
        assertTrue("il telefono ha dato un numero suo alle novità di A", dopoA > fermi[0])
        // B le riceve e le rimanda al telefono (sono novità anche nel suo database): il telefono non cambia niente.
        val diB = giro(t.b, t.telefono)
        assertTrue(diB.ricevuti > 0)
        assertEquals("l'eco di B non cambia il telefono", dopoA, t.telefono.contatore())
        // A rivede le sue novità una volta (eco), senza cambiare niente.
        val eco = giro(t.a, t.telefono)
        assertEquals(0, eco.ricevuti)
        assertEquals(0, eco.mandati)
        val stabili = listOf(t.telefono.contatore(), t.a.contatore(), t.b.contatore())
        uguali(t.telefono, t.a, t.b)
        // Poi silenzio: altri giri non mandano niente, non numerano niente, solo DAI e un blocco vuoto.
        repeat(3) {
            for (pc in listOf(t.a, t.b)) {
                val c = ConversazioneDiProva(t.telefono, pc)
                assertEquals(EsitoAllineamento.Allineati(0, 0), pc.motore.chiama(c, t.telefono.id, "Telefono"))
                assertEquals(listOf(TipiMotore.DAI, MessaggioAllineamento.BLOCCO), c.tipi)
            }
        }
        assertEquals(stabili, listOf(t.telefono.contatore(), t.a.contatore(), t.b.contatore()))
    }

    // -------------------------------------------------------------------------------------------------------- freno

    @Test fun ilFrenoScattaAncheSulleCancellazioniArrivateDallAltroPcEUnTieniliTornaSuTutti() = runBlocking {
        val t = treUniti()
        (11..30).forEach { t.telefono.cuore(it) }
        giro(t.a, t.telefono)
        giro(t.b, t.telefono)
        uguali(t.telefono, t.a, t.b)

        // A toglie sei cuori su 25: il telefono si ferma e chiede.
        (11..16).forEach { t.a.togliCuore(it) }
        assertEquals(EsitoAllineamento.FermoDallAltro(Esito.FRENO), allinea(t.a, t.telefono))
        t.telefono.motore.rispondiFreno(t.a.id, togli = true)
        giro(t.a, t.telefono)
        assertEquals((1..3).toSet() + (17..30) + 31 + 41, t.telefono.cuori())

        // Le stesse cancellazioni arrivano su B passando dal telefono: anche B si ferma e chiede, senza toccare niente.
        val primaB = t.b.impronta()
        val esitoB = allinea(t.b, t.telefono)
        assertTrue("$esitoB", esitoB is EsitoAllineamento.FrenoDaConfermare)
        assertEquals((11..16).map { "yt:id$it" }.toSet(),
            (esitoB as EsitoAllineamento.FrenoDaConfermare).domanda.cancellazioni.chiavi.getValue(TipoElemento.PREFERITO_BRANO).toSet())
        assertEquals(primaB, t.b.impronta())
        // A rivede le sue cancellazioni (eco): niente freno, niente cambia.
        assertEquals(0, giro(t.a, t.telefono).ricevuti)

        // "No, tienili" su B: i cuori tornano su B, poi sul telefono e su A.
        t.b.motore.rispondiFreno(t.telefono.id, togli = false)
        giro(t.b, t.telefono)
        giro(t.a, t.telefono)
        val tutti = (1..3).toSet() + (11..30) + 31 + 41
        assertEquals(tutti, t.b.cuori())
        assertEquals(tutti, t.telefono.cuori())
        assertEquals(tutti, t.a.cuori())
        ungiroATesta(t)
        uguali(t.telefono, t.a, t.b)
    }

    // ----------------------------------------------------------------------------------- cancellazioni non perse

    @Test fun unaCancellazioneSuUnPcSpentoAlGiroDellAltroNonSiPerde() = runBlocking {
        val t = treUniti()
        // A toglie la playlist; prima che A faccia il giro, B ci aggiunge un brano (prima della cancellazione).
        t.b.aggiungi("Viaggio", 43)
        Thread.sleep(5)
        t.a.spostaOrologio()
        t.a.db.playlist().elimina(t.a.idPlaylist("Viaggio"))
        t.a.togliCuore(2)
        // B fa il giro per primo, poi A, poi B: la cancellazione più recente vince su tutti.
        giro(t.b, t.telefono)
        ungiroATesta(t)
        ungiroATesta(t)
        uguali(t.telefono, t.a, t.b)
        assertEquals(listOf("Corsa", "Sera", "Studio"), t.b.nomi())
        assertEquals(setOf(1, 3, 31, 41), t.b.cuori())
    }
}
