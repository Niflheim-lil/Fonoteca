package it.fonoteca.ui.tema

import java.time.LocalDateTime
import kotlin.random.Random

enum class ModoAspetto { FISSO, ROTAZIONE }

enum class TipoRotazione(val nome: String, val spiegazione: String) {
    GIORNALIERA("Ogni giorno", "Un tema al giorno, a mezzanotte cambia"),
    APERTURA("A ogni apertura", "Il tema cambia ogni volta che apri l'app"),
    ORARIA("Secondo l'ora", "Un tema per mattina, pomeriggio, sera e notte"),
    BRANO("A ogni brano", "Il tema cambia insieme alla canzone"),
    CASUALE("Casuale", "A ogni apertura, senza ordine e senza ripetere il tema appena usato"),
}

enum class Fascia(val nome: String, val daOra: Int) {
    MATTINA("Mattina", 6), POMERIGGIO("Pomeriggio", 12), SERA("Sera", 18), NOTTE("Notte", 22);

    companion object {
        fun di(ora: Int): Fascia = when (ora) {
            in 6..11 -> MATTINA
            in 12..17 -> POMERIGGIO
            in 18..21 -> SERA
            else -> NOTTE
        }
    }
}

data class ImpostazioniAspetto(
    val modo: ModoAspetto = ModoAspetto.FISSO,
    val temaFisso: IdTema = IdTema.FREQUENZA,
    val inRotazione: Set<IdTema> = IdTema.entries.toSet(),
    val tipo: TipoRotazione = TipoRotazione.GIORNALIERA,
    val perFascia: Map<Fascia, IdTema> = mapOf(
        Fascia.MATTINA to IdTema.FREQUENZA, Fascia.POMERIGGIO to IdTema.FREQUENZA,
        Fascia.SERA to IdTema.CROMO, Fascia.NOTTE to IdTema.SEGNALE,
    ),
    val riduciAnimazioni: Boolean = false,
) {
    /** Temi attivi nella rotazione, nell'ordine fisso dell'enum. */
    val attivi: List<IdTema> get() = IdTema.entries.filter { it in inRotazione }

    /** Con meno di due temi attivi la rotazione equivale a un tema fisso: l'app lo dice. */
    val rotazioneEffettiva: Boolean get() = modo == ModoAspetto.ROTAZIONE && attivi.size >= 2
}

/**
 * Sceglie il tema da mostrare. Funzioni pure: tutto ciò che cambia (ora, contatori, ultimo tema, casualità)
 * entra come parametro, così la logica si prova con i test.
 */
object Rotazione {

    /** Tema all'apertura dell'app. [aperture] è il numero di aperture già fatte, prima di questa. */
    fun allApertura(imp: ImpostazioniAspetto, adesso: LocalDateTime, aperture: Long, ultimo: IdTema?, caso: Random): IdTema {
        if (imp.modo == ModoAspetto.FISSO) return imp.temaFisso
        val attivi = imp.attivi
        if (attivi.isEmpty()) return imp.temaFisso
        if (attivi.size == 1) return attivi.first()
        return when (imp.tipo) {
            TipoRotazione.GIORNALIERA -> giornaliero(attivi, adesso)
            TipoRotazione.APERTURA -> attivi[(aperture % attivi.size).toInt()]
            TipoRotazione.ORARIA -> orario(imp, adesso)
            TipoRotazione.CASUALE -> casuale(attivi, ultimo, caso)
            // A ogni brano: all'apertura si riprende l'ultimo tema usato, se è ancora in rotazione.
            TipoRotazione.BRANO -> ultimo?.takeIf { it in attivi } ?: attivi.first()
        }
    }

    /** Tema da mostrare mentre l'app è aperta (controllato ogni minuto): cambia solo per le rotazioni a tempo. */
    fun nelTempo(imp: ImpostazioniAspetto, adesso: LocalDateTime, attuale: IdTema): IdTema {
        if (!imp.rotazioneEffettiva) return if (imp.modo == ModoAspetto.FISSO) imp.temaFisso else imp.attivi.firstOrNull() ?: imp.temaFisso
        return when (imp.tipo) {
            TipoRotazione.GIORNALIERA -> giornaliero(imp.attivi, adesso)
            TipoRotazione.ORARIA -> orario(imp, adesso)
            else -> attuale.takeIf { it in imp.attivi } ?: imp.attivi.first()
        }
    }

    /** Tema dopo un cambio di brano: cambia solo con la rotazione "a ogni brano". */
    fun alCambioBrano(imp: ImpostazioniAspetto, attuale: IdTema): IdTema {
        if (!imp.rotazioneEffettiva || imp.tipo != TipoRotazione.BRANO) return attuale
        val attivi = imp.attivi
        val i = attivi.indexOf(attuale)
        return attivi[(i + 1).mod(attivi.size)]
    }

    internal fun giornaliero(attivi: List<IdTema>, adesso: LocalDateTime): IdTema =
        attivi[(adesso.toLocalDate().toEpochDay().mod(attivi.size.toLong())).toInt()]

    /** Secondo l'ora: se il tema scelto per la fascia è stato tolto dalla rotazione, si usa il primo attivo. */
    internal fun orario(imp: ImpostazioniAspetto, adesso: LocalDateTime): IdTema {
        val scelto = imp.perFascia[Fascia.di(adesso.hour)]
        return scelto?.takeIf { it in imp.inRotazione } ?: imp.attivi.first()
    }

    internal fun casuale(attivi: List<IdTema>, ultimo: IdTema?, caso: Random): IdTema {
        val possibili = attivi.filter { it != ultimo }.ifEmpty { attivi }
        return possibili[caso.nextInt(possibili.size)]
    }
}
