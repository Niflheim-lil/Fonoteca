package it.fonoteca.allineamento

import it.fonoteca.dati.AlbumEntita
import it.fonoteca.dati.BranoEntita
import it.fonoteca.dati.DatiPlaylist
import it.fonoteca.dati.RigaAllineamento
import it.fonoteca.dati.comeSegno
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement

// I messaggi del motore dell'allineamento (fetta Z4), dentro la sessione cifrata della Z5: chi chiede le novità, i
// blocchi di dati e le risposte. Il formato cresce solo aggiungendo campi con un valore predefinito (chi non li conosce
// li ignora), come il resto del protocollo.

/** I tipi di [MessaggioAllineamento] del motore, oltre a [MessaggioAllineamento.BLOCCO]. */
internal object TipiMotore {
    /** PC → telefono: "dammi le novità dopo questi numeri" ([Richiesta]); la risposta è un blocco. */
    const val DAI = "dai"

    /** Risposta a un blocco mandato dal PC che non è l'ultimo. */
    const val RICEVUTO = "ricevuto"

    /** Risposta all'ultimo blocco mandato dal PC: com'è andata ([Esito]). */
    const val FATTO = "fatto"

    /** Controllo senza dati, mentre si aspetta una risposta di chi usa l'app (prima unione, freno). */
    const val PING = "ping"
    const val PONG = "pong"

    /** Telefono → PC, da solo fra un giro e l'altro: "ho novità". */
    const val NOVITA = "novita"

    /** Risposta a un tipo che chi risponde non conosce (versione più nuova dall'altra parte). */
    const val IGNOTO = "ignoto"

    /**
     * Da tutti e due, da solo: "ho tolto l'abbinamento con te" (fetta Z8). Dalla Z8b chi lo riceve risponde con lo
     * stesso messaggio, la conferma che anche lui l'ha tolto; un telefono della Z7 risponde [IGNOTO].
     */
    const val TOLTO = "tolto"
}

/**
 * I messaggi che chi tiene la sessione manda da solo, fuori dai giri del motore: sul telefono la porta, sul PC il
 * collegamento (fetta Z8).
 */
object AvvisiSessione {
    /** "Ho novità": l'altro (il PC) fa un giro subito. */
    fun novita() = MessaggioAllineamento(TipiMotore.NOVITA, VUOTO)

    fun eNovita(m: MessaggioAllineamento) = m.tipo == TipiMotore.NOVITA

    /**
     * "Ho tolto l'abbinamento con te". Viaggia solo nella sessione cifrata, quindi è firmato: è l'unico rifiuto che toglie
     * l'abbinamento anche dall'altra parte. I rifiuti in chiaro (sconosciuto, versione, occupato) non tolgono mai niente.
     *
     * Dalla Z8b (togliere "alla prossima volta", parte 4 del piano): chi lo riceve toglie l'abbinamento e risponde con
     * lo stesso messaggio, che per chi l'ha mandato è la conferma: solo allora cancella la chiave. Senza conferma (un
     * telefono della Z7 risponde [TipiMotore.IGNOTO], o il collegamento cade) l'altro non è ancora avvisato e si
     * riprova alla sessione dopo. Lo stesso messaggio nei due versi, così due dispositivi che si tolgono a vicenda
     * nello stesso momento finiscono comunque tutti e due senza abbinamento.
     */
    fun tolto() = MessaggioAllineamento(TipiMotore.TOLTO, VUOTO)

    fun eTolto(m: MessaggioAllineamento) = m.tipo == TipiMotore.TOLTO
}

/** L'altro ha mandato [AvvisiSessione.tolto] nella sessione cifrata: il collegamento finisce e l'abbinamento si toglie anche qui. */
class AbbinamentoToltoDallAltro : java.io.IOException("allineamento: abbinamento tolto dall'altro")

/**
 * La richiesta del PC: le novità dopo il numero [segniDa] e gli ascolti dopo l'id [ascoltiDa].
 *
 * Dalla Z9 anche fin dove arrivano le novità del PC ([contatore], [ultimoAscolto]) e la sua [ora]: il telefono che
 * risponde con un blocco vuoto sa così se il PC non ha niente da mandargli e può dirsi allineato subito (senza blocchi
 * del PC non riceverebbe altro). Null da un PC che non li manda: allora il telefono si dice allineato solo dopo
 * l'ultimo blocco del PC.
 */
@Serializable
internal data class Richiesta(
    val segniDa: Long,
    val ascoltiDa: Long,
    val contatore: Long? = null,
    val ultimoAscolto: Long? = null,
    val ora: Long? = null,
)

/** Un segno come viaggia: il valore come lo scrive una riga di `allinea_righe` ([testoDelValore]). */
@Serializable
internal data class SegnoInViaggio(
    val tipo: String,
    val chiave: String,
    val ora: Long,
    val dispositivo: String,
    val cancellato: Boolean = false,
    val valore: String? = null,
)

/** Un ascolto nuovo (senza segno): l'id è locale e non viaggia. */
@Serializable
internal data class AscoltoInViaggio(val chiaveBrano: String, val inizio: Long, val secondi: Int, val saltato: Boolean)

/** L'immagine scelta a mano della playlist [uid]: il JPEG in base64 (piano 2.7: viaggia a parte, come nella copia). */
@Serializable
internal data class ImmagineInViaggio(val uid: String, val jpeg: String)

/**
 * Un blocco di novità (piano 3.6), tipo [MessaggioAllineamento.BLOCCO]: i segni con numero oltre la richiesta, in
 * ordine, poi, finiti i segni, gli ascolti nuovi; con i brani, gli album e le immagini che servono a scriverli.
 *
 * - [segniFino] e [ascoltiFino]: il punto di arrivo di chi lo riceve dopo averlo applicato. Finiti i segni ([altriSegni]
 *   falso) [segniFino] è il contatore di chi manda, così chi riceve non chiede più quello che non c'è;
 * - [altriSegni] e [altriAscolti]: ce ne sono ancora. Solo il blocco con tutti e due falsi chiude il flusso: chi riceve
 *   applica i segni solo dopo averlo avuto (fine esplicita: un collegamento caduto a metà non vale "tutto ricevuto");
 * - [ora]: l'ora di chi manda, per il controllo degli orologi;
 * - [primo]: il primo blocco di un flusso mandato dal PC (chi riceve dimentica quelli di un flusso caduto);
 * - [ricevutoFino], [ascoltiRicevutiFino], [freno]: solo nelle risposte del telefono, fin dove il telefono ha già
 *   ricevuto dal PC e se aspetta una risposta al freno (allora il PC non gli manda niente);
 * - [restano]: le novità di chi manda dal punto della richiesta, questo blocco compreso (Z8: "Allineo… 1.200 di
 *   3.400"); null da chi non lo conosce, e allora l'avanzamento non si mostra.
 */
@Serializable
internal data class BloccoAllineamento(
    val ora: Long,
    val segni: List<SegnoInViaggio> = emptyList(),
    val segniFino: Long,
    val altriSegni: Boolean = false,
    val ascolti: List<AscoltoInViaggio> = emptyList(),
    val ascoltiFino: Long,
    val altriAscolti: Boolean = false,
    val brani: List<BranoEntita> = emptyList(),
    val album: List<AlbumEntita> = emptyList(),
    val immagini: List<ImmagineInViaggio> = emptyList(),
    val primo: Boolean = false,
    val ricevutoFino: Long? = null,
    val ascoltiRicevutiFino: Long? = null,
    val freno: Boolean = false,
    val restano: Int? = null,
) {
    val ultimo: Boolean get() = !altriSegni && !altriAscolti
}

/** La risposta all'ultimo blocco: [esito] una delle costanti di [Esito]. */
@Serializable
internal data class Esito(val esito: String) {
    companion object {
        const val OK = "ok"
        const val FRENO = "freno"
        const val OROLOGI = "orologi"
    }
}

/** Il valore di un segno come testo, nello stesso formato delle righe di `allinea_righe` (null resta null). */
internal fun testoDelValore(valore: Valore?): String? = when (valore) {
    null -> null
    is Valore.Testo -> valore.testo
    is Valore.Playlist -> DatiPlaylist.da(valore).comeTesto()
    is Valore.Ordine -> testoOrdine(valore.brani)
}

internal fun Segno.inViaggio() = SegnoInViaggio(tipo.codice, chiave, versione.ora, versione.dispositivo, cancellato, testoDelValore(valore))

/**
 * Il segno arrivato, letto come una riga di `allinea_righe` (una sola traduzione, [comeSegno]); null se il tipo è di
 * una versione più nuova. Un valore che non si legge è un messaggio che non è di Brotify.
 */
internal fun SegnoInViaggio.comeSegno(): Segno? = try {
    RigaAllineamento(tipo, chiave, ora, dispositivo, cancellato, 0, valore).comeSegno()
} catch (e: IllegalArgumentException) {
    throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
}

internal fun <T> MessaggioAllineamento.leggi(serializzatore: KSerializer<T>): T = try {
    jsonAllineamento.decodeFromJsonElement(serializzatore, dati)
} catch (e: SerializationException) {
    throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
} catch (e: IllegalArgumentException) {
    throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e)
}

internal fun <T> messaggio(tipo: String, serializzatore: KSerializer<T>, valore: T): MessaggioAllineamento =
    MessaggioAllineamento(tipo, jsonAllineamento.encodeToJsonElement(serializzatore, valore))

internal fun bloccoComeMessaggio(blocco: BloccoAllineamento): MessaggioAllineamento =
    messaggio(MessaggioAllineamento.BLOCCO, BloccoAllineamento.serializer(), blocco)

/** Un JSON vuoto per i messaggi che non portano dati. */
internal val VUOTO: JsonElement = kotlinx.serialization.json.JsonObject(emptyMap())
