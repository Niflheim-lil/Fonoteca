package it.fonoteca.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Gli avvisi brevi ("Aggiunto in coda"): sul telefono un Toast breve con il contesto dell'Activity. Si chiama solo dal
 * thread principale (clic e coroutine di rememberCoroutineScope), come i Toast di prima.
 */
fun interface Avvisatore {
    fun avvisa(testo: String)
}

/** Lo fornisce la radice dell'interfaccia, creato una volta sola: se manca ci si ferma subito invece di tacere. */
val LocalAvvisi = staticCompositionLocalOf<Avvisatore> { error("LocalAvvisi non fornito") }
