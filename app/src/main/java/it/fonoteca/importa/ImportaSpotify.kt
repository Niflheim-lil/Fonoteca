package it.fonoteca.importa

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.*
import it.fonoteca.FonotecaApp
import it.fonoteca.R
import it.fonoteca.dati.AbbinamentoSpotify
import it.fonoteca.dati.AlbumEntita
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.dati.PreferitoAlbum
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.importa.ImportaSpotify.FASE
import it.fonoteca.importa.ImportaSpotify.FATTI
import it.fonoteca.importa.ImportaSpotify.TOTALE
import it.fonoteca.importa.ImportaSpotify.CERTI
import it.fonoteca.importa.ImportaSpotify.INCERTI
import it.fonoteca.importa.ImportaSpotify.NESSUNO
import it.fonoteca.importa.ImportaSpotify.PLAYLIST
import it.fonoteca.importa.ImportaSpotify.ALBUM
import it.fonoteca.importa.ImportaSpotify.ASCOLTI
import it.fonoteca.importa.ImportaSpotify.NOME
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Rete
import it.fonoteca.sorgenti.Rilevanza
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration

/**
 * Importazione da Spotify (compiti 20-21): dallo zip "Dati dell'account" o da un link di playlist.
 *
 * Con 1000-2000 piaciuti si fanno altrettante ricerche su YouTube Music, quindi:
 * - poco più di una ricerca al secondo (2000 brani: circa mezz'ora): a 10 al secondo, dopo 2000 ricerche, YouTube ha bloccato tutta la rete di casa per più di mezz'ora (prova del 26/11, anche la riproduzione);
 * - se YouTube rifiuta (403, 429) un minuto di pausa per tutti; se insiste, lavoro sospeso e ripreso più tardi;
 * - se la rete cade, pausa crescente (2, 4, 8, 16 s) e nuovo tentativo;
 * - ogni 50 brani si salva (abbinamenti e brani insieme): se l'app si chiude, il lavoro riprende da lì
 *   (WorkManager lo rilancia da solo) e non cerca di nuovo quelli già fatti;
 * - alla fine si applica tutto (preferiti, playlist, album, cronologia) in modo ripetibile: rifarlo non crea doppioni.
 */
object ImportaSpotify {
    const val LAVORO = "importa-spotify"
    const val FASE = "fase"; const val FATTI = "fatti"; const val TOTALE = "totale"
    const val CERTI = "certi"; const val INCERTI = "incerti"; const val NESSUNO = "nessuno"
    const val PLAYLIST = "playlist"; const val ALBUM = "album"; const val ASCOLTI = "ascolti"; const val NOME = "nome"

    fun fileZip(ctx: Context) = File(ctx.filesDir, "importa/spotify.zip")

    /** Copia lo zip scelto nella memoria dell'app (il permesso di leggerlo non dura) e avvia l'importazione. */
    suspend fun daZip(ctx: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val dest = fileZip(ctx).apply { parentFile?.mkdirs() }
        val temp = File(dest.path + ".parziale")
        ctx.contentResolver.openInputStream(uri)?.use { i -> temp.outputStream().use { i.copyTo(it) } } ?: error("File non leggibile")
        temp.renameTo(dest)
        avvia(ctx, workDataOf("zip" to dest.path))
    }

    /** Riapplica l'ultimo zip (dopo aver tolto un abbinamento sbagliato): veloce, le ricerche sono già fatte. */
    fun riapplica(ctx: Context) { if (fileZip(ctx).exists()) avvia(ctx, workDataOf("zip" to fileZip(ctx).path)) }

    /** Playlist (o album) da un link di Spotify: diventa una playlist seguita. */
    fun daLink(ctx: Context, tipo: String, id: String) = avvia(ctx, workDataOf("tipo" to tipo, "id" to id))

    private fun avvia(ctx: Context, dati: Data) {
        val r = OneTimeWorkRequestBuilder<LavoroImportaSpotify>()
            .setInputData(dati)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(LAVORO, ExistingWorkPolicy.APPEND_OR_REPLACE, r)
    }

    fun stato(ctx: Context): Flow<List<WorkInfo>> = WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow(LAVORO)

    fun annulla(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork(LAVORO) }
}

class LavoroImportaSpotify(ctx: Context, parametri: WorkerParameters) : CoroutineWorker(ctx, parametri) {
    private val app = ctx.applicationContext as FonotecaApp
    // Mai migliaia di ricerche a nome dell'account di YouTube Music: l'importazione le fa da anonima.
    private val ytm = YouTubeMusic(conAccount = false)
    private val canale = "importa"
    private val insieme = Semaphore(3)
    private val ritmo = Ritmo()

    companion object {
        private const val BLOCCO = 50
        private const val VARIABILI = 500 // SQLite dei telefoni vecchi: al massimo 999 valori in una query

        /** Chiave di un album di Spotify negli abbinamenti (interna: serve anche alla prova di importazione). */
        internal fun chiaveAlbum(a: AlbumSpotify) = "album|${Rilevanza.normalizza(a.titolo)}|${Rilevanza.normalizza(a.artista)}"
    }

    // In sottofondo per il vigile: le ricerche dell'importazione lasciano sempre la precedenza a quello che chiedi tu.
    override suspend fun doWork(): Result = withContext(Dispatchers.IO + it.fonoteca.sorgenti.Vigile.sottofondo()) {
        Rete.inizializza()
        try {
            val zip = inputData.getString("zip")
            val esito = if (zip != null) daZip(File(zip)) else daLink(inputData.getString("tipo") ?: "", inputData.getString("id") ?: "")
            esito
        } catch (e: CancellationException) {
            throw e
        } catch (e: Rallenta) {
            Log.w("Importa", "Sospesa: YouTube Music chiede di rallentare; riprendo più tardi (tentativo $runAttemptCount)")
            if (runAttemptCount < 20) Result.retry() else Result.failure(workDataOf(FASE to "errore", NOME to "YouTube Music non risponde, riprova domani"))
        } catch (e: Exception) {
            Log.w("Importa", "Importazione non riuscita", e)
            if (runAttemptCount < 5) Result.retry() else Result.failure(workDataOf(FASE to "errore", NOME to (e.message ?: "errore")))
        }
    }

    // ------------------------------------------------------------ Zip

    private suspend fun daZip(file: File): Result {
        if (!file.exists()) return Result.failure(workDataOf(FASE to "errore", NOME to "File non trovato"))
        avanza("leggo", 0, 0)
        val e = file.inputStream().buffered().use { Esportazione.leggi(it) }
        val unici = e.braniUnici()
        Log.i("Importa", "Zip: ${e.piaciuti.size} piaciuti, ${e.playlist.size} playlist, ${e.album.size} album, ${e.piuAscoltati.size} più ascoltati; ${unici.size} brani da abbinare")
        val errori = abbinaBrani(unici) + abbinaAlbum(e.album)
        if (isStopped) return Result.retry()
        val riepilogo = applica(e)
        Log.i("Importa", "Applicato: $riepilogo")
        // Alcune ricerche non sono riuscite nemmeno riprovando: più tardi si rifanno solo quelle.
        if (errori > 0 && runAttemptCount < 5) { Log.w("Importa", "$errori ricerche da rifare"); return Result.retry() }
        return Result.success(riepilogo)
    }

    // ------------------------------------------------------------ Link

    private suspend fun daLink(tipo: String, id: String): Result {
        avanza("leggo", 0, 0)
        val c = Embed.leggi(tipo, id)
        val errori = abbinaBrani(c.brani)
        val mappa = abbinati(c.brani.map { it.chiave })
        val chiavi = c.brani.mapNotNull { mappa[it.chiave] }.distinct()
        val idEsterno = "spotify:$tipo:$id"
        val adesso = System.currentTimeMillis()
        val pid = app.db.playlist().perIdEsterno(idEsterno) ?: app.db.playlist().crea(
            PlaylistEntita(nome = c.nome, origine = "spotify", creataIl = adesso, modificataIl = adesso, seguita = true,
                autore = c.autore, idEsterno = idEsterno, copertina = c.copertina),
        )
        app.db.playlist().impostaBrani(pid, chiavi, adesso)
        if (errori > 0 && runAttemptCount < 5) return Result.retry()
        return Result.success(workDataOf(FASE to "fatto", NOME to c.nome, PLAYLIST to 1, CERTI to chiavi.size, NESSUNO to c.brani.size - chiavi.size))
    }

    // ------------------------------------------------------------ Abbinamento

    /** Abbina i brani non ancora abbinati. Ritorna quanti non è stato possibile cercare (rete, 429). */
    private suspend fun abbinaBrani(brani: List<BranoSpotify>): Int {
        val unici = brani.distinctBy { it.chiave }
        val fatti = app.db.abbinamenti().fatti().toHashSet()
        val daFare = unici.filter { it.chiave !in fatti }
        var completati = unici.size - daFare.size
        var errori = 0
        avanza("abbino", completati, unici.size)
        for (blocco in daFare.chunked(BLOCCO)) {
            if (isStopped) break
            val risultati = coroutineScope { blocco.map { s -> async { insieme.withPermit { abbina(s) } } }.awaitAll() }
            val riusciti = risultati.filterNotNull()
            errori += risultati.size - riusciti.size
            val adesso = System.currentTimeMillis()
            app.db.brani().inserisciSeMancano(riusciti.mapNotNull { it.second.brano?.entita() })
            app.db.abbinamenti().salvaTutti(riusciti.map { (s, a) ->
                AbbinamentoSpotify(s.chiave, s.titolo, s.artisti.joinToString(BranoEntita.SEPARATORE_ARTISTI), a.brano?.chiave(), a.esito.name, a.punteggio, adesso)
            })
            completati += riusciti.size
            avanza("abbino", completati, unici.size)
        }
        return errori
    }

    private suspend fun abbina(s: BranoSpotify): Pair<BranoSpotify, Abbinatore.Abbinamento>? =
        conRitmo(s.titolo) { s to Abbinatore.scegli(s, ytm.cercaBrani(Abbinatore.ricerca(s))) }

    /**
     * Una ricerca al ritmo giusto. YouTube Music, dopo un paio di migliaia di ricerche in pochi minuti, risponde 403
     * a tutta la rete per un po' (provato il 26/11): meglio poco più di una ricerca al secondo e, al primo rifiuto, un minuto di
     * pausa per tutti. Dopo 4 rifiuti di fila si sospende il lavoro: WorkManager lo riprende più tardi, da dove era.
     */
    private suspend fun <T> conRitmo(cosa: String, ricerca: () -> T): T? {
        repeat(5) { tentativo ->
            ritmo.attendi()
            try {
                return ricerca().also { ritmo.riuscito() }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                if (Ritmo.eRifiuto(e)) {
                    ritmo.rifiutato()
                    Log.w("Importa", "YouTube Music rifiuta le ricerche (${e.message}): pausa di un minuto")
                    runCatching { setProgress(workDataOf(FASE to "pausa", FATTI to ultimi.first, TOTALE to ultimi.second)) }
                    if (ritmo.rifiutiDiFila >= 4) throw Rallenta()
                } else {
                    Log.d("Importa", "Ricerca di \"$cosa\" non riuscita (tentativo ${tentativo + 1}): ${e.message}")
                    delay(2000L shl tentativo)
                }
            }
        }
        return null
    }

    /** Troppi rifiuti di YouTube: si sospende e si riprende più tardi (le ricerche fatte restano salvate). */
    private class Rallenta : Exception("YouTube Music chiede di rallentare")

    private suspend fun abbinaAlbum(album: List<AlbumSpotify>): Int {
        if (album.isEmpty()) return 0
        val fatti = app.db.abbinamenti().fatti().toHashSet()
        var errori = 0
        val daFare = album.filter { chiaveAlbum(it) !in fatti }
        avanza("album", album.size - daFare.size, album.size)
        daFare.chunked(BLOCCO).forEach { blocco ->
            if (isStopped) return errori
            val r = coroutineScope { blocco.map { a -> async { insieme.withPermit { a to cercaAlbum(a) } } }.awaitAll() }
            val adesso = System.currentTimeMillis()
            r.forEach { (a, trovato) ->
                if (trovato == null) { errori++; return@forEach }
                val scelto = trovato.getOrNull()
                scelto?.let { app.db.preferiti().salvaAlbum(AlbumEntita(it.id, it.titolo, it.artista, it.idArtista, it.anno, it.tipo, it.copertina)) }
                app.db.abbinamenti().salvaTutti(listOf(AbbinamentoSpotify(chiaveAlbum(a), a.titolo, a.artista, scelto?.id,
                    if (scelto != null) "CERTO" else "NESSUNO", if (scelto != null) 1.0 else 0.0, adesso)))
            }
        }
        return errori
    }

    /** null = ricerca non riuscita; Result con null = cercato ma non trovato. */
    private suspend fun cercaAlbum(a: AlbumSpotify): kotlin.Result<Album?>? {
        val titolo = Rilevanza.normalizza(Abbinatore.pulisci(a.titolo))
        val artista = Rilevanza.normalizza(a.artista)
        return conRitmo(a.titolo) {
            val scelto = ytm.cercaAlbum("${a.titolo} ${a.artista}").take(6).firstOrNull { c ->
                val t2 = Rilevanza.normalizza(c.titolo)
                (t2 == titolo || " $t2 ".contains(" $titolo ") || " $titolo ".contains(" $t2 ")) &&
                    (artista.isEmpty() || Rilevanza.normalizza(c.artista.orEmpty()).contains(artista))
            }
            kotlin.Result.success(scelto)
        }
    }

    /** Spotify → chiave del brano di YouTube Music, solo per gli abbinamenti buoni (certi e incerti non scartati). */
    private suspend fun abbinati(chiavi: List<String>): Map<String, String> = chiavi.distinct().chunked(VARIABILI)
        .flatMap { app.db.abbinamenti().di(it) }
        .filter { it.chiaveBrano != null && (it.esito == "CERTO" || it.esito == "INCERTO") }
        .associate { it.chiaveSpotify to it.chiaveBrano!! }

    // ------------------------------------------------------------ Applicazione (ripetibile)

    private suspend fun applica(e: EsportazioneSpotify): Data {
        avanza("salvo", 0, 0)
        val adesso = System.currentTimeMillis()
        val tutte = e.braniUnici().map { it.chiave }
        val mappa = abbinati(tutte)
        val esiti = tutte.chunked(VARIABILI).flatMap { app.db.abbinamenti().di(it) }.groupingBy { it.esito }.eachCount()

        // Piaciuti → Preferiti, nell'ordine di Spotify.
        val preferiti = e.piaciuti.mapNotNull { mappa[it.chiave] }.distinct()
        app.db.preferiti().aggiungiBrani(preferiti.mapIndexed { i, k -> PreferitoBrano(k, adesso - (preferiti.size - i) * 1000L) })

        // Playlist: una per playlist di Spotify, rifatta ogni volta (niente doppioni).
        var nPlaylist = 0
        for (p in e.playlist) {
            val chiavi = p.brani.mapNotNull { mappa[it.chiave] }.distinct()
            if (chiavi.isEmpty()) continue
            salvaPlaylist(p, chiavi, adesso); nPlaylist++
        }

        // Album salvati → Album preferiti.
        val album = e.album.map { chiaveAlbum(it) }.chunked(VARIABILI).flatMap { app.db.abbinamenti().di(it) }.mapNotNull { it.chiaveBrano.takeIf { _ -> it.esito == "CERTO" } }
        app.db.preferiti().aggiungiAlbumTutti(album.map { PreferitoAlbum(it, adesso) })

        // Cronologia: solo gli ascolti più recenti dell'ultima importazione.
        val finoA = app.preferenze.ascoltiSpotifyFinoA()
        val ascolti = e.piuAscoltati.flatMap { a ->
            val k = mappa[a.brano.chiave] ?: return@flatMap emptyList()
            a.ascolti.filter { it.first > finoA }.map { (fine, ms) -> Ascolto(chiaveBrano = k, inizio = fine - ms, secondi = (ms / 1000).toInt(), saltato = false) }
        }
        ascolti.chunked(1000).forEach { app.db.ascolti().registraTutti(it) }
        e.piuAscoltati.flatMap { it.ascolti }.maxOfOrNull { it.first }?.let { if (it > finoA) app.preferenze.impostaAscoltiSpotifyFinoA(it) }
        if (ascolti.isNotEmpty()) runCatching { app.home.aggiorna() }

        return workDataOf(
            FASE to "fatto", CERTI to (esiti["CERTO"] ?: 0), INCERTI to (esiti["INCERTO"] ?: 0), NESSUNO to (esiti["NESSUNO"] ?: 0),
            PLAYLIST to nPlaylist, ALBUM to album.size, ASCOLTI to ascolti.size, TOTALE to tutte.size, "preferiti" to preferiti.size,
        )
    }

    private suspend fun salvaPlaylist(p: PlaylistSpotify, chiavi: List<String>, adesso: Long) {
        val idEsterno = "spotify:zip:${p.nome}"
        val id = app.db.playlist().perIdEsterno(idEsterno) ?: app.db.playlist().crea(
            PlaylistEntita(nome = p.nome, origine = "spotify", creataIl = adesso, modificataIl = adesso, seguita = false, idEsterno = idEsterno),
        )
        app.db.playlist().impostaBrani(id, chiavi, adesso)
    }

    // ------------------------------------------------------------ Avanzamento

    @Volatile private var ultimi = 0 to 0

    private suspend fun avanza(fase: String, fatti: Int, totale: Int) {
        if (totale > 0) ultimi = fatti to totale
        setProgress(workDataOf(ImportaSpotify.FASE to fase, ImportaSpotify.FATTI to fatti, ImportaSpotify.TOTALE to totale))
        runCatching { setForeground(avviso(fase, fatti, totale)) }
        if (fase == "abbino" && (fatti % 200 < BLOCCO || fatti == totale)) Log.i("Importa", "Abbinati $fatti di $totale")
    }

    private fun avviso(fase: String, fatti: Int, totale: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(canale, "Importazione", NotificationManager.IMPORTANCE_LOW))
        val testo = when (fase) {
            "abbino" -> "Cerco i brani su YouTube Music: $fatti di $totale"
            "album" -> "Cerco gli album: $fatti di $totale"
            "salvo" -> "Salvo preferiti e playlist"
            else -> "Leggo il file di Spotify"
        }
        val n = NotificationCompat.Builder(applicationContext, canale)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle("Importazione da Spotify")
            .setContentText(testo)
            .setProgress(totale, fatti, totale == 0)
            .setOngoing(true).setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(4343, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(4343, n)
    }
}

/** Ritmo delle ricerche: al massimo una ogni [intervalloMs]; dopo un rifiuto di YouTube tutti aspettano [pausaMs]. */
internal class Ritmo(private val intervalloMs: Long = 800, private val pausaMs: Long = 60_000) {
    private val blocco = kotlinx.coroutines.sync.Mutex()
    private var prossimo = 0L
    @Volatile var rifiutiDiFila = 0
        private set

    suspend fun attendi() {
        val attesa = blocco.withLock {
            val adesso = System.currentTimeMillis()
            val quando = maxOf(adesso, prossimo)
            prossimo = quando + intervalloMs
            quando - adesso
        }
        if (attesa > 0) delay(attesa)
    }

    suspend fun rifiutato() = blocco.withLock {
        prossimo = maxOf(prossimo, System.currentTimeMillis() + pausaMs)
        rifiutiDiFila++
    }

    fun riuscito() { rifiutiDiFila = 0 }

    companion object {
        fun eRifiuto(e: Throwable) = it.fonoteca.sorgenti.Vigile.eRifiuto(e) || e.message?.let { "risposto 403" in it || "risposto 429" in it } == true
    }
}
