package it.fonoteca.dati

import androidx.room.useWriterConnection
import it.fonoteca.allineamento.ChiaveElemento
import it.fonoteca.allineamento.GRUPPI_IMPOSTAZIONI
import it.fonoteca.allineamento.PREFISSO_ESTERNO
import it.fonoteca.allineamento.PlaylistVista
import it.fonoteca.allineamento.SEPARATORE_ALLINEAMENTO
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.Valore
import it.fonoteca.allineamento.chiaveAscolto
import it.fonoteca.allineamento.chiaveVoce
import it.fonoteca.allineamento.impronta
import it.fonoteca.allineamento.vista
import kotlinx.coroutines.runBlocking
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
 * Le due metà dell'allineamento parlano lo stesso vocabolario (fetta Z2u): i segni che gli inneschi scrivono sul
 * database vero (SQLite incluso, come sul PC) si leggono con le funzioni delle regole (Z1) senza traduzioni nella prova,
 * e due database con gli stessi contenuti, scritti in modi diversi, danno la stessa impronta.
 */
class RegoleSulDatabaseTest {
    @get:Rule val cartella = TemporaryFolder()
    private val aperti = mutableListOf<FonotecaDb>()

    @After fun chiudi() = aperti.forEach { it.close() }

    private fun nuovo(nome: String): FonotecaDb = apriDatabasePc(cartella.root.resolve("$nome.db")).also { db ->
        aperti += db
        runBlocking { db.brani().salvaTutti((1..9).map(::branoDiProva)) }
    }

    private suspend fun FonotecaDb.sql(testo: String) = useWriterConnection { t -> t.usePrepared(testo) { it.step() } }
    private suspend fun FonotecaDb.uid(id: Long) = copia().playlist().first { it.id == id }.uid!!
    private suspend fun FonotecaDb.voci(id: Long, vararg brani: Int) =
        playlist().inserisciVoci(brani.mapIndexed { i, n -> VocePlaylist(id, i, "yt:id$n") })
    private fun abbinamento(esito: String) = AbbinamentoSpotify("spotify:track:1", "T", "A", "yt:id1", esito, 0.9, 77)

    @Test fun ogniTipoScrittoDagliInneschiSiLeggeConLeRegole() = runBlocking {
        val db = nuovo("tipi")
        db.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1))
        db.preferiti().salvaAlbum(AlbumEntita("MPREb_1", "A", null, null, null, null, null))
        db.preferiti().aggiungiAlbum(PreferitoAlbum("MPREb_1", 1))
        val sera = db.playlist().crea(PlaylistEntita(nome = "Sera", origine = "fonoteca", creataIl = 10, modificataIl = 10))
        db.voci(sera, 1, 2, 3)
        val seguita = db.playlist().crea(PlaylistEntita(nome = "Seguita", origine = "soundcloud", creataIl = 20, modificataIl = 20,
            seguita = true, idEsterno = "sc:pl:1"))
        db.voci(seguita, 4, 5)
        val via = db.playlist().crea(PlaylistEntita(nome = "Via", origine = "fonoteca", creataIl = 30, modificataIl = 30, copertina = "file:/v.jpg"))
        db.voci(via, 6, 7)
        val datiVia = DatiPlaylist.di(db.copia().playlist().first { it.id == via }).comeValore()
        val uidVia = db.uid(via)
        db.playlist().elimina(via)
        db.ascolti().registra(Ascolto(chiaveBrano = "yt:id1", inizio = 500, secondi = 60, saltato = false))
        db.sql("UPDATE ascolti SET secondi = 61")
        db.abbinamenti().salvaTutti(listOf(abbinamento("CERTO")))
        db.sql("INSERT INTO allinea_impostazioni VALUES ('aspetto', 'scuro')")
        db.preferiti().segui(ArtistaSeguito("UCsalmo", "Salmo", null, 1))
        db.preferiti().fissa(Fissata("pa:MPREb_1", 2))
        db.preferiti().salvaOrdine(OrdinePersonale("preferiti", "yt:id1", 3))

        // Ogni riga scritta dal database ha un tipo che le regole conoscono, e ci sono tutti i tipi.
        val righe = db.allineamento().tutti()
        val segni = righe.map { requireNotNull(it.comeSegno()) { "tipo sconosciuto alle regole: ${it.tipo}" } }
        assertEquals(TipoElemento.entries.toSet(), segni.map { it.tipo }.toSet())
        // Le chiavi sono quelle che fanno le funzioni delle regole, carattere per carattere.
        val chiavi = segni.map { it.id }.toSet()
        val uidSera = db.uid(sera)
        for (n in 1..3) assertTrue(ChiaveElemento(TipoElemento.VOCE_PLAYLIST, chiaveVoce(uidSera, "yt:id$n")) in chiavi)
        assertTrue(ChiaveElemento(TipoElemento.ASCOLTO, chiaveAscolto("yt:id1", 500)) in chiavi)
        assertTrue(ChiaveElemento(TipoElemento.PLAYLIST, PREFISSO_ESTERNO + "sc:pl:1") in chiavi)
        assertFalse("le seguite non hanno voci", segni.any { it.tipo == TipoElemento.VOCE_PLAYLIST && it.chiave.startsWith(PREFISSO_ESTERNO) })
        // I valori scritti nelle righe: la playlist cancellata con i suoi dati, il suo ordine fissato.
        val cancellata = segni.single { it.tipo == TipoElemento.PLAYLIST && it.chiave == uidVia }
        assertTrue(cancellata.cancellato)
        assertEquals(datiVia, cancellata.valore)
        assertEquals(Valore.Ordine(listOf("yt:id6", "yt:id7")), segni.single { it.tipo == TipoElemento.ORDINE_PLAYLIST && it.chiave == uidVia }.valore)
        // Il dispositivo della versione è quello dello stato.
        assertEquals(setOf(db.allineamento().stato()!!.dispositivo), segni.map { it.versione.dispositivo }.toSet())

        // Lo stato letto dal database: la vista è quella che si vede nell'app.
        val v = vista(db.statoAllineato())
        assertEquals(setOf("yt:id1"), v.preferitiBrani)
        assertEquals(setOf("MPREb_1"), v.preferitiAlbum)
        assertEquals(mapOf(
            uidSera to PlaylistVista(uidSera, "Sera", false, DatiPlaylist("Sera", "fonoteca", false, null, null, null, 10).comeValore().dati,
                listOf("yt:id1", "yt:id2", "yt:id3")),
            "ext:sc:pl:1" to PlaylistVista("ext:sc:pl:1", "Seguita", true,
                DatiPlaylist("Seguita", "soundcloud", true, null, "sc:pl:1", null, 20).comeValore().dati, listOf("yt:id4", "yt:id5")),
        ), v.playlist)
        assertEquals(mapOf(chiaveAscolto("yt:id1", 500) to "61${SEPARATORE_ALLINEAMENTO}0"), v.ascolti)
        assertEquals(setOf("spotify:track:1"), v.abbinamenti.keys)
        assertEquals(GRUPPI_IMPOSTAZIONI.associateWith { if (it == "aspetto") "scuro" else "" }, v.impostazioni)
        assertEquals(mapOf("UCsalmo" to ArtistaSeguito("UCsalmo", "Salmo", null, 1).comeValore().testo), v.artisti)
        assertEquals(mapOf("pa:MPREb_1" to Fissata("pa:MPREb_1", 2).comeValore().testo), v.fissate)
        assertEquals(mapOf("preferiti" to OrdinePersonale("preferiti", "yt:id1", 3).comeValore().testo), v.ordiniPersonali)
    }

    /** L'ordine "da leggere dalle voci" (valore null) e quello fissato si leggono uguali. */
    @Test fun ordineSenzaValoreEFissatoSiLeggonoUguali() = runBlocking {
        val db = nuovo("ordine")
        val id = db.playlist().crea(PlaylistEntita(nome = "Sera", origine = "fonoteca", creataIl = 1, modificataIl = 1))
        db.voci(id, 3, 1, 2)
        val chiave = ChiaveElemento(TipoElemento.ORDINE_PLAYLIST, db.uid(id))
        val prima = db.statoAllineato().getValue(chiave)
        assertEquals(null, db.allineamento().segno(chiave.tipo.codice, chiave.chiave)!!.valore)
        db.allineamento().fissaOrdini()
        assertNotNull(db.allineamento().segno(chiave.tipo.codice, chiave.chiave)!!.valore)
        assertEquals(prima, db.statoAllineato().getValue(chiave))
        assertEquals(Valore.Ordine(listOf("yt:id3", "yt:id1", "yt:id2")), prima.valore)
    }

    /**
     * Un ascolto tolto e poi aggiunto di nuovo ha la riga e un segno di cancellazione (l'aggiunta non lascia segni):
     * per le regole c'è, come nell'app (contratto di Segno).
     */
    @Test fun unAscoltoAggiuntoDiNuovoDopoLaCancellazioneCe() = runBlocking {
        val db = nuovo("ascolto")
        val ascolto = Ascolto(chiaveBrano = "yt:id1", inizio = 500, secondi = 60, saltato = false)
        db.ascolti().registra(ascolto)
        db.sql("DELETE FROM ascolti")
        val chiave = ChiaveElemento(TipoElemento.ASCOLTO, chiaveAscolto("yt:id1", 500))
        assertTrue(db.statoAllineato().getValue(chiave).cancellato)
        assertEquals(emptyMap<String, String>(), vista(db.statoAllineato()).ascolti)
        db.ascolti().registra(ascolto)
        assertTrue(db.allineamento().segno(chiave.tipo.codice, chiave.chiave)!!.cancellato)
        assertFalse(db.statoAllineato().getValue(chiave).cancellato)
        assertEquals(setOf(chiave.chiave), vista(db.statoAllineato()).ascolti.keys)
    }

    /**
     * Stessi contenuti, strade diverse: dispositivi diversi, ordine diverso, aggiunte poi tolte, la playlist rimessa
     * dalla copia invece che creata, un ascolto tolto e aggiunto di nuovo. L'impronta è la stessa; basta un secondo
     * di ascolto in più per cambiarla.
     */
    @Test fun dueDatabaseConGliStessiContenutiHannoLaStessaImpronta() = runBlocking {
        val a = nuovo("a")
        a.preferiti().aggiungiBrani(listOf(PreferitoBrano("yt:id1", 1), PreferitoBrano("yt:id2", 2)))
        val sera = a.playlist().crea(PlaylistEntita(nome = "Sera", origine = "fonoteca", creataIl = 10, modificataIl = 10))
        a.voci(sera, 1, 2, 3)
        a.ascolti().registraTutti(listOf(Ascolto(chiaveBrano = "yt:id1", inizio = 5, secondi = 30, saltato = false),
            Ascolto(chiaveBrano = "yt:id2", inizio = 6, secondi = 3, saltato = true)))
        a.abbinamenti().salvaTutti(listOf(abbinamento("CERTO")))
        a.sql("INSERT INTO allinea_impostazioni VALUES ('radio', 'misto')")

        val b = nuovo("b")
        b.sql("INSERT INTO allinea_impostazioni VALUES ('radio', 'simili')")
        b.abbinamenti().salvaTutti(listOf(abbinamento("INCERTO")))
        b.ascolti().registra(Ascolto(chiaveBrano = "yt:id2", inizio = 6, secondi = 3, saltato = true))
        b.ascolti().registra(Ascolto(chiaveBrano = "yt:id1", inizio = 5, secondi = 30, saltato = false))
        b.sql("DELETE FROM ascolti WHERE inizio = 5")
        b.ascolti().registra(Ascolto(chiaveBrano = "yt:id1", inizio = 5, secondi = 30, saltato = false))
        b.copia().mettiPlaylist(listOf(PlaylistEntita(sera, "Sera", "fonoteca", 10, 99)))
        b.voci(sera, 3, 9, 1)
        b.playlist().riordina(sera, listOf("yt:id1", "yt:id2", "yt:id3"), 100)
        b.preferiti().aggiungiBrano(PreferitoBrano("yt:id9", 1))
        b.preferiti().aggiungiBrano(PreferitoBrano("yt:id2", 2))
        b.preferiti().togliBrano("yt:id9")
        b.preferiti().aggiungiBrano(PreferitoBrano("yt:id1", 1))
        b.abbinamenti().salvaTutti(listOf(abbinamento("CERTO")))
        b.sql("UPDATE allinea_impostazioni SET valore = 'misto'")

        assertNotEquals("due dispositivi diversi", a.allineamento().stato()!!.dispositivo, b.allineamento().stato()!!.dispositivo)
        assertEquals(vista(a.statoAllineato()), vista(b.statoAllineato()))
        assertEquals(impronta(a.statoAllineato()), impronta(b.statoAllineato()))
        b.sql("UPDATE ascolti SET secondi = 31 WHERE inizio = 5")
        assertNotEquals(impronta(a.statoAllineato()), impronta(b.statoAllineato()))
    }

    /**
     * L'immagine scelta a mano ha un percorso diverso su ogni dispositivo: non entra nel vocabolario, né per la
     * playlist viva né per quella cancellata, e il testo della riga si rilegge uguale (andata e ritorno).
     */
    @Test fun immagineSceltaAManoNonCambiaImpronta() = runBlocking {
        suspend fun db(nome: String, percorso: String): FonotecaDb = nuovo(nome).also { d ->
            val viva = d.playlist().crea(PlaylistEntita(nome = "Sera", origine = "fonoteca", creataIl = 10, modificataIl = 10, copertina = percorso))
            d.voci(viva, 1, 2)
            val morta = d.playlist().crea(PlaylistEntita(nome = "Via", origine = "fonoteca", creataIl = 20, modificataIl = 20, copertina = percorso))
            d.playlist().elimina(morta)
        }
        val a = db("telefono", "file:/data/user/0/it.fonoteca.prova/files/immagini-playlist/playlist-3-123.jpg")
        val b = db("pc", "file:/C:/Users/x/Brotify/immagini-playlist/playlist-7-456.jpg")
        assertEquals(vista(a.statoAllineato()), vista(b.statoAllineato()))
        assertEquals(impronta(a.statoAllineato()), impronta(b.statoAllineato()))
        val riga = b.allineamento().tutti().single { it.tipo == TipoElemento.PLAYLIST.codice && it.cancellato }
        val valore = DatiPlaylist.daValore(riga.valore!!).also { assertEquals(DatiPlaylist.SCELTA_A_MANO, it.copertina) }
        assertEquals(riga.valore, valore.comeTesto())
        assertEquals(valore, DatiPlaylist.da(valore.comeValore()))
        val automatica = DatiPlaylist("A", "soundcloud", true, "io", "sc:pl:1", "https://x/y.jpg", 5)
        assertEquals(automatica, DatiPlaylist.da(automatica.comeValore()))
        assertEquals(automatica, DatiPlaylist.daValore(automatica.comeTesto()))
    }

    /**
     * Un solo posto per il vocabolario: i file del database non scrivono a mano codici dei tipi, separatori o prefissi
     * dei codici delle playlist, li prendono da VocabolarioAllineamento.kt.
     */
    @Test fun ilDatabaseNonRipeteIlVocabolario() {
        val dati = File("src/commonMain/kotlin/it/fonoteca/dati")
        val vietati = TipoElemento.entries.map { "'${it.codice}'" } + listOf("char(3", "\\u001", "'$PREFISSO_ESTERNO", "'p:'")
        for (nome in listOf("InneschiAllineamento.kt", "TabelleAllineamento.kt", "LetturaAllineamento.kt")) {
            val testo = File(dati, nome).readText()
            for (v in vietati) assertFalse("$nome ripete $v", v in testo)
        }
    }
}
