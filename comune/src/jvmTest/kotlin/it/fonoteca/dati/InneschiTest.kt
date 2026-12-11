package it.fonoteca.dati

import androidx.room.useWriterConnection
import it.fonoteca.allineamento.SEPARATORE_ALLINEAMENTO
import it.fonoteca.allineamento.TipoElemento
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.reflect.KClass

/**
 * Ogni funzione dei DAO che scrive lascia esattamente il segno atteso (fase 5, Z2): "+" elemento presente, "-"
 * cancellato. Le tabelle non allineate (brani, catalogo, coda, album) non ne lasciano. L'ultima prova controlla che
 * nessuna funzione dei DAO sia rimasta senza la sua prova.
 */
class InneschiTest {
    @get:Rule val cartella = TemporaryFolder()
    private lateinit var db: FonotecaDb
    private val s = SEPARATORE_ALLINEAMENTO

    @Before fun apri() = runBlocking {
        db = apriDatabasePc(cartella.root.resolve("fonoteca.db"))
        db.brani().salvaTutti((1..9).map(::branoDiProva))
    }
    @After fun chiudi() = db.close()

    private suspend fun contatore() = db.allineamento().stato()!!.contatore

    /** I segni scritti da [azione], come "tipo chiave +/-", in ordine alfabetico (l'ordine fra gli inneschi non conta). */
    private fun segni(azione: suspend () -> Unit): List<String> = runBlocking {
        // Come se tutto fosse già partito: l'ordine non ancora inviato non si rinumera (vedi ordineDaSegnare).
        db.allineamento().segnaInviato()
        val prima = contatore()
        azione()
        db.allineamento().segniDopo(prima, 10_000).map { "${it.tipo} ${it.chiave} ${if (it.cancellato) "-" else "+"}" }.sorted()
    }

    private fun nessuno(azione: suspend () -> Unit) = assertEquals(emptyList<String>(), segni(azione))

    private suspend fun sql(testo: String) = db.useWriterConnection { t -> t.usePrepared(testo) { it.step() } }

    private suspend fun playlist(nome: String = "Sera", seguita: Boolean = false, idEsterno: String? = null, vararg brani: Int): Long {
        val id = db.playlist().crea(PlaylistEntita(nome = nome, origine = "fonoteca", creataIl = 100, modificataIl = 100,
            seguita = seguita, idEsterno = idEsterno))
        if (brani.isNotEmpty()) db.playlist().inserisciVoci(brani.mapIndexed { i, n -> VocePlaylist(id, i, "yt:id$n") })
        return id
    }
    private suspend fun uid(id: Long) = db.copia().playlist().first { it.id == id }.uid!!

    // ------------------------------------------------------------ tabelle non allineate

    @Test fun braniSalvaSalvaTuttiInserisciSeMancanoImpostaLoudness() {
        nessuno { db.brani().salva(branoDiProva(10)) }
        nessuno { db.brani().salvaTutti(listOf(branoDiProva(11), branoDiProva(10))) }
        nessuno { db.brani().inserisciSeMancano(listOf(branoDiProva(12))) }
        nessuno { db.brani().impostaLoudness("yt:id1", -8.0) }
    }

    @Test fun catalogoTutteLeScritture() {
        nessuno { db.catalogo().inserisci(VoceCatalogo(fnt = 1, chiaveBrano = "yt:id1", archiviatoIl = 1)) }
        nessuno { db.catalogo().registraFile(1, "f", 10, "opus") }
        nessuno { db.catalogo().segnaRimosso(1, 2) }
        nessuno { db.catalogo().riattiva(1) }
        nessuno { db.catalogo().archivia("yt:id2", 3) }
        nessuno { db.catalogo().inserisciTutte(listOf(VoceCatalogo(fnt = 3, chiaveBrano = "yt:id3", archiviatoIl = 1))) }
        nessuno { db.catalogo().riattivaTutti(listOf(1, 3)) }
        nessuno { db.catalogo().archiviaTutti(listOf("yt:id4", "yt:id5"), 4) }
    }

    @Test fun codaSvuotaInserisciSostituisci() {
        nessuno { db.coda().inserisci(listOf(VoceCoda(0, "yt:id1"))) }
        nessuno { db.coda().sostituisci(listOf("yt:id2", "yt:id3")) }
        nessuno { db.coda().svuota() }
    }

    @Test fun preferitiSalvaAlbum() = nessuno { db.preferiti().salvaAlbum(AlbumEntita("MPREb_1", "A", null, null, null, null, null)) }

    // ------------------------------------------------------------ preferiti

    @Test fun preferitiAggiungiBrano() {
        assertEquals(listOf("pb yt:id1 +"), segni { db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1)) })
        // Di nuovo sullo stesso brano: l'upsert diventa un UPDATE, e il segno si rinnova.
        assertEquals(listOf("pb yt:id1 +"), segni { db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 2)) })
    }

    @Test fun preferitiAggiungiBrani() =
        assertEquals(listOf("pb yt:id1 +", "pb yt:id2 +"), segni { db.preferiti().aggiungiBrani(listOf(PreferitoBrano("yt:id1", 1), PreferitoBrano("yt:id2", 1))) })

    @Test fun preferitiTogliBrano() = runBlocking {
        db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1))
        assertEquals(listOf("pb yt:id1 -"), segni { db.preferiti().togliBrano("yt:id1") })
        // Rimesso dopo averlo tolto: il segno c'è già e l'inserimento di Room (INSERT OR ABORT) non deve fallire.
        assertEquals(listOf("pb yt:id1 +"), segni { db.preferiti().aggiungiBrani(listOf(PreferitoBrano("yt:id1", 3))) })
    }

    private suspend fun album(vararg id: String) = id.forEach { db.preferiti().salvaAlbum(AlbumEntita(it, "A", null, null, null, null, null)) }

    @Test fun preferitiAggiungiAlbum() = runBlocking {
        album("MPREb_1")
        assertEquals(listOf("pa MPREb_1 +"), segni { db.preferiti().aggiungiAlbum(PreferitoAlbum("MPREb_1", 1)) })
    }

    @Test fun preferitiAggiungiAlbumTutti() = runBlocking {
        album("MPREb_1", "MPREb_2")
        assertEquals(listOf("pa MPREb_1 +", "pa MPREb_2 +"),
            segni { db.preferiti().aggiungiAlbumTutti(listOf(PreferitoAlbum("MPREb_1", 1), PreferitoAlbum("MPREb_2", 1))) })
    }

    @Test fun preferitiTogliAlbum() = runBlocking {
        album("MPREb_1")
        db.preferiti().aggiungiAlbum(PreferitoAlbum("MPREb_1", 1))
        assertEquals(listOf("pa MPREb_1 -"), segni { db.preferiti().togliAlbum("MPREb_1") })
    }

    // ------------------------------------------------------------ artisti seguiti (v6)

    private fun artista(id: String, nome: String = "Salmo") = ArtistaSeguito(id, nome, null, 1)

    @Test fun preferitiSegui() {
        assertEquals(listOf("ar UC1 +"), segni { db.preferiti().segui(artista("UC1")) })
        // Seguirlo di nuovo (upsert) con la foto nuova: lo stesso segno, aggiornato.
        assertEquals(listOf("ar UC1 +"), segni { db.preferiti().segui(artista("UC1").copy(copertina = "https://x.invalid/a.jpg")) })
    }

    @Test fun preferitiSmettiDiSeguire() = runBlocking {
        db.preferiti().segui(artista("UC1"))
        assertEquals(listOf("ar UC1 -"), segni { db.preferiti().smettiDiSeguire("UC1") })
        nessuno { db.preferiti().smettiDiSeguire("UC1") }
    }

    @Test fun copiaArtistiSeguiti() = runBlocking {
        assertEquals(listOf("ar UC1 +", "ar UC2 +"), segni { db.copia().mettiArtistiSeguiti(listOf(artista("UC1"), artista("UC2", "Lazza"))) })
        assertEquals(listOf("ar UC1 -", "ar UC2 -"), segni { db.copia().svuotaArtistiSeguiti() })
    }

    // ------------------------------------------------------------ fissate in cima e ordini personalizzati (v7)

    @Test fun preferitiFissaETogliFissata() = runBlocking {
        assertEquals(listOf("fi pl:p:1:1 +"), segni { db.preferiti().fissa(Fissata("pl:p:1:1", 5)) })
        assertEquals(listOf("fi pl:p:1:1 -"), segni { db.preferiti().togliFissata("pl:p:1:1") })
        nessuno { db.preferiti().togliFissata("pl:p:1:1") }
    }

    @Test fun preferitiSalvaOrdineETogliOrdine() = runBlocking {
        assertEquals(listOf("or preferiti +"), segni { db.preferiti().salvaOrdine(OrdinePersonale("preferiti", "yt:id1${s}yt:id2", 5)) })
        // Un riordino nuovo (upsert): lo stesso segno, aggiornato.
        assertEquals(listOf("or preferiti +"), segni { db.preferiti().salvaOrdine(OrdinePersonale("preferiti", "yt:id2${s}yt:id1", 6)) })
        assertEquals(listOf("or preferiti -"), segni { db.preferiti().togliOrdine("preferiti") })
    }

    @Test fun copiaFissateEOrdini() = runBlocking {
        assertEquals(listOf("fi pa:A +", "fi pl:B +"), segni { db.copia().mettiFissate(listOf(Fissata("pa:A", 1), Fissata("pl:B", 2))) })
        assertEquals(listOf("fi pa:A -", "fi pl:B -"), segni { db.copia().svuotaFissate() })
        assertEquals(listOf("or preferiti +"), segni { db.copia().mettiOrdiniPersonali(listOf(OrdinePersonale("preferiti", "yt:id1", 1))) })
        assertEquals(listOf("or preferiti -"), segni { db.copia().svuotaOrdiniPersonali() })
    }

    // ------------------------------------------------------------ playlist

    @Test fun playlistCrea() = runBlocking {
        var id = 0L
        val fatti = segni { id = db.playlist().crea(PlaylistEntita(nome = "Sera", origine = "fonoteca", creataIl = 123, modificataIl = 123)) }
        // Il codice lo scrive il database, con la regola della migrazione (ora di creazione e numero).
        assertEquals("p:123:$id", uid(id))
        assertEquals(listOf("pl p:123:$id +"), fatti)
        assertEquals("il numero restituito da Room è quello della playlist", "Sera", db.copia().playlist().single().nome)
        // Importata o seguita: "ext:" più idEsterno; una seconda con lo stesso idEsterno non urta la prima.
        val a = db.playlist().crea(PlaylistEntita(nome = "A", origine = "spotify", creataIl = 5, modificataIl = 5, idEsterno = "spotify:zip:A"))
        val b = db.playlist().crea(PlaylistEntita(nome = "A", origine = "spotify", creataIl = 6, modificataIl = 6, idEsterno = "spotify:zip:A"))
        assertEquals(listOf("ext:spotify:zip:A", "p:6:$b"), listOf(uid(a), uid(b)))
    }

    @Test fun playlistRinomina() = runBlocking {
        val id = playlist()
        assertEquals(listOf("pl ${uid(id)} +"), segni { db.playlist().rinomina(id, "Notte", 200) })
        nessuno { db.playlist().rinomina(id, "Notte", 300) }
    }

    @Test fun playlistCambiaCopertina() = runBlocking {
        val id = playlist()
        assertEquals(listOf("pl ${uid(id)} +"), segni { db.playlist().cambiaCopertina(id, "file:/x.jpg", 200) })
    }

    @Test fun playlistImmagineOriginale() = runBlocking {
        val id = playlist(seguita = true, idEsterno = "sc:pl:1")
        assertEquals(listOf("pl ext:sc:pl:1 +"), segni { db.playlist().immagineOriginale(id, "https://x/1.jpg") })
        nessuno { db.playlist().immagineOriginale(id, "https://x/1.jpg") }
    }

    @Test fun playlistTocca() = runBlocking {
        val id = playlist()
        nessuno { db.playlist().tocca(id, 999) }
        nessuno { db.playlistViste().tocca(id, 1000) }
    }

    @Test fun playlistEliminaLasciaSoloIlSuoSegnoConIDati() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2, 3)
        db.playlist().cambiaCopertina(id, "file:/x.jpg", 5)
        val u = uid(id)
        assertEquals(listOf("pl $u -"), segni { db.playlist().elimina(id) })
        assertEquals("i segni dei brani e dell'ordine restano come sono (contratto della Z1)",
            listOf("op $u", "pl $u", "vp $u${s}yt:id1", "vp $u${s}yt:id2", "vp $u${s}yt:id3"),
            db.allineamento().segniDopo(-1, 100).filter { it.chiave.startsWith(u) }.map { "${it.tipo} ${it.chiave}" }.sorted())
        assertEquals("l'ordine non ancora fissato si fissa prima della cancellazione, senza cambiare versione",
            "yt:id1${s}yt:id2${s}yt:id3", db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, u)!!.valore)
        val dati = DatiPlaylist.daValore(db.allineamento().segno(TipoElemento.PLAYLIST.codice, u)!!.valore!!)
        assertEquals("l'immagine scelta a mano non porta il percorso locale",
            DatiPlaylist("Sera", "fonoteca", false, null, null, DatiPlaylist.SCELTA_A_MANO, 100), dati)
    }

    @Test fun playlistEliminaDaSoundCloud() = runBlocking {
        val a = playlist("A", true, "sc:pl:1", 1)
        playlist("B", true, "spotify:playlist:2", 2)
        assertEquals(listOf("pl ${uid(a)} -"), segni { db.playlist().eliminaDaSoundCloud() })
        assertEquals(DatiPlaylist("A", "fonoteca", true, null, "sc:pl:1", null, 100),
            DatiPlaylist.daValore(db.allineamento().segno(TipoElemento.PLAYLIST.codice, "ext:sc:pl:1")!!.valore!!))
    }

    @Test fun playlistInserisciVoci() = runBlocking {
        val id = playlist()
        val u = uid(id)
        assertEquals(listOf("op $u +", "vp $u${s}yt:id1 +", "vp $u${s}yt:id2 +"),
            segni { db.playlist().inserisciVoci(listOf(VocePlaylist(id, 0, "yt:id1"), VocePlaylist(id, 1, "yt:id2"))) })
    }

    @Test fun playlistSeguitaSoloOrdine() = runBlocking {
        val id = playlist("Seguita", true, "spotify:playlist:9")
        assertEquals(listOf("op ext:spotify:playlist:9 +"),
            segni { db.playlist().inserisciVoci(listOf(VocePlaylist(id, 0, "yt:id1"), VocePlaylist(id, 1, "yt:id2"))) })
        assertEquals(listOf("op ext:spotify:playlist:9 +"), segni { db.playlist().impostaBrani(id, listOf("yt:id3"), 5) })
    }

    @Test fun playlistSvuota() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2)
        val u = uid(id)
        assertEquals(listOf("op $u +", "vp $u${s}yt:id1 -", "vp $u${s}yt:id2 -"), segni { db.playlist().svuota(id) })
    }

    @Test fun playlistImpostaBrani() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2)
        val u = uid(id)
        // Riscrive tutto: i brani che restano tornano presenti con un segno nuovo (per le importazioni).
        assertEquals(listOf("op $u +", "vp $u${s}yt:id1 -", "vp $u${s}yt:id2 +", "vp $u${s}yt:id3 +"),
            segni { db.playlist().impostaBrani(id, listOf("yt:id2", "yt:id3"), 5) })
    }

    @Test fun playlistTogliVoceSoloSeNonNeRestaUnAltraCopia() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2, 1)
        val u = uid(id)
        assertEquals("resta l'altra copia di yt:id1: cambia solo l'ordine", listOf("op $u +"), segni { db.playlist().togliVoce(id, 0) })
        assertEquals(listOf("op $u +", "vp $u${s}yt:id1 -"), segni { db.playlist().togliVoce(id, 2) })
    }

    @Test fun playlistSpostaVoce() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2)
        assertEquals(listOf("op ${uid(id)} +"), segni { db.playlist().spostaVoce(id, 1, 5) })
    }

    /** Riordina e Togli (2.2): segnano solo il brano davvero tolto e l'ordine; i brani che restano non si toccano. */
    @Test fun playlistRiordina() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2, 3, 4)
        val u = uid(id)
        val prima = db.allineamento().segno(TipoElemento.VOCE_PLAYLIST.codice, "$u${s}yt:id1")!!
        assertEquals(listOf("op $u +", "vp $u${s}yt:id2 -"), segni { db.playlist().riordina(id, listOf("yt:id4", "yt:id1", "yt:id3"), 7) })
        assertEquals(listOf("yt:id4", "yt:id1", "yt:id3"), db.playlist().voci(id).map { it.chiaveBrano })
        assertEquals(listOf(0, 1, 2), db.playlist().voci(id).map { it.posizione })
        assertEquals("il segno di un brano rimasto non cambia", prima, db.allineamento().segno(TipoElemento.VOCE_PLAYLIST.codice, "$u${s}yt:id1"))
        assertEquals(7L, db.copia().playlist().single().modificataIl)
    }

    /** Lo stesso risultato di impostaBrani in ogni caso: doppioni, brani nuovi, lista vuota. */
    @Test fun riordinaFaQuelloCheFacevaImpostaBrani() = runBlocking {
        val casi = listOf(
            listOf(1, 2, 3) to listOf(3, 2, 1), listOf(1, 1, 2) to listOf(2, 1), listOf(1, 2, 1, 2) to listOf(2, 1, 1),
            listOf(1, 2) to listOf(2, 5, 1), listOf(1, 2, 3) to emptyList(), emptyList<Int>() to listOf(4, 4),
            (1..9).toList() to listOf(9) + (1..8).toList(),
        )
        for ((prima, dopo) in casi) {
            val a = playlist("A", false, null, *prima.toIntArray())
            val b = playlist("B", false, null, *prima.toIntArray())
            val chiavi = dopo.map { "yt:id$it" }
            db.playlist().impostaBrani(a, chiavi, 1)
            db.playlist().riordina(b, chiavi, 1)
            assertEquals("$prima -> $dopo", db.playlist().voci(a).map { it.posizione to it.chiaveBrano }, db.playlist().voci(b).map { it.posizione to it.chiaveBrano })
        }
    }

    @Test fun libreriaRiordinaETogliUsanoLaFunzioneNuova() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2, 3)
        val u = uid(id)
        val libreria = Libreria(db, this, cartella.root) { false }
        val tolti = segni { libreria.togliDaPlaylist(id, listOf("yt:id1", "yt:id2", "yt:id3"), "yt:id2").join() }
        assertEquals(listOf("op $u +", "vp $u${s}yt:id2 -"), tolti)
        assertEquals(listOf("op $u +"), segni { libreria.riordina(id, listOf("yt:id3", "yt:id1")).join() })
        assertEquals(listOf("yt:id3", "yt:id1"), db.playlist().voci(id).map { it.chiaveBrano })
    }

    @Test fun playlistVisteInserisciVoci() = runBlocking {
        val id = playlist()
        assertEquals(listOf("op ${uid(id)} +", "vp ${uid(id)}${s}yt:id1 +"), segni { db.playlistViste().inserisciVoci(listOf(VocePlaylist(id, 0, "yt:id1"))) })
    }

    @Test fun playlistVisteAggiungiInFondo() = runBlocking {
        val id = playlist("Sera", false, null, 1)
        val u = uid(id)
        assertEquals(listOf("op $u +", "vp $u${s}yt:id2 +", "vp $u${s}yt:id3 +"),
            segni { db.playlistViste().aggiungiInFondo(id, listOf("yt:id1", "yt:id2", "yt:id3"), 5) })
    }

    // ------------------------------------------------------------ ascolti e abbinamenti

    // Un ascolto nuovo non scrive segni: la tabella ascolti è già il suo registro e si legge con ascoltiDopo.
    @Test fun ascoltiRegistra() = runBlocking {
        nessuno { db.ascolti().registra(Ascolto(chiaveBrano = "yt:id1", inizio = 500, secondi = 60, saltato = false)) }
        assertEquals(listOf("yt:id1" to 500L), db.allineamento().ascoltiDopo(0, 10).map { it.chiaveBrano to it.inizio })
    }

    @Test fun ascoltiRegistraTutti() = runBlocking {
        nessuno {
            db.ascolti().registraTutti(listOf(Ascolto(chiaveBrano = "yt:id1", inizio = 1, secondi = 6, saltato = true),
                Ascolto(chiaveBrano = "yt:id2", inizio = 2, secondi = 60, saltato = false)))
        }
        val tutti = db.allineamento().ascoltiDopo(0, 10)
        assertEquals(listOf("yt:id1", "yt:id2"), tutti.map { it.chiaveBrano })
        assertEquals(listOf("yt:id2"), db.allineamento().ascoltiDopo(tutti.first().id, 10).map { it.chiaveBrano })
    }

    /** Nessun DAO cambia o cancella un ascolto, ma se succede (SQL a mano, versioni future) il segno c'è. */
    @Test fun ascoltiCambiatiOCancellatiConSqlSegnano() = runBlocking {
        db.ascolti().registra(Ascolto(chiaveBrano = "yt:id1", inizio = 500, secondi = 60, saltato = false))
        assertEquals(listOf("as yt:id1${s}500 +"), segni { sql("UPDATE ascolti SET secondi = 61") })
        assertEquals(listOf("as yt:id1${s}500 -"), segni { sql("DELETE FROM ascolti") })
    }

    private fun abbinamento(k: String, esito: String = "CERTO") = AbbinamentoSpotify(k, "T", "A", "yt:id1", esito, 1.0, 1)

    @Test fun abbinamentiSalvaTutti() {
        assertEquals(listOf("sp s1 +", "sp s2 +"), segni { db.abbinamenti().salvaTutti(listOf(abbinamento("s1"), abbinamento("s2"))) })
        assertEquals(listOf("sp s1 +"), segni { db.abbinamenti().salvaTutti(listOf(abbinamento("s1", "INCERTO"))) })
    }

    @Test fun abbinamentiCambiaEsito() = runBlocking {
        db.abbinamenti().salvaTutti(listOf(abbinamento("s1", "INCERTO")))
        assertEquals(listOf("sp s1 +"), segni { db.abbinamenti().cambiaEsito("s1", "SCARTATO") })
    }

    @Test fun abbinamentiDimenticaNonTrovati() = runBlocking {
        db.abbinamenti().salvaTutti(listOf(abbinamento("s1"), abbinamento("s2", "NESSUNO")))
        assertEquals(listOf("sp s2 -"), segni { db.abbinamenti().dimenticaNonTrovati() })
    }

    // ------------------------------------------------------------ ripristino della copia

    @Test fun copiaMettiBraniAlbumCatalogo() {
        nessuno { db.copia().metti(listOf(branoDiProva(20))) }
        nessuno { db.copia().mettiAlbum(listOf(AlbumEntita("MPREb_9", "A", null, null, null, null, null))) }
        nessuno { db.copia().mettiCatalogo(listOf(VoceCatalogo(fnt = 9, chiaveBrano = "yt:id1", archiviatoIl = 1))) }
    }

    @Test fun copiaMettiPlaylistEVoci() {
        // Una copia della 0.9.0, senza uid: il codice è lo stesso che la migrazione dà alla playlist di partenza.
        assertEquals(listOf("pl p:300:7 +"), segni { db.copia().mettiPlaylist(listOf(PlaylistEntita(7, "Sera", "fonoteca", 300, 400))) })
        assertEquals(listOf("pl u-1 +"), segni { db.copia().mettiPlaylist(listOf(PlaylistEntita(8, "Con codice", "fonoteca", 1, 1, uid = "u-1"))) })
        assertEquals(listOf("op p:300:7 +", "vp p:300:7${s}yt:id1 +"), segni { db.copia().mettiVociPlaylist(listOf(VocePlaylist(7, 0, "yt:id1"))) })
    }

    @Test fun copiaMettiPreferiti() = runBlocking {
        album("MPREb_1")
        assertEquals(listOf("pb yt:id1 +"), segni { db.copia().mettiPreferitiBrani(listOf(PreferitoBrano("yt:id1", 1))) })
        assertEquals(listOf("pa MPREb_1 +"), segni { db.copia().mettiPreferitiAlbum(listOf(PreferitoAlbum("MPREb_1", 1))) })
    }

    @Test fun copiaMettiAscoltiEAbbinamenti() = runBlocking {
        // Come gli ascolti nuovi: niente segno, si leggono con ascoltiDopo.
        nessuno { db.copia().mettiAscolti(listOf(Ascolto(chiaveBrano = "yt:id1", inizio = 9, secondi = 1, saltato = true))) }
        db.abbinamenti().salvaTutti(listOf(abbinamento("s1")))
        // INSERT OR REPLACE di Room sopra un abbinamento e un segno che ci sono già.
        assertEquals(listOf("sp s1 +"), segni { db.copia().mettiAbbinamenti(listOf(abbinamento("s1", "INCERTO"))) })
    }

    // ------------------------------------------------------------ allineamento

    @Test fun allineamentoScrittureSenzaSegni() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2)
        val u = uid(id)
        nessuno { db.allineamento().scriviValore(TipoElemento.ORDINE_PLAYLIST.codice, u, "x") }
        nessuno { db.allineamento().segnaInviato() }
        nessuno { db.allineamento().impostaApplica(true) }
        // Con l'interruttore acceso nessun innesco segna, ma il codice delle playlist nuove si scrive lo stesso.
        var nuova = 0L
        nessuno {
            db.preferiti().aggiungiBrano(PreferitoBrano("yt:id3", 1))
            nuova = playlist("Ricevuta", false, null, 3)
            db.playlist().elimina(id)
        }
        assertEquals("p:100:$nuova", uid(nuova))
        nessuno { db.allineamento().impostaApplica(false) }
        assertEquals(listOf("pb yt:id3 -"), segni { db.preferiti().togliBrano("yt:id3") })
    }

    @Test fun allineamentoCambiaDispositivo() = runBlocking {
        db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1))
        val prima = db.allineamento().stato()!!.dispositivo
        // Non segna niente: cambia solo il codice dei segni da qui in poi, quelli già scritti tengono il loro.
        nessuno { db.allineamento().cambiaDispositivo("0f1e2d3c4b5a69788796a5b4c3d2e1f0") }
        assertEquals("0f1e2d3c4b5a69788796a5b4c3d2e1f0", db.allineamento().stato()!!.dispositivo)
        assertEquals(prima, db.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:id1")!!.dispositivo)
        assertEquals(listOf("pb yt:id2 +"), segni { db.preferiti().aggiungiBrano(PreferitoBrano("yt:id2", 2)) })
        assertEquals("0f1e2d3c4b5a69788796a5b4c3d2e1f0", db.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:id2")!!.dispositivo)
    }

    @Test fun allineamentoFissaOrdini() = runBlocking {
        val id = playlist("Sera", false, null, 3, 1, 2)
        val u = uid(id)
        assertNull(db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, u)!!.valore)
        nessuno { db.allineamento().fissaOrdini() }
        assertEquals("yt:id3${s}yt:id1${s}yt:id2", db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, u)!!.valore)
    }

    /**
     * Finché l'ordine di una playlist non è partito (valore vuoto e numero oltre [StatoAllineamento.inviato]) i cambi
     * di voce non lo rinumerano: si legge comunque dalle voci di quel momento. Dopo [AllineamentoDao.daInviare] sì.
     */
    @Test fun allineamentoOrdineNonInviatoNonSiRinumera() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2)
        val u = uid(id)
        val prima = db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, u)!!.numero
        db.playlistViste().aggiungiInFondo(id, listOf("yt:id3"), 9)
        db.playlist().spostaVoce(id, 0, 7)
        assertEquals(prima, db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, u)!!.numero)
        val partiti = db.allineamento().daInviare(0, 10_000)
        assertEquals(db.allineamento().stato()!!.contatore, db.allineamento().stato()!!.inviato)
        assertTrue(partiti.any { it.tipo == TipoElemento.ORDINE_PLAYLIST.codice && it.chiave == u })
        db.playlist().togliVoce(id, 7)
        assertTrue(db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, u)!!.numero > prima)
    }

    @Test fun allineamentoDaInviareSegnaInviato() = runBlocking {
        db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1))
        val stato = db.allineamento().stato()!!
        assertTrue(stato.inviato < stato.contatore)
        assertEquals(listOf("pb yt:id1"), db.allineamento().daInviare(stato.contatore - 1, 10).map { "${it.tipo} ${it.chiave}" })
        assertEquals(stato.contatore, db.allineamento().stato()!!.inviato)
    }

    @Test fun scriviRicevutiSenzaSegniEFissaGliOrdini() = runBlocking {
        val id = playlist("Sera", false, null, 1, 2)
        val u = uid(id)
        nessuno { db.scriviRicevuti { db.playlistViste().aggiungiInFondo(id, listOf("yt:id5"), 9) } }
        assertEquals("l'ordine fissato prima delle voci ricevute", "yt:id1${s}yt:id2", db.allineamento().segno(TipoElemento.ORDINE_PLAYLIST.codice, u)!!.valore)
        assertEquals(false, db.allineamento().stato()!!.applica)
        // Se la scrittura fallisce, l'interruttore resta spento: la transazione torna indietro tutta.
        runCatching { db.scriviRicevuti { error("rotto") } }
        assertEquals(false, db.allineamento().stato()!!.applica)
    }

    /**
     * Le scritture del motore (Z4): i dispositivi e l'orologio non lasciano segni; quelle delle tabelle allineate li
     * lascerebbero come le scritture dell'app, perciò il motore le fa sempre dentro [scriviRicevuti]; cambiaImpostazione
     * (l'aggancio delle Preferenze) segna solo se il valore cambia.
     */
    @Test fun allineamentoScrittureDelMotore() = runBlocking {
        val a = db.allineamento()
        nessuno { a.portaOrologio(5) }
        nessuno { a.aggiungiDispositivo(DispositivoAllineato(id = "t", nome = "Telefono", tipo = "telefono", abbinatoIl = 1)) }
        nessuno { a.segnaRicevuto("t", 4, 3, 2) }
        nessuno { a.segnaPrimaUnione("t", 6) }
        nessuno { a.segnaAllineato("t", 7) }
        assertEquals(DispositivoAllineato("t", "Telefono", "telefono", 1, 4, 3, 6, 7), a.dispositivo("t"))

        val id = playlist("Sera", false, null, 1, 2)
        val p = a.playlist(uid(id))!!
        db.preferiti().salvaAlbum(AlbumEntita("MPREb_1", "A", null, null, null, null, null))
        db.ascolti().registra(Ascolto(chiaveBrano = "yt:id1", inizio = 50, secondi = 10, saltato = false))
        db.copia().mettiAbbinamenti(listOf(AbbinamentoSpotify("s1", "T", "A", "yt:id1", "CERTO", 0.9, 1)))
        val ascolto = "as yt:id1${s}50"
        nessuno {
            db.scriviRicevuti {
                a.mettiPreferitoBrano(PreferitoBrano("yt:id2", 1))
                a.mettiPreferitoAlbum(PreferitoAlbum("MPREb_1", 1))
                a.aggiornaPlaylist(p.copy(nome = "Notte"))
                a.togliAbbinamento("s1")
                a.cambiaAscolto("yt:id1", 50, 20, true)
                a.mettiAscolto(Ascolto(chiaveBrano = "yt:id3", inizio = 60, secondi = 10, saltato = false))
                a.togliAscolto("yt:id3", 60)
                a.scriviImpostazione(ImpostazioniAllineate("radio", "x"))
                a.togliImpostazione("radio")
            }
        }
        assertEquals(listOf("pb yt:id3 +"), segni { a.mettiPreferitoBrano(PreferitoBrano("yt:id3", 1)) })
        assertEquals(listOf("pl ${uid(id)} +"), segni { a.aggiornaPlaylist(p.copy(nome = "Alba")) })
        assertEquals(listOf("$ascolto +"), segni { a.cambiaAscolto("yt:id1", 50, 30, false) })
        assertEquals(listOf("$ascolto -"), segni { a.togliAscolto("yt:id1", 50) })
        assertEquals(listOf("im audio +"), segni { a.cambiaImpostazione("audio", "{}") })
        nessuno { a.cambiaImpostazione("audio", "{}") }
        assertEquals(listOf("im audio -"), segni { a.togliImpostazione("audio") })
    }

    @Test fun impostazioniAllineateSegnanoIlGruppo() = runBlocking {
        assertEquals(listOf("im aspetto +"), segni { sql("INSERT INTO allinea_impostazioni VALUES ('aspetto', 'scuro')") })
        assertEquals(listOf("im aspetto +"), segni { sql("UPDATE allinea_impostazioni SET valore = 'chiaro'") })
    }

    // ------------------------------------------------------------ orologio e numeri

    @Test fun orologioIbridoENumeriTuttiDiversi() = runBlocking {
        val futuro = System.currentTimeMillis() + 1_000_000_000L
        sql("UPDATE allinea_stato SET orologio = $futuro")
        db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1))
        db.preferiti().aggiungiBrano(PreferitoBrano("yt:id2", 1))
        assertEquals("ultima ora più uno, anche con l'orologio del dispositivo indietro", futuro + 1,
            db.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:id1")!!.ora)
        assertEquals(futuro + 2, db.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:id2")!!.ora)
        playlist("Sera", false, null, 1, 2, 3)
        val tutti = db.allineamento().segniDopo(0, 10_000)
        assertEquals(tutti.size, tutti.map { it.numero }.toSet().size)
        assertEquals(db.allineamento().stato()!!.contatore, tutti.maxOf { it.numero })
        val adesso = System.currentTimeMillis()
        sql("UPDATE allinea_stato SET orologio = 0")
        db.preferiti().togliBrano("yt:id1")
        val ora = db.allineamento().segno(TipoElemento.PREFERITO_BRANO.codice, "yt:id1")!!.ora
        assertTrue("ora del dispositivo in millisecondi: $ora", ora in (adesso - 5_000)..(adesso + 5_000))
    }

    // ------------------------------------------------------------ nessuna funzione senza prova

    /**
     * Ogni funzione dei DAO è qui sotto, fra quelle che scrivono (con la loro prova sopra) o fra quelle che leggono.
     * Una funzione nuova fa fallire questa prova finché non si decide dove sta e, se scrive, che segno lascia.
     */
    @Test fun ogniFunzioneDeiDaoHaLaSuaProva() {
        val scrivono = mapOf<KClass<*>, String>(
            BraniDao::class to "salva salvaTutti inserisciSeMancano impostaLoudness",
            CatalogoDao::class to "inserisci registraFile segnaRimosso archivia riattiva inserisciTutte riattivaTutti archiviaTutti",
            PlaylistDao::class to "crea rinomina elimina cambiaCopertina immagineOriginale svuota inserisciVoci impostaBrani tocca " +
                "togliVoce spostaVoce riordina eliminaDaSoundCloud " +
                // salvaSeguita (S2) è crea più inserisciVoci in una transazione: i segni sono i loro, provati qui sopra;
                // il viaggio fra telefono e PC è in SalvaPlaylistAllineamentoTest.
                "salvaSeguita",
            CodaDao::class to "svuota inserisci sostituisci",
            AscoltiDao::class to "registra registraTutti",
            PreferitiDao::class to "salvaAlbum aggiungiBrano aggiungiBrani aggiungiAlbumTutti togliBrano aggiungiAlbum togliAlbum " +
                "segui smettiDiSeguire fissa togliFissata salvaOrdine togliOrdine",
            PlaylistVisteDao::class to "inserisciVoci tocca aggiungiInFondo",
            AbbinamentiDao::class to "salvaTutti cambiaEsito dimenticaNonTrovati",
            CopiaDao::class to "metti mettiAlbum mettiCatalogo mettiPlaylist mettiVociPlaylist mettiPreferitiBrani mettiPreferitiAlbum " +
                "mettiAscolti mettiAbbinamenti svuotaAbbinamenti svuotaAscolti svuotaPreferitiBrani svuotaPreferitiAlbum svuotaPlaylist togliVociDiPlaylist " +
                "mettiArtistiSeguiti svuotaArtistiSeguiti mettiFissate svuotaFissate mettiOrdiniPersonali svuotaOrdiniPersonali",
            // scriviSegni, togliSegno, impostaContatore e orologioOltreISegni scrivono i segni stessi (copia di sicurezza, Z3):
            // le prove sono in CopiaAllineamentoTest.
            AllineamentoDao::class to "impostaApplica scriviValore fissaOrdini segnaInviato daInviare scriviSegni togliSegno " +
                "impostaContatore orologioOltreISegni cambiaDispositivo portaOrologio aggiungiDispositivo segnaRicevuto segnaPrimaUnione " +
                "segnaAllineato aggiornaPlaylist mettiPreferitoBrano mettiPreferitoAlbum togliAbbinamento cambiaAscolto " +
                "togliAscolto mettiAscolto scriviImpostazione togliImpostazione cambiaImpostazione",
        )
        val leggono = mapOf<KClass<*>, String>(
            BraniDao::class to "trova",
            CatalogoDao::class to "ultimoFnt voceDi voceFlusso daScaricare quantiInAttesa quantiScaricati vociDi vociAttive archiviati " +
                "byteOccupati perTitolo perArtista perDataAggiunta cercaInLibreria artisti album",
            PlaylistDao::class to "tutte copertina voci perIdEsterno osservaPerIdEsterno daLinkSpotify",
            CodaDao::class to "voci",
            AscoltiDao::class to "quanti piuAscoltati artistiPiuAscoltati recenti maiAscoltatiEsclusi riscoperte",
            PreferitiDao::class to "album branoPreferito brani albumPreferito albumPreferiti artistaSeguito artistiSeguiti " +
                "fissate fissateAdesso uidPlaylist idAlbumPreferiti uidDellaPlaylist ordine quandoPreferiti",
            PlaylistVisteDao::class to "tutte brani playlist ultimaPosizione presenti inOrdine conBrano",
            AbbinamentiDao::class to "di fatti incerti nonTrovati quanti nonTrovatiPrima cercatiDal daControllare suSoundCloud",
            CopiaDao::class to "brani album catalogo playlist vociPlaylist preferitiBrani preferitiAlbum ascolti abbinamenti contenutiPersonali numeriCatalogo chiaviCatalogo artistiSeguiti " +
                "fissate ordiniPersonali",
            AllineamentoDao::class to "stato segno segniDopo ascoltiDopo tutti impostazioni senzaValore braniInOrdine " +
                "dispositivo ultimoAscolto brani braniPresenti album albumPresenti playlist ascoltiDi impostazione " +
                // ultimoSegnoMio (Z4t): la prova è in CicloTelefonoTest (avviso senza eco).
                "ultimoSegnoMio " +
                // dispositiviOsservati e quanteNovita (Z8): le prove sono in RegiaAllineamentoTest (righe di stato) e
                // MotoreAvanzamentoTest ("Allineo… n di m").
                "dispositiviOsservati quanteNovita",
        )
        assertEquals("tutti i DAO di FonotecaDb", FonotecaDb::class.java.declaredMethods
            .filter { java.lang.reflect.Modifier.isAbstract(it.modifiers) }.map { it.returnType.kotlin }.toSet(), scrivono.keys)
        for ((dao, nomi) in scrivono) {
            val dichiarate = dao.java.declaredMethods.map { it.name }.filterNot { '$' in it }.toSet()
            val conosciute = (nomi.split(' ') + leggono.getValue(dao).split(' ')).toSet()
            assertEquals("${dao.simpleName}: funzioni senza prova o sparite", dichiarate, conosciute)
        }
    }
}
