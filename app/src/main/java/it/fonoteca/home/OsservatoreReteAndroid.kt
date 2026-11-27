package it.fonoteca.home

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network

/**
 * Il ritorno della rete sul telefono, con il richiamo della rete predefinita che la Home usava già: se la rete c'è,
 * onAvailable arriva subito. Registrazione e cancellazione dentro runCatching, come prima.
 */
class OsservatoreReteAndroid(private val ctx: Context) : OsservatoreRete {
    override fun allaRiconnessione(azione: () -> Unit): AutoCloseable {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val richiamo = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = azione()
        }
        runCatching { cm?.registerDefaultNetworkCallback(richiamo) }
        return AutoCloseable { runCatching { cm?.unregisterNetworkCallback(richiamo) } }
    }
}
