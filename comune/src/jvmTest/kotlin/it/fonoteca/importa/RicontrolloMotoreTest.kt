package it.fonoteca.importa

import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.Priorita
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.spotify.Abbinatore
import it.fonoteca.sorgenti.spotify.BranoSpotify
import it.fonoteca.sorgenti.spotify.Embed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Ricontrollo dei brani di Spotify non trovati: i casi di RicontrolloTest del telefono sulle funzioni comuni, più il
 * ricontrollo vero del motore su un database in un file temporaneo, con ricerche finte e una ripresa a metà.
 * La prova lavoroDaMostrare del telefono non si porta: sceglie fra i WorkInfo di WorkManager, che il comune non ha.
 */
class RicontrolloMotoreTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<FonotecaDb>()
    private val passatePrima = Rete.vigile.passate

    @After fun chiudi() {
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private fun riga(chiave: String, esito: String, brano: String?) =
        AbbinamentoSpotify(chiave, "Titolo $chiave", "Artista", brano, esito, 0.9, 1000)

    @Test fun esitoContatoDalleRighe() {
        val righe = listOf(
            riga("a", "CERTO", "yt:1"), riga("b", "INCERTO", "yt:2"), riga("c", "CERTO", "sc:https://soundcloud.com/x/c"),
            riga("d", "NESSUNO", null), riga("e", "NESSUNO", null),
        )
        val e = esitoRicontrollo(righe)
        assertEquals(EsitoRicontrollo(totale = 5, suYtm = 2, suSc = 1), e)
        assertEquals(3, e.trovati)
    }

    @Test fun branoDalloZipOppureDallaRiga() {
        val r = AbbinamentoSpotify("gorilla|bruno mars", "Gorilla", "Bruno Mars${BranoEntita.SEPARATORE_ARTISTI}Pharrell", null, "NESSUNO", 0.0, 1)
        // Senza zip: titolo e artisti dalla riga, e la chiave torna la stessa.
        val s = branoDi(r, emptyMap())
        assertEquals(BranoSpotify("Gorilla", listOf("Bruno Mars", "Pharrell")), s)
        assertEquals(r.chiaveSpotify, s.chiave)
        // Con lo zip vale il brano dello zip, che ha l'album (e a volte la durata).
        val dalloZip = BranoSpotify("Gorilla", listOf("Bruno Mars"), "Unorthodox Jukebox", 244_000)
        assertEquals(dalloZip, branoDi(r, mapOf(r.chiaveSpotify to dalloZip)))
    }

    @Test fun scritteDellEsito() {
        assertEquals("Trovati 37 su 120: 21 su YouTube Music, 16 su SoundCloud.", testoRicontrollo(120, 37, 21, 16))
        assertEquals("Trovato 1 su 5: 0 su YouTube Music, 1 su SoundCloud.", testoRicontrollo(5, 1, 0, 1))
        assertEquals("Ricontrollati 4 brani: nessuno trovato.", testoRicontrollo(4, 0, 0, 0))
        assertEquals("Ricontrollato 1 brano: non trovato.", testoRicontrollo(1, 0, 0, 0))
        assertEquals("Nessun brano da ricontrollare.", testoRicontrollo(0, 0, 0, 0))
    }

    /**
     * 60 non trovati di una vecchia importazione (più un album, che non si ricontrolla). Le ricerche di riserva trovano
     * su YouTube Music i brani pari, su SoundCloud quelli dispari multipli di 3. Il primo giro si ferma dopo un blocco
     * da 50; il secondo, con la stessa ora di partenza, cerca solo i 10 rimasti e conta l'esito dal database. Poi i
     * trovati entrano nei preferiti (dallo zip salvato) e nella playlist importata da un link.
     */
    @Test fun ricontrolloConRipresaAMeta() = runTest {
        val db = apriDatabasePc(cartella.root.resolve("fonoteca.db")).also { aperti += it }
        val pref = Preferenze(archivioPreferenzePc(cartella.root.resolve("impostazioni.preferences_pb")))
        val zipSalvato = zipDiProva(File(cartella.root, "importa/spotify.zip"), piaciuti = 0 until 60)
        val inizio = 1_800_000_000_000L
        val orologio = { inizio + testScheduler.currentTime }
        db.abbinamenti().salvaTutti((0 until 60).map { i ->
            val s = spotifyDiProva(i)
            AbbinamentoSpotify(s.chiave, s.titolo, s.artisti.first(), null, "NESSUNO", 0.0, 1000)
        } + AbbinamentoSpotify("album|vecchio|artista", "Vecchio", "Artista", null, "NESSUNO", 0.0, 1000))
        val link = db.playlist().crea(PlaylistEntita(nome = "Da link", origine = "spotify", creataIl = 1, modificataIl = 1, seguita = true, idEsterno = "spotify:playlist:abcdefghij12"))

        val ricerche = RicercheFinte(orologio)
        val perTitolo = (0 until 60).associateBy { Abbinatore.titoloPulito(spotifyDiProva(it).titolo) }
        val perSoundCloud = (0 until 60).associateBy { Abbinatore.ricercaSoundCloud(spotifyDiProva(it)) }
        ricerche.brani = { t -> perTitolo[t]?.takeIf { it % 2 == 0 }?.let { listOf(trovatoPer(spotifyDiProva(it), it)) }.orEmpty() }
        ricerche.soundCloud = { t -> perSoundCloud[t]?.takeIf { it % 3 == 0 }?.let { listOf(trovatoPer(spotifyDiProva(it), it, Fonte.SOUNDCLOUD)) }.orEmpty() }
        ricerche.link = { tipo, id -> Embed.Contenuto(tipo, "Da link", null, "https://i.scdn.co/image/link", (0 until 6).map(::spotifyDiProva)) }
        val motore = MotoreImportaSpotify(db, pref, {}, zipSalvato, ricerche, orologio = orologio, io = StandardTestDispatcher(testScheduler))
        val dal = orologio()

        // 1. Fermato dopo il primo blocco: 50 risalvati con l'ora di adesso, si riprova.
        val fasi = mutableListOf<StatoImportazione>()
        val primo = motore.esegui(LavoroSpotify.Ricontrollo(dal), avanzamento = { fasi += it }, fermato = { fasi.count { it.fase == "ricontrollo" } >= 2 })
        assertEquals(EsitoImportazione.Riprova, primo)
        assertEquals(listOf(StatoImportazione("ricontrollo", 0, 60), StatoImportazione("ricontrollo", 50, 60)), fasi.filter { it.fase == "ricontrollo" })
        assertEquals(50, db.abbinamenti().cercatiDal(dal).size)
        val cercatiPrimo = ricerche.chiamate.map { it.testo }.toSet()

        // 2. Ripresa con la stessa ora di partenza: solo i 10 rimasti.
        fasi.clear()
        val secondo = motore.esegui(LavoroSpotify.Ricontrollo(dal), tentativo = 1, avanzamento = { fasi += it })
        assertEquals(StatoImportazione("ricontrollo", 50, 60), fasi.first { it.fase == "ricontrollo" })
        val cercatiSecondo = ricerche.chiamate.filter { it.sito != "Spotify" }.map { it.testo }.toSet() - cercatiPrimo
        // I non trovati si rileggono in ordine di titolo ("Brano di prova 0", "Brano di prova 1", "Brano di prova 10"...).
        val rimasti = (0 until 60).sortedBy { spotifyDiProva(it).titolo }.drop(50).toSet()
        assertEquals(rimasti, cercatiSecondo.map { t -> perTitolo[t] ?: perSoundCloud.getValue(t) }.toSet())

        // L'esito si conta dalle righe: pari su YouTube Music, dispari multipli di 3 su SoundCloud.
        val suYtm = (0 until 60).count { it % 2 == 0 }
        val suSc = (0 until 60).count { it % 2 == 1 && it % 3 == 0 }
        assertEquals(EsitoImportazione.Fatto(StatoImportazione("ricontrollato", totale = 60, certi = suYtm + suSc, suYtm = suYtm, suSc = suSc)), secondo)
        assertEquals("l'album non si ricontrolla", "NESSUNO", db.abbinamenti().di(listOf("album|vecchio|artista")).single().esito)
        assertTrue("solo ricerche in sottofondo", ricerche.chiamate.all { it.priorita == Priorita.BASSA })

        // I trovati entrano nei preferiti (zip salvato riapplicato) e nella playlist da link, nell'ordine di Spotify.
        assertEquals(suYtm + suSc, db.preferiti().brani().first().size)
        val attese = (0 until 6).filter { it % 2 == 0 || it % 3 == 0 }.map { if (it % 2 == 0) "yt:v$it" else "sc:https://soundcloud.com/prova/brano-$it" }
        assertEquals(attese, db.playlist().voci(link).map { it.chiaveBrano })
        assertEquals("https://i.scdn.co/image/link", db.playlist().copertina(link))
    }

    /** Se i ricontrollati non trovano niente, nulla si riapplica e nessuna pagina di Spotify si rilegge. */
    @Test fun ricontrolloSenzaTrovatiNonRiapplica() = runTest {
        val db = apriDatabasePc(cartella.root.resolve("fonoteca.db")).also { aperti += it }
        val pref = Preferenze(archivioPreferenzePc(cartella.root.resolve("impostazioni.preferences_pb")))
        val orologio = { 1_800_000_000_000L + testScheduler.currentTime }
        db.abbinamenti().salvaTutti((0 until 3).map { i -> spotifyDiProva(i).let { AbbinamentoSpotify(it.chiave, it.titolo, it.artisti.first(), null, "NESSUNO", 0.0, 1000) } })
        db.playlist().crea(PlaylistEntita(nome = "Da link", origine = "spotify", creataIl = 1, modificataIl = 1, seguita = true, idEsterno = "spotify:playlist:abcdefghij12"))
        val ricerche = RicercheFinte(orologio)
        val motore = MotoreImportaSpotify(db, pref, {}, File(cartella.root, "importa/spotify.zip"), ricerche, orologio = orologio, io = StandardTestDispatcher(testScheduler))
        val esito = motore.esegui(LavoroSpotify.Ricontrollo(orologio()))
        assertEquals(EsitoImportazione.Fatto(StatoImportazione("ricontrollato", totale = 3)), esito)
        assertEquals(emptyList<RicercheFinte.Chiamata>(), ricerche.di("Spotify"))
    }
}
