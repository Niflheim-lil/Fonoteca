package it.fonoteca.allineamento

/**
 * Ciò che decide se il telefono si fa trovare dal PC (piano della fase 5, 3.4). Il telefono aspetta, il PC chiama
 * (3.1): "acceso" vuol dire pubblicazione NSD e porta in ascolto.
 */
data class CondizioniAllineamento(
    /** C'è almeno un PC abbinato. */
    val abbinamenti: Boolean = false,
    /** Lo sportello dell'abbinamento è aperto ("Abbina un PC"). */
    val sportello: Boolean = false,
    /** Il telefono è su un Wi-Fi o ha l'hotspot acceso. */
    val reteLocale: Boolean = false,
    /** Brotify è sullo schermo. */
    val visibile: Boolean = false,
    /** Suona musica (il servizio di riproduzione è già in primo piano). */
    val musica: Boolean = false,
    /** Il lavoro periodico "allineamento" sta aspettando il PC. */
    val lavoro: Boolean = false,
)

/** Le regole pure di acceso e spento, senza Android: le prove girano sul PC. */
object AccensioneAllineamento {
    /** La porta fissa delle prove (`adb forward tcp:47123 tcp:47123`): solo nelle varianti prova e misura con l'interruttore di prova. */
    const val PORTA_DI_PROVA = 47123

    /** Il codice fisso dell'abbinamento di prova, alle stesse condizioni della porta fissa. Mai in produzione. */
    const val CODICE_DI_PROVA = "246810"

    /** Quanto il lavoro periodico aspetta che il PC si faccia vivo (piano 3.4). */
    const val ATTESA_PC_MS = 60_000L

    /** Il tetto del lavoro periodico anche con il PC collegato: un lavoro normale di WorkManager dura meno di 10 minuti. */
    const val LAVORO_MASSIMO_MS = 5 * 60_000L

    /**
     * Il ritardo prima di spegnere: una rotazione dello schermo ferma e riapre l'attività, e una pausa per il caricamento
     * del brano dopo non deve togliere la pubblicazione per un istante.
     */
    const val RITARDO_SPEGNIMENTO_MS = 2_000L

    /**
     * Acceso solo con qualcosa da fare (un PC abbinato o lo sportello aperto), su una rete locale, e quando Android lascia
     * davvero rispondere l'app: sullo schermo, con la musica o durante il lavoro periodico. Un'app ferma in secondo piano
     * su Android 14 viene congelata: la pubblicazione resterebbe, ma la porta non risponderebbe (prova Z0d).
     */
    fun acceso(c: CondizioniAllineamento): Boolean =
        (c.abbinamenti || c.sportello) && c.reteLocale && (c.visibile || c.musica || c.lavoro)

    /**
     * Le porte da provare, in ordine (0 = una qualunque libera). In prova solo [PORTA_DI_PROVA]; altrimenti l'ultima usata
     * se è ancora buona (il PC sull'hotspot del telefono la riprova sul gateway, piano 3.2), poi una a caso.
     */
    fun porte(prova: Boolean, ultima: Int?): List<Int> =
        if (prova) listOf(PORTA_DI_PROVA)
        else listOfNotNull(ultima?.takeIf { it in 1024..65535 && it != PORTA_DI_PROVA }, 0)

    /** Il codice fisso esiste solo in una variante di prova e solo con l'interruttore acceso. */
    fun codiceDiProva(varianteDiProva: Boolean, interruttore: Boolean): String? =
        CODICE_DI_PROVA.takeIf { varianteDiProva && interruttore }

    /**
     * La chiave di [LimiteTentativi] per un indirizzo (i suoi byte): un IPv4 vale per sé, anche scritto come IPv6; un
     * IPv6 vale per il suo prefisso /64, perché chi ne ha uno ne ha milioni e potrebbe cambiare indirizzo a ogni tentativo.
     */
    fun chiaveIndirizzo(byte: ByteArray): String = when {
        byte.size == 4 -> byte.joinToString(".") { (it.toInt() and 0xff).toString() }
        byte.size == 16 && (0 until 10).all { byte[it] == 0.toByte() } && byte[10] == 0xff.toByte() && byte[11] == 0xff.toByte() ->
            chiaveIndirizzo(byte.copyOfRange(12, 16))
        byte.size == 16 -> byte.copyOfRange(0, 8).joinToString("") { "%02x".format(it.toInt() and 0xff) } + "/64"
        else -> "?"
    }

    /**
     * Un'interfaccia della rete locale: quella del Wi-Fi di casa (wlan0), quella dell'hotspot (wlan1, ap0, swlan0, softap0
     * secondo la marca) o, dalla 0.10.1, quella del tethering USB (rndis0, usb0, ncm0: il PC collegato col cavo). Wi-Fi
     * Direct (p2p) e dati mobili (rmnet, ccmni) no.
     */
    fun interfacciaLocale(nome: String): Boolean = RETE_LOCALE.matches(nome)

    private val RETE_LOCALE = Regex("(wlan|ap|swlan|softap|rndis|usb|ncm)\\d+")

    /**
     * L'indirizzo IPv4 da mostrare in "Abbina un PC" (0.10.1), fra quelli della rete locale (10, 172.16-31, 192.168) delle
     * [interfacce] (nome e indirizzi da 4 byte): prima la condivisione (hotspot o tethering USB, il PC si collega lì),
     * poi il Wi-Fi (wlan0). Null se non ce n'è uno.
     */
    fun indirizzoDaMostrare(interfacce: List<Pair<String, List<ByteArray>>>): String? {
        val buone = interfacce.filter { interfacciaLocale(it.first) }
            .mapNotNull { (nome, indirizzi) -> indirizzi.firstOrNull(::retePrivata)?.let { nome to it } }
        val scelta = buone.firstOrNull { it.first != "wlan0" } ?: buone.firstOrNull() ?: return null
        return scelta.second.joinToString(".") { (it.toInt() and 0xff).toString() }
    }

    private fun retePrivata(b: ByteArray): Boolean {
        if (b.size != 4) return false
        val a = b[0].toInt() and 0xff
        val c = b[1].toInt() and 0xff
        return a == 10 || (a == 172 && c in 16..31) || (a == 192 && c == 168)
    }

    /**
     * Il lavoro periodico finisce quando hanno fatto un giro tutti i PC che si sono fatti vivi (11/12: fino a 3 PC; prima
     * finiva al primo giro, e un secondo PC acceso nella stessa casa restava indietro): tutti gli [abbinati], oppure tutti
     * i [collegati] dopo [ATTESA_ALTRI_PC_MS] dal primo giro, per dare agli altri il tempo di trovare il telefono. Senza
     * PC finisce dopo [ATTESA_PC_MS]; con un PC collegato che non ha ancora finito, al più tardi dopo [LAVORO_MASSIMO_MS].
     * Se il telefono non si è potuto accendere (niente rete locale) non c'è niente da aspettare.
     * [pcGirati]: i PC diversi con almeno un giro riuscito da quando il lavoro è partito; [dalPrimoGiroMs]: da quanto è
     * riuscito il primo (null se nessuno).
     */
    fun lavoroFinito(trascorsoMs: Long, pcGirati: Int, collegati: Int, acceso: Boolean, abbinati: Int = 1, dalPrimoGiroMs: Long? = null): Boolean = when {
        !acceso || trascorsoMs >= LAVORO_MASSIMO_MS -> true
        pcGirati == 0 -> collegati == 0 && trascorsoMs >= ATTESA_PC_MS
        pcGirati >= abbinati -> true
        else -> pcGirati >= collegati && (dalPrimoGiroMs ?: 0) >= ATTESA_ALTRI_PC_MS
    }

    /** Dopo il primo giro, il tempo lasciato agli altri PC abbinati per trovare il telefono e collegarsi. */
    const val ATTESA_ALTRI_PC_MS = 20_000L

    /** Il nome con cui il telefono si presenta finché la Z8 non ne fa scegliere un altro: il modello, corto e pulito. */
    fun nomeTelefono(modello: String?): String =
        modello?.filterNot { it.isISOControl() }?.trim()?.take(64)?.takeIf { it.isNotEmpty() } ?: "Telefono"
}
