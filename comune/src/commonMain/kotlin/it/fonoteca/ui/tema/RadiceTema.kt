package it.fonoteca.ui.tema

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException

/** Durata della dissolvenza fra un tema e l'altro (P5a): abbastanza per vederla, non tanto da rallentare. */
private const val DISSOLVENZA_MS = 500

/**
 * La radice dei temi, la stessa per telefono e PC. Finché il motore non ha letto le impostazioni salvate mostra solo
 * il fondo scuro: così all'avvio non si vede per un attimo il tema sbagliato. Poi fornisce il tema scelto, le
 * animazioni ridotte (dalla scelta dell'utente o dal sistema) e il livello della musica che muove gli sfondi.
 *
 * Cambio di tema (patch 0.9, P5a, compito 61: "sembra tutto così meccanico e sporco"): prima si passava di colpo.
 * Ora si fotografa la schermata nel tema vecchio, sotto la foto si passa al nuovo e la foto sfuma in mezzo secondo:
 * colori, sfondi, caratteri e decorazioni cambiano insieme, senza scatti, e l'interfaccia resta viva e toccabile.
 * Con animazioni ridotte (dell'app o di sistema), o se la foto non riesce, il cambio resta istantaneo.
 */
@Composable
fun RadiceTema(temi: MotoreTemi, animazioniDiSistemaSpente: Boolean, livello: () -> Float, contenuto: @Composable () -> Unit) {
    val pronto by temi.pronto.collectAsStateWithLifecycle()
    val idTema by temi.tema.collectAsStateWithLifecycle()
    val impostazioni by temi.impostazioni.collectAsStateWithLifecycle()

    if (!pronto) {
        Box(Modifier.fillMaxSize().background(Color(0xFF08071A)))
        return
    }
    val ridotte = impostazioni.riduciAnimazioni || animazioniDiSistemaSpente
    val ridotteOra by rememberUpdatedState(ridotte)
    // L'ultima schermata disegnata, registrata a ogni fotogramma (costa quanto disegnarla): la foto si prende da qui.
    val strato = rememberGraphicsLayer()
    var mostrato by remember { mutableStateOf(idTema) }
    var foto by remember { mutableStateOf<ImageBitmap?>(null) }
    val opacita = remember { Animatable(0f) }
    LaunchedEffect(idTema) {
        if (idTema == mostrato) return@LaunchedEffect
        foto = if (ridotteOra) null
            else try { strato.toImageBitmap() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        opacita.snapTo(1f)
        mostrato = idTema
        if (foto != null) {
            try { opacita.animateTo(0f, tween(DISSOLVENZA_MS, easing = FastOutSlowInEasing)) } finally { foto = null }
        }
    }
    CompositionLocalProvider(
        LocalTema provides Temi.di(mostrato),
        LocalAnimazioniRidotte provides ridotte,
        LocalLivelloAudio provides livello,
    ) {
        Box(Modifier.fillMaxSize().drawWithContent {
            strato.record { this@drawWithContent.drawContent() }
            drawLayer(strato)
            foto?.let { drawImage(it, alpha = opacita.value) }
        }) { contenuto() }
    }
}
