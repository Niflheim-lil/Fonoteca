package it.fonoteca.pc.allineamento

import it.fonoteca.Registro
import it.fonoteca.pc.eCartellaVera
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress

/** Da dove viene un indirizzo da provare. */
enum class OrigineStrada(val parola: String) {
    /** -Dbrotify.allinea.indirizzo, solo nelle cartelle di prova. */
    FISSA("fissa"),

    /** L'ultimo indirizzo che ha funzionato per quel telefono. */
    ULTIMA("ultima"),

    /** Quello che ha trovato la ricerca DNS-SD. */
    RICERCA("ricerca"),

    /** Il gateway del PC (sull'hotspot è il telefono) con l'ultima porta del telefono. */
    GATEWAY("gateway"),
}

data class Strada(val indirizzo: InetSocketAddress, val origine: OrigineStrada)

/**
 * Gli indirizzi da provare per un telefono, nell'ordine del piano (3.2): l'ultimo che ha funzionato, quelli della
 * ricerca, poi il gateway con l'ultima porta (quella dell'ultimo indirizzo buono, altrimenti quella trovata). Ogni
 * indirizzo una volta sola. Con l'indirizzo [fissa] delle prove si prova solo quello. [scritta] (0.10.1, "Scrivi
 * l'indirizzo" nelle Impostazioni del PC) va prima di tutti come ULTIMA: se funziona diventa l'ultimo indirizzo buono.
 */
internal fun stradeDaProvare(
    fissa: InetSocketAddress?,
    ultima: InetSocketAddress?,
    trovati: List<ServizioVisto>,
    gateway: InetAddress?,
    scritta: InetSocketAddress? = null,
): List<Strada> {
    if (fissa != null) return listOf(Strada(fissa, OrigineStrada.FISSA))
    val strade = ArrayList<Strada>()
    scritta?.let { strade += Strada(it, OrigineStrada.ULTIMA) }
    ultima?.let { strade += Strada(it, OrigineStrada.ULTIMA) }
    for (s in trovati) {
        val porta = s.porta ?: continue
        s.indirizzi.forEach { strade += Strada(InetSocketAddress(it, porta), OrigineStrada.RICERCA) }
    }
    val porta = ultima?.port ?: trovati.firstNotNullOfOrNull { it.porta }
    if (gateway != null && porta != null) strade += Strada(InetSocketAddress(gateway, porta), OrigineStrada.GATEWAY)
    return strade.distinctBy { it.indirizzo }
}

/** "a.b.c.d:porta" scritto da noi nell'archivio; null se non è un IPv4 con la porta (mai una ricerca DNS). */
internal fun indirizzoIpv4(testo: String?): InetSocketAddress? {
    val parti = testo?.split(':')?.takeIf { it.size == 2 } ?: return null
    val porta = parti[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    val byte = parti[0].split('.').mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 && it.length in 1..3 } }
    if (byte.size != 4 || parti[0].count { it == '.' } != 3) return null
    return InetSocketAddress(InetAddress.getByAddress(ByteArray(4) { byte[it].toByte() }) as Inet4Address, porta)
}

/**
 * L'indirizzo scritto a mano sul PC (0.10.1, per le reti che bloccano la ricerca DNS-SD): "a.b.c.d:porta" come lo
 * mostra il telefono, spazi ignorati. Solo un IPv4 della rete locale (10, 172.16-31, 192.168, 169.254) o del PC stesso
 * (127, le prove con `adb forward`), porta 1024-65535; null altrimenti. Mai una ricerca DNS: un nome non è valido.
 */
internal fun indirizzoScritto(testo: String): InetSocketAddress? {
    val a = indirizzoIpv4(testo.filterNot { it.isWhitespace() }) ?: return null
    val ip = a.address
    return a.takeIf { a.port >= 1024 && (ip.isSiteLocalAddress || ip.isLinkLocalAddress || ip.isLoopbackAddress) }
}

/**
 * Il prefisso dell'id del telefono scritto a mano in "Abbina un telefono", seguito dall'indirizzo: non è un id vero
 * (quelli sono cifre esadecimali), il suo id arriva con l'abbinamento.
 */
internal const val PREFISSO_A_MANO = "indirizzo:"

/** Come si scrive un indirizzo nell'archivio e nello stato. */
internal fun InetSocketAddress.inTesto(): String = "${address.hostAddress}:$port"

/**
 * La cartella dei dati è una cartella di prova: si chiama Brotify-prova o sta dentro una che si chiama così
 * (`%APPDATA%\Brotify-prova\<fetta>-<n>` della prova di fumo), e non è quella vera.
 */
internal fun eCartellaDiProvaAllineamento(cartella: File, appData: String? = System.getenv("APPDATA")): Boolean =
    !eCartellaVera(cartella, appData) && generateSequence(cartella.absoluteFile) { it.parentFile }.any { it.name.equals("Brotify-prova", ignoreCase = true) }

/**
 * -Dbrotify.allinea.indirizzo=host:porta: il PC chiama sempre e solo quell'indirizzo (la prova con due istanze della
 * Z9, con `adb forward` verso l'emulatore), senza ricerca in rete. Vale SOLO nelle cartelle di prova: con i dati veri
 * si ignora, con una riga nel registro.
 */
internal fun indirizzoFisso(
    cartella: File,
    proprieta: String? = System.getProperty("brotify.allinea.indirizzo"),
    appData: String? = System.getenv("APPDATA"),
): InetSocketAddress? {
    val testo = proprieta?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (!eCartellaDiProvaAllineamento(cartella, appData)) {
        Registro.w(ETICHETTA, "brotify.allinea.indirizzo ignorato: vale solo nelle cartelle di prova (Brotify-prova)")
        return null
    }
    val host = testo.substringBeforeLast(':', "")
    val porta = testo.substringAfterLast(':', "").toIntOrNull()?.takeIf { it in 1..65535 }
    if (host.isEmpty() || porta == null) {
        Registro.w(ETICHETTA, "brotify.allinea.indirizzo non valido: serve host:porta")
        return null
    }
    return InetSocketAddress(host, porta)
}

/**
 * I tempi del collegamento con un telefono. Un telefono Android congelato accetta la connessione ma non risponde
 * (prova Z0c+d): per questo connessione e risposte hanno tempi brevi. L'apertura della sessione ha già i suoi 2 s
 * ([it.fonoteca.allineamento.ProtocolloAllineamento.ATTESA_PROVA_MS]).
 */
class TempiCollegamento(
    /** Per aprire la connessione TCP. */
    val connessioneMs: Long = 3_000,
    /** Per il gateway, che a casa è il router e non risponde mai su quella porta (prova Z0a). */
    val connessioneGatewayMs: Long = 2_000,
    /** Per ogni risposta del telefono durante un giro. */
    val rispostaMs: Long = 5_000,
    /** Per la risposta all'ultimo blocco del PC: il telefono la manda dopo aver applicato tutti i blocchi. */
    val applicazioneMs: Long = 120_000,
    /** Per mandare un messaggio: oltre, il telefono non legge più e il collegamento si chiude. */
    val invioMs: Long = 30_000,
    /** Fra un giro e l'altro quando nessuno ha niente da dire: il controllo che il telefono c'è ancora. */
    val controlloMs: Long = 30_000,
    /** Prima attesa dopo un tentativo fallito; poi raddoppia (2, 4, 8 s...) fino a [attesaMassimaMs]. */
    val primaAttesaMs: Long = 2_000,
    val attesaMassimaMs: Long = 60_000,
    /** Ogni quanto la ricerca si riapre se un telefono abbinato non è collegato: chi cambia rete ridomanda subito. */
    val rinnovoRicercaMs: Long = 60_000,
    /** Tempo massimo di una risoluzione DNS-SD, che da sola non finisce mai. */
    val risoluzioneMs: Long = 5_000,
) {
    /** L'attesa dopo [falliti] tentativi di fila (almeno 1). */
    fun attesa(falliti: Int): Long {
        var ms = primaAttesaMs
        repeat((falliti - 1).coerceIn(0, 30)) { ms = (ms * 2).coerceAtMost(attesaMassimaMs) }
        return ms.coerceAtMost(attesaMassimaMs)
    }
}
