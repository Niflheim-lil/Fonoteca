package it.fonoteca.allineamento

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import it.fonoteca.Registro
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/**
 * Wi-Fi o hotspot: le reti dove il PC può trovare il telefono. Il Wi-Fi si segue con un richiamo di ConnectivityManager
 * (permesso ACCESS_NETWORK_STATE, che l'app ha già), anche senza internet; l'hotspot non ha un avviso per le app, quindi
 * si guarda se un'interfaccia del Wi-Fi ha un indirizzo della rete locale ([AccensioneAllineamento.interfacciaLocale]).
 * [alCambio] arriva da un thread di sistema quando un Wi-Fi compare o si perde.
 */
internal class ReteTelefono(context: Context, private val alCambio: () -> Unit) : AutoCloseable {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wifi: MutableSet<Network> = ConcurrentHashMap.newKeySet()
    private val richiamo = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            wifi += network
            alCambio()
        }

        override fun onLost(network: Network) {
            wifi -= network
            alCambio()
        }
    }

    init {
        val richiesta = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm?.registerNetworkCallback(richiesta, richiamo) }
            .onFailure { Registro.w(ETICHETTA_TELEFONO, "Wi-Fi non osservabile (${it::class.simpleName})") }
    }

    /** Il telefono è su un Wi-Fi o ha l'hotspot acceso. */
    fun presente(): Boolean = wifi.isNotEmpty() || hotspotAcceso()

    private fun hotspotAcceso(): Boolean = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { i ->
            AccensioneAllineamento.interfacciaLocale(i.name) && i.isUp &&
                i.inetAddresses.toList().any { it is Inet4Address && it.isSiteLocalAddress }
        }
    } catch (_: Exception) {
        false
    }

    /** L'IPv4 locale da mostrare in "Abbina un PC" ([AccensioneAllineamento.indirizzoDaMostrare]), null se non c'è. */
    fun indirizzoLocale(): String? = try {
        AccensioneAllineamento.indirizzoDaMostrare(
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp }
                .map { i -> i.name to i.inetAddresses.toList().filterIsInstance<Inet4Address>().map { it.address } },
        )
    } catch (_: Exception) {
        null
    }

    override fun close() {
        runCatching { cm?.unregisterNetworkCallback(richiamo) }
        wifi.clear()
    }
}

/**
 * La pubblicazione `_brotify._tcp` con NsdManager (solo INTERNET, prova Z0d). Nel TXT: `id` (il codice del telefono,
 * mai il nome) e `v` (la versione del protocollo); durante l'abbinamento anche `abbina=1` e il modello. Ogni
 * pubblicazione ha il suo ascoltatore (NsdManager non ne accetta uno già usato). Se l'app muore, la toglie il sistema.
 */
internal class PubblicazioneNsd(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private var ascoltatore: NsdManager.RegistrationListener? = null

    fun pubblica(porta: Int, id: String, abbina: Boolean, modello: String) {
        togli()
        val info = NsdServiceInfo().apply {
            serviceName = "Brotify"
            serviceType = TIPO
            port = porta
            setAttribute("id", id)
            setAttribute("v", ProtocolloAllineamento.VERSIONE.toString())
            if (abbina) {
                setAttribute("abbina", "1")
                setAttribute("modello", modello)
            }
        }
        val a = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Registro.i(ETICHETTA_TELEFONO, "pubblicato sulla porta $porta")
            override fun onRegistrationFailed(info: NsdServiceInfo, errore: Int) = Registro.w(ETICHETTA_TELEFONO, "pubblicazione non riuscita ($errore)")
            override fun onServiceUnregistered(info: NsdServiceInfo) = Registro.d(ETICHETTA_TELEFONO, "pubblicazione tolta")
            override fun onUnregistrationFailed(info: NsdServiceInfo, errore: Int) = Registro.w(ETICHETTA_TELEFONO, "pubblicazione non tolta ($errore)")
        }
        ascoltatore = a
        runCatching { nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, a) }
            .onFailure { Registro.w(ETICHETTA_TELEFONO, "pubblicazione non riuscita (${it::class.simpleName})") }
    }

    fun togli() {
        val a = ascoltatore ?: return
        ascoltatore = null
        runCatching { nsd?.unregisterService(a) }
    }

    private companion object {
        const val TIPO = "_brotify._tcp"
    }
}
