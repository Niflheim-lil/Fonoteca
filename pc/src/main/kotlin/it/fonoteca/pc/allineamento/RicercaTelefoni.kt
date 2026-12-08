package it.fonoteca.pc.allineamento

import com.sun.jna.Pointer
import com.sun.jna.WString
import it.fonoteca.Registro
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** La ricerca dei telefoni in rete; [RicercaDnsSd] sul PC, finta nelle prove. I record trovati vanno a chi l'ha creata. */
internal interface RicercaTelefoni {
    /** Apre la ricerca, che resta aperta finché non si chiude; false se Windows la rifiuta. Aprire una ricerca aperta non fa niente. */
    fun apri(): Boolean

    /** Chiude la ricerca e aspetta che Windows lo confermi. */
    fun chiudi()

    /** Risolve l'[istanza] (serve solo se manca il record A); null se entro [attesaMs] non risponde, e allora si annulla. */
    fun risolvi(istanza: String, attesaMs: Long): List<RecordDns>?
}

/**
 * La ricerca con le funzioni DNS-SD di Windows, con le insidie della prova Z0a:
 * - richieste, richiami e annullamenti stanno in campi finché arriva il richiamo con 1223: se il GC li togliesse, i
 *   richiami si perderebbero in silenzio e il PC non troverebbe mai il telefono;
 * - i richiami arrivano da più thread di Windows insieme: leggono i record, li liberano e li passano ad [alRecord]
 *   (che non deve fare lavoro di rete) senza lucchetti di questa classe;
 * - l'annullamento chiama il richiamo con 1223 sullo stesso thread prima di tornare: [apri] e [chiudi] usano un
 *   lucchetto loro, che il richiamo non prende mai;
 * - ricerca e risoluzione non finiscono mai da sole: la ricerca si chiude con [chiudi], la risoluzione ha sempre un
 *   tempo massimo e poi l'annullamento.
 * Quello che Windows non conferma entro [ATTESA_ANNULLA_MS] resta tenuto in [persi] per sempre: meglio pochi byte
 * persi che un crash della JVM.
 */
internal class RicercaDnsSd(private val api: DnsApi, private val alRecord: (List<RecordDns>) -> Unit) : RicercaTelefoni {
    /** Tutto ciò che Windows può ancora usare per una ricerca aperta. */
    private class RicercaAperta(val richiesta: RichiestaRicercaDns, val annulla: AnnullaDns, val richiamo: RichiamoRicercaDns, val chiusa: CountDownLatch)

    /** Lo stesso per una risoluzione in corso. */
    private class RisoluzioneInCorso(val richiesta: RichiestaRisoluzioneDns, val annulla: AnnullaDns, val richiamo: RichiamoRisoluzioneDns)

    private val comandi = Any()
    private var aperta: RicercaAperta? = null

    /** Tiene raggiungibili richiesta e richiamo di ogni risoluzione finché Windows può usarli (una variabile locale che il JIT considera morta non basta). */
    private val risoluzioni: MutableSet<RisoluzioneInCorso> = ConcurrentHashMap.newKeySet()
    private val persi: MutableList<Any> = Collections.synchronizedList(ArrayList())

    override fun apri(): Boolean = synchronized(comandi) {
        if (aperta != null) return true
        val chiusa = CountDownLatch(1)
        val richiamo = object : RichiamoRicercaDns {
            override fun invoke(stato: Int, contesto: Pointer?, record: Pointer?) {
                passaRecord(record)
                if (stato == ERRORE_ANNULLATO) chiusa.countDown()
            }
        }
        val richiesta = RichiestaRicercaDns().apply {
            nome = WString(TIPO_SERVIZIO)
            this.richiamo = richiamo
        }
        val nuova = RicercaAperta(richiesta, AnnullaDns(), richiamo, chiusa)
        aperta = nuova
        val esito = api.DnsServiceBrowse(nuova.richiesta, nuova.annulla)
        if (esito != DNS_REQUEST_PENDING) {
            aperta = null
            Registro.w(ETICHETTA, "ricerca DNS-SD rifiutata da Windows (codice $esito)")
            return false
        }
        true
    }

    override fun chiudi() {
        synchronized(comandi) {
            val r = aperta ?: return
            aperta = null
            api.DnsServiceBrowseCancel(r.annulla)
            if (!r.chiusa.await(ATTESA_ANNULLA_MS, TimeUnit.MILLISECONDS)) {
                persi += r
                Registro.w(ETICHETTA, "Windows non ha confermato la chiusura della ricerca DNS-SD")
            }
        }
    }

    override fun risolvi(istanza: String, attesaMs: Long): List<RecordDns>? {
        val finita = CountDownLatch(1)
        val risultato = AtomicReference<List<RecordDns>?>()
        val richiamo = object : RichiamoRisoluzioneDns {
            override fun invoke(stato: Int, contesto: Pointer?, istanza: Pointer?) {
                try {
                    if (istanza != null) {
                        try {
                            if (stato == 0) risultato.set(leggiIstanzaDns(istanza))
                        } finally {
                            api.DnsServiceFreeInstance(istanza)
                        }
                    }
                } catch (e: Throwable) {
                    Registro.w(ETICHETTA, "risoluzione DNS-SD non letta: $e")
                } finally {
                    finita.countDown()
                }
            }
        }
        val richiesta = RichiestaRisoluzioneDns().apply {
            nome = WString(istanza)
            this.richiamo = richiamo
        }
        val inCorso = RisoluzioneInCorso(richiesta, AnnullaDns(), richiamo)
        risoluzioni += inCorso
        try {
            val esito = api.DnsServiceResolve(inCorso.richiesta, inCorso.annulla)
            if (esito != DNS_REQUEST_PENDING) return null
            if (!finita.await(attesaMs, TimeUnit.MILLISECONDS)) {
                api.DnsServiceResolveCancel(inCorso.annulla)
                if (!finita.await(ATTESA_ANNULLA_MS, TimeUnit.MILLISECONDS)) persi += inCorso
            }
            return risultato.get()
        } finally {
            risoluzioni -= inCorso
        }
    }

    /** Nel richiamo: legge, libera e passa avanti, senza far uscire eccezioni verso Windows. */
    private fun passaRecord(record: Pointer?) {
        if (record == null) return
        try {
            val letti = try {
                leggiRecordDns(record)
            } finally {
                api.DnsRecordListFree(record, DNS_FREE_RECORD_LIST)
            }
            if (letti.isNotEmpty()) alRecord(letti)
        } catch (e: Throwable) {
            Registro.w(ETICHETTA, "record DNS-SD non letti: $e")
        }
    }

    companion object {
        /** Windows conferma un annullamento in pochi millisecondi (prova Z0a: 0-6 ms). */
        const val ATTESA_ANNULLA_MS = 2_000L

        /** La ricerca di Windows, o null se le funzioni DNS-SD mancano (allora solo strade di riserva). */
        fun crea(alRecord: (List<RecordDns>) -> Unit): RicercaTelefoni? = caricaDnsApi()?.let { RicercaDnsSd(it, alRecord) }
    }
}
