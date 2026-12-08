package it.fonoteca.dati

import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.braniDiTesto
import it.fonoteca.allineamento.chiaveVoce
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * La copia di sicurezza con i codici e le ore dell'allineamento, le copie automatiche e "Torna a questa copia"
 * (fase 5, Z3). La copia di oggi (copia-F12.json, dal telefono vero) e quella della 0.9.0 si ripristinano come prima.
 */
class CopiaAllineamentoTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<FonotecaDb>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun apri(nome: String) = apriDatabasePc(cartella.root.resolve(nome)).also { aperti += it }
    @After fun chiudi() = aperti.forEach { it.close() }

    private val origine by lazy { apri("origine.db") }
    private val destinazione by lazy { apri("destinazione.db") }
    private val datiOrigine by lazy { cartella.newFolder("dati-origine") }
    private val datiDestinazione by lazy { cartella.newFolder("dati-destinazione") }

    /** Tre playlist (due a mano, una importata), preferiti, cronologia e un abbinamento. Restituisce gli id delle playlist. */
    private suspend fun riempi(db: FonotecaDb): Triple<Long, Long, Long> {
        db.brani().salvaTutti((1..30).map(::branoDiProva))
        val p1 = db.playlist().crea(PlaylistEntita(nome = "Palestra", origine = "fonoteca", creataIl = 1000, modificataIl = 1000))
        val p2 = db.playlist().crea(PlaylistEntita(nome = "Sera", origine = "fonoteca", creataIl = 2000, modificataIl = 2000))
        val p3 = db.playlist().crea(PlaylistEntita(nome = "Da Spotify", origine = "spotify", creataIl = 3000, modificataIl = 3000,
            seguita = true, autore = "Autore", idEsterno = "spotify:playlist:abc"))
        db.playlist().impostaBrani(p1, listOf("yt:id7", "yt:id3", "yt:id12"), 10)
        db.playlist().impostaBrani(p2, listOf("yt:id1", "yt:id2"), 11)
        db.playlist().impostaBrani(p3, (20..25).map { "yt:id$it" }, 12)
        db.preferiti().aggiungiBrani(listOf(PreferitoBrano("yt:id1", 5), PreferitoBrano("yt:id15", 6), PreferitoBrano("yt:id9", 7)))
        db.ascolti().registraTutti((1..20).map { Ascolto(chiaveBrano = "yt:id${it % 30 + 1}", inizio = it * 1000L, secondi = 180, saltato = it % 7 == 0) })
        db.copia().mettiAbbinamenti(listOf(AbbinamentoSpotify("sp:abc", "Brano 1", "Artista", "yt:id1", "CERTO", 0.97, 8)))
        return Triple(p1, p2, p3)
    }

    /** Tutto quello che la copia e l'allineamento toccano, come testo: per dire "non è cambiato niente". */
    private suspend fun foto(db: FonotecaDb): List<String> {
        val c = db.copia()
        val a = db.allineamento()
        return listOf(
            c.brani().sortedBy { it.chiave }, c.catalogo(), c.playlist(), c.vociPlaylist(), c.preferitiBrani().sortedBy { it.chiaveBrano },
            c.preferitiAlbum(), c.ascolti(), c.abbinamenti(), a.tutti().sortedWith(compareBy({ it.tipo }, { it.chiave })), listOf(a.stato()),
            a.impostazioni(),
        ).map { it.toString() }
    }

    /** La parte personale della libreria che "Torna a questa copia" riporta (senza gli id degli ascolti, che si riassegnano). */
    private suspend fun libreria(db: FonotecaDb): List<Any> {
        val c = db.copia()
        return listOf(c.playlist(), c.vociPlaylist(), c.preferitiBrani().toSet(), c.preferitiAlbum(),
            c.ascolti().map { Triple(it.chiaveBrano, it.inizio, it.secondi) }, c.abbinamenti())
    }

    private suspend fun righe(db: FonotecaDb) = db.allineamento().tutti().filter { it.tipo != TipoElemento.IMPOSTAZIONI.codice }
        .associateBy { it.tipo to it.chiave }

    /** Una copia come la scriveva la 0.9.0: le sue classi, senza codice delle playlist e senza ore. */
    @Serializable
    private data class PlaylistEntita090(
        val id: Long = 0, val nome: String, val origine: String, val creataIl: Long, val modificataIl: Long,
        val seguita: Boolean = false, val autore: String? = null, val idEsterno: String? = null, val copertina: String? = null,
    )

    @Serializable
    private data class CopiaLibreria090(
        val formato: String = CopiaLibreria.FORMATO, val versione: Int = 1, val creataIl: Long, val app: String,
        val brani: List<BranoEntita>, val album: List<AlbumEntita>, val catalogo: List<VoceCatalogo>,
        val playlist: List<PlaylistEntita090>, val vociPlaylist: List<VocePlaylist>, val preferitiBrani: List<PreferitoBrano>,
        val preferitiAlbum: List<PreferitoAlbum>, val ascolti: List<Ascolto>, val abbinamenti: List<AbbinamentoSpotify>,
        val immaginiPlaylist: List<ImmaginePlaylist> = emptyList(),
    )

    private fun come090(c: CopiaLibreria) = CopiaLibreria090(
        creataIl = c.creataIl, app = "0.9.0", brani = c.brani, album = c.album, catalogo = c.catalogo,
        playlist = c.playlist.map { PlaylistEntita090(it.id, it.nome, it.origine, it.creataIl, it.modificataIl, it.seguita, it.autore, it.idEsterno, it.copertina) },
        vociPlaylist = c.vociPlaylist, preferitiBrani = c.preferitiBrani, preferitiAlbum = c.preferitiAlbum, ascolti = c.ascolti,
        abbinamenti = c.abbinamenti, immaginiPlaylist = c.immaginiPlaylist,
    )

    private fun uidAtteso(p: PlaylistEntita) = if (p.idEsterno != null) "ext:${p.idEsterno}" else "p:${p.creataIl}:${p.id}"

    // ------------------------------------------------------------------------------------------ copie di oggi e della 0.9.0

    @Test fun laCopiaF12DiOggiSiRipristinaConGliStessiNumeri() = runTest {
        val testo = copiaDiProva("copia-F12.json", cartella.root).readText()
        assertTrue("formato di oggi: senza campi dell'allineamento", "\"allineamento\"" !in testo)
        val esito = Copia.ripristina(destinazione, testo, datiDestinazione)
        assertTrue("$esito", esito is EsitoRipristino.Fatto)
        esito as EsitoRipristino.Fatto
        assertEquals(1939, esito.brani); assertEquals(19, esito.playlist)
        val d = destinazione.copia()
        assertEquals(1939, d.brani().size); assertEquals(19, d.playlist().size)
        assertEquals(2000, d.vociPlaylist().size); assertEquals(72, d.ascolti().size); assertEquals(35, d.catalogo().size)
        // I codici sono quelli che dà la migrazione: "ext:" più idEsterno, altrimenti "p:" più ora di creazione e numero.
        val playlist = d.playlist()
        assertEquals(playlist.map(::uidAtteso), playlist.map { it.uid })
        assertEquals(19, playlist.map { it.uid }.toSet().size)
        // Senza ore nella copia, ogni playlist ha il suo segno nuovo e l'allineamento legge tutto senza errori.
        val stato = destinazione.statoAllineato()
        assertEquals(19, stato.keys.count { it.tipo == TipoElemento.PLAYLIST })
    }

    @Test fun unaCopiaDellaZeroNoveZeroSiRipristinaCosiComeOggi() = runTest {
        riempi(origine)
        val nuova = Copia.leggi(Copia.esporta(origine, "0.10.0", datiOrigine)).first!!
        val vecchia = json.encodeToString(CopiaLibreria090.serializer(), come090(nuova))
        assertFalse("\"uid\"" in vecchia || "\"allineamento\"" in vecchia)
        val esito = Copia.ripristina(destinazione, vecchia, datiDestinazione)
        assertTrue("$esito", esito is EsitoRipristino.Fatto)
        val playlist = destinazione.copia().playlist()
        assertEquals(3, playlist.size)
        // Lo stesso codice deterministico della migrazione.
        assertEquals(listOf("p:1000:${playlist[0].id}", "p:2000:${playlist[1].id}", "ext:spotify:playlist:abc"), playlist.map { it.uid })
        assertEquals(origine.copia().vociPlaylist(), destinazione.copia().vociPlaylist())
        assertEquals(setOf("yt:id1", "yt:id15", "yt:id9"), destinazione.copia().preferitiBrani().map { it.chiaveBrano }.toSet())
        // Segni nuovi, uno per elemento, come prima del Z3.
        val r = righe(destinazione)
        assertTrue(r.keys.contains(TipoElemento.PREFERITO_BRANO.codice to "yt:id1"))
        assertTrue(r.keys.count { it.first == TipoElemento.PLAYLIST.codice } == 3)
    }

    @Test fun unaCopiaNuovaLettaConLaClasseDellaZeroNoveZeroNonDaErrori() = runTest {
        riempi(origine)
        val testo = Copia.esporta(origine, "0.10.0", datiOrigine)
        assertTrue("la copia nuova porta le ore", "\"allineamento\"" in testo && "\"uid\":\"p:1000:" in testo)
        val letta = json.decodeFromString(CopiaLibreria090.serializer(), testo)
        assertEquals(3, letta.playlist.size)
        assertEquals(30, letta.brani.size)
        assertEquals(20, letta.ascolti.size)
        assertEquals(listOf("Palestra", "Sera", "Da Spotify"), letta.playlist.map { it.nome })
        assertEquals(1, letta.versione)
    }

    // ------------------------------------------------------------------------------------------ codici e ore nella copia

    @Test fun ilRipristinoConservaLeOreOriginali() = runTest {
        val (p1, _, _) = riempi(origine)
        origine.preferiti().togliBrano("yt:id15")
        origine.playlist().rinomina(p1, "Corsa", 500)
        val prima = righe(origine)
        val testo = Copia.esporta(origine, "0.10.0", datiOrigine)
        val copia = Copia.leggi(testo).first!!
        assertTrue("le impostazioni non entrano", copia.allineamento.none { it.tipo == TipoElemento.IMPOSTAZIONI.codice })
        assertTrue(copia.allineamento.any { it.tipo == TipoElemento.PREFERITO_BRANO.codice && it.chiave == "yt:id15" && it.cancellato })

        assertTrue(Copia.ripristina(destinazione, testo, datiDestinazione) is EsitoRipristino.Fatto)
        val dopo = righe(destinazione)
        assertEquals(prima.keys, dopo.keys)
        for ((chiave, r) in prima) {
            val d = dopo.getValue(chiave)
            assertEquals("$chiave", listOf(r.ora, r.dispositivo, r.cancellato, r.valore), listOf(d.ora, d.dispositivo, d.cancellato, d.valore))
        }
        assertEquals(origine.copia().playlist().map { it.uid }, destinazione.copia().playlist().map { it.uid })

        // L'identità del dispositivo che ripristina resta sua; l'orologio è oltre tutte le ore arrivate.
        val stato = destinazione.allineamento().stato()!!
        assertNotEquals(origine.allineamento().stato()!!.dispositivo, stato.dispositivo)
        assertTrue(stato.orologio >= dopo.values.maxOf { it.ora })
        assertEquals(emptyList<Any>(), destinazione.allineamento().tutti().filter { it.numero <= 0 && it.tipo != TipoElemento.IMPOSTAZIONI.codice })
        assertEquals("numeri tutti diversi", dopo.size, dopo.values.map { it.numero }.toSet().size)

        // Una modifica fatta dopo il ripristino vince su tutte le ore ripristinate, anche con le ore della copia più avanti.
        destinazione.preferiti().aggiungiBrano(PreferitoBrano("yt:id2", 99))
        val nuovo = destinazione.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:id2")!!
        assertTrue(nuovo.ora > dopo.values.maxOf { it.ora })
        assertEquals(stato.dispositivo, nuovo.dispositivo)
    }

    @Test fun nonSiRipristinanoOreNelFuturoRemoto() = runTest {
        riempi(origine)
        val copia = Copia.leggi(Copia.esporta(origine, "0.10.0", datiOrigine)).first!!
        val anno3000 = 32_503_680_000_000L
        val sospetta = copia.copy(allineamento = copia.allineamento.map {
            if (it.tipo == TipoElemento.PREFERITO_BRANO.codice && it.chiave == "yt:id1") it.copy(ora = anno3000) else it
        })
        assertTrue(Copia.ripristina(destinazione, json.encodeToString(CopiaLibreria.serializer(), sospetta), datiDestinazione) is EsitoRipristino.Fatto)
        val r = destinazione.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:id1")!!
        assertTrue("resta il segno nuovo", r.ora < anno3000)
        assertTrue(destinazione.allineamento().stato()!!.orologio < anno3000)
    }

    // ------------------------------------------------------------------------------------------ copie automatiche

    @Test fun quintaESestaCopiaAutomaticaNeRestanoCinque() = runTest {
        riempi(origine)
        var t = 1_796_000_000_000L
        val copie = CopieAutomatiche(datiOrigine, "0.10.0") { t.also { t += 60_000 } }
        val motivi = MotivoCopia.entries
        val fatte = (0 until 7).map { copie.fai(origine, motivi[it % motivi.size]) }
        val elenco = copie.elenco()
        assertEquals(CopieAutomatiche.TENUTE, elenco.size)
        assertEquals(fatte.takeLast(5).reversed().map { it.file.name }, elenco.map { it.file.name })
        assertEquals(fatte.takeLast(5).reversed().map { it.motivo }, elenco.map { it.motivo })
        assertEquals(5, copie.cartella.list()!!.size)
        // Il nome dice data e motivo, e il file è una copia vera.
        assertTrue(elenco.first().file.name, Regex("""copia-\d{4}-\d{2}-\d{2}-\d{6}-\d{3}-[a-z-]+\.json""").matches(elenco.first().file.name))
        assertTrue(elenco.first().file.name.endsWith("-${elenco.first().motivo.codice}.json"))
        assertNotNull(Copia.leggi(elenco.first().file.readText()).first)
        assertEquals(elenco.first().quando, fatte.last().quando)
    }

    @Test fun laCopiaNuovaNonSiTogliMaiNemmenoConLOrologioIndietro() = runTest {
        riempi(origine)
        var t = 1_796_000_000_000L
        val avanti = CopieAutomatiche(datiOrigine, "0.10.0") { t.also { t += 1000 } }
        repeat(5) { avanti.fai(origine, MotivoCopia.FRENO) }
        val indietro = CopieAutomatiche(datiOrigine, "0.10.0") { 1_000_000_000_000L }
        val nuova = indietro.fai(origine, MotivoCopia.PRIMA_UNIONE)
        assertTrue(nuova.file.exists())
        assertEquals(5, indietro.elenco().size)
        assertTrue(nuova.file in indietro.elenco().map { it.file })
    }

    @Test fun dueCopieNelloStessoMillisecondoHannoNomiDiversi() = runTest {
        riempi(origine)
        val copie = CopieAutomatiche(datiOrigine, "0.10.0") { 1_796_000_000_000L }
        val nomi = (0 until 3).map { copie.fai(origine, MotivoCopia.FRENO).file.name }
        assertEquals(3, nomi.toSet().size)
        assertEquals(nomi.sorted().reversed(), copie.elenco().map { it.file.name })
    }

    @Test fun nellaCartellaDelleCopieSiIgnoranoIFileDiAltriNomi() = runTest {
        riempi(origine)
        val copie = CopieAutomatiche(datiOrigine, "0.10.0")
        copie.cartella.mkdirs()
        File(copie.cartella, "appunti.txt").writeText("ciao")
        File(copie.cartella, "copia-2026-13-45-000000-000-freno.json").writeText("{}")
        repeat(7) { copie.fai(origine, MotivoCopia.FRENO) }
        assertEquals(5, copie.elenco().size)
        assertTrue(File(copie.cartella, "appunti.txt").exists())
    }

    // ------------------------------------------------------------------------------------------ Torna a questa copia

    @Test fun tornaAQuestaCopiaRiportaLaLibreriaEDaSegniNuoviSoloAQuelloCheCambia() = runTest {
        val (p1, p2, _) = riempi(origine)
        var t = 1_796_000_000_000L
        val copie = CopieAutomatiche(datiOrigine, "0.10.0") { t.also { t += 60_000 } }
        val libreriaPrima = libreria(origine)
        val c0 = copie.fai(origine, MotivoCopia.PRIMA_UNIONE)
        val righeC0 = righe(origine)
        val oraDiC0 = righeC0.values.maxOf { it.ora }

        // Dopo la copia: una playlist cancellata, un cuore nuovo, uno tolto, una rinomina, un ascolto in più.
        origine.playlist().elimina(p2)
        origine.preferiti().aggiungiBrano(PreferitoBrano("yt:id2", 50))
        origine.preferiti().togliBrano("yt:id15")
        origine.playlist().rinomina(p1, "Corsa", 60)
        origine.ascolti().registraTutti(listOf(Ascolto(chiaveBrano = "yt:id5", inizio = 777_000, secondi = 100, saltato = false)))
        val righeDopoCambi = righe(origine)
        val oraDopoCambi = righeDopoCambi.values.maxOf { it.ora }

        val esito = copie.tornaAQuesta(origine, c0)
        assertTrue("$esito", esito is EsitoRipristino.Fatto)
        assertEquals("la libreria è quella della copia", libreriaPrima, libreria(origine))
        val c = origine.copia()
        assertEquals(setOf("Palestra", "Sera", "Da Spotify"), c.playlist().map { it.nome }.toSet())
        assertEquals(setOf("yt:id1", "yt:id15", "yt:id9"), c.preferitiBrani().map { it.chiaveBrano }.toSet())
        assertEquals(20, c.ascolti().size)
        assertEquals(listOf("yt:id1", "yt:id2"), origine.playlist().voci(c.playlist().first { it.nome == "Sera" }.id).map { it.chiaveBrano })

        val dopo = righe(origine)
        val pb = TipoElemento.PREFERITO_BRANO.codice
        val pl = TipoElemento.PLAYLIST.codice
        // Quello che è uguale a prima tiene il suo segno di prima, con la sua ora vecchia e il suo numero.
        assertEquals(righeDopoCambi.getValue(pb to "yt:id1"), dopo.getValue(pb to "yt:id1"))
        assertEquals(righeDopoCambi.getValue(pb to "yt:id9"), dopo.getValue(pb to "yt:id9"))
        assertEquals(righeC0.getValue(pb to "yt:id1").ora, dopo.getValue(pb to "yt:id1").ora)
        // Quello che è cambiato ha un segno nuovo, con l'ora di adesso: cancellato, tornato presente, rinominato, ricreato.
        val nuovoCuore = dopo.getValue(pb to "yt:id2")
        assertTrue(nuovoCuore.cancellato && nuovoCuore.ora > oraDopoCambi)
        val cuoreTornato = dopo.getValue(pb to "yt:id15")
        assertTrue(!cuoreTornato.cancellato && cuoreTornato.ora > oraDopoCambi)
        val uid1 = c.playlist().first { it.nome == "Palestra" }.uid!!
        val uid2 = c.playlist().first { it.nome == "Sera" }.uid!!
        assertTrue(dopo.getValue(pl to uid1).let { !it.cancellato && it.ora > oraDopoCambi })
        assertTrue(dopo.getValue(pl to uid2).let { !it.cancellato && it.ora > oraDopoCambi })
        assertTrue(oraDopoCambi > oraDiC0)
        // Gli ascolti non avevano segni: resta solo quello dell'ascolto tolto.
        val ascolti = dopo.filterKeys { it.first == TipoElemento.ASCOLTO.codice }.values
        assertEquals(1, ascolti.size)
        assertTrue(ascolti.single().cancellato && ascolti.single().ora > oraDopoCambi)
        // Le copie automatiche: quella di prima e quella di quello che c'era prima di tornare indietro.
        assertEquals(listOf(MotivoCopia.TORNA, MotivoCopia.PRIMA_UNIONE), copie.elenco().map { it.motivo })
        // E la libreria di prima di tornare indietro si recupera da lì.
        val altra = apri("recupero.db")
        assertTrue(Copia.ripristina(altra, copie.elenco().first().file.readText(), cartella.newFolder("dati-recupero")) is EsitoRipristino.Fatto)
        assertEquals(setOf("Corsa", "Da Spotify"), altra.copia().playlist().map { it.nome }.toSet())
    }

    @Test fun tornaAQuestaCopiaCheFallisceAMetaLasciaLaLibreriaIntatta() = runTest {
        val (p1, _, _) = riempi(origine)
        val copie = CopieAutomatiche(datiOrigine, "0.10.0")
        origine.playlist().rinomina(p1, "Corsa", 60)
        origine.preferiti().togliBrano("yt:id15")
        val buona = Copia.leggi(Copia.esporta(origine, "0.10.0", datiOrigine)).first!!
        // Una voce che punta a un brano che non c'è: la transazione fallisce dopo aver già tolto e rimesso quasi tutto.
        val rotta = json.encodeToString(CopiaLibreria.serializer(),
            buona.copy(vociPlaylist = buona.vociPlaylist + VocePlaylist(buona.playlist.first().id, 99, "yt:inesistente")))
        val prima = foto(origine)

        val esito = Copia.tornaAQuesta(origine, rotta, datiOrigine)
        assertTrue("$esito", esito is EsitoRipristino.FileNonValido)
        assertEquals(prima, foto(origine))

        // Lo stesso dalla copia automatica: la libreria resta com'era (la copia di sicurezza di adesso c'è, la libreria no).
        val file = File(copie.cartella.also { it.mkdirs() }, "copia-2026-12-08-120000-000-freno.json").apply { writeText(rotta) }
        val dallaCopia = copie.tornaAQuesta(origine, CopiaAutomatica(file, 1_796_000_000_000L, MotivoCopia.FRENO))
        assertTrue("$dallaCopia", dallaCopia is EsitoRipristino.FileNonValido)
        assertEquals(prima, foto(origine))
        assertTrue(copie.elenco().any { it.motivo == MotivoCopia.TORNA })

        // Un file che non è una copia non salva nemmeno la copia di sicurezza.
        val non = File(copie.cartella, "copia-2026-12-08-130000-000-torna.json").apply { writeText("ciao") }
        val prime = copie.elenco().size
        assertTrue(copie.tornaAQuesta(origine, CopiaAutomatica(non, 1, MotivoCopia.TORNA)) is EsitoRipristino.FileNonValido)
        assertEquals(prime, copie.elenco().size)
        assertEquals(prima, foto(origine))
    }

    @Test fun tornaAQuestaCopiaNonToccaIlCatalogoDelDispositivo() = runTest {
        riempi(origine)
        val numeri = origine.catalogo().archiviaTutti(listOf("yt:id1", "yt:id2"), 1000)
        origine.catalogo().registraFile(numeri[0], "/data/archivio/00001.m4a", 4_000_000L, "m4a")
        val copie = CopieAutomatiche(datiOrigine, "0.10.0")
        val c0 = copie.fai(origine, MotivoCopia.PRIMA_UNIONE)
        origine.preferiti().togliBrano("yt:id9")
        assertTrue(copie.tornaAQuesta(origine, c0) is EsitoRipristino.Fatto)
        val catalogo = origine.copia().catalogo()
        assertEquals(2, catalogo.size)
        assertEquals("/data/archivio/00001.m4a", catalogo.first { it.fnt == numeri[0] }.file)
    }

    @Test fun dopoIlRipristinoUnRiordinoLasciaUnSegnoConLOraDiAdesso() = runTest {
        riempi(origine)
        val testo = Copia.esporta(origine, "0.10.0", datiOrigine)
        assertTrue(Copia.ripristina(destinazione, testo, datiDestinazione) is EsitoRipristino.Fatto)
        val ripristinate = righe(destinazione)
        val id = destinazione.copia().playlist().first { it.nome == "Palestra" }
        destinazione.playlist().impostaBrani(id.id, listOf("yt:id12", "yt:id3", "yt:id7"), 99)
        val ordine = destinazione.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, id.uid!!)!!
        assertTrue("${ordine.ora} contro ${ripristinate.values.maxOf { it.ora }}", ordine.ora > ripristinate.values.maxOf { it.ora })
    }

    @Test fun tornaAQuestaCopiaNonSvuotaLOrdineDiUnaPlaylistCreataDopo() = runTest {
        riempi(origine)
        val copie = CopieAutomatiche(datiOrigine, "0.10.0")
        val c0 = copie.fai(origine, MotivoCopia.PRIMA_UNIONE)
        val nuova = origine.playlist().crea(PlaylistEntita(nome = "Viaggio", origine = "fonoteca", creataIl = 5000, modificataIl = 5000))
        origine.playlist().impostaBrani(nuova, listOf("yt:id4", "yt:id5"), 20)
        val uid = origine.copia().playlist().first { it.nome == "Viaggio" }.uid!!
        assertTrue(copie.tornaAQuesta(origine, c0) is EsitoRipristino.Fatto)
        val ordine = origine.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, uid)!!
        assertEquals(listOf("yt:id4", "yt:id5"), braniDiTesto(ordine.valore!!))
    }

    @Test fun tornaAQuestaCopiaCancellaIBraniAggiuntiDopoAUnaPlaylistCheResta() = runTest {
        val (p1, _, _) = riempi(origine)
        val copie = CopieAutomatiche(datiOrigine, "0.10.0")
        val c0 = copie.fai(origine, MotivoCopia.PRIMA_UNIONE)
        origine.playlist().inserisciVoci(listOf(VocePlaylist(p1, 3, "yt:id20")))
        val uid = origine.copia().playlist().first { it.id == p1 }.uid!!
        val chiave = chiaveVoce(uid, "yt:id20")
        val prima = origine.allineamento().segno(TipoElemento.VOCE_PLAYLIST.codice, chiave)
        assertTrue(prima != null && !prima.cancellato)
        assertTrue(copie.tornaAQuesta(origine, c0) is EsitoRipristino.Fatto)
        val dopo = origine.allineamento().segno(TipoElemento.VOCE_PLAYLIST.codice, chiave)!!
        assertTrue(dopo.cancellato && dopo.ora >= prima!!.ora)
    }
}
