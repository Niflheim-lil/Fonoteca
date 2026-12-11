package it.fonoteca.allineamento

import it.fonoteca.dati.GruppiImpostazioni

// Il vocabolario dell'allineamento fra telefono e PC in un solo posto (fetta Z2u): codici dei tipi, separatori e
// formato delle chiavi e dei codici delle playlist, in Kotlin per le regole (Z1) e il motore (Z4) e in SQL
// ([VocabolarioSql]) per la migrazione e gli inneschi del database (Z2). Tutto quello che sta qui è già scritto nei
// database degli amici e viaggia fra i dispositivi: non si cambia mai, si possono solo aggiungere cose nuove.

/**
 * Tipo di un elemento allineato. Il [codice] è quello che si scrive nel database e che viaggia nei messaggi: non si
 * cambia mai (si possono solo aggiungere tipi nuovi, con codici nuovi).
 */
enum class TipoElemento(val codice: String) {
    /** Cuore su un brano. Chiave: la chiave del brano ("yt:...", "sc:..."). Senza valore. */
    PREFERITO_BRANO("pb"),

    /** Album preferito. Chiave: l'id dell'album. Senza valore. */
    PREFERITO_ALBUM("pa"),

    /** Una playlist. Chiave: il suo uid. Valore: [Valore.Playlist], anche nel segno di cancellazione. */
    PLAYLIST("pl"),

    /** Un brano dentro una playlist non seguita. Chiave: [chiaveVoce]. Senza valore. */
    VOCE_PLAYLIST("vp"),

    /** L'ordine dei brani di una playlist (per le seguite, i brani stessi). Chiave: l'uid. Valore: [Valore.Ordine]. */
    ORDINE_PLAYLIST("op"),

    /** Un ascolto. Chiave: [chiaveAscolto]. Valore: [Valore.Testo] con il resto della riga (secondi, saltato). */
    ASCOLTO("as"),

    /** Un abbinamento con Spotify. Chiave: la chiave di Spotify. Valore: [Valore.Testo] con il resto della riga. */
    ABBINAMENTO_SPOTIFY("sp"),

    /** Un gruppo di impostazioni. Chiave: uno di [GRUPPI_IMPOSTAZIONI]. Valore: [Valore.Testo] con i valori. */
    IMPOSTAZIONI("im"),

    /** Un artista seguito (v6). Chiave: l'id dell'artista. Valore: [Valore.Testo] con la riga in JSON. */
    ARTISTA_SEGUITO("ar"),

    /**
     * Una playlist o un album fissato in cima alla Libreria (v7). Chiave: [chiaveFissata] dell'elemento fissato.
     * Valore: [Valore.Testo] con la riga in JSON (l'ora in cui è stato fissato dà l'ordine fra le fissate).
     */
    FISSATA("fi"),

    /**
     * L'ordine personalizzato di un elenco della Libreria (v7), per ora solo i brani preferiti ([ELENCO_PREFERITI]).
     * Chiave: il nome dell'elenco. Valore: [Valore.Testo] con la riga in JSON (le chiavi in ordine, scritte con
     * [testoOrdine], e l'ora del riordino). Vale l'ultimo riordino intero, come l'ordine di una playlist seguita.
     */
    ORDINE_PERSONALE("or"),
    ;

    companion object {
        /** Il tipo di un codice letto dal database o arrivato da un altro dispositivo; null se nessuno lo conosce. */
        fun daCodice(codice: String): TipoElemento? = entries.firstOrNull { it.codice == codice }
    }
}

/**
 * Fra uid e brano nella chiave di una voce, fra brano e ora nella chiave di un ascolto, fra i brani di un ordine e fra
 * i campi dei dati di una playlist: un carattere di controllo che non compare in chiavi, uid e nomi.
 */
const val SEPARATORE_ALLINEAMENTO = '\u001F'

/** Un campo null nei valori fatti di campi (i dati di una playlist cancellata). */
const val NULLO_ALLINEAMENTO = '\u001E'

/** Prefisso dell'uid delle playlist importate o seguite: "ext:" più il loro idEsterno, uguale su tutti i dispositivi. */
const val PREFISSO_ESTERNO = "ext:"

/**
 * Prefisso dell'uid delle playlist fatte a mano: "p:" più ora di creazione, ":" e numero della playlist (con un
 * suffisso a caso solo se quel codice c'è già). Ora e numero li conserva la copia di sicurezza: la copia del telefono
 * ripristinata sul PC dà alle playlist gli stessi codici, mentre un codice del tutto a caso le farebbe diventare due.
 */
const val PREFISSO_A_MANO = "p:"

/** I gruppi di impostazioni allineati: hanno un segno con l'ora zero da subito (se nessuno li cambia, vale il telefono). */
val GRUPPI_IMPOSTAZIONI: List<String> = listOf(GruppiImpostazioni.ASPETTO, GruppiImpostazioni.AUDIO, GruppiImpostazioni.RADIO)

/** Chiave della voce di [brano] nella playlist [uid]. */
fun chiaveVoce(uid: String, brano: String): String = "$uid$SEPARATORE_ALLINEAMENTO$brano"

/** Chiave di un ascolto: brano più ora di inizio, la regola che l'importazione da Spotify usa già contro i doppioni. */
fun chiaveAscolto(brano: String, inizio: Long): String = "$brano$SEPARATORE_ALLINEAMENTO$inizio"

/** Il brano di una chiave fatta da [chiaveVoce]. */
fun branoDellaVoce(chiave: String): String = chiave.substringAfter(SEPARATORE_ALLINEAMENTO)

/** L'uid della playlist di una chiave fatta da [chiaveVoce]. */
fun uidDellaVoce(chiave: String): String = chiave.substringBefore(SEPARATORE_ALLINEAMENTO)

/**
 * Chiave di un elemento fissato in cima alla Libreria (v7): il codice del tipo che lo allinea, ":" e la sua chiave.
 * Una playlist è "pl:" più il suo uid, un album preferito "pa:" più l'id dell'album: la stessa su tutti i dispositivi.
 */
fun chiaveFissata(tipo: TipoElemento, chiave: String): String = "${tipo.codice}:$chiave"

/** Il nome dell'elenco dei brani preferiti negli ordini personalizzati ([TipoElemento.ORDINE_PERSONALE]). */
const val ELENCO_PREFERITI = "preferiti"

/** I brani di un ordine come si scrivono nel valore del suo segno: separati da [SEPARATORE_ALLINEAMENTO]. */
fun testoOrdine(brani: List<String>): String = brani.joinToString(SEPARATORE_ALLINEAMENTO.toString())

/** I brani di un ordine scritto da [testoOrdine] (o dall'innesco allinea_pl_fissa): il testo vuoto è nessun brano. */
fun braniDiTesto(testo: String): List<String> = if (testo.isEmpty()) emptyList() else testo.split(SEPARATORE_ALLINEAMENTO)

/**
 * Lo stesso vocabolario in SQL (SQLite 3.18), per la migrazione e gli inneschi: dà, carattere per carattere, le stesse
 * chiavi e gli stessi testi delle funzioni Kotlin qui sopra. Gli argomenti sono espressioni SQL (colonne, sottoquery).
 */
object VocabolarioSql {
    /** [SEPARATORE_ALLINEAMENTO] in SQL. */
    val SEPARATORE = "char(${SEPARATORE_ALLINEAMENTO.code})"

    /** [NULLO_ALLINEAMENTO] in SQL. */
    val NULLO = "char(${NULLO_ALLINEAMENTO.code})"

    /** Il codice di [tipo] come costante SQL. */
    fun tipo(tipo: TipoElemento) = "'${tipo.codice}'"

    /** Come [chiaveVoce]. */
    fun chiaveVoce(uid: String, brano: String) = "$uid || $SEPARATORE || $brano"

    /** Come [chiaveAscolto]: un INTEGER di SQLite diventa testo con le stesse cifre di un Long di Kotlin. */
    fun chiaveAscolto(brano: String, inizio: String) = "$brano || $SEPARATORE || $inizio"

    /** Uid di una playlist importata o seguita ([PREFISSO_ESTERNO]). */
    fun uidEsterno(idEsterno: String) = "'$PREFISSO_ESTERNO' || $idEsterno"

    /** Uid di una playlist fatta a mano ([PREFISSO_A_MANO]). */
    fun uidAMano(creataIl: String, id: String) = "'$PREFISSO_A_MANO' || $creataIl || ':' || $id"
}
