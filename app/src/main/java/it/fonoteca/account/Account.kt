package it.fonoteca.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import android.webkit.CookieManager
import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.sorgenti.YouTubeMusic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StatoAccount(val collegato: Boolean = false, val nome: String? = null, val daRicollegare: Boolean = false)

/**
 * Account di YouTube Music (compito 18). I cookie del browser interno si salvano CIFRATI (AES-GCM con una chiave
 * del Keystore di Android, che non esce dal telefono) nella memoria privata dell'app; non vanno nei log né nei backup.
 * Uscendo si cancellano file e cookie del browser interno.
 */
object Account {
    private const val FILE = "account_ytm.bin"
    private const val ALIAS = "fonoteca_account_ytm"
    private val _stato = MutableStateFlow(StatoAccount())
    val stato: StateFlow<StatoAccount> = _stato.asStateFlow()
    @Volatile private var cookie: String? = null

    fun inizializza(ctx: Context) {
        val app = ctx.applicationContext
        cookie = runCatching { leggi(app) }.onFailure { Log.w("Account", "Cookie non leggibili, account scollegato") }.getOrNull()
            ?.takeIf { AccountYtm.valido(it) }
        val pref = app.getSharedPreferences("account", Context.MODE_PRIVATE)
        _stato.value = StatoAccount(cookie != null, pref.getString("nome", null), pref.getBoolean("ricollegare", false))
        AccountYtm.cookie = { cookie }
        AccountYtm.alRifiuto = {
            pref.edit().putBoolean("ricollegare", true).apply()
            _stato.value = _stato.value.copy(daRicollegare = true)
        }
    }

    /** Dopo l'accesso nel browser interno: salva i cookie cifrati e legge il nome dell'account. */
    suspend fun collega(ctx: Context, nuovi: String): Boolean = withContext(Dispatchers.IO) {
        if (!AccountYtm.valido(nuovi)) return@withContext false
        val app = ctx.applicationContext
        val prima = cookie
        cookie = nuovi
        val nome = runCatching { YouTubeMusic().nomeAccount() }.onFailure { Log.w("Account", "Nome dell'account non letto: ${it.message}") }.getOrNull()
        if (nome == null) { cookie = prima; return@withContext false }
        scrivi(app, nuovi)
        app.getSharedPreferences("account", Context.MODE_PRIVATE).edit().putString("nome", nome).putBoolean("ricollegare", false).apply()
        _stato.value = StatoAccount(true, nome, false)
        dimenticaBrowser()
        true
    }

    fun esci(ctx: Context) {
        val app = ctx.applicationContext
        cookie = null
        File(app.filesDir, FILE).delete()
        app.getSharedPreferences("account", Context.MODE_PRIVATE).edit().clear().apply()
        _stato.value = StatoAccount()
        dimenticaBrowser()
    }

    /** I cookie restano solo nella copia cifrata: quelli del browser interno (in chiaro su disco) si cancellano. */
    fun dimenticaBrowser() {
        runCatching { CookieManager.getInstance().apply { removeAllCookies(null); flush() } }
    }

    // ---------------------------------------------------------------- Cifratura (Keystore)

    private fun chiave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }

    internal fun cifra(testo: String): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, chiave()) }
        val iv = c.iv
        return byteArrayOf(iv.size.toByte()) + iv + c.doFinal(testo.toByteArray())
    }

    internal fun decifra(dati: ByteArray): String {
        val n = dati[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, chiave(), GCMParameterSpec(128, dati, 1, n)) }
        return String(c.doFinal(dati, 1 + n, dati.size - 1 - n))
    }

    private fun scrivi(ctx: Context, testo: String) {
        val f = File(ctx.filesDir, FILE)
        val temp = File(ctx.filesDir, "$FILE.nuovo")
        temp.writeBytes(cifra(testo)); temp.renameTo(f)
    }

    private fun leggi(ctx: Context): String? = File(ctx.filesDir, FILE).takeIf { it.exists() }?.readBytes()?.let(::decifra)
}
