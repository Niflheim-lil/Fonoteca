package it.fonoteca.misura

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.GeneratoreBrani
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.ModoAspetto
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Solo variante "misura": l'interruttore di prova dell'allineamento con il PC (fetta Z7), per la sessione completa dal
 * PC attraverso `adb forward tcp:47123 tcp:47123`. Lo può mandare solo la shell di adb (permesso DUMP nel manifesto).
 * adb shell am broadcast -n it.fonoteca.misura/it.fonoteca.misura.ProvaAllineamento --es fai accendi
 * fai: accendi (porta fissa 47123 e codice fisso), spegni, sportello (abbinamento con il codice fisso, a interruttore
 * acceso), lavoro (il corpo del lavoro periodico), stato (una riga nel registro "ProvaAllineamento", mai chiavi né
 * codici).
 * Per la prova da capo a fondo col motore vero (Z4t), come farebbe chi usa il telefono e sui soli dati finti: cuore (un
 * brano finto in più fra i preferiti), playlist (--es nome, tre brani finti), tema (--es tema CROMO|SEGNALE|FREQUENZA,
 * tema fisso dalla pagina Aspetto); stato scrive anche la riga "Dati" (impronta, conteggi, tema, richieste del Vigile) e,
 * con --es nome, i brani di quella playlist.
 */
class ProvaAllineamento : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as FonotecaApp
        val a = app.allineamento
        val attesa = goAsync()
        app.ambito.launch {
            runCatching {
                when (intent.getStringExtra("fai")) {
                    "accendi" -> a.impostaProva(true)
                    "spegni" -> {
                        a.chiudiSportello()
                        a.impostaProva(false)
                    }
                    "sportello" -> if (!a.apriSportelloDiProva()) Log.w(ETICHETTA, "sportello di prova: prima accendi l'interruttore")
                    // Il corpo del lavoro periodico subito (WorkManager non anticipa un lavoro periodico): in secondo
                    // piano, al massimo un minuto senza PC.
                    "lavoro" -> app.ambito.launch {
                        a.lavora()
                        Log.i(ETICHETTA, "Lavoro finito: ${a.descrizione()}")
                    }
                    "cuore" -> {
                        val preferiti = app.db.copia().preferitiBrani().map { it.chiaveBrano }.toSet()
                        val b = GeneratoreBrani.brani(QUANTI_FINTI).first { it.chiave !in preferiti }
                        app.db.brani().inserisciSeMancano(listOf(b))
                        app.db.preferiti().aggiungiBrano(PreferitoBrano(b.chiave, System.currentTimeMillis()))
                        Log.i(ETICHETTA, "Cuore: ${b.chiave}")
                    }
                    "playlist" -> {
                        val nome = intent.getStringExtra("nome") ?: "Prova allineamento"
                        val brani = GeneratoreBrani.brani(3)
                        app.db.brani().inserisciSeMancano(brani)
                        val id = app.libreria.creaPlaylist(nome)
                        app.db.playlistViste().aggiungiInFondo(id, brani.map { it.chiave }, System.currentTimeMillis())
                        Log.i(ETICHETTA, "Playlist: «$nome» con ${brani.size} brani")
                    }
                    "tema" -> {
                        val tema = IdTema.valueOf(intent.getStringExtra("tema") ?: IdTema.CROMO.name)
                        app.temi.aggiorna(app.temi.impostazioni.value.copy(modo = ModoAspetto.FISSO, temaFisso = tema))
                    }
                    else -> Unit
                }
                delay(300)
                Log.i(ETICHETTA, "Stato: ${a.descrizione()}, sportello ${a.sportello.value}, abbinamenti ${a.archivio.haAbbinamenti()}")
                if (intent.getStringExtra("fai") == "stato") dati(app, intent.getStringExtra("nome"))
            }.onFailure { Log.w(ETICHETTA, "Comando non riuscito (${it::class.simpleName})") }
            attesa.finish()
        }
    }

    /** I dati allineati come li vede il PC nella prova: impronta, conteggi, tema e richieste a YouTube dall'avvio. */
    private suspend fun dati(app: FonotecaApp, nome: String?) {
        val c = app.db.copia()
        val imp = app.temi.impostazioni.value
        Log.i(ETICHETTA, "Dati: impronta ${app.motoreAllineamento.impronta()}, preferiti ${c.preferitiBrani().size}, " +
            "playlist ${c.playlist().size}, ascolti ${c.ascolti().size}, tema mostrato ${app.temi.tema.value}, " +
            "aspetto ${imp.modo} ${imp.temaFisso}, vigile ${Rete.vigile.passate}")
        if (nome != null) {
            val p = c.playlist().firstOrNull { it.nome == nome }
            val brani = p?.let { app.db.playlist().voci(it.id).map { v -> v.chiaveBrano } }
            Log.i(ETICHETTA, "Playlist «$nome»: ${brani?.size ?: "assente"} ${brani.orEmpty()}")
        }
    }

    private companion object {
        const val ETICHETTA = "ProvaAllineamento"

        /** I brani finti fra cui scegliere il cuore nuovo: quelli di Semina, con le stesse chiavi. */
        const val QUANTI_FINTI = 2000
    }
}
