package it.fonoteca.pc.allineamento

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt
import it.fonoteca.Registro
import it.fonoteca.allineamento.Abbinamento
import it.fonoteca.allineamento.ArchivioAbbinamenti
import it.fonoteca.allineamento.IdentitaDispositivo
import it.fonoteca.pc.Cassaforte
import it.fonoteca.pc.scriviSicuro
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.InetSocketAddress
import java.util.Base64

/**
 * DPAPI di Windows nell'ambito dell'utente, come per l'account ([it.fonoteca.pc.CassaforteDpapi]) ma con un'altra
 * entropia: un file non si apre al posto dell'altro. Nessuna finestra di Windows può comparire.
 */
object CassaforteAllineamento : Cassaforte {
    private val ENTROPIA = "Brotify-allineamento-1".toByteArray(Charsets.UTF_8)
    override fun chiudi(dati: ByteArray): ByteArray =
        Crypt32Util.cryptProtectData(dati, ENTROPIA, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "", null)
    override fun apri(dati: ByteArray): ByteArray =
        Crypt32Util.cryptUnprotectData(dati, ENTROPIA, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null)
}

/**
 * Le chiavi di abbinamento del PC (piano 3.3) in [FILE] nella cartella dei dati, chiuso con DPAPI: su disco niente è
 * in chiaro, e il file non entra nella copia di sicurezza (la copia non lo nomina). Dentro: l'identità del PC (il
 * codice a caso e il nome), e per ogni telefono abbinato id, nome, chiave e l'ultimo indirizzo che ha funzionato.
 * Il file si legge la prima volta che serve e solo se c'è: senza abbinamenti non si crea niente. Un file che non si
 * apre (rovinato, di un altro utente di Windows) vale come nessun abbinamento. Le chiavi non vanno mai nel registro.
 */
class ArchivioAbbinamentiPc(cartella: File, private val cassaforte: Cassaforte = CassaforteAllineamento) : ArchivioAbbinamenti {
    private class Voce(val abbinamento: Abbinamento, val ultima: String?)

    private val file = File(cartella, FILE)
    private var letto = false
    private var identita: IdentitaDispositivo? = null
    private val voci = LinkedHashMap<String, Voce>()
    private val elenco = MutableStateFlow<List<Abbinamento>>(emptyList())

    /** I telefoni abbinati; cambia a ogni [salva]. */
    val abbinati: StateFlow<List<Abbinamento>>
        get() {
            synchronized(this) { carica() }
            return elenco.asStateFlow()
        }

    /** L'identità del PC: creata e salvata la prima volta che serve (il nome predefinito è quello del computer). */
    @Synchronized
    fun identita(): IdentitaDispositivo {
        carica()
        identita?.let { return it }
        val nuova = IdentitaDispositivo(IdentitaDispositivo.nuovoId(), nomePredefinito())
        identita = nuova
        scrivi()
        return nuova
    }

    @Synchronized
    override fun trova(idAltro: String): Abbinamento? {
        carica()
        return voci[idAltro]?.abbinamento
    }

    @Synchronized
    override fun salva(abbinamento: Abbinamento) {
        carica()
        if (identita == null) identita = IdentitaDispositivo(IdentitaDispositivo.nuovoId(), nomePredefinito())
        voci[abbinamento.idAltro] = Voce(abbinamento, voci[abbinamento.idAltro]?.ultima)
        scrivi()
        elenco.value = voci.values.map { it.abbinamento }
    }

    /** Il nome di questo PC senza creare niente: senza abbinamenti né nome scelto, quello del computer. */
    @Synchronized
    fun nomeQui(): String {
        carica()
        return identita?.nome ?: nomePredefinito()
    }

    /** "Cambia nome" di questo PC (Z8): lo vedono i telefoni dal prossimo collegamento. Crea l'identità se manca. */
    @Synchronized
    fun cambiaNome(nome: String) {
        val io = identita()
        identita = IdentitaDispositivo(io.id, nomePredefinito(nome))
        scrivi()
    }

    /** Il nome con cui il PC mostra il telefono [idAltro] (Z8): la chiave resta la stessa. */
    @Synchronized
    fun rinomina(idAltro: String, nome: String) {
        carica()
        val voce = voci[idAltro] ?: return
        val chiave = voce.abbinamento.chiave()
        voci[idAltro] = Voce(Abbinamento(idAltro, nomePredefinito(nome), chiave), voce.ultima)
        chiave.fill(0)
        scrivi()
        elenco.value = voci.values.map { it.abbinamento }
    }

    /** Toglie l'abbinamento con [idAltro] (Z8): la chiave sparisce dal file; l'identità del PC resta. */
    @Synchronized
    fun togli(idAltro: String) {
        carica()
        if (voci.remove(idAltro) == null) return
        scrivi()
        elenco.value = voci.values.map { it.abbinamento }
    }

    /** L'ultimo indirizzo che ha funzionato per il telefono [idAltro]. */
    @Synchronized
    fun ultima(idAltro: String): InetSocketAddress? {
        carica()
        return indirizzoIpv4(voci[idAltro]?.ultima)
    }

    /** Ricorda l'[indirizzo] che ha appena funzionato; si scrive solo se è cambiato. */
    @Synchronized
    fun salvaUltima(idAltro: String, indirizzo: InetSocketAddress) {
        carica()
        val voce = voci[idAltro] ?: return
        val testo = indirizzo.inTesto()
        if (voce.ultima == testo || indirizzoIpv4(testo) == null) return
        voci[idAltro] = Voce(voce.abbinamento, testo)
        scrivi()
    }

    private fun carica() {
        if (letto) return
        letto = true
        if (!file.isFile) return
        val testo = try {
            cassaforte.apri(file.readBytes()).toString(Charsets.UTF_8)
        } catch (e: Exception) {
            Registro.w(ETICHETTA, "$FILE non si apre, vale come nessun abbinamento (${e::class.simpleName})")
            return
        } catch (e: LinkageError) {
            Registro.w(ETICHETTA, "DPAPI non disponibile: nessun abbinamento (${e.message})")
            return
        }
        try {
            val o = Json.parseToJsonElement(testo).jsonObject
            val id = o["id"]?.jsonPrimitive?.contentOrNull
            val nome = o["nome"]?.jsonPrimitive?.contentOrNull
            if (id != null && nome != null) identita = IdentitaDispositivo(id, nome)
            o["abbinati"]?.jsonArray?.forEach { e ->
                val a = e.jsonObject
                val idAltro = a["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val chiave = a["chiave"]?.jsonPrimitive?.contentOrNull?.let { Base64.getDecoder().decode(it) } ?: return@forEach
                if (chiave.size != 32) return@forEach
                val abbinamento = Abbinamento(idAltro, a["nome"]?.jsonPrimitive?.contentOrNull.orEmpty(), chiave)
                chiave.fill(0)
                voci[idAltro] = Voce(abbinamento, a["ultima"]?.jsonPrimitive?.contentOrNull)
            }
        } catch (_: Exception) {
            // Il messaggio dell'errore ripeterebbe il testo letto, chiavi comprese: nel registro solo che non si legge.
            Registro.w(ETICHETTA, "$FILE non leggibile: vale come nessun abbinamento")
            identita = null
            voci.clear()
        }
        elenco.value = voci.values.map { it.abbinamento }
    }

    private fun scrivi() {
        val io = identita ?: return
        val contenuto = buildJsonObject {
            put("versione", 1)
            put("id", io.id)
            put("nome", io.nome)
            put("abbinati", JsonArray(voci.values.map { v ->
                val chiave = v.abbinamento.chiave()
                JsonObject(buildMap {
                    put("id", JsonPrimitive(v.abbinamento.idAltro))
                    put("nome", JsonPrimitive(v.abbinamento.nomeAltro))
                    put("chiave", JsonPrimitive(Base64.getEncoder().encodeToString(chiave)))
                    v.ultima?.let { put("ultima", JsonPrimitive(it)) }
                }).also { chiave.fill(0) }
            }))
        }
        val chiaro = contenuto.toString().toByteArray(Charsets.UTF_8)
        try {
            file.parentFile?.mkdirs()
            scriviSicuro(file) { it.write(cassaforte.chiudi(chiaro)) }
        } finally {
            chiaro.fill(0)
        }
    }

    companion object {
        const val FILE = "allineamento.bin"

        /** Il nome del computer, finché nell'interfaccia (Z8) non se ne sceglie un altro: corto e senza caratteri di controllo. */
        fun nomePredefinito(nomeComputer: String? = System.getenv("COMPUTERNAME")): String =
            nomeComputer?.filterNot { it.isISOControl() }?.trim()?.take(64)?.takeIf { it.isNotEmpty() } ?: "PC"
    }
}
