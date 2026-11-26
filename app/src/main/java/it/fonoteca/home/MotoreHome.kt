package it.fonoteca.home

import android.content.Context
import android.util.Log
import androidx.work.*
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.BranoAscoltato
import it.fonoteca.sorgenti.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.temporal.IsoFields
import java.util.concurrent.TimeUnit

@Serializable
data class Raccolta(val id: String, val titolo: String, val sottotitolo: String, val brani: List<Brano>)

@Serializable
data class ContenutoHome(
    val consigliati: List<Brano> = emptyList(),
    val novita: List<Album> = emptyList(),
    val fuoriTema: List<Brano> = emptyList(),
    val raccolte: List<Raccolta> = emptyList(),
    /** Settimana delle raccolte ("2026-W48"): cambia il lunedì. */
    val settimana: String = "",
    val scaffali: List<Scaffale> = emptyList(),
    val generataIl: Long = 0,
)

fun BranoAscoltato.brano(): Brano = Brano(
    fonte = runCatching { Fonte.valueOf(fonte) }.getOrDefault(Fonte.YOUTUBE_MUSIC), id = idFonte, titolo = titolo,
    artisti = artisti.split(it.fonoteca.dati.BranoEntita.SEPARATORE_ARTISTI).filter { it.isNotBlank() },
    album = album, durataSecondi = durataSecondi, copertina = copertina, albumId = albumId,
)

/** Perché la Home non si è aggiornata. */
enum class ProblemaHome { RETE, PAUSA }

/**
 * La Home (compiti 28-30), calcolata sul telefono dalla cronologia degli ascolti e da YouTube Music, senza account.
 * Si salva in un file: all'apertura si vede subito (anche offline), poi si aggiorna in sottofondo se è vecchia.
 */
class MotoreHome(private val ctx: Context) {
    private val app get() = ctx.applicationContext as FonotecaApp
    private val file get() = File(ctx.filesDir, "home.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val ytm = YouTubeMusic()
    private val blocco = Mutex()
    private val _contenuto = MutableStateFlow<ContenutoHome?>(null)
    val contenuto: StateFlow<ContenutoHome?> = _contenuto.asStateFlow()
    private val _inAggiornamento = MutableStateFlow(false)
    val inAggiornamento: StateFlow<Boolean> = _inAggiornamento.asStateFlow()

    /** Perché l'ultimo aggiornamento non è riuscito (niente rete, pausa chiesta da YouTube), o null se è andato bene. */
    private val _problema = MutableStateFlow<ProblemaHome?>(null)
    val problema: StateFlow<ProblemaHome?> = _problema.asStateFlow()

    companion object {
        private const val VECCHIA_MS = 6 * 60 * 60 * 1000L
        private const val GIORNO = 24 * 60 * 60 * 1000L
        fun settimana(d: LocalDate = LocalDate.now()) = "%d-W%02d".format(d.get(IsoFields.WEEK_BASED_YEAR), d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
    }

    /** Solo l'ultima Home salvata, senza aggiornarla (per Android Auto). */
    suspend fun salvata(): ContenutoHome? = withContext(Dispatchers.IO) {
        if (_contenuto.value == null) _contenuto.value = runCatching { json.decodeFromString<ContenutoHome>(file.readText()) }.getOrNull()
        _contenuto.value
    }

    suspend fun apri() = withContext(Dispatchers.IO) {
        if (_contenuto.value == null) _contenuto.value = runCatching { json.decodeFromString<ContenutoHome>(file.readText()) }.getOrNull()
        val c = _contenuto.value
        if (c == null || System.currentTimeMillis() - c.generataIl > VECCHIA_MS || c.settimana != settimana()) aggiorna()
    }

    /**
     * Rifà la Home. Prima una sola richiesta di prova (la Home di YouTube Music): se non risponde (niente rete, o il
     * vigile in pausa perché YouTube l'ha chiesto) ci si ferma lì, si tiene la Home salvata così com'è, senza segnarla
     * come nuova (prima della 0.6.2 un'apertura offline salvava una Home vuota per 6 ore), e si dice perché.
     */
    suspend fun aggiorna() = blocco.withLock {
        withContext(Dispatchers.IO + it.fonoteca.sorgenti.Vigile.sottofondo()) {
            _inAggiornamento.value = true
            try {
                val prova = runCatching { ytm.home() }
                prova.exceptionOrNull()?.let { e ->
                    Log.w("Home", "YouTube Music non risponde: tengo la Home salvata (${e.message})")
                    _problema.value = if (it.fonoteca.sorgenti.Vigile.eRifiuto(e)) ProblemaHome.PAUSA else ProblemaHome.RETE
                    return@withContext
                }
                _problema.value = null
                val prima = _contenuto.value ?: ContenutoHome()
                val adesso = System.currentTimeMillis()
                val asc = app.db.ascolti()
                val semi = asc.piuAscoltati(adesso - 30 * GIORNO, 8).map { it.brano() }.filter { it.fonte == Fonte.YOUTUBE_MUSIC }
                val recenti = asc.recenti(40).first().map { it.chiave }.toSet()
                val noti = asc.artistiPiuAscoltati(0, 100).map { Rilevanza.normalizza(it.nome) }.toSet()

                coroutineScope {
                    val scaffali = prova.getOrDefault(prima.scaffali)
                    val novita = async { runCatching { ordinaNovita(ytm.novita(), noti) }.getOrDefault(prima.novita) }
                    val consigliati = async { runCatching { consigliati(semi.take(3), recenti) }.getOrDefault(prima.consigliati) }
                    val fuori = async { runCatching { fuoriTema(asc.artistiPiuAscoltati(adesso - 90 * GIORNO, 2).map { it.nome }, noti) }.getOrDefault(prima.fuoriTema) }
                    val sett = settimana()
                    val raccolte = async { if (prima.settimana == sett && prima.raccolte.isNotEmpty()) prima.raccolte else runCatching { raccolte(adesso) }.getOrDefault(prima.raccolte) }
                    val nuovo = ContenutoHome(consigliati.await(), novita.await(), fuori.await(), raccolte.await(), sett, scaffali, adesso)
                    _contenuto.value = nuovo
                    file.writeText(json.encodeToString(ContenutoHome.serializer(), nuovo))
                }
            } catch (e: Exception) {
                Log.w("Home", "Aggiornamento della Home non riuscito", e)
            } finally { _inAggiornamento.value = false }
        }
    }

    private fun chiave(b: Brano) = if (b.fonte == Fonte.SOUNDCLOUD) "sc:${b.id}" else "yt:${b.id}"

    /** Radio dei brani più ascoltati, alternate, senza i brani appena sentiti né i semi. */
    private suspend fun consigliati(semi: List<Brano>, recenti: Set<String>): List<Brano> = coroutineScope {
        if (semi.isEmpty()) return@coroutineScope emptyList()
        val radio = semi.map { s -> async { runCatching { ytm.radio(s.id).drop(1) }.getOrDefault(emptyList()) } }.awaitAll()
        val esclusi = recenti + semi.map(::chiave)
        intreccia(radio).filter { chiave(it) !in esclusi }.distinctBy { it.id }.take(30)
    }

    /** Prima le uscite degli artisti ascoltati, poi le altre. */
    private fun ordinaNovita(l: List<Album>, noti: Set<String>): List<Album> {
        val (suoi, altri) = l.partition { a -> a.artista?.split(",", " e ")?.any { Rilevanza.normalizza(it) in noti } == true }
        return (suoi + altri).take(40)
    }

    /** Fuori tema: i simili dei simili degli artisti più ascoltati, esclusi quelli già noti; i loro brani più ascoltati. */
    private suspend fun fuoriTema(nomi: List<String>, noti: Set<String>): List<Brano> = coroutineScope {
        if (nomi.isEmpty()) return@coroutineScope emptyList()
        val primi = nomi.mapNotNull { n -> runCatching { ytm.cercaArtisti(n).firstOrNull { Rilevanza.normalizza(it.nome) == Rilevanza.normalizza(n) } }.getOrNull() }
        val simili = primi.map { a -> async { runCatching { ytm.paginaArtista(a.id).simili.take(3) }.getOrDefault(emptyList()) } }.awaitAll().flatten()
        val vicini = (primi + simili).map { Rilevanza.normalizza(it.nome) }.toSet()
        val lontani = simili.map { a -> async { runCatching { ytm.paginaArtista(a.id).simili }.getOrDefault(emptyList()) } }.awaitAll().flatten()
            .filter { Rilevanza.normalizza(it.nome) !in noti && Rilevanza.normalizza(it.nome) !in vicini }.distinctBy { it.id }.shuffled().take(6)
        lontani.map { a -> async { runCatching { ytm.paginaArtista(a.id).braniTop.take(2) }.getOrDefault(emptyList()) } }.awaitAll().flatten().take(16)
    }

    /** Le raccolte della settimana (compito 30). */
    private suspend fun raccolte(adesso: Long): List<Raccolta> = coroutineScope {
        val asc = app.db.ascolti()
        val l = mutableListOf<Raccolta>()
        val ripetizione = asc.piuAscoltati(adesso - 28 * GIORNO, 30).map { it.brano() }
        if (ripetizione.size >= 5) l += Raccolta("ripetizione", "In ripetizione", "I brani che hai sentito di più nelle ultime quattro settimane", ripetizione)
        val semi = asc.piuAscoltati(adesso - 60 * GIORNO, 5).map { it.brano() }.filter { it.fonte == Fonte.YOUTUBE_MUSIC }
        if (semi.isNotEmpty()) {
            val maiSentiti = asc.maiAscoltatiEsclusi().toSet()
            val radio = semi.map { s -> async { runCatching { ytm.radio(s.id).drop(1) }.getOrDefault(emptyList()) } }.awaitAll()
            val scoperte = intreccia(radio).filter { chiave(it) !in maiSentiti }.distinctBy { it.id }.take(30)
            if (scoperte.size >= 5) l += Raccolta("scoperte", "Scoperte della settimana", "Brani simili ai tuoi preferiti, che non hai mai ascoltato", scoperte)
        }
        val riscoperte = asc.riscoperte(adesso - 90 * GIORNO, 3, 25).map { it.brano() }
        if (riscoperte.size >= 5) l += Raccolta("riscoperte", "Riscoperte", "Brani che amavi mesi fa e non senti da un po'", riscoperte)
        l
    }

    private fun <T> intreccia(liste: List<List<T>>): List<T> {
        val r = mutableListOf<T>(); var i = 0
        while (liste.any { i < it.size }) { liste.forEach { if (i < it.size) r += it[i] }; i++ }
        return r
    }
}

/** Ogni giorno (con la rete): aggiorna la Home; il lunedì rifà le raccolte della settimana (compito 30). */
class LavoroHome(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        (applicationContext as FonotecaApp).home.aggiorna()
        return Result.success()
    }
    companion object {
        fun pianifica(ctx: Context) = WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "home", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<LavoroHome>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }
}
