package it.fonoteca.importa

import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.AlbumEntita
import it.fonoteca.dati.Copia
import it.fonoteca.dati.EsitoRipristino
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.GeneratoreBrani
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.sorgenti.Priorita
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.spotify.Abbinatore
import it.fonoteca.sorgenti.spotify.Embed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Il motore dell'importazione da Spotify nel comune, senza WorkManager, su un database vero in un file temporaneo.
 * La prima prova è ImportaSpotifyTest del telefono portata qui (stessi zip, stessi numeri), senza toccare il telefono;
 * le altre provano link, Togli, la ripresa dopo una chiusura e l'opzione del PC sugli ascolti già presenti. Nessuna
 * richiesta in rete: le ricerche sono finte e il vigile non deve vederne passare nessuna.
 */
class MotoreImportaSpotifyTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<FonotecaDb>()
    private val passatePrima = Rete.vigile.passate
    private var homeAggiornate = 0

    @After fun chiudi() {
        aperti.forEach { it.close() }
        assertEquals("nessuna richiesta a YouTube", passatePrima, Rete.vigile.passate)
    }

    private fun database(nome: String) = apriDatabasePc(cartella.root.resolve(nome)).also { aperti += it }
    private fun preferenze(nome: String) = Preferenze(archivioPreferenzePc(cartella.root.resolve("$nome.preferences_pb")))
    private val zipSalvato get() = File(cartella.root, "importa/spotify.zip")

    private fun TestScope.motore(db: FonotecaDb, pref: Preferenze, ricerche: RicercheFinte, saltaAscoltiPresenti: Boolean = false) =
        MotoreImportaSpotify(db, pref, { homeAggiornate++ }, zipSalvato, ricerche, saltaAscoltiPresenti,
            orologio = { testScheduler.currentTime }, io = StandardTestDispatcher(testScheduler))

    /** Le ricerche finte delle prove senza tempo virtuale (nessuna ricerca prevista). */
    private fun TestScope.finte() = RicercheFinte { testScheduler.currentTime }

    private fun fatto(esito: EsitoImportazione): StatoImportazione {
        assertTrue("esito: $esito", esito is EsitoImportazione.Fatto)
        return (esito as EsitoImportazione.Fatto).stato
    }

    // ------------------------------------------------------------ ImportaSpotifyTest del telefono, senza WorkManager

    private val giorno = 86_400_000L
    private val minuto = 60_000L
    /** Ascolti della prima esportazione: finiscono dieci giorni fa, al minuto (come nel file di Spotify). */
    private val base = (System.currentTimeMillis() - 10 * giorno) / minuto * minuto
    private val yt = GeneratoreBrani.brani(400)
    private val playlistA = mapOf("Corsa" to (0 until 100), "Studio" to (100 until 150), "Notte" to (150 until 180))
    private val ascoltiA = (0 until 40).flatMap { i -> (0 until 3).map { k -> i to base - (i * 3 + k) * minuto } }
    private fun zipA() = zipDiProva(cartella.root.resolve("spotify-prova-a.zip"), piaciuti = 0 until 300, playlist = playlistA, album = 0 until 3, ascolti = ascoltiA)
    private fun zipB(): File {
        val playlistB = playlistA + mapOf("Studio" to (100 until 160), "Nuova" to (300 until 310))
        val ascoltiB = ascoltiA + (0 until 15).map { j -> (300 + j) to base + giorno + j * minuto }
        return zipDiProva(cartella.root.resolve("spotify-prova-b.zip"), piaciuti = 0 until 320, playlist = playlistB, album = 0 until 3, ascolti = ascoltiB)
    }

    /** Come dopo una prima importazione: brani e album di YouTube Music salvati, abbinamenti fatti (come @Before del telefono). */
    private suspend fun comeDopoUnaPrimaImportazione(db: FonotecaDb, pref: Preferenze) {
        pref.impostaAscoltiSpotifyFinoA(0)
        db.brani().salvaTutti(yt)
        val adesso = System.currentTimeMillis()
        db.abbinamenti().salvaTutti(yt.indices.map { i ->
            val s = spotifyDiProva(i)
            AbbinamentoSpotify(s.chiave, s.titolo, s.artisti.first(), yt[i].chiave, "CERTO", 1.0, adesso)
        })
        (0 until 3).forEach { k ->
            db.preferiti().salvaAlbum(AlbumEntita("MPREb_prova$k", "Album di prova $k", "Artista $k", null, "2020", "Album", null))
            val a = albumDiProva(k)
            db.abbinamenti().salvaTutti(listOf(
                AbbinamentoSpotify(MotoreImportaSpotify.chiaveAlbum(a), a.titolo, a.artista, "MPREb_prova$k", "CERTO", 1.0, adesso),
            ))
        }
    }

    private data class Foto(val preferiti: Int, val playlist: Map<String, Int>, val album: Int, val ascolti: Int, val idPlaylist: Map<String, Long> = emptyMap()) {
        fun senzaId() = copy(idPlaylist = emptyMap())
    }

    private suspend fun foto(db: FonotecaDb): Foto {
        val viste = db.playlistViste().tutte().first()
        assertEquals("playlist doppie: ${viste.map { it.nome }}", viste.map { it.nome }.distinct().size, viste.size)
        return Foto(
            preferiti = db.preferiti().brani().first().size,
            playlist = viste.associate { it.nome to it.brani },
            album = db.preferiti().albumPreferiti().first().size,
            ascolti = db.ascolti().quanti(),
            idPlaylist = viste.associate { it.nome to it.id },
        )
    }

    @Test fun rifareLImportazioneNonCreaDoppioni() = runTest {
        val db = database("fonoteca.db"); val pref = preferenze("impostazioni")
        comeDopoUnaPrimaImportazione(db, pref)
        val ricerche = finte()
        val motore = motore(db, pref, ricerche)
        val abbinamenti = db.abbinamenti().quanti()
        val zipA = zipA()

        // 1. Prima importazione.
        val primo = fatto(motore.esegui(LavoroSpotify.Zip(zipA)))
        assertEquals(300, primo.preferiti)
        assertEquals(3, primo.playlist)
        assertEquals(3, primo.album)
        assertEquals(120, primo.ascolti)
        val foto1 = foto(db)
        assertEquals(Foto(300, mapOf("Corsa" to 100, "Studio" to 50, "Notte" to 30), 3, 120), foto1.senzaId())
        assertEquals("nessuna ricerca nuova", abbinamenti, db.abbinamenti().quanti())
        assertEquals(1, homeAggiornate)

        // 2. Stesso zip di nuovo: tutto uguale, stesse playlist (stessi id), nessun ascolto in più.
        val secondo = fatto(motore.esegui(LavoroSpotify.Zip(zipA)))
        assertEquals(0, secondo.ascolti)
        assertEquals(foto1, foto(db))
        assertEquals(abbinamenti, db.abbinamenti().quanti())
        assertEquals("senza ascolti nuovi la Home non si rifà", 1, homeAggiornate)

        // 3. Zip più recente: 20 piaciuti in più, una playlist cambiata e una nuova, 15 ascolti dopo l'ultima volta.
        val terzo = fatto(motore.esegui(LavoroSpotify.Zip(zipB())))
        assertEquals(15, terzo.ascolti)
        val foto3 = foto(db)
        assertEquals(Foto(320, mapOf("Corsa" to 100, "Studio" to 60, "Notte" to 30, "Nuova" to 10), 3, 135), foto3.senzaId())
        assertEquals("le playlist che c'erano restano le stesse", foto1.idPlaylist, foto3.idPlaylist - "Nuova")
        assertEquals(abbinamenti, db.abbinamenti().quanti())
        assertEquals("nessuna ricerca", emptyList<RicercheFinte.Chiamata>(), ricerche.chiamate)
    }

    @Test fun lEsitoHaINumeriDellaPaginaImporta() = runTest {
        val db = database("fonoteca.db"); val pref = preferenze("impostazioni")
        comeDopoUnaPrimaImportazione(db, pref)
        val fasi = mutableListOf<StatoImportazione>()
        val esito = motore(db, pref, finte()).esegui(LavoroSpotify.Zip(zipA()), avanzamento = { fasi += it })
        // Gli stessi valori che il telefono scrive nei Data di WorkManager: 300 brani unici, tutti certi.
        assertEquals(EsitoImportazione.Fatto(StatoImportazione("fatto", certi = 300, incerti = 0, nessuno = 0, playlist = 3, album = 3,
            ascolti = 120, totale = 300, preferiti = 300)), esito)
        assertEquals(listOf("leggo", "abbino", "album", "salvo"), fasi.map { it.fase })
        assertEquals(StatoImportazione("abbino", fatti = 300, totale = 300), fasi[1])
        assertEquals(StatoImportazione("album", fatti = 3, totale = 3), fasi[2])
    }

    @Test fun fileMancanteNonRiuscita() = runTest {
        val esito = motore(database("fonoteca.db"), preferenze("impostazioni"), finte()).esegui(LavoroSpotify.Zip(File(cartella.root, "manca.zip")))
        assertEquals(EsitoImportazione.Fallito("File non trovato"), esito)
    }

    // ------------------------------------------------------------ Togli

    /** "Togli" della pagina Importa: esito SCARTATO, via dai preferiti, poi lo zip si riapplica e le playlist si rifanno senza quel brano. */
    @Test fun togliRiapplicaSenzaQuelBrano() = runTest {
        val db = database("fonoteca.db"); val pref = preferenze("impostazioni")
        comeDopoUnaPrimaImportazione(db, pref)
        val motore = motore(db, pref, finte())
        val zipA = zipA()
        fatto(motore.esegui(LavoroSpotify.Zip(zipA)))
        val tolto = yt[5].chiave
        db.abbinamenti().cambiaEsito(spotifyDiProva(5).chiave, "SCARTATO")
        db.preferiti().togliBrano(tolto)

        val esito = fatto(motore.esegui(LavoroSpotify.Zip(zipA)))
        assertEquals(299, esito.preferiti)
        assertEquals(0, esito.ascolti)
        assertFalse(db.preferiti().brani().first().any { it.chiave == tolto })
        val corsa = db.playlistViste().tutte().first().single { it.nome == "Corsa" }
        assertEquals(99, corsa.brani)
        assertFalse(tolto in db.playlist().voci(corsa.id).map { it.chiaveBrano })
    }

    // ------------------------------------------------------------ Link

    @Test fun linkConImmagine() = runTest {
        val db = database("fonoteca.db"); val pref = preferenze("impostazioni")
        val ricerche = finte()
        val brani = (0 until 10).map(::spotifyDiProva)
        val sconosciuto = spotifyDiProva(399)
        ricerche.ytmTrova(brani.withIndex().associate { it.index to it.value })
        var copertina = "https://i.scdn.co/image/uno"
        ricerche.link = { tipo, id -> Embed.Contenuto(tipo, "Estate $id", "Autore", copertina, brani + sconosciuto) }
        val motore = motore(db, pref, ricerche)

        val esito = fatto(motore.esegui(LavoroSpotify.Link("playlist", "abcdefghij12")))
        assertEquals(StatoImportazione("fatto", nome = "Estate abcdefghij12", playlist = 1, certi = 10, nessuno = 1), esito)
        val p = db.playlistViste().tutte().first().single()
        assertEquals(listOf("Estate abcdefghij12", "spotify", "Autore", copertina), listOf(p.nome, p.origine, p.autore, p.copertina))
        assertTrue(p.seguita)
        assertEquals(10, p.brani)
        assertEquals((0 until 10).map { "yt:v$it" }, db.playlist().voci(p.id).map { it.chiaveBrano })
        assertTrue("solo ricerche in sottofondo", ricerche.chiamate.all { it.priorita == Priorita.BASSA })
        val ricercheFatte = ricerche.chiamate.count { it.sito != "Spotify" }

        // Reincollando il link: stessa playlist, immagine nuova dalla stessa pagina, nessuna ricerca in più.
        copertina = "https://i.scdn.co/image/due"
        fatto(motore.esegui(LavoroSpotify.Link("playlist", "abcdefghij12")))
        val dopo = db.playlistViste().tutte().first().single()
        assertEquals(p.id, dopo.id)
        assertEquals(copertina, dopo.copertina)
        assertEquals(ricercheFatte, ricerche.chiamate.count { it.sito != "Spotify" })

        // Un'immagine scelta a mano resta.
        db.playlist().cambiaCopertina(p.id, "file:/immagini/mia.jpg", 1)
        copertina = "https://i.scdn.co/image/tre"
        fatto(motore.esegui(LavoroSpotify.Link("playlist", "abcdefghij12")))
        assertEquals("file:/immagini/mia.jpg", db.playlistViste().tutte().first().single().copertina)
    }

    // ------------------------------------------------------------ Salvataggio ogni 50 e ripresa

    private class ChiusuraFinta : Error("il programma si chiude a metà")

    @Test fun salvaOgni50ERiprendeSenzaRicercareIGiaFatti() = runTest {
        val db = database("fonoteca.db"); val pref = preferenze("impostazioni")
        val ricerche = finte()
        ricerche.ytmTrova((0 until 120).associateWith(::spotifyDiProva))
        val zip = zipDiProva(cartella.root.resolve("centoventi.zip"), piaciuti = 0 until 120)
        val motore = motore(db, pref, ricerche)

        // 1. Fermato dopo il primo blocco: i 50 cercati sono salvati, si riprova più tardi.
        val primo = motore.esegui(LavoroSpotify.Zip(zip), fermato = { ricerche.chiamate.size >= 50 })
        assertEquals(EsitoImportazione.Riprova, primo)
        assertEquals(50, ricerche.chiamate.size)
        assertEquals(50, db.abbinamenti().quanti())
        assertEquals("niente applicato", 0, db.preferiti().brani().first().size)

        // 2. Chiusura a metà del blocco successivo: il blocco non finito non si salva.
        val cercaPrima = ricerche.brani
        ricerche.brani = { if (ricerche.chiamate.size == 75) throw ChiusuraFinta() else cercaPrima(it) }
        val chiusura = runCatching { motore.esegui(LavoroSpotify.Zip(zip)) }.exceptionOrNull()
        assertTrue("$chiusura", chiusura is ChiusuraFinta)
        assertEquals(50, db.abbinamenti().quanti())

        // 3. Ripresa: solo i 70 mai salvati, nessuno dei primi 50 di nuovo.
        ricerche.brani = cercaPrima
        val prima = ricerche.chiamate.size
        val fasi = mutableListOf<StatoImportazione>()
        val esito = fatto(motore.esegui(LavoroSpotify.Zip(zip), tentativo = 1, avanzamento = { fasi += it }))
        val perRicerca = (0 until 120).associateBy { Abbinatore.ricerca(spotifyDiProva(it)) }
        val nuove = ricerche.chiamate.drop(prima).map { perRicerca.getValue(it.testo) }
        assertEquals(70, nuove.size)
        assertEquals((50 until 120).toSet(), nuove.toSet())
        assertEquals(StatoImportazione("abbino", fatti = 50, totale = 120), fasi[1])
        assertEquals(120, esito.preferiti)
        assertEquals(120, db.abbinamenti().quanti())
    }

    // ------------------------------------------------------------ Ascolti già presenti (opzione del PC)

    /**
     * La copia di sicurezza porta gli ascolti ma non spotify_ascolti_fino_a: dopo aver ripristinato sul PC la copia del
     * telefono, lo stesso zip rimette tutta la cronologia. Opzione spenta: come il telefono (doppioni). Accesa: niente
     * doppioni, e gli ascolti nuovi entrano.
     */
    @Test fun ascoltiGiaPresentiDopoUnaCopia() = runTest {
        // Il "telefono": importazione normale, poi la copia di sicurezza.
        val telefono = database("telefono.db"); val prefTelefono = preferenze("telefono")
        comeDopoUnaPrimaImportazione(telefono, prefTelefono)
        assertEquals(120, fatto(motore(telefono, prefTelefono, finte()).esegui(LavoroSpotify.Zip(zipA()))).ascolti)
        val copia = Copia.esporta(telefono, "0.9.0", cartella.newFolder("dati-telefono"))

        // Opzione spenta (il telefono): la cronologia entra due volte.
        val spenta = database("spenta.db")
        assertTrue(Copia.ripristina(spenta, copia, cartella.newFolder("dati-spenta")) is EsitoRipristino.Fatto)
        assertEquals(120, spenta.ascolti().quanti())
        assertEquals(120, fatto(motore(spenta, preferenze("spenta"), finte()).esegui(LavoroSpotify.Zip(zipA()))).ascolti)
        assertEquals(240, spenta.ascolti().quanti())

        // Opzione accesa (il PC): nessun doppione, nessuna ricerca; poi lo zip più recente porta solo i 15 nuovi.
        val accesa = database("accesa.db"); val prefAccesa = preferenze("accesa")
        assertTrue(Copia.ripristina(accesa, copia, cartella.newFolder("dati-accesa")) is EsitoRipristino.Fatto)
        val ricerche = finte()
        val pc = motore(accesa, prefAccesa, ricerche, saltaAscoltiPresenti = true)
        val primo = fatto(pc.esegui(LavoroSpotify.Zip(zipA())))
        assertEquals(0, primo.ascolti)
        assertEquals(300, primo.preferiti)
        assertEquals(120, accesa.ascolti().quanti())
        assertEquals(15, fatto(pc.esegui(LavoroSpotify.Zip(zipB()))).ascolti)
        assertEquals(135, accesa.ascolti().quanti())
        assertEquals(emptyList<RicercheFinte.Chiamata>(), ricerche.chiamate)
    }

    /** Accesa su un PC senza cronologia, l'opzione non toglie niente: entrano tutti i 120 ascolti, come sul telefono. */
    @Test fun ascoltiGiaPresentiSuUnPcVuoto() = runTest {
        val db = database("fonoteca.db"); val pref = preferenze("impostazioni")
        comeDopoUnaPrimaImportazione(db, pref)
        val pc = motore(db, pref, finte(), saltaAscoltiPresenti = true)
        assertEquals(120, fatto(pc.esegui(LavoroSpotify.Zip(zipA()))).ascolti)
        assertEquals(0, fatto(pc.esegui(LavoroSpotify.Zip(zipA()))).ascolti)
        assertEquals(120, db.ascolti().quanti())
    }
}
