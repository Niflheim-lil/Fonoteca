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
        _diario.value = pref.getString("diario", null)?.takeIf { it.isNotBlank() }
        AccountYtm.cookie = { cookie }
        AccountYtm.alRifiuto = {
            pref.edit().putBoolean("ricollegare", true).apply()
            _stato.value = _stato.value.copy(daRicollegare = true)
        }
    }

    /**
     * Dopo l'accesso nel browser interno: prova i cookie con YouTube Music, li salva cifrati e legge il nome
     * dell'account. Restituisce null se è andata bene, altrimenti il motivo (detto a chi usa l'app e nel diario).
     * Se il nome non si legge ma la libreria dell'account risponde, l'account si collega lo stesso (26/11: su alcuni
     * account il menu con il nome cambia forma e prima l'accesso falliva, lasciando la pagina ferma su YouTube).
     */
    suspend fun collega(ctx: Context, nuovi: String): String? = withContext(Dispatchers.IO) {
        if (!AccountYtm.valido(nuovi)) return@withContext "Google non ha dato a YouTube la chiave di accesso."
        val app = ctx.applicationContext
        val pref = app.getSharedPreferences("account", Context.MODE_PRIVATE)
        val primaCookie = cookie
        val primaStato = _stato.value
        val primaRicollegare = pref.getBoolean("ricollegare", false)
        cookie = nuovi
        val yt = YouTubeMusic()
        val nome = runCatching { yt.nomeAccount() ?: error("nome dell'account non trovato nella risposta") }
        val prova = if (nome.isSuccess) nome else runCatching { yt.playlistAccount(); "" }
        if (prova.isFailure) {
            // Si torna com'era: un tentativo fallito non deve far comparire "ricollega" a chi non era collegato.
            cookie = primaCookie
            pref.edit().putBoolean("ricollegare", primaRicollegare).apply()
            _stato.value = primaStato
            val e = nome.exceptionOrNull()
            Log.w("Account", "Collegamento non riuscito: ${e?.message} / ${prova.exceptionOrNull()?.message}")
            return@withContext when {
                e?.message?.contains("risposto 401") == true || e?.message?.contains("risposto 403") == true ->
                    "YouTube Music non accetta l'accesso (${e.message?.substringAfter("risposto ")?.take(3)})."
                e is java.io.IOException || e?.cause is java.io.IOException -> "Connessione interrotta durante la verifica."
                else -> "YouTube Music ha risposto in un modo che non conosco (${e?.message ?: "?"})."
            }
        }
        val letto = nome.getOrNull()?.takeIf { it.isNotBlank() }
        scrivi(app, nuovi)
        pref.edit().putString("nome", letto).putBoolean("ricollegare", false).apply()
        _stato.value = StatoAccount(true, letto, false)
        dimenticaBrowser()
        null
    }

    // ---------------------------------------------------------------- Diario dell'ultimo accesso

    /**
     * Le tappe dell'ultimo tentativo di accesso (indirizzi senza parametri, se c'era la chiave, l'esito), da mostrare
     * nelle Impostazioni se l'accesso non riesce: una schermata basta per capire dove si ferma. Mai cookie né password.
     */
    private val tappe = java.util.concurrent.CopyOnWriteArrayList<String>()
    fun nuovoTentativo() { tappe.clear() }
    fun tappa(testo: String) {
        val ora = java.time.LocalTime.now().withNano(0)
        if (tappe.lastOrNull()?.endsWith(testo) == true) return
        tappe += "$ora $testo"
        if (tappe.size > 40) tappe.removeAt(0)
    }
    private val _diario = MutableStateFlow<String?>(null)
    /** Il diario salvato dell'ultimo tentativo (osservabile: le Impostazioni si aggiornano da sole). */
    val diario: StateFlow<String?> = _diario.asStateFlow()
    fun salvaDiario(ctx: Context) {
        val testo = tappe.joinToString("\n").takeIf { it.isNotBlank() } ?: return
        ctx.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE).edit().putString("diario", testo).apply()
        _diario.value = testo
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
