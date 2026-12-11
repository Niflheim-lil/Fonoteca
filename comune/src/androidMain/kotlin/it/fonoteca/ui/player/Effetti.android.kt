package it.fonoteca.ui.player

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.platform.LocalContext
import it.fonoteca.ui.tema.IdTema

// Le classi di Android 12 e 13 (RenderEffect, RuntimeShader) compaiono solo qui, dietro @RequiresApi e il controllo
// della versione: il codice comune gira anche sui telefoni con Android 8-11, dove quelle classi non esistono.

internal actual val sfocaturaDisponibile: Boolean get() = Build.VERSION.SDK_INT >= 31

internal actual val shaderDisponibili: Boolean get() = Build.VERSION.SDK_INT >= 33

internal actual fun creaShaderTema(id: IdTema): ShaderTema? =
    if (Build.VERSION.SDK_INT >= 33) when (id) {
        IdTema.SEGNALE -> ShaderAndroid(DISTURBO)
        IdTema.FREQUENZA -> ShaderAndroid(ONDA)
        IdTema.CROMO, IdTema.AURORA -> null
    } else null

internal actual fun effettoContenuto(id: IdTema, p: Float, shader: ShaderTema?, w: Float, h: Float): androidx.compose.ui.graphics.RenderEffect? =
    if (Build.VERSION.SDK_INT >= 31) effettoAndroid(id, p, shader) else null

/**
 * Lo shader AGSL di un tema, tenuto per il codice comune: la classe si crea solo da Android 13. Il RuntimeShader nasce
 * qui dentro dal testo dello shader, così nessuna firma che R8 può incorporare nel player nomina la classe nuova.
 */
@RequiresApi(33)
private class ShaderAndroid(sorgente: String) : ShaderTema {
    val shader = RuntimeShader(sorgente)
}

@RequiresApi(31)
private fun effettoAndroid(id: IdTema, p: Float, shader: ShaderTema?): androidx.compose.ui.graphics.RenderEffect? {
    val forza = 1f - p
    return when (id) {
        IdTema.CROMO -> null
        // Aurora: la copertina esce da una nebbia leggera mentre il velo passa (più corta di quella di Frequenza).
        IdTema.AURORA -> {
            val raggio = 14f * forza * forza
            if (raggio > 0.5f) RenderEffect.createBlurEffect(raggio, raggio, Shader.TileMode.CLAMP).asComposeRenderEffect() else null
        }
        IdTema.SEGNALE -> if (Build.VERSION.SDK_INT >= 33 && shader is ShaderAndroid) Shaders.disturbo(shader.shader, forza, (p * 14).toInt().toFloat()) else null
        IdTema.FREQUENZA -> {
            val raggio = 26f * forza * forza
            val sfocatura = if (raggio > 0.5f) RenderEffect.createBlurEffect(raggio, raggio, Shader.TileMode.CLAMP) else null
            val onda = if (Build.VERSION.SDK_INT >= 33 && shader is ShaderAndroid) Shaders.ondaNativa(shader.shader, forza, p * 6f) else null
            when {
                sfocatura != null && onda != null -> RenderEffect.createChainEffect(sfocatura, onda)
                else -> sfocatura ?: onda
            }?.asComposeRenderEffect()
        }
    }
}

/** Shader AGSL (Android 13 e successivi). */
@RequiresApi(33)
private object Shaders {
    fun disturbo(s: RuntimeShader, forza: Float, seme: Float): androidx.compose.ui.graphics.RenderEffect {
        s.setFloatUniform("forza", forza); s.setFloatUniform("seme", seme)
        return RenderEffect.createRuntimeShaderEffect(s, "contenuto").asComposeRenderEffect()
    }

    fun ondaNativa(s: RuntimeShader, forza: Float, tempo: Float): RenderEffect {
        s.setFloatUniform("forza", forza); s.setFloatUniform("tempo", tempo)
        return RenderEffect.createRuntimeShaderEffect(s, "contenuto")
    }
}

// ---------------------------------------------------------------- Inclinazione (Cromo)

/** Inclinazione del telefono da -1 a 1 sui due assi, addolcita; il sensore resta acceso solo mentre il player è aperto. */
@Composable
internal actual fun rememberInclinazione(): State<Offset> {
    val ctx = LocalContext.current
    val stato = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val sensore = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val ascolto = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val x = (-e.values[0] / 9.81f).coerceIn(-1f, 1f)
                // Telefono tenuto in mano (circa 45 gradi): quella è la posizione "dritta".
                val y = ((e.values[1] / 9.81f) - 0.7f).coerceIn(-1f, 1f)
                val v = stato.value
                stato.value = Offset(v.x + (x - v.x) * 0.12f, v.y + (y - v.y) * 0.12f)
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (sensore != null) sm.registerListener(ascolto, sensore, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm?.unregisterListener(ascolto) }
    }
    return stato
}
