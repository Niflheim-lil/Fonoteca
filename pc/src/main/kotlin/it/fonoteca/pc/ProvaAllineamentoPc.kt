package it.fonoteca.pc

import it.fonoteca.allineamento.EsitoAllineamento
import it.fonoteca.allineamento.PassoAbbinamento
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.GeneratoreBrani
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.tema.IdTema
import it.fonoteca.ui.tema.ModoAspetto
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Il comando ALLINEA del socket (fase 5, fetta Z9): la prova con due istanze (`fase5-strumenti\due-istanze.ps1`) fa
 * sul PC quello che farebbe chi lo usa, sui dati della cartella di prova, come fa sul telefono il ricevitore di prova
 * della variante misura. [Comandi] lo accetta solo nelle cartelle di prova. Le modifiche passano dal database come quelle
 * delle pagine (gli inneschi lasciano i segni, ModificheDelPc fa partire il giro); le risposte alle domande dalla regia
 * della sezione, come i tasti. Mai richieste in rete.
 *
 * `ALLINEA <azione> [argomento]`, una riga di risposta ("OK ...", "ERRORE ..." o il JSON di `stato`):
 * - abbina, scegli (il primo telefono pronto), chiudi: "Abbina un telefono";
 * - unisci, nonora: la prima unione in attesa; freno si|no: la domanda del freno;
 * - togli: "Togli abbinamento" con tutti i telefoni abbinati;
 * - cuore, cuori <n>, togli-cuori <n>: preferiti;
 * - playlist <nome> (tre brani), rinomina <nome>|<nuovo>, aggiungi <nome> (un brano in fondo), togli-brano <nome> (il
 *   primo), cancella <nome>: playlist;
 * - tema CROMO|SEGNALE|FREQUENZA (tema fisso, come dalla pagina Aspetto); ascolti <n> (n ascolti nuovi in un colpo);
 * - stato: telefoni con le loro domande, conteggi, tema, richieste a YouTube e impronta.
 */
class ProvaAllineamentoPc(private val servizi: ServiziPc) {
    fun esegui(argomento: String): String = runBlocking {
        val azione = argomento.substringBefore(' ').lowercase()
        val resto = argomento.substringAfter(' ', "").trim()
        when (azione) {
            "abbina" -> ok { regia.piattaforma.apriAbbinamento() }
            "scegli" -> {
                val pronti = (regia.piattaforma.passo.value as? PassoAbbinamento.CercaTelefoni)?.pronti.orEmpty()
                val t = pronti.firstOrNull() ?: return@runBlocking "ERRORE nessun telefono pronto"
                ok { regia.piattaforma.scegli(t.id) }
            }
            "chiudi" -> ok { regia.piattaforma.chiudiAbbinamento() }
            "unisci", "nonora" -> {
                val ids = domande<EsitoAllineamento.PrimaUnioneDaConfermare>()
                if (ids.isEmpty()) return@runBlocking "ERRORE nessuna prima unione in attesa"
                ids.forEach { if (azione == "unisci") regia.unisci(it) else regia.nonOra(it) }
                "OK ${ids.size}"
            }
            "freno" -> {
                val togli = when (resto.lowercase()) { "si", "sì" -> true; "no" -> false; else -> return@runBlocking "ERRORE uso: freno si|no" }
                val ids = domande<EsitoAllineamento.FrenoDaConfermare>()
                if (ids.isEmpty()) return@runBlocking "ERRORE nessuna domanda del freno"
                ids.forEach { regia.rispondiFreno(it, togli) }
                "OK ${ids.size}"
            }
            "togli" -> {
                val ids = servizi.allineamento.abbinati.value.map { it.idAltro }
                ids.forEach { regia.piattaforma.togli(it) }
                "OK ${ids.size}"
            }
            "cuore" -> "OK " + cuori(1).single()
            "cuori" -> "OK " + cuori(numero(resto) ?: return@runBlocking USO).size
            "togli-cuori" -> {
                val n = numero(resto) ?: return@runBlocking USO
                val tolti = db.copia().preferitiBrani().sortedBy { it.chiaveBrano }.take(n)
                tolti.forEach { db.preferiti().togliBrano(it.chiaveBrano) }
                "OK ${tolti.size}"
            }
            "playlist" -> {
                if (resto.isEmpty()) return@runBlocking USO
                val brani = finti().takeLast(3)
                db.brani().inserisciSeMancano(brani)
                val id = servizi.libreria.creaPlaylist(resto)
                db.playlistViste().aggiungiInFondo(id, brani.map { it.chiave }, adesso())
                "OK $id"
            }
            "rinomina" -> {
                val (vecchio, nuovo) = resto.split('|', limit = 2).takeIf { it.size == 2 } ?: return@runBlocking USO
                val id = idPlaylist(vecchio) ?: return@runBlocking ASSENTE
                db.playlist().rinomina(id, nuovo.trim(), adesso())
                "OK"
            }
            "aggiungi" -> {
                val id = idPlaylist(resto) ?: return@runBlocking ASSENTE
                val presenti = db.playlist().voci(id).map { it.chiaveBrano }.toSet()
                val b = finti().reversed().first { it.chiave !in presenti }
                db.brani().inserisciSeMancano(listOf(b))
                db.playlistViste().aggiungiInFondo(id, listOf(b.chiave), adesso())
                "OK ${b.chiave}"
            }
            "togli-brano" -> {
                val id = idPlaylist(resto) ?: return@runBlocking ASSENTE
                val voci = db.playlist().voci(id).map { it.chiaveBrano }
                if (voci.isEmpty()) return@runBlocking "ERRORE playlist vuota"
                db.playlist().riordina(id, voci.drop(1), adesso())
                "OK ${voci.first()}"
            }
            "cancella" -> {
                val id = idPlaylist(resto) ?: return@runBlocking ASSENTE
                servizi.libreria.elimina(id).join()
                "OK"
            }
            "tema" -> {
                val tema = IdTema.entries.firstOrNull { it.name.equals(resto, ignoreCase = true) } ?: return@runBlocking USO
                servizi.temi.aggiorna(servizi.temi.impostazioni.value.copy(modo = ModoAspetto.FISSO, temaFisso = tema))
                "OK"
            }
            "ascolti" -> {
                val n = numero(resto) ?: return@runBlocking USO
                val brani = finti().takeLast(50)
                db.brani().inserisciSeMancano(brani)
                val inizio = adesso() - n * 1_000L
                db.ascolti().registraTutti((0 until n).map { i -> Ascolto(chiaveBrano = brani[i % brani.size].chiave, inizio = inizio + i, secondi = 100, saltato = false) })
                "OK $n"
            }
            "stato" -> stato()
            else -> "ERRORE azione sconosciuta"
        }
    }

    private val regia get() = servizi.regiaAllineamento
    private val db get() = servizi.db
    private val motore get() = servizi.motoreAllineamento

    private fun adesso() = System.currentTimeMillis()

    private fun ok(azione: () -> Unit): String {
        azione()
        return "OK"
    }

    private fun numero(testo: String) = testo.toIntOrNull()?.takeIf { it in 1..100_000 }

    /** I telefoni con un esito di tipo [T] (prima unione o freno ancora senza risposta). */
    private inline fun <reified T : EsitoAllineamento> domande(): List<String> = motore.esiti.value.filterValues { it is T }.keys.toList()

    /** I brani finti del comune; il PC li prende dal fondo, il telefono (ProvaAllineamento) dall'inizio. */
    private fun finti(): List<BranoEntita> = GeneratoreBrani.brani(QUANTI_FINTI)

    /** [n] cuori nuovi su brani finti non ancora preferiti; restituisce le loro chiavi. */
    private suspend fun cuori(n: Int): List<String> {
        val preferiti = db.copia().preferitiBrani().map { it.chiaveBrano }.toSet()
        val nuovi = finti().reversed().filter { it.chiave !in preferiti }.take(n)
        db.brani().inserisciSeMancano(nuovi)
        nuovi.forEach { db.preferiti().aggiungiBrano(PreferitoBrano(it.chiave, adesso())) }
        return nuovi.map { it.chiave }
    }

    private suspend fun idPlaylist(nome: String): Long? = db.copia().playlist().firstOrNull { it.nome == nome.trim() }?.id

    private suspend fun stato(): String {
        val c = db.copia()
        val esiti = motore.esiti.value
        val collegati = servizi.allineamento.telefoni.value
        val aspetto = servizi.temi.impostazioni.value
        return buildJsonObject {
            put("telefoni", JsonArray(servizi.allineamento.abbinati.value.map { a ->
                buildJsonObject {
                    put("id", a.idAltro.take(8))
                    put("nome", a.nomeAltro)
                    put("collegato", collegati[a.idAltro]?.stato == "collegato")
                    put("domanda", when (esiti[a.idAltro]) {
                        is EsitoAllineamento.PrimaUnioneDaConfermare -> "prima unione"
                        is EsitoAllineamento.FrenoDaConfermare -> "freno"
                        else -> null
                    })
                    put("esito", esiti[a.idAltro]?.let { it::class.simpleName })
                    put("ultimo", db.allineamento().dispositivo(a.idAltro)?.ultimoAllineamento)
                }
            }))
            put("preferiti", c.preferitiBrani().size)
            put("playlist", JsonArray(c.playlist().map { JsonPrimitive(it.nome) }))
            put("ascolti", c.ascolti().size)
            put("tema", "${aspetto.modo} ${aspetto.temaFisso}")
            put("vigile", Rete.vigile.passate)
            put("impronta", motore.impronta())
        }.toString()
    }

    private companion object {
        /** Gli stessi brani finti del telefono (stesse chiavi "yt:provaN"). */
        const val QUANTI_FINTI = 2000
        const val USO = "ERRORE argomento mancante o non valido"
        const val ASSENTE = "ERRORE playlist assente"
    }
}
