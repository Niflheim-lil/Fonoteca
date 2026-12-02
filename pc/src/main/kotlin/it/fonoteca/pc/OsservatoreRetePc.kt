package it.fonoteca.pc

import it.fonoteca.home.OsservatoreRete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.NetworkInterface

/**
 * Il ritorno della rete sul PC. Java non avvisa quando la rete cambia: ogni [intervalloMs] si guardano le interfacce
 * di rete del sistema e, al passaggio da "nessuna attiva" ad "almeno una attiva", si chiama l'azione. Mai una
 * richiesta a YouTube per provare la rete: passerebbe dal Vigile e consumerebbe il ritmo comune della casa.
 */
class OsservatoreRetePc(
    private val ambito: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val intervalloMs: Long = 20_000,
    private val reteAttiva: () -> Boolean = ::interfacceAttive,
) : OsservatoreRete, AutoCloseable {

    override fun allaRiconnessione(azione: () -> Unit): AutoCloseable {
        val lavoro = ambito.launch {
            var cera = reteAttiva()
            while (isActive) {
                delay(intervalloMs)
                val ora = reteAttiva()
                if (ora && !cera) azione()
                cera = ora
            }
        }
        return AutoCloseable { lavoro.cancel() }
    }

    override fun close() = ambito.cancel()
}

/** Almeno un'interfaccia accesa, non di loopback, con un indirizzo: la rete c'è (o almeno il cavo o il Wi-Fi). */
fun interfacceAttive(): Boolean = runCatching {
    NetworkInterface.getNetworkInterfaces()?.asSequence().orEmpty()
        .any { it.isUp && !it.isLoopback && it.inetAddresses.hasMoreElements() }
}.getOrDefault(false)
