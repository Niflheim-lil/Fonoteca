package it.fonoteca.account

import it.fonoteca.Registro
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.PlaylistSc
import it.fonoteca.sorgenti.ProfiloSc
import it.fonoteca.sorgenti.ProfiloSoundCloud
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** Quello che il pannello mostra del profilo salvato: nome, link e conteggi dell'ultima importazione. */
data class ProfiloSoundCloudSalvato(val nome: String? = null, val link: String? = null, val miPiace: Int = 0, val playlist: Int = 0)

/**
 * Dove resta il profilo SoundCloud collegato: sul telefono le SharedPreferences "soundcloud" di sempre, sul PC
 * soundcloud.json nella cartella dei dati. Le letture e le scritture sono quelle che il telefono faceva già, nello
 * stesso ordine: profilo (nome, link e id) al collegamento, conteggi dopo ogni importazione, tutto via scollegando.
 * L'id si legge a parte, solo per "Aggiorna", come prima.
 */
interface ArchivioSoundCloud {
    fun leggi(): ProfiloSoundCloudSalvato
    /** L'id del profilo collegato, 0 se non c'è. */
    fun id(): Long
    fun salvaProfilo(nome: String, link: String, id: Long)
    fun salvaConteggi(miPiace: Int, playlist: Int)
    fun cancella()
}

/** Le letture da SoundCloud, separate perché le prove possano farle senza rete. */
interface LettoreSoundCloud {
    fun profilo(testo: String): ProfiloSc
    fun miPiace(id: Long): List<Brano>
    fun playlist(id: Long): List<PlaylistSc>
    fun braniPlaylist(id: Long): List<Brano>
}

/** Le letture vere, dall'API pubblica di SoundCloud (non passano dal Vigile di YouTube). */
object SoundCloudInRete : LettoreSoundCloud {
    override fun profilo(testo: String) = ProfiloSoundCloud.profilo(testo)
    override fun miPiace(id: Long) = ProfiloSoundCloud.miPiace(id)
    override fun playlist(id: Long) = ProfiloSoundCloud.playlist(id)
    override fun braniPlaylist(id: Long) = ProfiloSoundCloud.braniPlaylist(id)
}

/**
 * SoundCloud collegato dal profilo pubblico (26/11, richiesta di Claudio): si scrive il nome o si incolla il link,
 * e i "Mi piace" e le playlist arrivano in Libreria tra le playlist seguite ("Mi piace su SoundCloud" più una per
 * ogni playlist), da ascoltare e scaricare come le altre. Niente password, niente pagina di accesso che si blocca.
 * "Aggiorna" rilegge tutto; "Scollega" toglie le playlist arrivate da SoundCloud.
 *
 * Una sola copia per telefono e PC (W12b): cambia solo l'[archivio]. Il [db] si chiede solo quando serve, come
 * faceva il telefono con il suo database pigro; i lavori girano in [ambito] su [io].
 */
class CollegamentoSoundCloud(
    private val archivio: ArchivioSoundCloud,
    private val db: () -> FonotecaDb,
    private val ambito: CoroutineScope,
    private val rete: LettoreSoundCloud = SoundCloudInRete,
    private val io: CoroutineContext = Dispatchers.IO,
) : ServizioSoundCloud {
    private val _stato = MutableStateFlow(StatoSoundCloud())
    override val stato: StateFlow<StatoSoundCloud> = _stato.asStateFlow()

    /** Il profilo salvato, all'avvio. */
    fun inizializza() {
        val p = archivio.leggi()
        _stato.value = StatoSoundCloud(p.nome, p.link, p.miPiace, p.playlist)
    }

    /** Collega il profilo scritto in [testo] e importa subito. */
    override fun collega(testo: String) = avvia {
        _stato.value = _stato.value.copy(inCorso = "Cerco il profilo…", errore = null)
        val profilo = rete.profilo(testo)
        archivio.salvaProfilo(profilo.nome, profilo.link, profilo.id)
        _stato.value = _stato.value.copy(nome = profilo.nome, link = profilo.link)
        importa(profilo.id)
    }

    /** Rilegge "Mi piace" e playlist del profilo collegato. */
    override fun aggiorna() = avvia {
        val id = archivio.id().takeIf { it > 0 } ?: return@avvia
        importa(id)
    }

    /** Toglie il collegamento e le playlist arrivate da SoundCloud (i brani scaricati restano nell'archivio). */
    override fun scollega() {
        ambito.launch(io) {
            db().playlist().eliminaDaSoundCloud()
        }
        archivio.cancella()
        _stato.value = StatoSoundCloud()
    }

    private fun avvia(lavoro: suspend () -> Unit) {
        if (_stato.value.inCorso != null) return
        ambito.launch(io) {
            try { lavoro() }
            catch (e: Exception) {
                Registro.w("SoundCloud", "Collegamento non riuscito", e)
                _stato.value = _stato.value.copy(inCorso = null, errore = when {
                    e.message?.contains("non trovato") == true -> "Profilo non trovato: controlla il nome o incolla il link del profilo."
                    e.message?.contains("Scrivi il nome") == true || e.message?.contains("Non è un profilo") == true -> e.message
                    else -> "SoundCloud non risponde. Controlla la connessione e riprova."
                })
            }
        }
    }

    private suspend fun importa(id: Long) {
        _stato.value = _stato.value.copy(inCorso = "Leggo i tuoi Mi piace…", errore = null)
        val miPiace = rete.miPiace(id)
        salva("sc:mi_piace:$id", "Mi piace su SoundCloud", miPiace, miPiace.firstOrNull()?.copertina)
        _stato.value = _stato.value.copy(inCorso = "Leggo le tue playlist…")
        val elenco = rete.playlist(id)
        elenco.forEachIndexed { i, p ->
            _stato.value = _stato.value.copy(inCorso = "Playlist ${i + 1} di ${elenco.size}…")
            runCatching { rete.braniPlaylist(p.id) }
                .onSuccess { salva("sc:pl:${p.id}", p.titolo, it, p.copertina) }
                .onFailure { Registro.w("SoundCloud", "Playlist ${p.titolo} non letta: ${it.message}") }
        }
        archivio.salvaConteggi(miPiace.size, elenco.size)
        _stato.value = _stato.value.copy(miPiace = miPiace.size, playlist = elenco.size, inCorso = null)
    }

    /** Una playlist seguita, creata la prima volta e poi aggiornata (stessi brani, stesso ordine di SoundCloud). */
    private suspend fun salva(idEsterno: String, nome: String, brani: List<Brano>, copertina: String?) = withContext(io) {
        val db = db()
        val adesso = System.currentTimeMillis()
        db.brani().inserisciSeMancano(brani.distinctBy { it.chiave() }.map { it.entita(adesso) })
        val id = db.playlist().perIdEsterno(idEsterno)
            ?: db.playlist().crea(PlaylistEntita(nome = nome, origine = "soundcloud", creataIl = adesso, modificataIl = adesso,
                seguita = true, autore = _stato.value.nome, idEsterno = idEsterno, copertina = copertina))
        // A ogni aggiornamento anche l'immagine (artwork_url, già nell'elenco delle playlist: nessuna richiesta in più).
        copertina?.let { db.playlist().immagineOriginale(id, it) }
        db.playlist().impostaBrani(id, brani.map { it.chiave() }, adesso)
    }
}
