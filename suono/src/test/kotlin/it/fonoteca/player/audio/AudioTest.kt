package it.fonoteca.player.audio

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.log10

class AudioTest {
    private fun db(x: Double) = 20 * log10(x)

    @Test fun campanaAlzaSoloLaSuaBanda() {
        val c = Campana(48000f, 1000f, 12f)
        assertEquals(12.0, db(c.guadagnoA(1000f, 48000f)), 0.1)
        assertEquals(0.0, db(c.guadagnoA(31f, 48000f)), 0.5)
        assertEquals(0.0, db(c.guadagnoA(16000f, 48000f)), 0.5)
    }

    @Test fun campanaAZeroNonCambiaNulla() {
        val c = Campana(44100f, 250f, 0f)
        listOf(31f, 250f, 4000f).forEach { assertEquals(1.0, c.guadagnoA(it, 44100f), 1e-6) }
    }

    @Test fun abbassaDiSeiDecibel() = assertEquals(-6.0, db(Campana(48000f, 62f, -6f).guadagnoA(62f, 48000f)), 0.1)

    @Test fun presetCompleti() = Preset.entries.forEach { p ->
        assertEquals(p.nome, 10, p.guadagni.size)
        assertTrue(p.guadagni.all { it in -12f..12f })
    }

    @Test fun volumeUniforme() {
        assertEquals(4.24f, guadagnoUniforme(-18.24), 0.01f)     // brano basso: si alza
        assertEquals(-6f, guadagnoUniforme(-8.0), 0.01f)          // brano forte: si abbassa
        assertEquals(6f, guadagnoUniforme(-40.0), 0.01f)          // mai più di +6 dB
        assertEquals(0f, guadagnoUniforme(null), 0.0f)            // sconosciuto: invariato
    }
}
