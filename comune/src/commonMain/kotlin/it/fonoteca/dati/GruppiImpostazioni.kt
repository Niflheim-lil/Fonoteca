package it.fonoteca.dati

import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.tema.ImpostazioniAspetto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * I gruppi di impostazioni che si allineano fra telefono e PC (piano della fase 5, parte 1), come testo per
 * `allinea_impostazioni`: Aspetto intero (modo, tema fisso, temi in rotazione, tipo di rotazione, tema per fascia, Riduci
 * animazioni), dell'audio solo volume uniforme, compressione e dissolvenza (l'equalizzatore e la precarica restano del
 * dispositivo), il modo della radio. Il testo è sempre lo stesso per gli stessi valori (insiemi e mappe in ordine), così
 * due dispositivi uguali hanno la stessa impronta. I nomi dei campi viaggiano fra le versioni: si aggiungono, non si cambiano.
 */
internal object GruppiImpostazioni {
    const val ASPETTO = "aspetto"
    const val AUDIO = "audio"
    const val RADIO = "radio"

    @Serializable
    data class Aspetto(
        val modo: String,
        val temaFisso: String,
        val inRotazione: List<String>,
        val tipo: String,
        val perFascia: Map<String, String>,
        val riduciAnimazioni: Boolean,
    )

    @Serializable
    data class Audio(val volumeUniforme: Boolean, val compressione: Boolean, val dissolvenzaSecondi: Int)

    @Serializable
    data class Radio(val modo: String)

    /** Le versioni dopo possono aggiungere campi: chi non li conosce li ignora. */
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun aspetto(imp: ImpostazioniAspetto): String = json.encodeToString(Aspetto.serializer(), Aspetto(
        modo = imp.modo.name,
        temaFisso = imp.temaFisso.name,
        inRotazione = imp.inRotazione.map { it.name }.sorted(),
        tipo = imp.tipo.name,
        perFascia = imp.perFascia.entries.associate { (f, t) -> f.name to t.name }.toSortedMap(),
        riduciAnimazioni = imp.riduciAnimazioni,
    ))

    fun audio(a: ImpostazioniAudio): String =
        json.encodeToString(Audio.serializer(), Audio(a.volumeUniforme, a.compressione, a.dissolvenzaSecondi))

    fun radio(m: ModoRadio): String = json.encodeToString(Radio.serializer(), Radio(m.name))
}
