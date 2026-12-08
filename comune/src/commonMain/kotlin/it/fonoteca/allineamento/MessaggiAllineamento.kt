package it.fonoteca.allineamento

import it.fonoteca.Registro
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlin.io.encoding.Base64

/**
 * Un messaggio della sessione cifrata. Il contenuto lo decide chi lo usa (il motore della Z4): [tipo] dice cos'è,
 * [dati] porta il resto in JSON. Viaggia compresso e cifrato.
 */
@Serializable
data class MessaggioAllineamento(val tipo: String, val dati: JsonElement = JsonNull) {
    companion object {
        /**
         * Il tipo generico per un blocco di dati dell'allineamento: l'unico che può arrivare a
         * [ProtocolloAllineamento.LIMITE_MESSAGGIO] (8 MB); gli altri tipi si fermano a
         * [ProtocolloAllineamento.LIMITE_MESSAGGIO_NON_BLOCCO]. Il tetto di 8 MB limita i byte, non gli elementi: un
         * blocco di `[0,0,0,...]` diventerebbe milioni di oggetti in memoria. Per questo, prima di decodificarlo, si
         * contano i suoi valori sui byte ([valoriEntro], tetto [ProtocolloAllineamento.LIMITE_VALORI]); il motore (Z4)
         * compone blocchi ben sotto tutti e due i tetti.
         */
        const val BLOCCO = "blocco"
    }
}

/**
 * Il JSON ha al massimo [massimo] valori? Si contano, senza decodificare, le virgole, i due punti e le parentesi
 * aperte fuori dalle stringhe: ogni valore del JSON ne porta almeno uno. Serve a non costruire in memoria l'albero di
 * un messaggio che a parità di byte ha milioni di elementi.
 */
internal fun valoriEntro(json: ByteArray, massimo: Int): Boolean {
    var valori = 1
    var inStringa = false
    var dopoBarra = false
    for (b in json) {
        if (inStringa) {
            when {
                dopoBarra -> dopoBarra = false
                b == '\\'.code.toByte() -> dopoBarra = true
                b == '"'.code.toByte() -> inStringa = false
            }
            continue
        }
        when (b) {
            '"'.code.toByte() -> inStringa = true
            ','.code.toByte(), ':'.code.toByte(), '['.code.toByte(), '{'.code.toByte() -> if (++valori > massimo) return false
        }
    }
    return true
}

/** L'inizio che [scriviJson] dà a ogni [MessaggioAllineamento] di tipo [MessaggioAllineamento.BLOCCO] (il tipo è il primo campo). */
private val INIZIO_BLOCCO = "{\"tipo\":\"${MessaggioAllineamento.BLOCCO}\"".encodeToByteArray()

/**
 * Il messaggio (JSON già decompresso) può avere questa lunghezza? Oltre [ProtocolloAllineamento.LIMITE_MESSAGGIO_NON_BLOCCO]
 * solo se comincia come un blocco: si guardano i byte, senza decodificare il JSON.
 */
internal fun lunghezzaAmmessa(json: ByteArray): Boolean =
    json.size <= ProtocolloAllineamento.LIMITE_MESSAGGIO_NON_BLOCCO ||
        (json.size <= ProtocolloAllineamento.LIMITE_MESSAGGIO &&
            json.size >= INIZIO_BLOCCO.size && INIZIO_BLOCCO.indices.all { json[it] == INIZIO_BLOCCO[it] })

/**
 * Primo messaggio di ogni collegamento, dal PC e in chiaro: la versione in testa, poi lo scopo ("abbina" o
 * "sessione") e chi chiama. I campi che servono solo a uno scopo restano vuoti nell'altro.
 */
@Serializable
internal data class Saluto(
    val protocollo: Int,
    val scopo: String,
    val id: String,
    val nome: String = "",
    /** Abbinamento: il primo giro di J-PAKE del PC. */
    val giro1: String? = null,
    /** Sessione: 32 byte a caso e la chiave ECDH di questa sola connessione. */
    val casuale: String? = null,
    val ecdh: String? = null,
)

/** La risposta del telefono al saluto: [esito] "ok" oppure la parola di un [MotivoAllineamento]. */
@Serializable
internal data class Risposta(
    val protocollo: Int,
    val esito: String = ESITO_OK,
    val id: String = "",
    val nome: String = "",
    val giro1: String? = null,
    val giro2: String? = null,
    val casuale: String? = null,
    val ecdh: String? = null,
)

/**
 * Il terzo e il quarto messaggio: la prova di avere la stessa chiave (e, nell'abbinamento, il secondo giro del PC).
 * L'esito è obbligatorio: un campo cambiato strada facendo non deve diventare un "ok" predefinito.
 */
@Serializable
internal data class Prova(
    val esito: String,
    val giro2: String? = null,
    val prova: String? = null,
)

internal const val ESITO_OK = "ok"
internal const val SCOPO_ABBINA = "abbina"
internal const val SCOPO_SESSIONE = "sessione"

/**
 * I campi nuovi delle versioni dopo si ignorano: il formato cresce solo aggiungendo campi. I valori predefiniti si
 * scrivono sempre (un "ok" esplicito), i campi vuoti no.
 */
internal val jsonAllineamento = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

internal inline fun <reified T> leggiJson(byte: ByteArray): T = try {
    jsonAllineamento.decodeFromString<T>(byte.decodeToString(throwOnInvalidSequence = true))
} catch (e: SerializationException) {
    throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
} catch (e: IllegalArgumentException) {
    throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
} catch (e: CharacterCodingException) {
    throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
}

internal inline fun <reified T> scriviJson(messaggio: T): ByteArray = jsonAllineamento.encodeToString(messaggio).encodeToByteArray()

internal fun inBase64(byte: ByteArray) = Base64.encode(byte)

/** Un campo binario obbligatorio: se manca o non è Base64 il messaggio non è di Brotify. */
internal fun daBase64(testo: String?): ByteArray {
    if (testo == null) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
    return try {
        Base64.decode(testo)
    } catch (e: IllegalArgumentException) {
        throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
    }
}

internal const val ETICHETTA_ALLINEAMENTO = "Allineamento"

/**
 * Id e nome che arrivano dall'altro, prima di usarli: l'id è il codice a caso di [IdentitaDispositivo.nuovoId] (lettere
 * e cifre), il nome finisce nell'interfaccia, quindi corto e senza caratteri di controllo.
 */
internal fun controllaIdentita(id: String, nome: String) {
    val idValido = id.length in 1..64 && id.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }
    if (!idValido || nome.length > 64 || nome.any { it.isISOControl() }) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
}

/** La risposta del telefono al saluto del PC: un rifiuto diventa l'errore con il suo motivo. */
internal fun controllaRisposta(risposta: Risposta, io: IdentitaDispositivo) {
    if (risposta.esito != ESITO_OK) {
        val motivo = MotivoAllineamento.daParola(risposta.esito)
        throw ErroreAllineamento(motivo, versioneAltro = risposta.protocollo.takeIf { motivo == MotivoAllineamento.VERSIONE })
    }
    if (risposta.protocollo < ProtocolloAllineamento.VERSIONE_MINIMA) {
        throw ErroreAllineamento(MotivoAllineamento.VERSIONE, versioneAltro = risposta.protocollo)
    }
    controllaIdentita(risposta.id, risposta.nome)
    if (risposta.id == io.id) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
}

/** Il rifiuto al posto della [Risposta], per quanto possibile: se il collegamento è già caduto non importa. */
internal fun rifiutaRisposta(tubo: TuboAllineamento, motivo: MotivoAllineamento) = senzaErrori {
    tubo.scriviPacchetto(scriviJson(Risposta(ProtocolloAllineamento.VERSIONE, esito = motivo.parola)))
}

/** Il rifiuto al posto di una [Prova]. */
internal fun rifiutaProva(tubo: TuboAllineamento, motivo: MotivoAllineamento) = senzaErrori {
    tubo.scriviPacchetto(scriviJson(Prova(esito = motivo.parola)))
}

private inline fun senzaErrori(blocco: () -> Unit) {
    try {
        blocco()
    } catch (_: java.io.IOException) {
    }
}

/** Nel registro solo cosa non è riuscito e perché: mai chiavi, codici o byte ricevuti. */
internal inline fun <T> registraEsito(cosa: String, blocco: () -> T): T = try {
    blocco()
} catch (e: ErroreAllineamento) {
    Registro.w(ETICHETTA_ALLINEAMENTO, "$cosa, esito: ${e.motivo.name.lowercase()}")
    throw e
}
