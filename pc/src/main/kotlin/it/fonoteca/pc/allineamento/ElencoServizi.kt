package it.fonoteca.pc.allineamento

import java.net.Inet4Address

/** L'etichetta del registro per tutto l'allineamento del PC. */
internal const val ETICHETTA = "Allineamento"

/** Il tipo del servizio che il telefono pubblica con NSD (Z7) e che il PC cerca. */
internal const val TIPO_SERVIZIO = "_brotify._tcp.local"

/** Un record DNS letto da Windows, ridotto a ciò che serve. Un TTL 0 è l'addio di chi toglie il servizio. */
internal sealed interface RecordDns {
    val nome: String
    val ttl: Int
}

/** Il servizio [nome] ha l'istanza [istanza] (il nome scelto dal telefono). */
internal data class RecordPtr(override val nome: String, override val ttl: Int, val istanza: String) : RecordDns

/** L'istanza [nome] risponde su [host] alla [porta]. */
internal data class RecordSrv(override val nome: String, override val ttl: Int, val host: String, val porta: Int) : RecordDns

/** Le informazioni dell'istanza [nome], "chiave=valore": `id` (il codice del telefono) e `v` (la versione del protocollo). */
internal data class RecordTxt(override val nome: String, override val ttl: Int, val testi: List<String>) : RecordDns

/** L'indirizzo IPv4 di [nome] (un host). */
internal data class RecordA(override val nome: String, override val ttl: Int, val indirizzo: Inet4Address) : RecordDns

/** Un servizio trovato in rete: [id] è il codice del telefono scritto nel TXT, null finché il TXT non arriva. */
internal data class ServizioVisto(
    val istanza: String,
    val id: String?,
    val host: String?,
    val porta: Int?,
    val indirizzi: List<Inet4Address>,
    /** Lo sportello dell'abbinamento è aperto sul telefono. */
    val abbina: Boolean = false,
    /** Il modello che il telefono mostra mentre lo sportello è aperto (solo da mostrare). */
    val modello: String? = null,
)

/** Cosa è cambiato con un gruppo di record. */
internal class CambiServizi(
    /** I telefoni (per id) con un servizio nuovo o con indirizzo o porta nuovi: il loro collegamento riprova subito. */
    val nuovi: Set<String>,
    /** I telefoni che hanno detto addio (PTR o SRV con TTL 0). */
    val andati: Set<String>,
    /** Le istanze arrivate ora senza id, porta o indirizzo (manca il TXT, l'SRV o il record A): da risolvere. */
    val daRisolvere: Set<String>,
)

/**
 * I servizi `_brotify._tcp` visti in rete, uniti. La stessa istanza torna molte volte, una per interfaccia (anche dalla
 * vEthernet di Hyper-V) e una per ogni domanda ripetuta da Windows: qui diventa una voce sola, con tutti i suoi
 * indirizzi. I richiami arrivano da più thread di Windows insieme, quindi tutto è sincronizzato; nessuno chiama Windows
 * tenendo questo lucchetto. Voci e indirizzi hanno un tetto: una rete ostile non fa crescere la memoria.
 */
internal class ElencoServizi(private val voceMassime: Int = 32, private val indirizziMassimi: Int = 8) {
    private class Voce(var host: String? = null, var porta: Int? = null, var id: String? = null, var abbina: Boolean = false, var modello: String? = null)

    private val voci = LinkedHashMap<String, Voce>()
    private val indirizzi = LinkedHashMap<String, LinkedHashSet<Inet4Address>>()

    @Synchronized
    fun aggiungi(record: List<RecordDns>): CambiServizi {
        val prima = voci.keys.associateWith { firma(it) }
        val andati = HashSet<String>()
        val toccate = LinkedHashSet<String>()
        for (r in record) {
            when (r) {
                is RecordPtr -> {
                    if (normale(r.nome) != TIPO_SERVIZIO) continue
                    val istanza = normale(r.istanza)
                    if (r.ttl == 0) tolta(istanza)?.let(andati::add)
                    else if (voce(istanza) != null) toccate += istanza
                }
                is RecordSrv -> {
                    val istanza = normale(r.nome)
                    if (!istanza.endsWith(".$TIPO_SERVIZIO")) continue
                    if (r.ttl == 0) { tolta(istanza)?.let(andati::add); continue }
                    val v = voce(istanza) ?: continue
                    v.host = normale(r.host)
                    v.porta = r.porta.takeIf { it in 1..65535 }
                    toccate += istanza
                }
                is RecordTxt -> {
                    val istanza = normale(r.nome)
                    if (!istanza.endsWith(".$TIPO_SERVIZIO") || r.ttl == 0) continue
                    val v = voce(istanza) ?: continue
                    r.testi.firstNotNullOfOrNull { t -> t.substringAfter("id=", "").takeIf { t.startsWith("id=") && idValido(it) } }?.let { v.id = it }
                    // Lo sportello aperto ("Abbina un PC", Z7): il TXT intero si ripubblica, quindi vale l'ultimo.
                    v.abbina = "abbina=1" in r.testi
                    v.modello = r.testi.firstOrNull { it.startsWith("modello=") }?.removePrefix("modello=")?.let(::nomeMostrabile)
                    toccate += istanza
                }
                is RecordA -> {
                    val host = normale(r.nome)
                    if (r.ttl == 0) { indirizzi[host]?.remove(r.indirizzo); continue }
                    // Pieno: esce il più vecchio, così l'ultimo indirizzo visto (quello vero) entra sempre.
                    if (host !in indirizzi && indirizzi.size >= voceMassime * 2) indirizzi.remove(indirizzi.keys.first())
                    val elenco = indirizzi.getOrPut(host) { LinkedHashSet() }
                    elenco.remove(r.indirizzo)
                    if (elenco.size >= indirizziMassimi) elenco.remove(elenco.first())
                    elenco += r.indirizzo
                }
            }
        }
        val nuovi = voci.keys.filter { firma(it) != prima[it] && firma(it).second != null }.mapNotNull { voci[it]?.id }.toSet()
        val daRisolvere = toccate.filter { istanza ->
            val v = voci[istanza] ?: return@filter false
            v.id == null || v.porta == null || indirizzi[v.host].isNullOrEmpty()
        }.toSet()
        return CambiServizi(nuovi, andati, daRisolvere)
    }

    /** I servizi con l'id [id], dall'ultimo comparso: un id ripetuto da un altro non nasconde quello vero (la sessione li distingue). */
    @Synchronized
    fun perId(id: String): List<ServizioVisto> = voci.entries.reversed().filter { it.value.id == id }.map { (istanza, v) -> vista(istanza, v) }

    /** L'id scritto nel TXT dell'[istanza], se è già arrivato. */
    @Synchronized
    fun idDi(istanza: String): String? = voci[normale(istanza)]?.id

    @Synchronized
    fun tutti(): List<ServizioVisto> = voci.map { (istanza, v) -> vista(istanza, v) }

    /**
     * I telefoni con lo sportello aperto (`abbina=1` nel TXT) e tutto quello che serve per chiamarli, uno per id
     * (l'ultimo comparso): i "Telefoni pronti" della pagina dell'abbinamento (Z8).
     */
    @Synchronized
    fun pronti(): List<ServizioVisto> = voci.entries.reversed()
        .filter { (_, v) -> v.abbina && v.id != null && v.porta != null && !indirizzi[v.host].isNullOrEmpty() }
        .map { (istanza, v) -> vista(istanza, v) }.distinctBy { it.id }

    private fun vista(istanza: String, v: Voce) =
        ServizioVisto(istanza, v.id, v.host, v.porta, indirizzi[v.host]?.toList().orEmpty(), v.abbina, v.modello)

    /** Id, porta e indirizzi dell'istanza: se cambiano, il telefono è "nuovo" per il suo collegamento. */
    private fun firma(istanza: String): Pair<String?, Pair<Int?, List<Inet4Address>>?> {
        val v = voci[istanza] ?: return null to null
        val dove = indirizzi[v.host]?.toList().orEmpty()
        return v.id to (if (v.porta != null && dove.isNotEmpty()) v.porta to dove else null)
    }

    /** Toglie l'istanza (addio) e gli indirizzi del suo host se nessun'altra voce lo usa; restituisce il suo id. */
    private fun tolta(istanza: String): String? {
        val v = voci.remove(istanza) ?: return null
        if (v.host != null && voci.values.none { it.host == v.host }) indirizzi.remove(v.host)
        return v.id
    }

    private fun voce(istanza: String): Voce? = voci[istanza] ?: if (voci.size < voceMassime) Voce().also { voci[istanza] = it } else null

    private fun normale(nome: String) = nome.trimEnd('.').lowercase()

    private fun idValido(id: String) = id.length in 1..64 && id.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }

    /** Il modello scritto nel TXT da chiunque sulla rete: solo da mostrare, corto e senza caratteri di controllo. */
    private fun nomeMostrabile(testo: String): String? = testo.filterNot { it.isISOControl() }.trim().take(64).takeIf { it.isNotEmpty() }
}
