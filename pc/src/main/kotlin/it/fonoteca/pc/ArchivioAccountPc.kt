package it.fonoteca.pc

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt
import it.fonoteca.Registro
import it.fonoteca.account.AccountYtmSalvato
import it.fonoteca.account.ArchivioAccount
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File

/** Chiude e riapre dati segreti; sul PC [CassaforteDpapi], nelle prove anche una che si rompe a comando. */
interface Cassaforte {
    fun chiudi(dati: ByteArray): ByteArray
    /** Lancia se i dati non si aprono (rovinati, troncati, di un altro utente di Windows o di un altro PC). */
    fun apri(dati: ByteArray): ByteArray
}

/**
 * DPAPI di Windows (CryptProtectData) nell'ambito dell'utente: di solito apre solo lo stesso utente di Windows sullo
 * stesso PC, e il risultato porta un controllo contro le manomissioni. L'entropia fissa evita che un altro programma
 * apra il file per sbaglio: non è un segreto. Nessuna finestra di Windows può comparire (UI_FORBIDDEN).
 */
object CassaforteDpapi : Cassaforte {
    private val ENTROPIA = "Brotify-account-1".toByteArray(Charsets.UTF_8)
    override fun chiudi(dati: ByteArray): ByteArray =
        Crypt32Util.cryptProtectData(dati, ENTROPIA, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "", null)
    override fun apri(dati: ByteArray): ByteArray =
        Crypt32Util.cryptUnprotectData(dati, ENTROPIA, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null)
}

/**
 * L'account di YouTube Music del PC nella [cartella] dei dati, come `Account.kt` del telefono: [FILE_COOKIE] con la
 * riga dei cookie e [FILE_ACCOUNT] con nome, "ricollegare" e diario (le chiavi delle SharedPreferences "account"),
 * tutti e due chiusi nella [cassaforte]: su disco niente è in chiaro. Ogni scrittura passa da un file temporaneo e una
 * rinomina ([scriviSicuro]), così un'interruzione lascia il file di prima. Un file che non si apre vale come "nessun
 * account" e resta lì finché non si ricollega o si esce. Fuori dalla copia di sicurezza: la copia non lo nomina.
 */
class ArchivioAccountPc(
    private val cartella: File,
    private val cassaforte: Cassaforte = CassaforteDpapi,
) : ArchivioAccount {
    private val fileCookie = File(cartella, FILE_COOKIE)
    private val fileAccount = File(cartella, FILE_ACCOUNT)

    @Synchronized
    override fun cookie(): String? = apri(fileCookie)?.toString(Charsets.UTF_8)

    @Synchronized
    override fun leggi(): AccountYtmSalvato {
        val testo = apri(fileAccount)?.toString(Charsets.UTF_8) ?: return AccountYtmSalvato()
        return try {
            val o = Json.parseToJsonElement(testo).jsonObject
            fun testo(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            AccountYtmSalvato(testo("nome"), (o["ricollegare"] as? JsonPrimitive)?.booleanOrNull ?: false, testo("diario"))
        } catch (_: Exception) {
            // Il messaggio dell'errore ripete il testo letto: nel registro solo che non si legge.
            Registro.w("Account", "$FILE_ACCOUNT non leggibile: si riparte senza nome e diario")
            AccountYtmSalvato()
        }
    }

    @Synchronized
    override fun salvaCookie(cookie: String) = chiudiIn(fileCookie, cookie.toByteArray(Charsets.UTF_8))

    @Synchronized
    override fun salva(account: AccountYtmSalvato) {
        val valori = buildMap {
            account.nome?.let { put("nome", JsonPrimitive(it)) }
            put("ricollegare", JsonPrimitive(account.daRicollegare))
            account.diario?.let { put("diario", JsonPrimitive(it)) }
        }
        chiudiIn(fileAccount, JsonObject(valori).toString().toByteArray(Charsets.UTF_8))
    }

    /** Toglie i due file; se Windows non lascia cancellarne uno, lo svuota (un file vuoto non si apre: nessun account). */
    @Synchronized
    override fun cancella() {
        for (f in listOf(fileCookie, fileAccount)) {
            if (f.exists() && !f.delete()) scriviSicuro(f) {}
        }
    }

    private fun apri(file: File): ByteArray? {
        if (!file.isFile) return null
        return try {
            cassaforte.apri(file.readBytes())
        } catch (e: Exception) {
            Registro.w("Account", "${file.name} non si apre, vale come nessun account (${e.message})")
            null
        } catch (e: LinkageError) {
            Registro.w("Account", "DPAPI non disponibile: account non collegato (${e.message})")
            null
        }
    }

    /** Il dato si chiude dentro la scrittura: se la cassaforte o il disco si fermano a metà, il file di prima resta. */
    private fun chiudiIn(file: File, dati: ByteArray) {
        cartella.mkdirs()
        scriviSicuro(file) { it.write(cassaforte.chiudi(dati)) }
    }

    companion object {
        const val FILE_COOKIE = "account_ytm.bin"
        const val FILE_ACCOUNT = "account.json"
    }
}
