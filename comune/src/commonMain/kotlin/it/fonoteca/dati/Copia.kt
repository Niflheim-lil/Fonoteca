package it.fonoteca.dati

import it.fonoteca.Marchio
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import it.fonoteca.Registro
import it.fonoteca.allineamento.TipoElemento
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.io.encoding.Base64

/**
 * La copia di sicurezza della libreria in un file (piano del 26/11, punto 8; decisione di Claudio: solo ripristino).
 * Dentro: brani conosciuti, catalogo FNT (numeri compresi, anche quelli dei brani tolti, che restano riservati),
 * playlist nel loro ordine, preferiti, album preferiti, cronologia degli ascolti e abbinamenti con Spotify (così una
 * nuova importazione non rifà migliaia di ricerche). Niente musica (si riscarica) e niente chiavi dell'account.
 * Dalla patch 0.9 anche le immagini delle playlist scelte a mano, dentro il file (le copie di prima non le hanno:
 * [immaginiPlaylist] vuota, e si ripristinano come prima).
 * Dalla fase 5 (allineamento fra telefono e PC) anche i codici delle playlist (dentro [PlaylistEntita]) e le ore degli
 * elementi ([allineamento]): le copie di prima non li hanno e si ripristinano come prima, con codici e ore nuovi.
 */
@Serializable
data class CopiaLibreria(
    val formato: String = FORMATO,
    val versione: Int = VERSIONE,
    val creataIl: Long,
    val app: String,
    val brani: List<BranoEntita>,
    val album: List<AlbumEntita>,
    val catalogo: List<VoceCatalogo>,
    val playlist: List<PlaylistEntita>,
    val vociPlaylist: List<VocePlaylist>,
    val preferitiBrani: List<PreferitoBrano>,
    val preferitiAlbum: List<PreferitoAlbum>,
    val ascolti: List<Ascolto>,
    val abbinamenti: List<AbbinamentoSpotify>,
    val immaginiPlaylist: List<ImmaginePlaylist> = emptyList(),
    /**
     * Le ore (le versioni) di tutti gli elementi allineati: il ripristino le conserva, così una copia vecchia non
     * "vince" sulle modifiche più nuove degli altri dispositivi e la prima unione non crea doppioni. Vuoto nelle copie
     * di prima. Mai le impostazioni (stanno nel DataStore del dispositivo), mai gli abbinamenti con gli altri
     * dispositivi né le loro chiavi, mai il codice di questo dispositivo ([StatoAllineamento.dispositivo]): una copia
     * ripristinata su un altro telefono non si finge il primo.
     */
    val allineamento: List<SegnoInCopia> = emptyList(),
    /** Gli artisti seguiti (v6): le copie di prima non li hanno. */
    val artistiSeguiti: List<ArtistaSeguito> = emptyList(),
    /** Le playlist e gli album fissati in cima (v7): le copie di prima non li hanno. */
    val fissate: List<Fissata> = emptyList(),
    /** Gli ordini personalizzati (v7, i brani preferiti trascinati): le copie di prima non li hanno. */
    val ordiniPersonali: List<OrdinePersonale> = emptyList(),
) {
    companion object {
        const val FORMATO = "fonoteca-copia"
        // Resta 1: le immagini sono un campo in più che le versioni di prima ignorano. Nelle playlist della copia la
        // copertina scelta a mano è null, così lì la playlist torna semplicemente automatica.
        const val VERSIONE = 1
    }
}

/** L'immagine scelta a mano della playlist [playlistId]: il JPEG (già piccolo, 600 x 600) in base64. */
@Serializable
data class ImmaginePlaylist(val playlistId: Long, val jpeg: String)

/**
 * Il segno di un elemento allineato come sta nella copia: [RigaAllineamento] senza il numero progressivo, che è di chi
 * lo scrive. [dispositivo] è l'autore della versione (serve a decidere a parità d'ora): non è l'identità di chi
 * ripristina.
 */
@Serializable
data class SegnoInCopia(
    val tipo: String,
    val chiave: String,
    val ora: Long,
    val dispositivo: String,
    val cancellato: Boolean,
    val valore: String? = null,
)

/** Com'è andato un ripristino. */
sealed interface EsitoRipristino {
    data class Fatto(val brani: Int, val playlist: Int, val preferiti: Int, val daRiscaricare: Int, val mbDaRiscaricare: Long) : EsitoRipristino
    /** Sul telefono c'è già una libreria: il ripristino serve per un telefono nuovo (unione di due librerie: no). */
    data object LibreriaNonVuota : EsitoRipristino
    data class FileNonValido(val motivo: String) : EsitoRipristino
}

@Dao
interface CopiaDao {
    @Query("SELECT * FROM brani") suspend fun brani(): List<BranoEntita>
    @Query("SELECT * FROM album") suspend fun album(): List<AlbumEntita>
    @Query("SELECT * FROM catalogo ORDER BY fnt") suspend fun catalogo(): List<VoceCatalogo>
    @Query("SELECT * FROM playlist ORDER BY id") suspend fun playlist(): List<PlaylistEntita>
    @Query("SELECT * FROM voci_playlist ORDER BY playlistId, posizione") suspend fun vociPlaylist(): List<VocePlaylist>
    @Query("SELECT * FROM preferiti_brani") suspend fun preferitiBrani(): List<PreferitoBrano>
    @Query("SELECT * FROM preferiti_album") suspend fun preferitiAlbum(): List<PreferitoAlbum>
    @Query("SELECT * FROM ascolti ORDER BY inizio") suspend fun ascolti(): List<Ascolto>
    @Query("SELECT * FROM abbinamenti_spotify") suspend fun abbinamenti(): List<AbbinamentoSpotify>
    @Query("SELECT * FROM artisti_seguiti ORDER BY quando") suspend fun artistiSeguiti(): List<ArtistaSeguito>
    @Query("SELECT * FROM fissate ORDER BY quando, chiave") suspend fun fissate(): List<Fissata>
    @Query("SELECT * FROM ordini_personali ORDER BY elenco") suspend fun ordiniPersonali(): List<OrdinePersonale>

    /** Quanto c'è di "personale": catalogo, playlist, preferiti. Gli ascolti e i brani conosciuti non contano. */
    @Query("SELECT (SELECT COUNT(*) FROM catalogo) + (SELECT COUNT(*) FROM playlist) + (SELECT COUNT(*) FROM preferiti_brani) + (SELECT COUNT(*) FROM preferiti_album) + (SELECT COUNT(*) FROM artisti_seguiti)")
    suspend fun contenutiPersonali(): Int

    @Query("SELECT fnt FROM catalogo") suspend fun numeriCatalogo(): List<Int>
    @Query("SELECT chiaveBrano FROM catalogo") suspend fun chiaviCatalogo(): List<String>

    // Per "Torna a questa copia" ([Copia.tornaAQuesta]): solo la parte personale, mai brani, album, catalogo e coda.
    @Query("DELETE FROM abbinamenti_spotify") suspend fun svuotaAbbinamenti()
    @Query("DELETE FROM ascolti") suspend fun svuotaAscolti()
    @Query("DELETE FROM preferiti_brani") suspend fun svuotaPreferitiBrani()
    @Query("DELETE FROM preferiti_album") suspend fun svuotaPreferitiAlbum()
    @Query("DELETE FROM artisti_seguiti") suspend fun svuotaArtistiSeguiti()
    @Query("DELETE FROM fissate") suspend fun svuotaFissate()
    @Query("DELETE FROM ordini_personali") suspend fun svuotaOrdiniPersonali()
    /** Le voci se ne vanno con la playlist (cascata): come "Elimina playlist", lascia solo il segno della playlist. */
    @Query("DELETE FROM playlist") suspend fun svuotaPlaylist()
    /** Le voci delle playlist con questi codici, tolte una per una con la playlist ancora presente: lasciano il loro segno di cancellazione. */
    @Query("DELETE FROM voci_playlist WHERE playlistId IN (SELECT id FROM playlist WHERE uid IN (:uid))")
    suspend fun togliVociDiPlaylist(uid: List<String>)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun metti(brani: List<BranoEntita>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mettiAlbum(album: List<AlbumEntita>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiCatalogo(voci: List<VoceCatalogo>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiPlaylist(playlist: List<PlaylistEntita>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiVociPlaylist(voci: List<VocePlaylist>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiPreferitiBrani(p: List<PreferitoBrano>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiPreferitiAlbum(p: List<PreferitoAlbum>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiAscolti(a: List<Ascolto>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun mettiAbbinamenti(a: List<AbbinamentoSpotify>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiArtistiSeguiti(a: List<ArtistaSeguito>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiFissate(f: List<Fissata>)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun mettiOrdiniPersonali(o: List<OrdinePersonale>)
}

object Copia {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Il nome proposto per il file: fonoteca-copia-2026-11-26.json. */
    fun nomeFile(oggi: java.time.LocalDate = java.time.LocalDate.now()) = "brotify-copia-$oggi.json"

    /** [cartellaDati]: dove stanno le immagini delle playlist scelte a mano (sul telefono filesDir). */
    suspend fun esporta(db: FonotecaDb, versioneApp: String, cartellaDati: File): String = db.inTransazione {
        val d = db.copia()
        val playlist = d.playlist()
        // Un'immagine il cui file manca (cancellato a mano) non entra: la playlist nella copia torna automatica.
        val immagini = playlist.mapNotNull { p ->
            ImmaginiPlaylist.file(p.copertina, cartellaDati)?.takeIf { it.isFile }?.let { ImmaginePlaylist(p.id, Base64.encode(it.readBytes())) }
        }
        // Le impostazioni non entrano: il loro valore sta nel DataStore, non nel database (vedi [CopiaLibreria.allineamento]).
        val segni = db.allineamento().tutti().filter { it.tipo != TipoElemento.IMPOSTAZIONI.codice }
            .sortedWith(compareBy({ it.tipo }, { it.chiave }))
            .map { SegnoInCopia(it.tipo, it.chiave, it.ora, it.dispositivo, it.cancellato, it.valore) }
        json.encodeToString(CopiaLibreria.serializer(), CopiaLibreria(
            creataIl = System.currentTimeMillis(), app = versioneApp,
            brani = d.brani(), album = d.album(), catalogo = d.catalogo(),
            playlist = playlist.map { if (ImmaginiPlaylist.sceltaAMano(it.copertina)) it.copy(copertina = null) else it },
            vociPlaylist = d.vociPlaylist(),
            preferitiBrani = d.preferitiBrani(), preferitiAlbum = d.preferitiAlbum(), ascolti = d.ascolti(), abbinamenti = d.abbinamenti(),
            immaginiPlaylist = immagini, allineamento = segni, artistiSeguiti = d.artistiSeguiti(),
            fissate = d.fissate(), ordiniPersonali = d.ordiniPersonali(),
        ))
    }

    /** Legge il file senza toccare nulla: null + motivo se non è una copia della Fonoteca leggibile. */
    fun leggi(testo: String): Pair<CopiaLibreria?, String?> {
        val c = try { json.decodeFromString(CopiaLibreria.serializer(), testo) }
            catch (e: Exception) { return null to "Il file non è una copia di ${Marchio.NOME}, oppure è rovinato." }
        if (c.formato != CopiaLibreria.FORMATO) return null to "Il file non è una copia di ${Marchio.NOME}."
        if (c.versione > CopiaLibreria.VERSIONE) return null to "La copia viene da una versione più nuova di ${Marchio.NOME}: aggiorna l'app e riprova."
        return c to null
    }

    /**
     * Ripristino su un telefono nuovo: tutto in una transazione, quindi o entra tutta la copia o non cambia niente.
     * I brani scaricati tornano nel catalogo con il loro numero FNT, senza file: si riscaricano con lo stesso numero.
     * Le immagini delle playlist si riscrivono in [cartellaDati]; se il ripristino non riesce si cancellano.
     *
     * Codici e ore dell'allineamento: una copia nuova li porta e il ripristino li conserva (i segni tornano con la loro
     * ora originale: una copia vecchia non vince sulle modifiche più nuove degli altri). Una copia della 0.9.0 non li ha:
     * le playlist ricevono dagli inneschi lo stesso codice della migrazione ("p:creataIl:id") e gli elementi un segno con
     * l'ora di adesso, come prima. Gli elementi che la copia non ha segnato restano con il segno nuovo.
     */
    suspend fun ripristina(db: FonotecaDb, testo: String, cartellaDati: File): EsitoRipristino {
        val (c, motivo) = leggi(testo)
        if (c == null) return EsitoRipristino.FileNonValido(motivo!!)
        val scritte = mutableListOf<File>()
        return try {
            db.inTransazione<EsitoRipristino> {
                if (db.copia().contenutiPersonali() > 0) return@inTransazione EsitoRipristino.LibreriaNonVuota
                val fatto = db.scrivi(c, cartellaDati, scritte, soloCatalogoMancante = false)
                db.riportaSegni(c.allineamento)
                fatto
            }
        } catch (e: Exception) {
            scritte.forEach { it.delete() }
            Registro.w("Copia", "Ripristino non riuscito, libreria intatta", e)
            EsitoRipristino.FileNonValido("La copia non si può ripristinare (dati incoerenti): sul telefono non è cambiato niente.")
        }
    }

    /**
     * "Torna a questa copia" (piano della fase 5, 2.6): sostituisce la parte personale della libreria (playlist,
     * preferiti, cronologia, abbinamenti con Spotify) con quella della copia, in una sola transazione: se qualcosa non
     * va la libreria resta com'era, segni compresi. Brani e album conosciuti restano (si aggiungono i mancanti); il
     * catalogo dei brani scaricati e la coda restano quelli del dispositivo (i file sono suoi), e dalla copia si
     * aggiungono solo i numeri FNT che non ci sono. È una funzione, senza schermata: la chiama [CopieAutomatiche.tornaAQuesta]
     * (Z8), che prima salva una copia di quello che c'è adesso. Solo senza abbinamenti attivi: lo decide chi chiama.
     *
     * **Come la Z4 deve trattare i segni dopo un "Torna a questa copia"** (regola della Z3):
     * - quello che è cambiato rispetto a prima ha un segno NUOVO, con l'ora di adesso: un elemento che non c'è nella copia
     *   ha un segno di cancellazione nuovo (vale più di ogni modifica fatta prima sugli altri dispositivi, ed è la
     *   volontà di chi ha scelto di tornare indietro), uno che torna presente ha un segno di presenza nuovo; un elemento
     *   cambiato (rinominato, riordinato) vale quello della copia con un segno nuovo;
     * - quello che è uguale a prima tiene il suo segno di prima, con la sua ora vecchia e il suo numero: non riparte
     *   niente e non si cancella niente con ore vecchie;
     * - le cancellazioni nuove sono vere cancellazioni di massa (anche centinaia di elementi) e arrivano agli altri come
     *   qualunque segno: lì il freno le misura (3 elementi in su e oltre il 10 %) e chiede prima di toglierle. Il
     *   dispositivo che torna indietro non applica il freno a sé stesso, e la sua copia automatica ([MotivoCopia.TORNA])
     *   è il modo di rimettere le cose com'erano.
     * Chi riceve questi segni non deve quindi "correggerli" con le ore della copia: non esistono più nel database.
     */
    suspend fun tornaAQuesta(db: FonotecaDb, testo: String, cartellaDati: File): EsitoRipristino {
        val (c, motivo) = leggi(testo)
        if (c == null) return EsitoRipristino.FileNonValido(motivo!!)
        val scritte = mutableListOf<File>()
        val immaginiPrima = withContext(Dispatchers.IO) { ImmaginiPlaylist.cartella(cartellaDati).listFiles().orEmpty().toList() }
        val esito = try {
            db.inTransazione<EsitoRipristino> {
                val a = db.allineamento()
                val righePrima = a.tutti().associateBy { it.tipo to it.chiave }
                val prima = db.leggiStatoAllineato()
                // Le voci delle playlist che tornano si tolgono prima, con la playlist presente: quelle che la copia non ha
                // lasciano il loro segno di cancellazione (con la cascata non ne lascerebbero, la playlist non c'e' piu').
                c.playlist.map { it.uid ?: if (it.idEsterno != null) "ext:${it.idEsterno}" else "p:${it.creataIl}:${it.id}" }
                    .chunked(500).forEach { db.copia().togliVociDiPlaylist(it) }
                db.copia().apply {
                    svuotaAbbinamenti(); svuotaAscolti(); svuotaPreferitiBrani(); svuotaPreferitiAlbum(); svuotaArtistiSeguiti(); svuotaFissate(); svuotaOrdiniPersonali(); svuotaPlaylist()
                }
                val fatto = db.scrivi(c, cartellaDati, scritte, soloCatalogoMancante = true)
                val dopo = db.leggiStatoAllineato()
                // Gli inneschi hanno dato un segno nuovo a tutto quello che è stato tolto e rimesso. Quello che alla fine è
                // uguale a prima (presente o cancellato, con lo stesso valore) riprende il suo segno di prima.
                for ((id, segno) in prima) {
                    val rimasto = dopo[id] ?: continue
                    if (rimasto.cancellato != segno.cancellato || rimasto.valore != segno.valore) continue
                    val riga = righePrima[id.tipo.codice to id.chiave]
                    if (riga == null) { a.togliSegno(id.tipo.codice, id.chiave); continue }
                    // Un ordine "da leggere dalle voci" (valore null) di una playlist cancellata e' stato fissato dall'innesco
                    // allinea_pl_fissa: il valore fissato resta, le voci non ci sono piu'.
                    val fissato = a.segno(riga.tipo, riga.chiave)?.valore
                    a.scriviSegni(listOf(if (riga.valore == null && fissato != null) riga.copy(valore = fissato) else riga))
                }
                fatto
            }
        } catch (e: Exception) {
            scritte.forEach { it.delete() }
            Registro.w("Copia", "Ritorno a una copia non riuscito, libreria intatta", e)
            return EsitoRipristino.FileNonValido("Non si può tornare a questa copia (dati incoerenti): non è cambiato niente.")
        }
        // Le immagini delle playlist di prima che non servono più si tolgono solo a cose fatte.
        val inUso = db.copia().playlist().mapNotNull { ImmaginiPlaylist.file(it.copertina, cartellaDati) }.toSet()
        withContext(Dispatchers.IO) { immaginiPrima.filter { it !in inUso }.forEach { runCatching { it.delete() } } }
        return esito
    }

    /** Fra quanto nel futuro un segno di una copia è sospetto (come il controllo degli orologi): si lascia il segno nuovo. */
    private const val ORE_NEL_FUTURO_AMMESSE = 24L * 60 * 60 * 1000

    /**
     * Scrive la copia [c] nelle tabelle, dentro la transazione di chi chiama. Gli inneschi lasciano un segno nuovo per
     * ogni elemento; i codici delle playlist arrivano dalla copia o, se non li ha, dagli inneschi.
     */
    private suspend fun FonotecaDb.scrivi(
        c: CopiaLibreria, cartellaDati: File, scritte: MutableList<File>, soloCatalogoMancante: Boolean,
    ): EsitoRipristino.Fatto {
        val d = copia()
        d.metti(c.brani)
        d.mettiAlbum(c.album)
        val catalogo = if (soloCatalogoMancante) {
            val numeri = d.numeriCatalogo().toSet()
            val chiavi = d.chiaviCatalogo().toSet()
            c.catalogo.filter { it.fnt !in numeri && it.chiaveBrano !in chiavi }
        } else c.catalogo
        d.mettiCatalogo(catalogo.map { it.copy(file = null, byte = 0, formato = null) })
        // Un indirizzo file: arrivato nella copia punterebbe al telefono vecchio: vale solo l'immagine dentro la copia.
        val immagini = c.immaginiPlaylist.associate { it.playlistId to it.jpeg }
        d.mettiPlaylist(c.playlist.map { p ->
            val jpeg = immagini[p.id]?.let { runCatching { Base64.decode(it) }.getOrNull() }
            when {
                jpeg != null -> p.copy(copertina = ImmaginiPlaylist.scrivi(cartellaDati, p.id, jpeg).also { u ->
                    scritte += ImmaginiPlaylist.file(u, cartellaDati)!!
                })
                ImmaginiPlaylist.sceltaAMano(p.copertina) -> p.copy(copertina = null)
                else -> p
            }
        })
        d.mettiVociPlaylist(c.vociPlaylist)
        d.mettiPreferitiBrani(c.preferitiBrani)
        d.mettiPreferitiAlbum(c.preferitiAlbum)
        d.mettiAscolti(c.ascolti.map { it.copy(id = 0) })
        d.mettiAbbinamenti(c.abbinamenti)
        d.mettiArtistiSeguiti(c.artistiSeguiti)
        d.mettiFissate(c.fissate)
        d.mettiOrdiniPersonali(c.ordiniPersonali)
        val attive = catalogo.filter { it.rimossoIl == null }
        return EsitoRipristino.Fatto(c.brani.size, c.playlist.size, c.preferitiBrani.size, attive.size, attive.sumOf { it.byte } / 1_000_000)
    }

    /**
     * Rimette i segni della copia con la loro ora e il loro autore al posto di quelli nuovi degli inneschi. Il numero
     * progressivo è di questo dispositivo (si continua da dove era), così il primo allineamento li manda tutti.
     */
    private suspend fun FonotecaDb.riportaSegni(segni: List<SegnoInCopia>) {
        val limite = System.currentTimeMillis() + ORE_NEL_FUTURO_AMMESSE
        val righe = segni.filter { it.tipo != TipoElemento.IMPOSTAZIONI.codice && it.ora <= limite }
        val a = allineamento()
        val contatore = a.stato()?.contatore
        if (righe.isEmpty() || contatore == null) return
        a.scriviSegni(righe.mapIndexed { i, s -> RigaAllineamento(s.tipo, s.chiave, s.ora, s.dispositivo, s.cancellato, contatore + 1 + i, s.valore) })
        a.impostaContatore(contatore + righe.size)
        a.orologioOltreISegni()
        // I segni ripristinati non sono "ordini nuovi ancora da mandare": la prima modifica di un ordine scrive un segno
        // nuovo con l'ora di adesso (innesco allinea_op_*). Il primo allineamento li manda tutti lo stesso.
        a.segnaInviato()
    }
}
