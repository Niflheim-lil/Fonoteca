package it.fonoteca

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.fonoteca.ui.Guscio
import it.fonoteca.ui.schermate.SchermataAspetto
import it.fonoteca.ui.tema.LocalAnimazioniRidotte
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.Temi

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Tutti e tre i temi sono scuri: icone di sistema (ora, batteria) sempre chiare.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val app = application as FonotecaApp
        // Se in Android le animazioni sono spente (accessibilità), anche Fonoteca le riduce.
        val sistemaSenzaAnimazioni = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        app.riproduzione.collega()
        // Android 13+: permesso per la notifica di riproduzione (comandi a schermo spento). Chiesto una volta.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
                .launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val pronto by app.temi.pronto.collectAsStateWithLifecycle()
            val idTema by app.temi.tema.collectAsStateWithLifecycle()
            val impostazioni by app.temi.impostazioni.collectAsStateWithLifecycle()
            var aspettoAperto by rememberSaveable { mutableStateOf(false) }

            if (!pronto) {
                Box(Modifier.fillMaxSize().background(Color(0xFF08071A)))
                return@setContent
            }
            CompositionLocalProvider(
                LocalTema provides Temi.di(idTema),
                LocalAnimazioniRidotte provides (impostazioni.riduciAnimazioni || sistemaSenzaAnimazioni),
                it.fonoteca.player.LocalRiproduzione provides app.riproduzione,
                // Livello vero della musica, dal processore audio del player (niente microfono): muove gli sfondi.
                it.fonoteca.ui.tema.LocalLivelloAudio provides { it.fonoteca.player.audio.LivelloAudio.valore },
            ) {
                AnimatedContent(aspettoAperto, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) }, label = "pagina") { aperto ->
                    if (aperto) SchermataAspetto(impostazioni, idTema, app.temi::aggiorna) { aspettoAperto = false }
                    else Guscio(apriAspetto = { aspettoAperto = true })
                }
                // Avvisi all'apertura: aggiornamento disponibile, guida per i telefoni che fermano la musica.
                it.fonoteca.ui.AvvisoAggiornamento()
                it.fonoteca.ui.GuidaBatteria()
            }
        }
    }
}
