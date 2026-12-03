package it.fonoteca.pc.scatti

import it.fonoteca.pc.lettore.LettorePc
import it.fonoteca.pc.suono.AscoltatoreMotore
import it.fonoteca.pc.suono.MotivoCambio
import it.fonoteca.pc.suono.MotoreAudio
import it.fonoteca.pc.ui.SuonoFinestra
import it.fonoteca.pc.ui.VolumePc
import it.fonoteca.sorgenti.Brano
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Il Motore delle foto e delle prove della finestra: non suona e non chiede niente alla rete. Un'apertura risponde
 * subito come il Motore vero quando il brano è pronto (cambio, fine del caricamento, posizione); gli altri comandi si
 * annotano soltanto, così le prove vedono che senza play non arriva niente.
 */
class MotoreDiScena : MotoreAudio {
    override var ascoltatore: AscoltatoreMotore? = null
    val comandi = mutableListOf<String>()

    override fun apri(brano: Brano, daMs: Long, suona: Boolean, entrataLunga: Boolean) {
        comandi += "apri ${brano.id}"
        ascoltatore?.run {
            alCambio(brano, MotivoCambio.COMANDO)
            alCaricamento(false)
            allaPosizione(daMs, brano.durataSecondi?.let { it * 1000L })
        }
    }
    override fun impostaSuccessivo(brano: Brano?) { comandi += "successivo ${brano?.id}" }
    override fun pausa() { comandi += "pausa" }
    override fun riprendi() { comandi += "riprendi" }
    override fun salta(ms: Long) { comandi += "salta $ms" }
    override fun prossimo() { comandi += "prossimo" }
    override fun ferma() { comandi += "ferma" }
}

/**
 * Il suono della finestra per le foto e le prove: un LettorePc sul thread di Swing sopra il [MotoreDiScena], volume al
 * 70 %. Con [conBrano] la coda è l'album finto, in ascolto il terzo brano a 1:02, e il suo testo sincronizzato sta già
 * nella cache dei testi di [cartellaDati]: barra, striscia e Testo lo mostrano senza lrclib.
 */
class SuonoDiScena(cartellaDati: File, conBrano: Boolean) : AutoCloseable {
    val motore = MotoreDiScena()
    val lettore = suSwing { LettorePc(motore, Dispatchers.Main) }
    val finestra = SuonoFinestra(lettore, VolumePc(70)) { 0f }

    init {
        if (conBrano) {
            scriviTestoFinto(cartellaDati)
            suSwing { lettore.ripristina(BRANI_ALBUM, INDICE_IN_ASCOLTO, POSIZIONE_MS); lettore.playPausa() }
        }
    }

    override fun close() = suSwing { lettore.close() }

    companion object {
        const val INDICE_IN_ASCOLTO = 2
        const val POSIZIONE_MS = 62_000L
        val IN_ASCOLTO: Brano get() = BRANI_ALBUM[INDICE_IN_ASCOLTO]
        /** La riga che si canta a [POSIZIONE_MS]. */
        const val RIGA_CANTATA = "e la radio accesa parla piano"

        /** Il testo sincronizzato del brano in ascolto, nel file che la cache dei testi del comune legge per primo. */
        fun scriviTestoFinto(cartellaDati: File) {
            val b = IN_ASCOLTO
            val righe = listOf(
                48_000 to "Fuori la città si spegne a poco a poco",
                55_000 to "resta solo il fruscio fra una stazione e l'altra",
                60_000 to RIGA_CANTATA,
                67_000 to "di posti dove non siamo mai stati",
                74_000 to "",
                80_000 to "Frequenza notturna, portami lontano",
            )
            File(cartellaDati, "testi").apply { mkdirs() }.resolve("${b.fonte.name}_${b.id.hashCode()}.lrc")
                .writeText(righe.joinToString("\n") { (ms, t) -> "[%02d:%02d.00] %s".format(ms / 60_000, ms / 1000 % 60, t) })
        }
    }
}
