package it.fonoteca.allineamento

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import it.fonoteca.Registro
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Chiude e apre i byte dell'archivio: sul telefono il Keystore, nelle prove una finta. */
interface CassaforteTelefono {
    fun chiudi(dati: ByteArray): ByteArray
    fun apri(dati: ByteArray): ByteArray
}

/**
 * AES-256-GCM con una chiave del Keystore di Android, come i cookie di Account.kt ma con un altro alias: la chiave non
 * esce dal telefono, quindi un file copiato altrove (o ripristinato da un backup) non si apre.
 */
object CassaforteKeystore : CassaforteTelefono {
    private const val ALIAS = "fonoteca_allineamento"

    private fun chiave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    override fun chiudi(dati: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, chiave()) }
        val iv = c.iv
        return byteArrayOf(iv.size.toByte()) + iv + c.doFinal(dati)
    }

    override fun apri(dati: ByteArray): ByteArray {
        val n = dati[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, chiave(), GCMParameterSpec(128, dati, 1, n)) }
        return c.doFinal(dati, 1 + n, dati.size - 1 - n)
    }
}

/**
 * Le chiavi degli abbinamenti del telefono (piano 3.3) in [FILE] nella cartella `allineamento`, esclusa dal backup di
 * Google: su disco niente è in chiaro. Senza abbinamenti il file non esiste e [haAbbinamenti] non apre il Keystore,
 * così per chi non abbina niente non cambia nulla. Un file che non si apre (chiave del Keystore persa) vale come
 * nessun abbinamento. Le chiavi non vanno mai nel registro.
 */
class ArchivioAbbinamentiTelefono(cartella: File, private val cassaforte: CassaforteTelefono = CassaforteKeystore) : ArchivioAbbinamenti {
    @Serializable
    private class Voce(val id: String, val nome: String, val chiave: String)

    @Serializable
    private class Contenuto(val versione: Int = 1, val abbinati: List<Voce>)

    private val file = File(cartella, FILE)
    private var letto = false
    private val voci = LinkedHashMap<String, Abbinamento>()

    /** C'è almeno un PC abbinato. Se il file non c'è, nemmeno lo apre. */
    @Synchronized
    fun haAbbinamenti(): Boolean {
        if (!letto && !file.isFile) return false
        carica()
        return voci.isNotEmpty()
    }

    @Synchronized
    override fun trova(idAltro: String): Abbinamento? {
        carica()
        return voci[idAltro]
    }

    @Synchronized
    override fun salva(abbinamento: Abbinamento) {
        carica()
        voci[abbinamento.idAltro] = abbinamento
        scrivi()
    }

    /** I PC abbinati (Z8, per la sezione "Telefono e PC"). Se il file non c'è, nemmeno apre il Keystore. */
    @Synchronized
    fun elenco(): List<Abbinamento> {
        if (!letto && !file.isFile) return emptyList()
        carica()
        return voci.values.toList()
    }

    /** Il nome con cui il telefono mostra il PC [idAltro] (Z8): la chiave resta la stessa. */
    @Synchronized
    fun rinomina(idAltro: String, nome: String) {
        carica()
        val a = voci[idAltro] ?: return
        val chiave = a.chiave()
        voci[idAltro] = Abbinamento(idAltro, nome, chiave)
        chiave.fill(0)
        scrivi()
    }

    /** Toglie l'abbinamento con [idAltro] (Z8); con l'ultimo il file sparisce, come senza abbinamenti. */
    @Synchronized
    fun togli(idAltro: String) {
        carica()
        if (voci.remove(idAltro) == null) return
        if (voci.isEmpty()) file.delete() else scrivi()
    }

    /** Toglie tutti gli abbinamenti (identità nuova del telefono): il file sparisce. */
    @Synchronized
    fun dimenticaTutti() {
        voci.clear()
        letto = true
        file.delete()
    }

    private fun carica() {
        if (letto) return
        letto = true
        if (!file.isFile) return
        try {
            val contenuto = Json.decodeFromString(Contenuto.serializer(), cassaforte.apri(file.readBytes()).toString(Charsets.UTF_8))
            for (v in contenuto.abbinati) {
                val chiave = Base64.getDecoder().decode(v.chiave)
                if (chiave.size == 32) voci[v.id] = Abbinamento(v.id, v.nome, chiave)
                chiave.fill(0)
            }
        } catch (e: Exception) {
            // Il messaggio dell'errore potrebbe ripetere il testo letto: nel registro solo il tipo.
            Registro.w(ETICHETTA_TELEFONO, "$FILE non si apre, vale come nessun abbinamento (${e::class.simpleName})")
            voci.clear()
        }
    }

    private fun scrivi() {
        val chiaro = Json.encodeToString(
            Contenuto.serializer(),
            Contenuto(abbinati = voci.values.map { a -> a.chiave().let { k -> Voce(a.idAltro, a.nomeAltro, Base64.getEncoder().encodeToString(k)).also { k.fill(0) } } }),
        ).toByteArray(Charsets.UTF_8)
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "$FILE.nuovo")
            temp.writeBytes(cassaforte.chiudi(chiaro))
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        } finally {
            chiaro.fill(0)
        }
    }

    companion object {
        const val FILE = "abbinamenti.bin"
    }
}

/** L'etichetta del registro dell'allineamento sul telefono (`adb logcat -s Allineamento`), la stessa del protocollo. */
internal const val ETICHETTA_TELEFONO = "Allineamento"
