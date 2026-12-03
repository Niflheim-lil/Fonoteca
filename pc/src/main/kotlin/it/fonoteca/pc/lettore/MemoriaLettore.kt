package it.fonoteca.pc.lettore

import it.fonoteca.Registro
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.brano
import it.fonoteca.dati.chiave
import it.fonoteca.dati.entita
import it.fonoteca.player.StatoCoda
import it.fonoteca.sorgenti.Brano
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * La memoria del lettore del PC (W7a, L5 della mappa lettore-pc): coda salvata e cronologia degli ascolti negli stessi
 * posti del telefono, sul database e sul DataStore del PC. La coda nella tabella `coda` (i brani in `brani`), il brano e
 * il punto nelle Preferenze (`coda_indice`, `coda_posizione_ms`); gli ascolti nella tabella `ascolti`. Così Home,
 * Libreria e la copia di sicurezza vedono quello che si ascolta sul PC come quello del telefono.
 *
 * Quando si salva, come Riproduzione.kt: coda e indice 500 ms dopo l'ultimo cambio (più cambi ravvicinati, un solo
 * salvataggio), il punto ogni 10 s di ascolto. In più, perché sul PC il programma si chiude davvero: il punto anche
 * alla pausa e tutto alla chiusura, prima che il Motore si chiuda ([salvaOra]). Sul PC si salva anche quando cambia
 * solo il brano in ascolto (sul telefono lo fa di fatto Media3, che aggiorna la coda quando prepara il brano nuovo).
 *
 * All'avvio ([avvia]) la coda torna ferma sul brano e sul punto salvati con [LettorePc.ripristina], senza toccare il
 * Motore: nessun indirizzo, nessuna richiesta a YouTube prima del play. Un salvataggio che non si legge non ferma
 * l'avvio: si parte con la coda vuota e lo si scrive nel registro.
 *
 * Le scritture vanno su [io] una alla volta, nell'ordine in cui arrivano; [close] aspetta le ultime (l'ascolto chiuso
 * all'uscita compreso) prima che il database si chiuda. I comandi stanno sul thread di [principale], come il lettore.
 */
class MemoriaLettore(
    private val db: () -> FonotecaDb,
    private val preferenze: Preferenze,
    principale: CoroutineDispatcher,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** Una riga per ogni scrittura riuscita ("coda", "posizione", "ascolto"): il registro, e le prove. */
    private val diario: (String) -> Unit = {},
) : AutoCloseable {
    private val ambito = CoroutineScope(SupervisorJob() + principale)
    /** Una scrittura in fila; [cosa] null non va nel diario (l'attesa delle prove). */
    private class Scrittura(val cosa: String?, val lavoro: suspend () -> Unit)
    private val scritture = Channel<Scrittura>(Channel.UNLIMITED)
    private val scrittore = CoroutineScope(SupervisorJob() + io).launch {
        for (s in scritture) {
            try {
                s.lavoro()
                s.cosa?.let(diario)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Registro.w("Memoria", "Scrittura non riuscita: ${s.cosa}", e)
            }
        }
    }
    @Volatile private var lettore: LettorePc? = null
    /** Il ripristino è finito e si seguono i cambi: prima, salvare alla chiusura cancellerebbe la coda salvata. */
    @Volatile private var seguendo = false
    /** La coda e l'indice che stanno nel salvataggio (letti all'avvio o scritti dopo). */
    @Volatile private var salvata = CodaSalvata.Firma.VUOTA
    private var inAttesa: Job? = null

    /** Ripristina la coda salvata in [l] e da lì in poi la salva. Da chiamare una volta, prima che la finestra si apra. */
    fun avvia(l: LettorePc) {
        lettore = l
        ambito.launch {
            val r = try {
                withContext(io) { leggi() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Registro.w("Memoria", "Coda salvata illeggibile: si parte con la coda vuota", e)
                null
            }
            if (r != null) {
                l.ripristina(r.brani, r.indice, r.posizioneMs)
                salvata = CodaSalvata.Firma(r.brani.map { it.chiave() }, r.indice)
                Registro.i("Memoria", "Coda ripristinata: ${r.brani.size} brani, ferma sul ${r.indice + 1}° a ${r.posizioneMs / 1000} s")
            }
            segui(l)
        }
    }

    /** Una riga della cronologia (dal gancio del lettore): il brano fra quelli conosciuti, poi la riga, come il telefono. */
    fun registra(a: Ascolto, brano: Brano) {
        if (BraniDiProva.daFile(brano)) return
        scrivi("ascolto") {
            db().brani().inserisciSeMancano(listOf(brano.entita()))
            db().ascolti().registra(a)
        }
    }

    /**
     * Alla chiusura, prima che il Motore si chiuda: coda, brano e punto come sono adesso. Smette di seguire i cambi.
     * Si può chiamare da qualunque thread (legge lo stato pubblicato dal lettore).
     */
    fun salvaOra() {
        val eraSeguito = seguendo
        seguendo = false
        ambito.cancel()
        val l = lettore ?: return
        if (!eraSeguito) return
        val s = CodaSalvata.daSalvare(l.coda.value, l.stato.value.posizioneMs)
        // Una coda vuota che era già vuota non si riscrive: non si cancella una coda che non si è riusciti a leggere.
        if (s.brani.isEmpty() && salvata.chiavi.isEmpty()) return
        salvaCoda(s, "coda alla chiusura")
    }

    /** Aspetta le scritture già chieste (al massimo qualche secondo), poi non ne accetta altre. */
    override fun close() {
        ambito.cancel()
        scritture.close()
        val finito = runBlocking { withTimeoutOrNull(ATTESA_CHIUSURA_MS) { scrittore.join() } }
        if (finito == null) Registro.w("Memoria", "Scritture non finite entro ${ATTESA_CHIUSURA_MS / 1000} s alla chiusura")
    }

    /** Per le prove: il ripristino è finito (anche se non c'era niente da ripristinare) e si seguono i cambi. */
    internal val segue: Boolean get() = seguendo

    /** Per le prove: aspetta che le scritture chieste fin qui siano fatte. */
    internal fun aspettaLeScritture() = runBlocking {
        val fatto = CompletableDeferred<Unit>()
        if (scritture.trySend(Scrittura(null) { fatto.complete(Unit) }).isSuccess) fatto.await()
    }

    // ---------------------------------------------------------------- Interni

    private suspend fun leggi(): CodaSalvata.Ripristino? {
        val d = db()
        val chiavi = d.coda().voci().map { it.chiaveBrano }
        if (chiavi.isEmpty()) return null
        val (indice, posizione) = preferenze.posizioneCoda()
        val r = CodaSalvata.daRipristinare(chiavi, { d.brani().trova(it)?.brano() }, indice, posizione)
        val spariti = chiavi.size - (r?.brani?.size ?: 0)
        if (spariti > 0) Registro.w("Memoria", "$spariti brani della coda salvata non ci sono più nel database")
        return r
    }

    private fun segui(l: LettorePc) {
        seguendo = true
        // Coda e indice: 500 ms dopo l'ultimo cambio.
        ambito.launch {
            l.coda.collect { c ->
                val s = CodaSalvata.daSalvare(c, 0)
                if (s.firma != salvata) {
                    inAttesa?.cancel()
                    inAttesa = ambito.launch {
                        delay(ATTESA_CODA_MS)
                        salvaCoda(CodaSalvata.daSalvare(l.coda.value, l.stato.value.posizioneMs), "coda")
                    }
                }
            }
        }
        // Il punto: ogni 10 s di ascolto (40 giri da 250 ms mentre suona, come il telefono).
        ambito.launch {
            var giri = 0
            while (isActive) {
                delay(GIRO_MS)
                if (l.stato.value.inRiproduzione && ++giri % GIRI_PER_POSIZIONE == 0) salvaPosizione(l)
            }
        }
        // Il punto alla pausa: chi chiude dopo una pausa ritrova il punto giusto anche se il programma non si chiude bene.
        ambito.launch {
            var suonava = l.stato.value.inRiproduzione
            l.stato.map { it.inRiproduzione }.distinctUntilChanged().collect { suona ->
                if (suonava && !suona) salvaPosizione(l)
                suonava = suona
            }
        }
    }

    private fun salvaCoda(s: CodaSalvata.Salvataggio, cosa: String) {
        salvata = s.firma
        scrivi(cosa) {
            val d = db()
            d.brani().inserisciSeMancano(s.brani.distinctBy { it.chiave() }.map { it.entita() })
            d.coda().sostituisci(s.brani.map { it.chiave() })
            preferenze.salvaPosizioneCoda(s.indice, s.posizioneMs)
        }
    }

    private fun salvaPosizione(l: LettorePc) {
        val s = CodaSalvata.daSalvare(l.coda.value, l.stato.value.posizioneMs)
        if (s.brani.isEmpty()) return
        scrivi("posizione") { preferenze.salvaPosizioneCoda(s.indice, s.posizioneMs) }
    }

    private fun scrivi(cosa: String, lavoro: suspend () -> Unit) {
        if (scritture.trySend(Scrittura(cosa, lavoro)).isFailure) Registro.w("Memoria", "Non salvato ($cosa): il lettore si è già chiuso")
    }

    private companion object {
        const val ATTESA_CODA_MS = 500L
        const val GIRO_MS = 250L
        const val GIRI_PER_POSIZIONE = 40
        const val ATTESA_CHIUSURA_MS = 5_000L
    }
}

/** Le regole pure della coda salvata: cosa si salva della coda del lettore e cosa torna all'avvio. */
object CodaSalvata {
    /** Cosa si scrive: i brani della libreria in coda, l'indice fra quelli, il punto nel brano. */
    data class Salvataggio(val brani: List<Brano>, val indice: Int, val posizioneMs: Long) {
        val firma: Firma get() = if (brani.isEmpty()) Firma.VUOTA else Firma(brani.map { it.chiave() }, indice)
    }

    /** La coda e l'indice di un salvataggio, senza il punto: dicono se c'è da riscrivere la coda. */
    data class Firma(val chiavi: List<String>, val indice: Int) {
        companion object { val VUOTA = Firma(emptyList(), 0) }
    }

    /** Cosa torna nel lettore all'avvio. */
    data class Ripristino(val brani: List<Brano>, val indice: Int, val posizioneMs: Long)

    /**
     * La [coda] del lettore come si salva. I brani fatti da un file (SUONA di un percorso nelle cartelle di prova) non
     * sono brani della libreria e restano fuori; l'indice segue il brano in ascolto, e se è proprio un file si ferma sul
     * brano dopo, dall'inizio.
     */
    fun daSalvare(coda: StatoCoda, posizioneMs: Long): Salvataggio {
        val tenuti = coda.brani.filterNot(BraniDiProva::daFile)
        if (tenuti.isEmpty()) return Salvataggio(emptyList(), 0, 0)
        val corrente = coda.brani.getOrNull(coda.indice)
        val prima = coda.brani.take(coda.indice.coerceAtLeast(0)).count { !BraniDiProva.daFile(it) }
        val fileInAscolto = corrente == null || BraniDiProva.daFile(corrente)
        return Salvataggio(tenuti, prima.coerceAtMost(tenuti.size - 1), if (fileInAscolto) 0 else posizioneMs.coerceAtLeast(0))
    }

    /**
     * Come ripristinaCoda del telefono: le [chiavi] salvate che si ritrovano con [trova] (quelle sparite si scartano),
     * l'indice salvato riportato dentro la coda e il punto mai negativo. Null se non resta niente.
     */
    suspend fun daRipristinare(chiavi: List<String>, trova: suspend (String) -> Brano?, indice: Int, posizioneMs: Long): Ripristino? {
        val brani = chiavi.mapNotNull { trova(it) }
        if (brani.isEmpty()) return null
        return Ripristino(brani, indice.coerceIn(0, brani.size - 1), posizioneMs.coerceAtLeast(0))
    }
}
