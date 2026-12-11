package it.fonoteca.pc.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Il volume dell'app sul PC (il telefono usa quello del sistema): da 0 a 100 %, col cursore della barra del lettore e
 * con la rotella del mouse a passi del 5 %. [applica] lo porta al Motore, [salva] nelle impostazioni del PC. Si usa
 * dal thread dell'interfaccia.
 */
@Stable
class VolumePc(iniziale: Int, private val applica: (Int) -> Unit = {}, private val salva: (Int) -> Unit = {}) {
    var percento by mutableIntStateOf(iniziale.coerceIn(0, 100))
        private set

    init { applica(percento) }

    fun imposta(valore: Int) {
        val v = valore.coerceIn(0, 100)
        if (v == percento) return
        percento = v
        applica(v)
        salva(v)
    }

    /** Il volume di prima del muto, per tornarci; all'avvio quello salvato (50 % se era muto). */
    private var primaDelMuto = if (percento > 0) percento else RIPRESA_DAL_MUTO

    /** Il clic sull'icona del volume (11/12): muto, e di nuovo il volume di prima. */
    fun cambiaMuto() {
        if (percento > 0) {
            primaDelMuto = percento
            imposta(0)
        } else imposta(primaDelMuto.takeIf { it > 0 } ?: RIPRESA_DAL_MUTO)
    }

    /** Uno scatto della rotella in su: al multiplo di 5 dopo (47 → 50, 50 → 55). */
    fun alza() = imposta(passoSu(percento))

    /** Uno scatto della rotella in giù: al multiplo di 5 prima (47 → 45, 50 → 45). */
    fun abbassa() = imposta(passoGiu(percento))

    companion object {
        const val PASSO = 5
        const val RIPRESA_DAL_MUTO = 50
        fun passoSu(p: Int): Int = (p / PASSO + 1) * PASSO
        fun passoGiu(p: Int): Int = ((p + PASSO - 1) / PASSO - 1) * PASSO
    }
}

/** Il volume dell'app per la barra del lettore; null senza suono (le foto e le prove che non lo usano). */
val LocalVolumePc = staticCompositionLocalOf<VolumePc?> { null }
