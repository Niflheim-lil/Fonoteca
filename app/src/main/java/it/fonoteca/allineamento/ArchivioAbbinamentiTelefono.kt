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
 *
 * Dalla Z8b un PC tolto qui mentre non era collegato resta nel file come "tolto, da avvisare" ([segnaTolto]): non
 * compare più in [elenco] e non si allinea più, ma la sua chiave apre ancora una sessione per dirgli che è stato tolto.
 * Quando il PC conferma, [togli] lo cancella davvero; se non torna entro [SCADENZA_TOLTI_MS] si cancella da solo, così
 * un PC sparso per sempre non tiene acceso il telefono per sempre.
 */
class ArchivioAbbinamentiTelefono(
    cartella: File,
    private val cassaforte: CassaforteTelefono = CassaforteKeystore,
    private val adesso: () -> Long = System::currentTimeMillis,
) : ArchivioAbbinamenti {
    /** [toltoIl]: quando è stato tolto qui (Z8b), null per un abbinamento che vale. Assente nei file di prima. */
    @Serializable
    private class Voce(val id: String, val nome: String, val chiave: String, val toltoIl: Long? = null)

    @Serializable
    private class Contenuto(val versione: Int = 1, val abbinati: List<Voce>)

    private val file = File(cartella, FILE)
    private var letto = false
    private val voci = LinkedHashMap<String, Abbinamento>()

    /** Per id, quando un PC è stato tolto qui senza che lo sapesse ancora. */
    private val tolti = HashMap<String, Long>()

    /**
     * C'è almeno un PC abbinato, o uno tolto e non ancora avvisato (il telefono deve farsi trovare per dirglielo). Se il
     * file non c'è, nemmeno lo apre.
     */
    @Synchronized
    fun haAbbinamenti(): Boolean {
        if (!letto && !file.isFile) return false
        carica()
        return voci.isNotEmpty()
    }

    /** Anche i PC tolti e non ancora avvisati: la loro chiave apre la sessione in cui lo si dice. */
    @Synchronized
    override fun trova(idAltro: String): Abbinamento? {
        carica()
        return voci[idAltro]
    }

    /** Un abbinamento nuovo prende il posto di uno tolto e non ancora avvisato con lo stesso PC. */
    @Synchronized
    override fun salva(abbinamento: Abbinamento) {
        carica()
        voci[abbinamento.idAltro] = abbinamento
        tolti -= abbinamento.idAltro
        scrivi()
    }

    @Synchronized
    override fun tolto(idAltro: String): Boolean {
        carica()
        return idAltro in tolti
    }

    /** I PC abbinati (Z8, per la sezione "Telefono e PC"), senza quelli tolti. Se il file non c'è, nemmeno apre il Keystore. */
    @Synchronized
    fun elenco(): List<Abbinamento> {
        if (!letto && !file.isFile) return emptyList()
        carica()
        return voci.values.filter { it.idAltro !in tolti }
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

    /** "Togli abbinamento" con il PC [idAltro] non ancora avvisato (Z8b): resta solo per dirglielo. */
    @Synchronized
    fun segnaTolto(idAltro: String) {
        carica()
        if (idAltro !in voci || idAltro in tolti) return
        tolti[idAltro] = adesso()
        scrivi()
    }

    /** Toglie davvero l'abbinamento con [idAltro] (Z8), chiave compresa; con l'ultimo il file sparisce, come senza abbinamenti. */
    @Synchronized
    fun togli(idAltro: String) {
        carica()
        tolti -= idAltro
        if (voci.remove(idAltro) == null) return
        if (voci.isEmpty()) file.delete() else scrivi()
    }

    /** Toglie tutti gli abbinamenti (identità nuova del telefono): il file sparisce. */
    @Synchronized
    fun dimenticaTutti() {
        voci.clear()
        tolti.clear()
        letto = true
        file.delete()
    }

    /** Legge il file la prima volta; poi, a ogni uso, toglie i PC "tolti, da avvisare" scaduti nel frattempo. */
    private fun carica() {
        if (letto) togliScaduti() else leggi()
    }

    /**
     * La scadenza dei "tolti" vale anche con l'app aperta per giorni (Z9): si controlla a ogni uso dell'archivio, cioè a
     * ogni sessione di un PC e a ogni lavoro periodico, non solo alla prima lettura.
     */
    private fun togliScaduti() {
        val ora = adesso()
        val scaduti = tolti.filterValues { ora - it > SCADENZA_TOLTI_MS }.keys
        if (scaduti.isEmpty()) return
        for (id in scaduti) {
            tolti -= id
            voci.remove(id)
        }
        riscriviSeSiPuo()
    }

    /**
     * Dopo aver tolto gli scaduti: una scrittura che fallisce (disco pieno, Keystore che non risponde) non toglie alla
     * sessione gli abbinamenti già letti; il file si sistema alla prossima scrittura, che riscrive tutto.
     */
    private fun riscriviSeSiPuo() {
        try {
            if (voci.isEmpty()) file.delete() else scrivi()
        } catch (e: Exception) {
            Registro.w(ETICHETTA_TELEFONO, "$FILE non riscritto (${e::class.simpleName})")
        }
    }

    private fun leggi() {
        letto = true
        if (!file.isFile) return
        var scaduti = false
        try {
            val contenuto = Json.decodeFromString(Contenuto.serializer(), cassaforte.apri(file.readBytes()).toString(Charsets.UTF_8))
            for (v in contenuto.abbinati) {
                val chiave = Base64.getDecoder().decode(v.chiave)
                val scaduto = v.toltoIl != null && adesso() - v.toltoIl > SCADENZA_TOLTI_MS
                scaduti = scaduti || scaduto
                if (chiave.size == 32 && !scaduto) {
                    voci[v.id] = Abbinamento(v.id, v.nome, chiave)
                    v.toltoIl?.let { tolti[v.id] = it }
                }
                chiave.fill(0)
            }
        } catch (e: Exception) {
            // Il messaggio dell'errore potrebbe ripetere il testo letto: nel registro solo il tipo.
            Registro.w(ETICHETTA_TELEFONO, "$FILE non si apre, vale come nessun abbinamento (${e::class.simpleName})")
            voci.clear()
            tolti.clear()
            return
        }
        if (scaduti) riscriviSeSiPuo()
    }

    private fun scrivi() {
        val chiaro = Json.encodeToString(
            Contenuto.serializer(),
            Contenuto(abbinati = voci.values.map { a ->
                a.chiave().let { k -> Voce(a.idAltro, a.nomeAltro, Base64.getEncoder().encodeToString(k), tolti[a.idAltro]).also { k.fill(0) } }
            }),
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

        /** Un PC tolto qui che non si fa più vedere: dopo 30 giorni la sua chiave si cancella senza avvisarlo (la scadenza si controlla a ogni uso dell'archivio). */
        const val SCADENZA_TOLTI_MS = 30L * 24 * 60 * 60 * 1000
    }
}

/** L'etichetta del registro dell'allineamento sul telefono (`adb logcat -s Allineamento`), la stessa del protocollo. */
internal const val ETICHETTA_TELEFONO = "Allineamento"
