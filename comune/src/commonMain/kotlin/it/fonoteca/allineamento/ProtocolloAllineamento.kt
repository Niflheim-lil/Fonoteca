package it.fonoteca.allineamento

import java.io.IOException

/**
 * I numeri fissi del protocollo fra telefono e PC (fase 5, parte 3 del piano). Il PC chiama sempre, il telefono
 * risponde: nel codice "chiamante" e "risponditore", perché le prove li fanno girare sullo stesso PC.
 */
object ProtocolloAllineamento {
    /**
     * La versione del protocollo, primo campo del primo messaggio di ogni collegamento. Si cambia solo se un messaggio
     * cambia significato: i campi nuovi si aggiungono senza cambiarla (chi non li conosce li ignora).
     */
    const val VERSIONE = 1

    /** I PC che un telefono può avere abbinati insieme (11/12, Claudio: il telefono è la base, fino a 3 PC). */
    const val PC_MASSIMI = 3

    /** La versione più vecchia con cui si parla ancora; sotto, il messaggio "aggiorna". */
    const val VERSIONE_MINIMA = 1

    /**
     * Il messaggio più grande, sia come pacchetto in rete sia una volta decompresso: 8 MB. Vale solo per il tipo
     * [MessaggioAllineamento.BLOCCO]; ogni altro tipo si ferma a [LIMITE_MESSAGGIO_NON_BLOCCO].
     */
    const val LIMITE_MESSAGGIO = 8 * 1024 * 1024

    /**
     * Il tetto, dopo la decompressione, dei messaggi che non sono blocchi di dati (saluti, risposte, rifiuti, comandi):
     * 64 KB. Si controlla sui byte, prima di decodificare il JSON, perché 8 MB di `[0,0,0,...]` diventano milioni di
     * oggetti in memoria.
     */
    const val LIMITE_MESSAGGIO_NON_BLOCCO = 64 * 1024

    /**
     * Quanti valori JSON può avere un messaggio (contati sui byte prima di decodificarlo, [valoriEntro]): l'albero in
     * memoria resta di qualche decina di MB anche su un telefono con Android 8. Un blocco vero del motore ne ha molti
     * meno: il motore lo compone sotto questo tetto.
     */
    const val LIMITE_VALORI = 200_000

    /** Prima della prova reciproca i messaggi sono piccoli (J-PAKE circa 2 KB): chi non è abbinato non fa allocare di più. */
    const val LIMITE_APERTURA = 64 * 1024

    /** Una connessione senza prova valida si chiude entro questo tempo (piano 3.3). */
    const val ATTESA_PROVA_MS = 2_000L

    /** Fra un giro e l'altro dell'abbinamento, quando nessuno deve scrivere niente a mano. */
    const val ATTESA_GIRO_MS = 10_000L

    /** Il codice di 6 cifre vale 5 minuti, che sono anche il tempo per scriverlo sul telefono. */
    const val DURATA_CODICE_MS = 5 * 60_000L

    /** Dopo 3 codici sbagliati il telefono esce dall'abbinamento. */
    const val ERRORI_MASSIMI = 3
}

/** Perché un abbinamento o una sessione non sono riusciti: l'interfaccia (Z8) ne fa i suoi testi. */
enum class MotivoAllineamento(internal val parola: String) {
    /** Il codice scritto sul telefono non è quello del PC (o un messaggio cambiato strada facendo durante l'abbinamento). */
    CODICE_SBAGLIATO("codice"),

    /** Terzo codice sbagliato: il telefono è uscito dall'abbinamento. */
    TROPPI_TENTATIVI("troppi"),

    /** Il telefono non sta aspettando un abbinamento (mai aperto, già chiuso o già riuscito). */
    ABBINAMENTO_CHIUSO("chiuso"),

    /** Il telefono sta già facendo un abbinamento con un altro. */
    OCCUPATO("occupato"),

    /** Il codice del PC è scaduto prima della fine. */
    CODICE_SCADUTO("scaduto"),

    /** Sul telefono hanno annullato invece di scrivere il codice. */
    ANNULLATO("annullato"),

    /** L'altro non è fra i dispositivi abbinati. */
    NON_ABBINATO("sconosciuto"),

    /** Versioni del protocollo che non si parlano: [ErroreAllineamento.versioneAltro] dice chi aggiornare. */
    VERSIONE("versione"),

    /** Una prova o un messaggio cifrato non tornano: qualcuno li ha cambiati, ripetuti o non ha la chiave. */
    ALTERATO("alterato"),

    /** Un messaggio oltre [ProtocolloAllineamento.LIMITE_MESSAGGIO]. */
    TROPPO_GRANDE("grande"),

    /**
     * L'altro dispositivo è già nell'elenco degli abbinati con lo stesso id: l'abbinamento si ferma senza toccare
     * niente. L'interfaccia può dire "togli prima l'abbinamento con «nome»" (il nome sta nell'archivio, si cerca con l'id).
     */
    ID_GIA_ABBINATO("gia"),

    /** Byte che non sono un messaggio di Brotify. */
    PROTOCOLLO("protocollo"),
    ;

    internal companion object {
        fun daParola(parola: String) = entries.firstOrNull { it.parola == parola } ?: PROTOCOLLO
    }
}

/**
 * Un errore del protocollo. È una IOException, così chi gestisce la rete la tratta come un collegamento caduto. Il
 * testo non contiene mai chiavi, codici o byte ricevuti: finisce nel registro.
 */
class ErroreAllineamento(
    val motivo: MotivoAllineamento,
    /** Solo per [MotivoAllineamento.VERSIONE]: la versione dell'altro, se l'ha detta. */
    val versioneAltro: Int? = null,
    causa: Throwable? = null,
) : IOException("allineamento: ${motivo.name.lowercase()}", causa)
