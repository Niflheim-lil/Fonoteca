package it.fonoteca.allineamento

import java.security.SecureRandom

/** Chi è questo dispositivo: un codice a caso (mai il nome) e il nome che si può cambiare ("PC di casa", "Redmi 12"). */
class IdentitaDispositivo(val id: String, val nome: String) {
    companion object {
        /** Un codice nuovo di 16 byte a caso in esadecimale, una volta per installazione. */
        fun nuovoId(random: SecureRandom = SecureRandom()): String =
            ByteArray(16).also { random.nextBytes(it) }.toHexString()
    }
}

/**
 * Un dispositivo abbinato con la sua chiave di 32 byte. Il testo dell'oggetto non mostra mai la chiave, perché un
 * abbinamento può finire nel registro.
 */
class Abbinamento(val idAltro: String, val nomeAltro: String, chiave: ByteArray) {
    private val chiave = chiave.copyOf()

    fun chiave(): ByteArray = chiave.copyOf()

    override fun toString() = "Abbinamento(idAltro=$idAltro, nomeAltro=$nomeAltro)"
}

/**
 * Dove stanno le chiavi degli abbinamenti: sul telefono un file cifrato con il Keystore (Z7), sul PC un file cifrato
 * con DPAPI (Z6). Il protocollo legge e salva solo da qui.
 */
interface ArchivioAbbinamenti {
    fun trova(idAltro: String): Abbinamento?
    fun salva(abbinamento: Abbinamento)
}

/**
 * Il codice di 6 cifre che il PC mostra. Vale [ProtocolloAllineamento.DURATA_CODICE_MS] e un solo tentativo: dopo
 * un errore il PC ne fa uno nuovo, così chi tira a indovinare ha una possibilità su un milione per codice.
 */
class CodiceAbbinamento private constructor(val cifre: String, val scadenza: Long) {
    fun valido(adesso: Long) = adesso < scadenza

    override fun toString() = "CodiceAbbinamento(scadenza=$scadenza)"

    companion object {
        fun nuovo(adesso: Long, random: SecureRandom = SecureRandom()) =
            CodiceAbbinamento(random.nextInt(1_000_000).toString().padStart(6, '0'), adesso + ProtocolloAllineamento.DURATA_CODICE_MS)

        /** Il codice scritto a mano sul telefono: esattamente 6 cifre. */
        fun benFormato(cifre: String) = cifre.length == 6 && cifre.all { it in '0'..'9' }
    }
}

/**
 * Il telefono che aspetta un abbinamento (Abbina un PC). Un tentativo alla volta; dopo
 * [ProtocolloAllineamento.ERRORI_MASSIMI] codici sbagliati si chiude, e si chiude anche dopo un abbinamento riuscito.
 */
class SportelloAbbinamento {
    private var aperto = true
    private var occupato = false
    private var errori = 0

    @Synchronized
    fun aperto() = aperto

    @Synchronized
    fun chiudi() {
        aperto = false
    }

    /** Prende lo sportello per un tentativo, o dice perché non si può. */
    @Synchronized
    internal fun occupa(): MotivoAllineamento? = when {
        !aperto -> MotivoAllineamento.ABBINAMENTO_CHIUSO
        occupato -> MotivoAllineamento.OCCUPATO
        else -> {
            occupato = true
            null
        }
    }

    @Synchronized
    internal fun libera() {
        occupato = false
    }

    /** Un codice sbagliato: torna [MotivoAllineamento.TROPPI_TENTATIVI] se era l'ultimo permesso. */
    @Synchronized
    internal fun errore(): MotivoAllineamento {
        errori++
        if (errori < ProtocolloAllineamento.ERRORI_MASSIMI) return MotivoAllineamento.CODICE_SBAGLIATO
        aperto = false
        return MotivoAllineamento.TROPPI_TENTATIVI
    }
}

/**
 * Al massimo [quanti] connessioni in [finestraMs] per indirizzo (piano 3.3: 5 al minuto). Il telefono lo chiede prima
 * di rispondere; gli indirizzi vecchi si dimenticano da soli.
 */
class LimiteTentativi(private val quanti: Int = 5, private val finestraMs: Long = 60_000L) {
    private val tentativi = HashMap<String, ArrayDeque<Long>>()

    @Synchronized
    fun permesso(indirizzo: String, adesso: Long): Boolean {
        tentativi.values.forEach { coda -> while (coda.isNotEmpty() && adesso - coda.first() >= finestraMs) coda.removeFirst() }
        tentativi.values.removeAll { it.isEmpty() }
        val coda = tentativi.getOrPut(indirizzo) { ArrayDeque() }
        if (coda.size >= quanti) return false
        coda.addLast(adesso)
        return true
    }
}
