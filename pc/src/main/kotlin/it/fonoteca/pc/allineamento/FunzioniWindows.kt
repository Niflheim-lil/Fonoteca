package it.fonoteca.pc.allineamento

import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.WString
import com.sun.jna.win32.StdCallLibrary
import it.fonoteca.Registro
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Le funzioni DNS-SD di `dnsapi.dll` (Windows 10 dalla 1903) e `GetBestRoute` di `iphlpapi.dll`, chiamate con JNA come
 * nella prova Z0a (`fase5-strumenti\prove-Z0a.md`). Passano dal servizio DNS di Windows, che ha già la sua regola mDNS
 * nel firewall: il PC cerca senza aprire nessuna porta in ascolto e senza finestre del firewall.
 */
@Suppress("FunctionName")
internal interface DnsApi : StdCallLibrary {
    fun DnsServiceBrowse(richiesta: RichiestaRicercaDns, annulla: AnnullaDns): Int
    fun DnsServiceBrowseCancel(annulla: AnnullaDns): Int
    fun DnsServiceResolve(richiesta: RichiestaRisoluzioneDns, annulla: AnnullaDns): Int
    fun DnsServiceResolveCancel(annulla: AnnullaDns): Int
    fun DnsRecordListFree(lista: Pointer, tipo: Int)
    fun DnsServiceFreeInstance(istanza: Pointer)
}

/** Il richiamo di `DnsServiceBrowse`: arriva da thread del pool di Windows, anche diversi insieme. */
internal interface RichiamoRicercaDns : StdCallLibrary.StdCallCallback {
    fun invoke(stato: Int, contesto: Pointer?, record: Pointer?)
}

/** Il richiamo di `DnsServiceResolve`: una volta sola, con l'istanza o con l'annullamento (1223). */
internal interface RichiamoRisoluzioneDns : StdCallLibrary.StdCallCallback {
    fun invoke(stato: Int, contesto: Pointer?, istanza: Pointer?)
}

/**
 * DNS_SERVICE_BROWSE_REQUEST nella versione 1: dell'unione con il richiamo della versione 2 basta il primo campo.
 * Va tenuta viva (in un campo) finché arriva il richiamo con 1223: se il GC la toglie, i richiami si perdono in
 * silenzio.
 */
@Structure.FieldOrder("versione", "interfaccia", "nome", "richiamo", "contesto")
internal class RichiestaRicercaDns : Structure() {
    @JvmField var versione: Int = VERSIONE_RICHIESTA
    @JvmField var interfaccia: Int = 0
    @JvmField var nome: WString? = null
    @JvmField var richiamo: RichiamoRicercaDns? = null
    @JvmField var contesto: Pointer? = null
}

/** DNS_SERVICE_RESOLVE_REQUEST nella versione 1. */
@Structure.FieldOrder("versione", "interfaccia", "nome", "richiamo", "contesto")
internal class RichiestaRisoluzioneDns : Structure() {
    @JvmField var versione: Int = VERSIONE_RICHIESTA
    @JvmField var interfaccia: Int = 0
    @JvmField var nome: WString? = null
    @JvmField var richiamo: RichiamoRisoluzioneDns? = null
    @JvmField var contesto: Pointer? = null
}

/** DNS_SERVICE_CANCEL: Windows lo riempie alla chiamata e lo rilegge all'annullamento, quindi deve restare valido fino ad allora. */
@Structure.FieldOrder("riservato")
internal class AnnullaDns : Structure() {
    @JvmField var riservato: Pointer? = null
}

/**
 * La testa di un DNS_RECORDW: i dati cominciano subito dopo ([size], 32 byte su Windows a 64 bit), come letto a mano
 * nella prova Z0a.
 */
@Structure.FieldOrder("seguente", "nome", "tipo", "lunghezzaDati", "segni", "ttl", "riservato")
internal class TestaRecordDns(p: Pointer) : Structure(p) {
    @JvmField var seguente: Pointer? = null
    @JvmField var nome: Pointer? = null
    @JvmField var tipo: Short = 0
    @JvmField var lunghezzaDati: Short = 0
    @JvmField var segni: Int = 0
    @JvmField var ttl: Int = 0
    @JvmField var riservato: Int = 0

    init {
        read()
    }
}

/** DNS_SERVICE_INSTANCE, quella che restituisce `DnsServiceResolve`. */
@Structure.FieldOrder("nome", "host", "ip4", "ip6", "porta", "priorita", "peso", "quanteProprieta", "chiavi", "valori", "interfaccia")
internal class IstanzaServizioDns(p: Pointer) : Structure(p) {
    @JvmField var nome: WString? = null
    @JvmField var host: WString? = null
    @JvmField var ip4: Pointer? = null
    @JvmField var ip6: Pointer? = null
    @JvmField var porta: Short = 0
    @JvmField var priorita: Short = 0
    @JvmField var peso: Short = 0
    @JvmField var quanteProprieta: Int = 0
    @JvmField var chiavi: Pointer? = null
    @JvmField var valori: Pointer? = null
    @JvmField var interfaccia: Int = 0

    init {
        read()
    }
}

internal const val VERSIONE_RICHIESTA = 1
internal const val DNS_REQUEST_PENDING = 9506
internal const val ERRORE_ANNULLATO = 1223
internal const val DNS_FREE_RECORD_LIST = 1
private const val TIPO_A = 1
private const val TIPO_PTR = 12
private const val TIPO_TXT = 16
private const val TIPO_SRV = 33

/** Oltre, una lista di record si legge solo in parte: una rete ostile non fa girare il PC all'infinito. */
private const val RECORD_MASSIMI = 256
private const val TESTI_MASSIMI = 32

/**
 * Legge una lista di DNS_RECORDW (PTR, SRV, TXT e A; gli altri tipi, AAAA compreso, si saltano). Non la libera: lo fa
 * chi l'ha ricevuta, con `DnsRecordListFree`.
 */
internal fun leggiRecordDns(primo: Pointer): List<RecordDns> {
    val letti = ArrayList<RecordDns>()
    var p: Pointer? = primo
    var quanti = 0
    while (p != null && quanti++ < RECORD_MASSIMI) {
        val testa = TestaRecordDns(p)
        val nome = testa.nome?.getWideString(0)
        val dati = testa.size().toLong()
        val ttl = testa.ttl
        if (nome != null) {
            when (testa.tipo.toInt() and 0xFFFF) {
                TIPO_PTR -> p.getPointer(dati)?.getWideString(0)?.let { letti += RecordPtr(nome, ttl, it) }
                TIPO_SRV -> p.getPointer(dati)?.getWideString(0)?.let { host ->
                    letti += RecordSrv(nome, ttl, host, p.getShort(dati + Native.POINTER_SIZE + 4).toInt() and 0xFFFF)
                }
                TIPO_TXT -> {
                    val conta = p.getInt(dati).coerceIn(0, TESTI_MASSIMI)
                    val testi = (0 until conta).mapNotNull { i -> p.getPointer(dati + Native.POINTER_SIZE * (i + 1L))?.getWideString(0) }
                    letti += RecordTxt(nome, ttl, testi)
                }
                // IP4_ADDRESS è già in ordine di rete: i byte in memoria sono l'indirizzo.
                TIPO_A -> letti += RecordA(nome, ttl, InetAddress.getByAddress(p.getByteArray(dati, 4)) as Inet4Address)
            }
        }
        p = testa.seguente
    }
    return letti
}

/** Un'istanza risolta diventa gli stessi record della ricerca, così si unisce con lo stesso codice. */
internal fun leggiIstanzaDns(p: Pointer): List<RecordDns> {
    val istanza = IstanzaServizioDns(p)
    val nome = istanza.nome?.toString() ?: return emptyList()
    val host = istanza.host?.toString() ?: return emptyList()
    val testi = (0 until istanza.quanteProprieta.coerceIn(0, TESTI_MASSIMI)).mapNotNull { i ->
        val chiave = istanza.chiavi?.getPointer(Native.POINTER_SIZE * i.toLong())?.getWideString(0) ?: return@mapNotNull null
        val valore = istanza.valori?.getPointer(Native.POINTER_SIZE * i.toLong())?.getWideString(0).orEmpty()
        "$chiave=$valore"
    }
    return buildList {
        add(RecordSrv(nome, TTL_RISOLTO, host, istanza.porta.toInt() and 0xFFFF))
        add(RecordTxt(nome, TTL_RISOLTO, testi))
        istanza.ip4?.let { add(RecordA(host, TTL_RISOLTO, InetAddress.getByAddress(it.getByteArray(0, 4)) as Inet4Address)) }
    }
}

/** I record ricavati da una risoluzione non dicono il loro TTL: basta che non sia 0 (l'addio). */
private const val TTL_RISOLTO = 120

/**
 * Le funzioni DNS-SD di Windows, o null se mancano: Windows prima della 10 1903, un sistema che non è Windows o JNA
 * che non si carica. In quel caso restano solo le strade di riserva, con una riga nel registro e senza far cadere
 * Brotify.
 */
internal fun caricaDnsApi(): DnsApi? {
    if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
    return try {
        val libreria = NativeLibrary.getInstance("dnsapi")
        // JNA cerca le funzioni solo alla prima chiamata: qui si controlla subito che ci siano tutte.
        listOf("DnsServiceBrowse", "DnsServiceBrowseCancel", "DnsServiceResolve", "DnsServiceResolveCancel", "DnsRecordListFree", "DnsServiceFreeInstance")
            .forEach { libreria.getFunction(it) }
        Native.load("dnsapi", DnsApi::class.java)
    } catch (e: LinkageError) {
        Registro.w(ETICHETTA, "DNS-SD di Windows non disponibile (serve Windows 10 1903): solo le strade di riserva (${e.message})")
        null
    }
}

/** MIB_IPFORWARDROW, la riga della tabella di instradamento che restituisce `GetBestRoute`. */
@Structure.FieldOrder("destinazione", "maschera", "regola", "prossimo", "interfaccia", "tipo", "origine", "eta", "sistemaAutonomo",
    "metrica1", "metrica2", "metrica3", "metrica4", "metrica5")
internal class RigaInstradamento : Structure() {
    @JvmField var destinazione: Int = 0
    @JvmField var maschera: Int = 0
    @JvmField var regola: Int = 0
    @JvmField var prossimo: Int = 0
    @JvmField var interfaccia: Int = 0
    @JvmField var tipo: Int = 0
    @JvmField var origine: Int = 0
    @JvmField var eta: Int = 0
    @JvmField var sistemaAutonomo: Int = 0
    @JvmField var metrica1: Int = 0
    @JvmField var metrica2: Int = 0
    @JvmField var metrica3: Int = 0
    @JvmField var metrica4: Int = 0
    @JvmField var metrica5: Int = 0
}

@Suppress("FunctionName")
internal interface IpHlpApi : StdCallLibrary {
    fun GetBestRoute(destinazione: Int, sorgente: Int, riga: RigaInstradamento): Int
}

private val IPHLPAPI by lazy { Native.load("iphlpapi", IpHlpApi::class.java) }

/**
 * Il "gateway" del PC: la strada che Windows userebbe per 8.8.8.8. È una sola lettura della tabella di instradamento,
 * non parte nessun pacchetto. Sull'hotspot del telefono è il telefono stesso (piano 3.2, terza strada); a casa è il
 * router, e il tentativo fallisce senza danni. Null se non c'è o se la funzione non si carica.
 */
fun gatewayDelPc(): Inet4Address? {
    if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
    return try {
        val riga = RigaInstradamento()
        // 8.8.8.8 è uguale in qualunque ordine dei byte.
        if (IPHLPAPI.GetBestRoute(0x08080808, 0, riga) != 0 || riga.prossimo == 0) return null
        val a = riga.prossimo
        InetAddress.getByAddress(byteArrayOf(a.toByte(), (a ushr 8).toByte(), (a ushr 16).toByte(), (a ushr 24).toByte())) as Inet4Address
    } catch (e: LinkageError) {
        Registro.w(ETICHETTA, "GetBestRoute non disponibile: niente strada del gateway (${e.message})")
        null
    }
}
