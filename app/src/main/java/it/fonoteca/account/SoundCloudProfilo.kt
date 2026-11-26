package it.fonoteca.account

import android.content.Context
import android.util.Log
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ProfiloSoundCloud
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo stato del collegamento a SoundCloud, per le Impostazioni e la Libreria. */
data class StatoSoundCloud(
    val nome: String? = null,
    val link: String? = null,
    val miPiace: Int = 0,
    val playlist: Int = 0,
    val inCorso: String? = null,
    val errore: String? = null,
) { val collegato get() = link != null }

/**
 * SoundCloud collegato dal profilo pubblico (26/11, richiesta di Claudio): si scrive il nome o si incolla il link,
 * e i "Mi piace" e le playlist arrivano in Libreria tra le playlist seguite ("Mi piace su SoundCloud" più una per
 * ogni playlist), da ascoltare e scaricare come le altre. Niente password, niente pagina di accesso che si blocca.
 * "Aggiorna" rilegge tutto; "Scollega" toglie le playlist arrivate da SoundCloud.
 */
object SoundCloudProfilo {
    private const val PREF = "soundcloud"
    private val _stato = MutableStateFlow(StatoSoundCloud())
    val stato: StateFlow<StatoSoundCloud> = _stato.asStateFlow()

    fun inizializza(ctx: Context) {
        val p = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        _stato.value = StatoSoundCloud(p.getString("nome", null), p.getString("link", null), p.getInt("mi_piace", 0), p.getInt("playlist", 0))
    }

    /** Collega il profilo scritto in [testo] e importa subito. */
    fun collega(ctx: Context, testo: String) = avvia(ctx) {
        _stato.value = _stato.value.copy(inCorso = "Cerco il profilo…", errore = null)
        val profilo = ProfiloSoundCloud.profilo(testo)
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("nome", profilo.nome).putString("link", profilo.link).putLong("id", profilo.id).apply()
        _stato.value = _stato.value.copy(nome = profilo.nome, link = profilo.link)
        importa(ctx, profilo.id)
    }

    /** Rilegge "Mi piace" e playlist del profilo collegato. */
    fun aggiorna(ctx: Context) = avvia(ctx) {
        val id = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE).getLong("id", 0L).takeIf { it > 0 } ?: return@avvia
        importa(ctx, id)
    }

    /** Toglie il collegamento e le playlist arrivate da SoundCloud (i brani scaricati restano nell'archivio). */
    fun scollega(ctx: Context) {
        val app = ctx.applicationContext as FonotecaApp
        app.ambito.launch(Dispatchers.IO) {
            app.db.playlist().eliminaDaSoundCloud()
        }
        app.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
        _stato.value = StatoSoundCloud()
    }

    private fun avvia(ctx: Context, lavoro: suspend () -> Unit) {
        val app = ctx.applicationContext as FonotecaApp
        if (_stato.value.inCorso != null) return
        app.ambito.launch(Dispatchers.IO) {
            try { lavoro() }
            catch (e: Exception) {
                Log.w("SoundCloud", "Collegamento non riuscito", e)
                _stato.value = _stato.value.copy(inCorso = null, errore = when {
                    e.message?.contains("non trovato") == true -> "Profilo non trovato: controlla il nome o incolla il link del profilo."
                    e.message?.contains("Scrivi il nome") == true || e.message?.contains("Non è un profilo") == true -> e.message
                    else -> "SoundCloud non risponde. Controlla la connessione e riprova."
                })
            }
        }
    }

    private suspend fun importa(ctx: Context, id: Long) {
        val app = ctx.applicationContext as FonotecaApp
        _stato.value = _stato.value.copy(inCorso = "Leggo i tuoi Mi piace…", errore = null)
        val miPiace = ProfiloSoundCloud.miPiace(id)
        salva(app, "sc:mi_piace:$id", "Mi piace su SoundCloud", miPiace, miPiace.firstOrNull()?.copertina)
        _stato.value = _stato.value.copy(inCorso = "Leggo le tue playlist…")
        val elenco = ProfiloSoundCloud.playlist(id)
        elenco.forEachIndexed { i, p ->
            _stato.value = _stato.value.copy(inCorso = "Playlist ${i + 1} di ${elenco.size}…")
            runCatching { ProfiloSoundCloud.braniPlaylist(p.id) }
                .onSuccess { salva(app, "sc:pl:${p.id}", p.titolo, it, p.copertina) }
                .onFailure { Log.w("SoundCloud", "Playlist ${p.titolo} non letta: ${it.message}") }
        }
        val p = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        p.edit().putInt("mi_piace", miPiace.size).putInt("playlist", elenco.size).apply()
        _stato.value = _stato.value.copy(miPiace = miPiace.size, playlist = elenco.size, inCorso = null)
    }

    /** Una playlist seguita, creata la prima volta e poi aggiornata (stessi brani, stesso ordine di SoundCloud). */
    private suspend fun salva(app: FonotecaApp, idEsterno: String, nome: String, brani: List<Brano>, copertina: String?) = withContext(Dispatchers.IO) {
        val adesso = System.currentTimeMillis()
        app.db.brani().inserisciSeMancano(brani.distinctBy { it.chiave() }.map { it.entita(adesso) })
        val id = app.db.playlist().perIdEsterno(idEsterno)
            ?: app.db.playlist().crea(PlaylistEntita(nome = nome, origine = "soundcloud", creataIl = adesso, modificataIl = adesso,
                seguita = true, autore = _stato.value.nome, idEsterno = idEsterno, copertina = copertina))
        app.db.playlist().impostaBrani(id, brani.map { it.chiave() }, adesso)
    }
}
