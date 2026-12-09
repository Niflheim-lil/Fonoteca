package it.fonoteca.misura

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import it.fonoteca.FonotecaApp
import it.fonoteca.dati.Ascolto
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
 * Per la prova con due istanze (Z9, `fase5-strumenti\due-istanze.ps1`): cuori e togli-cuori (--ei quanti), rinomina
 * (--es nome, --es nuovo), aggiungi (un brano finto in fondo a --es nome), togli-brano (il primo di --es nome), cancella
 * (--es nome), ascolti (--ei quanti ascolti nuovi in un colpo), freno (--es risposta si|no, come i tasti della sezione);
 * la riga "Dati" dice anche quanti PC sono abbinati, le domande del freno in attesa e l'ultimo allineamento.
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
                    "cuori" -> {
                        val quanti = intent.getIntExtra("quanti", 1)
                        val preferiti = app.db.copia().preferitiBrani().map { it.chiaveBrano }.toSet()
                        val nuovi = GeneratoreBrani.brani(QUANTI_FINTI).filter { it.chiave !in preferiti }.take(quanti)
                        app.db.brani().inserisciSeMancano(nuovi)
                        nuovi.forEach { app.db.preferiti().aggiungiBrano(PreferitoBrano(it.chiave, System.currentTimeMillis())) }
                        Log.i(ETICHETTA, "Cuori: ${nuovi.size}")
                    }
                    "togli-cuori" -> {
                        val tolti = app.db.copia().preferitiBrani().sortedBy { it.chiaveBrano }.take(intent.getIntExtra("quanti", 1))
                        tolti.forEach { app.db.preferiti().togliBrano(it.chiaveBrano) }
                        Log.i(ETICHETTA, "Cuori tolti: ${tolti.size}")
                    }
                    "rinomina" -> {
                        val id = idPlaylist(app, intent.getStringExtra("nome")) ?: return@runCatching Log.w(ETICHETTA, "Playlist assente")
                        app.db.playlist().rinomina(id, intent.getStringExtra("nuovo").orEmpty().trim(), System.currentTimeMillis())
                    }
                    "aggiungi" -> {
                        val id = idPlaylist(app, intent.getStringExtra("nome")) ?: return@runCatching Log.w(ETICHETTA, "Playlist assente")
                        val presenti = app.db.playlist().voci(id).map { it.chiaveBrano }.toSet()
                        val b = GeneratoreBrani.brani(QUANTI_FINTI).first { it.chiave !in presenti }
                        app.db.brani().inserisciSeMancano(listOf(b))
                        app.db.playlistViste().aggiungiInFondo(id, listOf(b.chiave), System.currentTimeMillis())
                        Log.i(ETICHETTA, "Aggiunto: ${b.chiave}")
                    }
                    "togli-brano" -> {
                        val id = idPlaylist(app, intent.getStringExtra("nome")) ?: return@runCatching Log.w(ETICHETTA, "Playlist assente")
                        val voci = app.db.playlist().voci(id).map { it.chiaveBrano }
                        app.db.playlist().riordina(id, voci.drop(1), System.currentTimeMillis())
                        Log.i(ETICHETTA, "Tolto: ${voci.firstOrNull()}")
                    }
                    "cancella" -> {
                        val id = idPlaylist(app, intent.getStringExtra("nome")) ?: return@runCatching Log.w(ETICHETTA, "Playlist assente")
                        app.libreria.elimina(id).join()
                    }
                    "ascolti" -> {
                        val quanti = intent.getIntExtra("quanti", 1)
                        val brani = GeneratoreBrani.brani(50)
                        app.db.brani().inserisciSeMancano(brani)
                        val inizio = System.currentTimeMillis() - quanti * 1_000L
                        app.db.ascolti().registraTutti((0 until quanti).map { i ->
                            Ascolto(chiaveBrano = brani[i % brani.size].chiave, inizio = inizio + i, secondi = 100, saltato = false)
                        })
                        Log.i(ETICHETTA, "Ascolti: $quanti")
                    }
                    "freno" -> {
                        val togli = intent.getStringExtra("risposta") == "si"
                        val domande = app.motoreAllineamento.domandeFreno.value.keys
                        domande.forEach { app.regiaAllineamento.rispondiFreno(it, togli) }
                        Log.i(ETICHETTA, "Freno: ${domande.size} risposte (${if (togli) "si" else "no"})")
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
            "aspetto ${imp.modo} ${imp.temaFisso}, vigile ${Rete.vigile.passate}, abbinati ${app.allineamento.abbinati.value.size}, " +
            "freno ${app.motoreAllineamento.domandeFreno.value.size}, " +
            "ultimo ${app.allineamento.abbinati.value.firstOrNull()?.let { app.db.allineamento().dispositivo(it.idAltro)?.ultimoAllineamento }}")
        if (nome != null) {
            val p = c.playlist().firstOrNull { it.nome == nome }
            val brani = p?.let { app.db.playlist().voci(it.id).map { v -> v.chiaveBrano } }
            Log.i(ETICHETTA, "Playlist «$nome»: ${brani?.size ?: "assente"} ${brani.orEmpty()}")
        }
    }

    private suspend fun idPlaylist(app: FonotecaApp, nome: String?): Long? =
        app.db.copia().playlist().firstOrNull { it.nome == nome?.trim() }?.id

    private companion object {
        const val ETICHETTA = "ProvaAllineamento"

        /** I brani finti fra cui scegliere il cuore nuovo: quelli di Semina, con le stesse chiavi. */
        const val QUANTI_FINTI = 2000
    }
}
