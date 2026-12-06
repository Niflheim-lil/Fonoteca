package it.fonoteca.importa

import it.fonoteca.Registro
import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.AlbumEntita
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.dati.PreferitoAlbum
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.Rilevanza
import it.fonoteca.sorgenti.SoundCloud
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.YouTubeMusic
import it.fonoteca.sorgenti.spotify.Abbinatore
import it.fonoteca.sorgenti.spotify.AlbumSpotify
import it.fonoteca.sorgenti.spotify.BranoSpotify
import it.fonoteca.sorgenti.spotify.Embed
import it.fonoteca.sorgenti.spotify.Esportazione
import it.fonoteca.sorgenti.spotify.EsportazioneSpotify
import it.fonoteca.sorgenti.spotify.PlaylistSpotify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.CoroutineContext

/**
 * Le richieste dell'importazione verso YouTube Music, SoundCloud e Spotify, separate perché le prove le facciano
 * senza rete. Sospendono solo per le prove: quelle vere bloccano il filo come sul telefono.
 */
interface RicercheImportazione {
    suspend fun cercaBrani(testo: String): List<Brano>
    suspend fun cercaAlbum(testo: String): List<Album>
    suspend fun cercaSoundCloud(testo: String): List<Brano>
    /** La pagina embed di un link di Spotify (una richiesta a Spotify, nessuna a YouTube). */
    suspend fun leggiLink(tipo: String, id: String): Embed.Contenuto
}

/** Le ricerche vere. Mai migliaia di ricerche a nome dell'account di YouTube Music: l'importazione le fa da anonima. */
object RicercheInRete : RicercheImportazione {
    private val ytm = YouTubeMusic(conAccount = false)
    private val soundCloud = SoundCloud()
    override suspend fun cercaBrani(testo: String) = ytm.cercaBrani(testo)
    override suspend fun cercaAlbum(testo: String) = ytm.cercaAlbum(testo)
    override suspend fun cercaSoundCloud(testo: String) = soundCloud.cercaPerAbbinare(testo)
    override suspend fun leggiLink(tipo: String, id: String) = Embed.leggi(tipo, id)
}

/**
 * Importazione da Spotify (compiti 20-21) senza WorkManager: il lavoro LavoroImportaSpotify del telefono
 * (app/.../importa/ImportaSpotify.kt) portato nel comune quasi riga per riga, con gli stessi numeri, perché il PC
 * importi con le stesse regole. Nella fase 3 lo usa solo il PC; il telefono tiene la sua copia finché non lo adotta.
 *
 * Con 1000-2000 piaciuti si fanno altrettante ricerche su YouTube Music, quindi:
 * - poco più di una ricerca al secondo (2000 brani: circa mezz'ora): a 10 al secondo, dopo 2000 ricerche, YouTube ha bloccato tutta la rete di casa per più di mezz'ora (prova del 26/11, anche la riproduzione);
 * - se YouTube rifiuta (403, 429) un minuto di pausa per tutti; se insiste, lavoro sospeso e ripreso più tardi;
 * - se la rete cade, pausa crescente (2, 4, 8, 16 s) e nuovo tentativo;
 * - ogni 50 brani si salva (abbinamenti e brani insieme): se il programma si chiude, il lavoro riprende da lì e non
 *   cerca di nuovo quelli già fatti;
 * - alla fine si applica tutto (preferiti, playlist, album, cronologia) in modo ripetibile: rifarlo non crea doppioni.
 *
 * I brani che "titolo artista" non trova passano subito per le ricerche di riserva dell'Abbinatore (ricerche più
 * semplici su YouTube Music e, solo se lì non c'è, SoundCloud).
 *
 * Da fuori arrivano quello che sul telefono dà WorkManager: l'avanzamento, "fermato?" e lo [zipSalvato] che il
 * ricontrollo rilegge. [aggiornaHome] è MotoreHome.aggiorna. [saltaAscoltiPresenti] serve al PC: la copia di
 * sicurezza porta gli ascolti ma non l'ora fino a cui la cronologia di Spotify è già entrata, quindi dopo una copia del
 * telefono lo stesso zip li rimetterebbe tutti; acceso, salta quelli con stesso brano e stesso inizio. Spento fa come
 * il telefono. [orologio] e [io] si cambiano solo nelle prove (tempo virtuale).
 */
class MotoreImportaSpotify(
    private val db: FonotecaDb,
    private val preferenze: Preferenze,
    private val aggiornaHome: suspend () -> Unit,
    private val zipSalvato: File,
    private val ricerche: RicercheImportazione = RicercheInRete,
    private val saltaAscoltiPresenti: Boolean = false,
    private val orologio: () -> Long = System::currentTimeMillis,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    companion object {
        private const val ETICHETTA = "Importa"
        private const val BLOCCO = 50
        private const val VARIABILI = 500 // SQLite dei telefoni vecchi: al massimo 999 valori in una query

        /** Chiave di un album di Spotify negli abbinamenti (la stessa del telefono). */
        internal fun chiaveAlbum(a: AlbumSpotify) = "album|${Rilevanza.normalizza(a.titolo)}|${Rilevanza.normalizza(a.artista)}"
    }

    /**
     * Un'esecuzione, come un doWork del telefono. [tentativo] è il runAttemptCount di WorkManager (0 la prima volta):
     * decide, con le stesse soglie, fra riprovare e arrendersi. [avanzamento] riceve le fasi come setProgress;
     * [fermato] è isStopped. In sottofondo per il vigile: le ricerche dell'importazione lasciano sempre la precedenza a
     * quello che chiedi tu.
     */
    suspend fun esegui(
        lavoro: LavoroSpotify,
        tentativo: Int = 0,
        avanzamento: suspend (StatoImportazione) -> Unit = {},
        fermato: () -> Boolean = { false },
    ): EsitoImportazione = withContext(io + Vigile.sottofondo()) {
        Rete.inizializza()
        val corsa = Corsa(tentativo, avanzamento, fermato)
        try {
            when (lavoro) {
                is LavoroSpotify.Ricontrollo -> corsa.ricontrolla(lavoro.dal)
                is LavoroSpotify.Zip -> corsa.daZip(lavoro.file)
                is LavoroSpotify.Link -> corsa.daLink(lavoro.tipo, lavoro.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Rallenta) {
            Registro.w(ETICHETTA, "Sospesa: ${e.sito} chiede di rallentare; riprendo più tardi (tentativo $tentativo)")
            if (tentativo < 20) EsitoImportazione.Rallenta(e.sito) else EsitoImportazione.Fallito("${e.sito} non risponde, riprova domani")
        } catch (e: Exception) {
            Registro.w(ETICHETTA, "Importazione non riuscita", e)
            if (tentativo < 5) EsitoImportazione.Riprova else EsitoImportazione.Fallito(e.message ?: "errore")
        }
    }

    /** Troppi rifiuti di YouTube (o di SoundCloud): si sospende e si riprende più tardi (le ricerche fatte restano salvate). */
    private class Rallenta(val sito: String) : Exception("$sito chiede di rallentare")

    /** Lo stato di un'esecuzione: come un lavoro nuovo di WorkManager, ogni esecuzione parte con ritmi e conteggi nuovi. */
    private inner class Corsa(
        private val tentativo: Int,
        private val avanzamento: suspend (StatoImportazione) -> Unit,
        private val fermato: () -> Boolean,
    ) {
        private val insieme = Semaphore(3)
        private val ritmo = RitmoRicerche(orologio = orologio)
        /** SoundCloud ha il suo ritmo, più prudente: una ricerca ogni due secondi, solo per i brani che YouTube Music non ha. */
        private val ritmoSc = RitmoRicerche(intervalloMs = 2000, orologio = orologio)
        @Volatile private var ultimi = 0 to 0

        // ------------------------------------------------------------ Zip

        suspend fun daZip(file: File): EsitoImportazione {
            if (!file.exists()) return EsitoImportazione.Fallito("File non trovato")
            avanza("leggo", 0, 0)
            val e = file.inputStream().buffered().use { Esportazione.leggi(it) }
            val unici = e.braniUnici()
            Registro.i(ETICHETTA, "Zip: ${e.piaciuti.size} piaciuti, ${e.playlist.size} playlist, ${e.album.size} album, ${e.piuAscoltati.size} più ascoltati; ${unici.size} brani da abbinare")
            val errori = abbinaBrani(unici) + abbinaAlbum(e.album)
            if (fermato()) return EsitoImportazione.Riprova
            val riepilogo = applica(e)
            Registro.i(ETICHETTA, "Applicato: $riepilogo")
            // Alcune ricerche non sono riuscite nemmeno riprovando: più tardi si rifanno solo quelle.
            if (errori > 0 && tentativo < 5) { Registro.w(ETICHETTA, "$errori ricerche da rifare"); return EsitoImportazione.Riprova }
            return EsitoImportazione.Fatto(riepilogo)
        }

        // ------------------------------------------------------------ Link

        suspend fun daLink(tipo: String, id: String): EsitoImportazione {
            avanza("leggo", 0, 0)
            val c = ricerche.leggiLink(tipo, id)
            val errori = abbinaBrani(c.brani)
            val mappa = abbinati(c.brani.map { it.chiave })
            val chiavi = c.brani.mapNotNull { mappa[it.chiave] }.distinct()
            val idEsterno = "spotify:$tipo:$id"
            val adesso = orologio()
            val pid = db.playlist().perIdEsterno(idEsterno) ?: db.playlist().crea(
                PlaylistEntita(nome = c.nome, origine = "spotify", creataIl = adesso, modificataIl = adesso, seguita = true,
                    autore = c.autore, idEsterno = idEsterno, copertina = c.copertina),
            )
            // Reincollando il link anche l'immagine si aggiorna, dalla stessa pagina embed (nessuna richiesta in più).
            c.copertina?.let { db.playlist().immagineOriginale(pid, it) }
            db.playlist().impostaBrani(pid, chiavi, adesso)
            if (errori > 0 && tentativo < 5) return EsitoImportazione.Riprova
            return EsitoImportazione.Fatto(StatoImportazione("fatto", nome = c.nome, playlist = 1, certi = chiavi.size, nessuno = c.brani.size - chiavi.size))
        }

        // ------------------------------------------------------------ Ricontrollo dei non trovati

        /**
         * Rilegge i brani non trovati (non gli album) e li cerca con le ricerche di riserva, al ritmo dell'importazione.
         * Ogni brano ricontrollato si risalva con l'ora di adesso, trovato o no: i brani con l'ora prima di [dal] sono
         * quelli ancora da fare, e l'esito finale si conta dal database. Poi i brani trovati entrano in preferiti e playlist
         * come con l'importazione: si riapplica lo zip salvato e si rifanno le playlist importate da un link.
         */
        suspend fun ricontrolla(dal: Long): EsitoImportazione {
            avanza("leggo", 0, 0)
            val zip = zipSalvato
            val esportazione = if (zip.exists()) runCatching { zip.inputStream().buffered().use { Esportazione.leggi(it) } }
                .onFailure { Registro.w(ETICHETTA, "Zip salvato non leggibile: ricontrollo senza", it) }.getOrNull() else null
            val dalloZip = esportazione?.braniUnici()?.associateBy { it.chiave }.orEmpty()
            val daFare = db.abbinamenti().nonTrovatiPrima(dal)
            val totale = db.abbinamenti().cercatiDal(dal).size + daFare.size
            var fatti = totale - daFare.size
            var errori = 0
            Registro.i(ETICHETTA, "Ricontrollo: ${daFare.size} non trovati da cercare ($fatti già fatti)")
            avanza("ricontrollo", fatti, totale)
            for (blocco in daFare.chunked(BLOCCO)) {
                if (fermato()) break
                val risultati = coroutineScope {
                    blocco.map { v -> async { insieme.withPermit { Abbinatore.conRiserva(branoDi(v, dalloZip), ::cercaYtm, ::cercaSc)?.let { v to it } } } }.awaitAll()
                }
                val riusciti = risultati.filterNotNull()
                errori += risultati.size - riusciti.size
                val adesso = orologio()
                db.brani().inserisciSeMancano(riusciti.mapNotNull { it.second.brano?.entita() })
                db.abbinamenti().salvaTutti(riusciti.map { (v, a) -> v.copy(chiaveBrano = a.brano?.chiave(), esito = a.esito.name, punteggio = a.punteggio, quando = adesso) })
                fatti += riusciti.size
                avanza("ricontrollo", fatti, totale)
            }
            if (fermato()) return EsitoImportazione.Riprova
            // Ricerche non riuscite (rete): più tardi si rifanno solo quelle, gli altri restano fatti.
            if (errori > 0 && tentativo < 5) { Registro.w(ETICHETTA, "$errori ricerche da rifare"); return EsitoImportazione.Riprova }
            val esito = esitoRicontrollo(db.abbinamenti().cercatiDal(dal))
            Registro.i(ETICHETTA, "Ricontrollo: trovati ${esito.trovati} su ${esito.totale} (${esito.suYtm} su YouTube Music, ${esito.suSc} su SoundCloud)")
            if (esito.trovati > 0) {
                esportazione?.let { applica(it) }
                rifaiPlaylistDaLink()
            }
            return EsitoImportazione.Fatto(StatoImportazione("ricontrollato", totale = esito.totale, certi = esito.trovati,
                suYtm = esito.suYtm, suSc = esito.suSc))
        }

        /**
         * Le playlist importate da un link si rifanno con i brani ora abbinati, nell'ordine della playlist di Spotify:
         * si rilegge la sua pagina (una richiesta a Spotify per playlist, nessuna ricerca su YouTube). I brani aggiunti su
         * Spotify dopo l'importazione e mai cercati restano fuori: per quelli si reincolla il link.
         */
        private suspend fun rifaiPlaylistDaLink() {
            for (p in db.playlist().daLinkSpotify()) {
                val parti = p.idEsterno.orEmpty().removePrefix("spotify:").split(':', limit = 2)
                if (parti.size != 2) continue
                val c = try { ricerche.leggiLink(parti[0], parti[1]) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    Registro.w(ETICHETTA, "Playlist \"${p.nome}\" da link non riletta: ${e.message}"); continue
                }
                val mappa = abbinati(c.brani.map { it.chiave })
                val chiavi = c.brani.mapNotNull { mappa[it.chiave] }.distinct()
                // Con la pagina riletta arriva anche l'immagine originale: così la prendono anche le playlist importate prima.
                c.copertina?.let { db.playlist().immagineOriginale(p.id, it) }
                if (chiavi.isNotEmpty()) db.playlist().impostaBrani(p.id, chiavi, orologio())
            }
        }

        // ------------------------------------------------------------ Abbinamento

        /** Abbina i brani non ancora abbinati. Ritorna quanti non è stato possibile cercare (rete, 429). */
        private suspend fun abbinaBrani(brani: List<BranoSpotify>): Int {
            val unici = brani.distinctBy { it.chiave }
            val fatti = db.abbinamenti().fatti().toHashSet()
            val daFare = unici.filter { it.chiave !in fatti }
            var completati = unici.size - daFare.size
            var errori = 0
            avanza("abbino", completati, unici.size)
            for (blocco in daFare.chunked(BLOCCO)) {
                if (fermato()) break
                val risultati = coroutineScope { blocco.map { s -> async { insieme.withPermit { abbina(s) } } }.awaitAll() }
                val riusciti = risultati.filterNotNull()
                errori += risultati.size - riusciti.size
                val adesso = orologio()
                db.brani().inserisciSeMancano(riusciti.mapNotNull { it.second.brano?.entita() })
                db.abbinamenti().salvaTutti(riusciti.map { (s, a) ->
                    AbbinamentoSpotify(s.chiave, s.titolo, s.artisti.joinToString(BranoEntita.SEPARATORE_ARTISTI), a.brano?.chiave(), a.esito.name, a.punteggio, adesso)
                })
                completati += riusciti.size
                avanza("abbino", completati, unici.size)
            }
            return errori
        }

        /**
         * "Titolo artista" su YouTube Music e, se non lo trova, subito le ricerche di riserva (anche SoundCloud). Una
         * ricerca di riserva non riuscita non ferma l'importazione: il brano resta fra i non trovati, da ricontrollare.
         */
        private suspend fun abbina(s: BranoSpotify): Pair<BranoSpotify, Abbinatore.Abbinamento>? {
            val primo = Abbinatore.scegli(s, cercaYtm(Abbinatore.ricerca(s)) ?: return null)
            if (primo.esito != Abbinatore.Esito.NESSUNO) return s to primo
            val riserva = Abbinatore.conRiserva(s, { cercaYtm(it).orEmpty() }, { cercaSc(it).orEmpty() }) ?: primo
            return s to Abbinatore.migliore(primo, riserva)
        }

        private suspend fun cercaYtm(testo: String): List<Brano>? = conRitmo(ritmo, "YouTube Music", testo) { ricerche.cercaBrani(testo) }

        /** Due tentativi soli: se SoundCloud non risponde, meglio lasciare il brano fra i non trovati che aspettare un minuto per brano. */
        private suspend fun cercaSc(testo: String): List<Brano>? = conRitmo(ritmoSc, "SoundCloud", testo, tentativi = 2) { ricerche.cercaSoundCloud(testo) }

        /**
         * Una ricerca al ritmo giusto. YouTube Music, dopo un paio di migliaia di ricerche in pochi minuti, risponde 403
         * a tutta la rete per un po' (provato il 26/11): meglio poco più di una ricerca al secondo e, al primo rifiuto, un minuto di
         * pausa per tutti. Dopo 4 rifiuti di fila si sospende il lavoro: chi chiama lo riprende più tardi, da dove era.
         * SoundCloud ha il suo [RitmoRicerche] e le stesse regole.
         */
        private suspend fun <T> conRitmo(ritmo: RitmoRicerche, sito: String, cosa: String, tentativi: Int = 5, ricerca: suspend () -> T): T? {
            repeat(tentativi) { volta ->
                ritmo.attendi()
                try {
                    return ricerca().also { ritmo.riuscito() }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    if (RitmoRicerche.eRifiuto(e)) {
                        ritmo.rifiutato()
                        Registro.w(ETICHETTA, "$sito rifiuta le ricerche (${e.message}): pausa di un minuto")
                        runCatching { avanzamento(StatoImportazione("pausa", nome = sito, fatti = ultimi.first, totale = ultimi.second)) }
                        if (ritmo.rifiutiDiFila >= 4) throw Rallenta(sito)
                    } else {
                        Registro.d(ETICHETTA, "Ricerca di \"$cosa\" su $sito non riuscita (tentativo ${volta + 1}): ${e.message}")
                        delay(2000L shl volta)
                    }
                }
            }
            return null
        }

        private suspend fun abbinaAlbum(album: List<AlbumSpotify>): Int {
            if (album.isEmpty()) return 0
            val fatti = db.abbinamenti().fatti().toHashSet()
            var errori = 0
            val daFare = album.filter { chiaveAlbum(it) !in fatti }
            avanza("album", album.size - daFare.size, album.size)
            daFare.chunked(BLOCCO).forEach { blocco ->
                if (fermato()) return errori
                val r = coroutineScope { blocco.map { a -> async { insieme.withPermit { a to cercaAlbum(a) } } }.awaitAll() }
                val adesso = orologio()
                r.forEach { (a, trovato) ->
                    if (trovato == null) { errori++; return@forEach }
                    val scelto = trovato.getOrNull()
                    scelto?.let { db.preferiti().salvaAlbum(AlbumEntita(it.id, it.titolo, it.artista, it.idArtista, it.anno, it.tipo, it.copertina)) }
                    db.abbinamenti().salvaTutti(listOf(AbbinamentoSpotify(chiaveAlbum(a), a.titolo, a.artista, scelto?.id,
                        if (scelto != null) "CERTO" else "NESSUNO", if (scelto != null) 1.0 else 0.0, adesso)))
                }
            }
            return errori
        }

        /** null = ricerca non riuscita; Result con null = cercato ma non trovato. */
        private suspend fun cercaAlbum(a: AlbumSpotify): Result<Album?>? {
            val titolo = Rilevanza.normalizza(Abbinatore.pulisci(a.titolo))
            val artista = Rilevanza.normalizza(a.artista)
            return conRitmo(ritmo, "YouTube Music", a.titolo) {
                val scelto = ricerche.cercaAlbum("${a.titolo} ${a.artista}").take(6).firstOrNull { c ->
                    val t2 = Rilevanza.normalizza(c.titolo)
                    (t2 == titolo || " $t2 ".contains(" $titolo ") || " $titolo ".contains(" $t2 ")) &&
                        (artista.isEmpty() || Rilevanza.normalizza(c.artista.orEmpty()).contains(artista))
                }
                Result.success(scelto)
            }
        }

        /** Spotify → chiave del brano di YouTube Music, solo per gli abbinamenti buoni (certi e incerti non scartati). */
        private suspend fun abbinati(chiavi: List<String>): Map<String, String> = chiavi.distinct().chunked(VARIABILI)
            .flatMap { db.abbinamenti().di(it) }
            .filter { it.chiaveBrano != null && (it.esito == "CERTO" || it.esito == "INCERTO") }
            .associate { it.chiaveSpotify to it.chiaveBrano!! }

        // ------------------------------------------------------------ Applicazione (ripetibile)

        private suspend fun applica(e: EsportazioneSpotify): StatoImportazione {
            avanza("salvo", 0, 0)
            val adesso = orologio()
            val tutte = e.braniUnici().map { it.chiave }
            val mappa = abbinati(tutte)
            val esiti = tutte.chunked(VARIABILI).flatMap { db.abbinamenti().di(it) }.groupingBy { it.esito }.eachCount()

            // Piaciuti → Preferiti, nell'ordine di Spotify.
            val preferiti = e.piaciuti.mapNotNull { mappa[it.chiave] }.distinct()
            db.preferiti().aggiungiBrani(preferiti.mapIndexed { i, k -> PreferitoBrano(k, adesso - (preferiti.size - i) * 1000L) })

            // Playlist: una per playlist di Spotify, rifatta ogni volta (niente doppioni).
            var nPlaylist = 0
            for (p in e.playlist) {
                val chiavi = p.brani.mapNotNull { mappa[it.chiave] }.distinct()
                if (chiavi.isEmpty()) continue
                salvaPlaylist(p, chiavi, adesso); nPlaylist++
            }

            // Album salvati → Album preferiti.
            val album = e.album.map { chiaveAlbum(it) }.chunked(VARIABILI).flatMap { db.abbinamenti().di(it) }.mapNotNull { it.chiaveBrano.takeIf { _ -> it.esito == "CERTO" } }
            db.preferiti().aggiungiAlbumTutti(album.map { PreferitoAlbum(it, adesso) })

            // Cronologia: solo gli ascolti più recenti dell'ultima importazione.
            val finoA = preferenze.ascoltiSpotifyFinoA()
            val dopo = e.piuAscoltati.flatMap { a ->
                val k = mappa[a.brano.chiave] ?: return@flatMap emptyList()
                a.ascolti.filter { it.first > finoA }.map { (fine, ms) -> Ascolto(chiaveBrano = k, inizio = fine - ms, secondi = (ms / 1000).toInt(), saltato = false) }
            }
            val ascolti = if (saltaAscoltiPresenti) senzaQuelliPresenti(dopo) else dopo
            ascolti.chunked(1000).forEach { db.ascolti().registraTutti(it) }
            e.piuAscoltati.flatMap { it.ascolti }.maxOfOrNull { it.first }?.let { if (it > finoA) preferenze.impostaAscoltiSpotifyFinoA(it) }
            if (ascolti.isNotEmpty()) runCatching { aggiornaHome() }

            return StatoImportazione(
                "fatto", certi = esiti["CERTO"] ?: 0, incerti = esiti["INCERTO"] ?: 0, nessuno = esiti["NESSUNO"] ?: 0,
                playlist = nPlaylist, album = album.size, ascolti = ascolti.size, totale = tutte.size, preferiti = preferiti.size,
            )
        }

        /** Gli ascolti che non ci sono ancora (stesso brano, stesso inizio): quelli già arrivati con una copia restano una volta sola. */
        private suspend fun senzaQuelliPresenti(ascolti: List<Ascolto>): List<Ascolto> {
            if (ascolti.isEmpty()) return ascolti
            val presenti = db.copia().ascolti().mapTo(HashSet()) { it.chiaveBrano to it.inizio }
            return ascolti.filter { (it.chiaveBrano to it.inizio) !in presenti }
        }

        private suspend fun salvaPlaylist(p: PlaylistSpotify, chiavi: List<String>, adesso: Long) {
            val idEsterno = "spotify:zip:${p.nome}"
            val id = db.playlist().perIdEsterno(idEsterno) ?: db.playlist().crea(
                PlaylistEntita(nome = p.nome, origine = "spotify", creataIl = adesso, modificataIl = adesso, seguita = false, idEsterno = idEsterno),
            )
            db.playlist().impostaBrani(id, chiavi, adesso)
        }

        // ------------------------------------------------------------ Avanzamento

        private suspend fun avanza(fase: String, fatti: Int, totale: Int) {
            if (totale > 0) ultimi = fatti to totale
            avanzamento(StatoImportazione(fase, fatti = fatti, totale = totale))
            if ((fase == "abbino" || fase == "ricontrollo") && (fatti % 200 < BLOCCO || fatti == totale)) Registro.i(ETICHETTA, "Abbinati $fatti di $totale")
        }
    }
}
