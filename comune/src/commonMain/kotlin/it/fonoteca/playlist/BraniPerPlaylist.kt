package it.fonoteca.playlist

import it.fonoteca.Registro
import it.fonoteca.dati.chiave
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Radio
import it.fonoteca.sorgenti.Rilevanza
import it.fonoteca.sorgenti.RilevanzaSoundCloud
import it.fonoteca.sorgenti.RisultatiRicerca
import it.fonoteca.sorgenti.SoundCloud
import it.fonoteca.sorgenti.Vigile
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.WeakHashMap

/**
 * Da dove arrivano i brani da aggiungere a una playlist propria (S3, richieste di Claudio: cercare e farsi consigliare
 * brani dalla pagina della playlist). Le stesse sorgenti della schermata Cerca e della radio; nelle prove e nelle foto
 * una finta, così nessuna prova va in rete. Ogni funzione è una richiesta sola.
 */
interface FonteBraniPlaylist {
    /** La sezione Brani di YouTube Music per [testo] (la stessa della linguetta Brani di Cerca). */
    suspend fun braniYouTube(testo: String): List<Brano>

    /** I brani di SoundCloud per [testo], come nella ricerca. */
    suspend fun braniSoundCloud(testo: String): List<Brano>

    /** La radio di YouTube Music a partire da [seme]: brani simili, la stessa della coda automatica. */
    suspend fun radio(seme: Brano): List<Brano>
}

/** Le sorgenti vere: YouTube Music e SoundCloud. I consigli passano dal Vigile con la priorità bassa, come la radio. */
object FonteBraniInRete : FonteBraniPlaylist {
    private val ytm by lazy { YouTubeMusic() }
    private val sc by lazy { SoundCloud() }
    private val nessuno = RisultatiRicerca(emptyList(), emptyList(), emptyList())

    override suspend fun braniYouTube(testo: String): List<Brano> =
        withContext(Dispatchers.IO) { ytm.sezione(testo, YouTubeMusic.Filtro.BRANI, nessuno).brani }

    override suspend fun braniSoundCloud(testo: String): List<Brano> =
        withContext(Dispatchers.IO) { sc.cercaBrani(testo, QUANTI_SOUNDCLOUD) }

    override suspend fun radio(seme: Brano): List<Brano> =
        withContext(Dispatchers.IO + Vigile.sottofondo()) { ytm.radio(seme.id) }

    private const val QUANTI_SOUNDCLOUD = 30
}

/** Un brano con titolo, album e artisti già normalizzati ([Rilevanza.normalizza]), per filtrarlo mentre si scrive. */
class BranoCercabile(val brano: Brano) {
    internal val testi: List<String> = (listOf(brano.titolo, brano.album.orEmpty()) + brano.artisti).map(Rilevanza::normalizza)
}

/**
 * [brani] pronti per [braniCheCorrispondono]: la normalizzazione (la parte pesante) si fa una volta per elenco, non a
 * ogni carattere scritto.
 */
fun preparaPerCercare(brani: List<Brano>): List<BranoCercabile> = brani.map(::BranoCercabile)

/**
 * I primi [quanti] brani di [brani] (preferiti, libreria) che contengono [testo] nel titolo, negli artisti o
 * nell'album, senza badare ad accenti e maiuscole. Niente rete; si normalizza solo [testo].
 */
fun braniCheCorrispondono(brani: List<BranoCercabile>, testo: String, quanti: Int = Int.MAX_VALUE): List<Brano> {
    if (testo.isBlank()) return emptyList()
    val q = Rilevanza.normalizza(testo.trim())
    return brani.asSequence().filter { b -> b.testi.any { it.contains(q) } }.take(quanti).map { it.brano }.toList()
}

/**
 * Lo stato della ricerca nella pagina di una playlist: [youtube] e [soundcloud] (solo quelli che YouTube Music non ha)
 * per il testo [cercato]; [errore] se YouTube Music non ha risposto.
 */
data class StatoRicercaPlaylist(
    val testo: String = "",
    val inCorso: Boolean = false,
    val errore: String? = null,
    val cercato: String? = null,
    val youtube: List<Brano> = emptyList(),
    val soundcloud: List<Brano> = emptyList(),
)

/**
 * La ricerca dentro la pagina di una playlist, leggera come quella di Cerca: mentre si scrive, dopo [attesaMs] di pausa,
 * una richiesta a YouTube Music (la sezione Brani) e una a SoundCloud; scrivendo altro quelle in corso si annullano, e
 * le ricerche degli ultimi 10 minuti si riusano senza richiedere nulla. La [memoria] non è della ricerca ma della
 * sorgente: chiusa e riaperta la ricerca, la stessa parola non torna in rete.
 */
class RicercaPerPlaylist(
    private val fonte: FonteBraniPlaylist,
    private val ambito: CoroutineScope,
    private val attesaMs: Long = ATTESA_MS,
    private val memoria: MemoriaRicerchePlaylist = MemoriaRicerchePlaylist.di(fonte),
) {
    private val _stato = MutableStateFlow(StatoRicercaPlaylist())
    val stato: StateFlow<StatoRicercaPlaylist> = _stato.asStateFlow()
    private var lavoro: Job? = null

    fun scrivi(t: String) {
        _stato.update { it.copy(testo = t) }
        lavoro?.cancel()
        if (t.isBlank()) { _stato.value = StatoRicercaPlaylist(); return }
        lavoro = ambito.launch { delay(attesaMs); avvia(t, true) }
    }

    /** Tasto "cerca" o "Riprova": subito, e chiedendo di nuovo anche se la ricerca è ricordata. */
    fun cercaSubito() {
        lavoro?.cancel()
        val t = _stato.value.testo
        if (t.isNotBlank()) lavoro = ambito.launch { avvia(t, false) }
    }

    private suspend fun avvia(t: String, ricordata: Boolean) {
        if (ricordata) memoria.leggi(t)?.let { m ->
            _stato.update { if (it.testo == t) m.copy(testo = t, cercato = t) else it }
            return
        }
        _stato.update { it.copy(inCorso = true, errore = null) }
        coroutineScope {
            val soundcloud = async {
                try { fonte.braniSoundCloud(t) } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Registro.w("Playlist", "SoundCloud non ha risposto per \"$t\"", e); emptyList() }
            }
            var errore: String? = null
            val youtube = try { Rilevanza.brani(fonte.braniYouTube(t), t, null).take(QUANTI_YOUTUBE) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    Registro.w("Playlist", "Ricerca \"$t\" non riuscita", e)
                    errore = if (Vigile.eRifiuto(e)) "YouTube Music ha ricevuto troppe richieste da questa rete e per qualche minuto non risponde. Riprova più tardi."
                        else "Ricerca non riuscita. Controlla la connessione e riprova."
                    emptyList()
                }
            val soloSc = RilevanzaSoundCloud.soloSuSoundCloud(soundcloud.await(), youtube).take(QUANTI_SOUNDCLOUD)
            val nuovo = StatoRicercaPlaylist(t, false, errore, t, youtube, soloSc)
            _stato.update { if (it.testo == t) nuovo else it }
            if (errore == null) memoria.ricorda(t, nuovo)
        }
    }

    companion object {
        /** La stessa pausa della schermata Cerca. */
        const val ATTESA_MS = 450L
        const val QUANTI_YOUTUBE = 20
        const val QUANTI_SOUNDCLOUD = 10
    }
}

/**
 * Le ricerche riuscite della pagina di una playlist: le ultime [VOCI], ognuna per [DURATA_MS]. Vive fuori dal pannello
 * della ricerca, una per sorgente ([di]), come [ConsigliPlaylist.comuni]: chiudere e riaprire la ricerca, o sul PC il
 * pannello che passa da accanto ai brani a tutta la pagina, non rifà le richieste. Il testo conta senza spazi ai lati
 * né maiuscole.
 */
class MemoriaRicerchePlaylist(private val orologio: () -> Long = System::currentTimeMillis) {
    private class Ricordo(val stato: StatoRicercaPlaylist, val quando: Long)
    private val voci = object : LinkedHashMap<String, Ricordo>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Ricordo>?) = size > VOCI
    }
    private fun chiave(t: String) = t.trim().lowercase()

    /** La ricerca di [testo] se è ricordata e vale ancora. */
    fun leggi(testo: String): StatoRicercaPlaylist? = synchronized(this) {
        voci[chiave(testo)]?.takeIf { orologio() - it.quando < DURATA_MS }?.stato
    }

    fun ricorda(testo: String, stato: StatoRicercaPlaylist) = synchronized(this) { voci[chiave(testo)] = Ricordo(stato, orologio()) }

    companion object {
        const val VOCI = 20
        const val DURATA_MS = 10 * 60_000L

        // Una per sorgente: nel programma ce n'è una sola (quella in rete), nelle prove ognuna ha la sua finta.
        private val perFonte = WeakHashMap<FonteBraniPlaylist, MemoriaRicerchePlaylist>()

        /** La memoria di tutto il programma per le ricerche fatte con [fonte]. */
        fun di(fonte: FonteBraniPlaylist): MemoriaRicerchePlaylist = synchronized(perFonte) { perFonte.getOrPut(fonte) { MemoriaRicerchePlaylist() } }
    }
}

/**
 * I brani consigliati per una playlist propria: la radio di YouTube Music di due suoi brani (due richieste), mescolata,
 * senza i brani già nella playlist né le loro altre versioni, con gli artisti alternati. Si chiede una volta per
 * playlist e si tiene per [DURATA_MS]: riaprire la pagina, scorrerla o aggiungere un brano non fa altre richieste
 * (i consigli si rifiltrano con [escludiPresenti]). Senza rete i consigli sono vuoti, mai un errore; un tentativo
 * non riuscito si ripete solo dopo [DURATA_FALLITA_MS]. Una richiesta in corso continua anche se la pagina si chiude,
 * così riaprendola non riparte da capo.
 */
class ConsigliPlaylist(
    private val ambito: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val orologio: () -> Long = System::currentTimeMillis,
) {
    private class Voce(val brani: List<Brano>, val quando: Long, val riuscita: Boolean)
    private val memoria = HashMap<Long, Voce>()
    private val inCorso = HashMap<Long, Deferred<List<Brano>>>()

    /** I consigli già in memoria per la playlist [id], se valgono ancora: per mostrarli subito, senza attese. */
    fun ricordati(id: Long): List<Brano>? = synchronized(this) { memoria[id]?.takeIf { valida(it) }?.brani }

    /**
     * I consigli per la playlist [id] con i brani [brani]: quelli in memoria se valgono ancora, altrimenti la radio dei
     * semi del giro [giro] ([semi]). Con [giro] maggiore di zero ("Altri consigli") si chiedono sempre semi nuovi.
     */
    suspend fun raccolta(id: Long, brani: List<Brano>, fonte: FonteBraniPlaylist, giro: Int = 0): List<Brano> {
        val semi = semi(brani, giro)
        if (semi.isEmpty()) return emptyList()
        val lavoro = synchronized(this) {
            if (giro == 0) memoria[id]?.takeIf { valida(it) }?.let { return it.brani }
            inCorso[id]?.takeIf { it.isActive } ?: ambito.async { chiedi(id, semi, brani, fonte) }.also { inCorso[id] = it }
        }
        return lavoro.await()
    }

    private fun valida(v: Voce): Boolean = orologio() - v.quando < if (v.riuscita) DURATA_MS else DURATA_FALLITA_MS

    private suspend fun chiedi(id: Long, semi: List<Brano>, brani: List<Brano>, fonte: FonteBraniPlaylist): List<Brano> {
        val radio = semi.map { s ->
            try { fonte.radio(s) } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Registro.w("Playlist", "Consigli non letti da ${s.id}: ${e.message}"); null }
        }
        val riuscite = radio.filterNotNull()
        val alternati = (0 until (riuscite.maxOfOrNull { it.size } ?: 0)).flatMap { i -> riuscite.mapNotNull { it.getOrNull(i) } }
        val esito = Radio.diversifica(escludiPresenti(alternati, brani), emptyList(), ModoRadio.GENERE, null).take(QUANTI)
        synchronized(this) {
            memoria[id] = Voce(esito, orologio(), riuscite.isNotEmpty())
            inCorso.remove(id)
        }
        return esito
    }

    companion object {
        /** Quelli di tutto il programma: la memoria vale per ogni pagina di playlist che si apre. */
        val comuni = ConsigliPlaylist()

        const val SEMI = 2
        const val QUANTI = 30
        /** Quanti se ne vedono insieme in fondo alla pagina. */
        const val VISIBILI = 8
        const val DURATA_MS = 30 * 60_000L
        const val DURATA_FALLITA_MS = 2 * 60_000L

        /**
         * I brani da cui partire: quelli di YouTube Music (SoundCloud non ha la radio), dagli ultimi aggiunti. Il giro 0
         * prende gli ultimi due; ogni giro dopo i due prima, e ricomincia dalla fine quando li ha passati tutti.
         */
        fun semi(brani: List<Brano>, giro: Int = 0): List<Brano> {
            val yt = brani.filter { it.fonte == Fonte.YOUTUBE_MUSIC }.asReversed().distinctBy { it.id }
            if (yt.isEmpty()) return emptyList()
            val inizio = (giro * SEMI) % yt.size
            return (0 until minOf(SEMI, yt.size)).map { yt[(inizio + it) % yt.size] }.distinctBy { it.id }
        }

        /** [proposti] senza i brani di [presenti]: né lo stesso brano né un'altra sua versione dello stesso artista. */
        fun escludiPresenti(proposti: List<Brano>, presenti: List<Brano>): List<Brano> {
            if (presenti.isEmpty()) return proposti
            val chiavi = presenti.mapTo(HashSet()) { it.chiave() }
            val impronte = presenti.mapTo(HashSet(), ::impronta)
            return proposti.filter { it.chiave() !in chiavi && impronta(it) !in impronte }
        }

        private fun impronta(b: Brano) = Rilevanza.titoloBase(b.titolo) + "|" + Radio.artistaPrincipale(b)
    }
}
