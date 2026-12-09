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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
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
 *
 * Dalla Z8b, per ogni telefono anche due scelte che devono sopravvivere a un riavvio: "tolto, da avvisare" ([segnaTolto]:
 * tolto qui mentre non era collegato, la chiave serve solo a dirglielo; dopo [SCADENZA_TOLTI_MS] si cancella da sola)
 * e la prima unione rimandata con "Non ora" ([rimanda]). Un file senza queste scelte resta uguale a prima.
 */
class ArchivioAbbinamentiPc(
    cartella: File,
    private val cassaforte: Cassaforte = CassaforteAllineamento,
    private val adesso: () -> Long = System::currentTimeMillis,
) : ArchivioAbbinamenti {
    /** [toltoIl]: quando è stato tolto qui senza che il telefono lo sapesse, null se l'abbinamento vale. */
    private class Voce(val abbinamento: Abbinamento, val ultima: String?, val toltoIl: Long? = null, val rimandata: Boolean = false) {
        fun con(
            abbinamento: Abbinamento = this.abbinamento,
            ultima: String? = this.ultima,
            toltoIl: Long? = this.toltoIl,
            rimandata: Boolean = this.rimandata,
        ) = Voce(abbinamento, ultima, toltoIl, rimandata)
    }

    private val file = File(cartella, FILE)
    private var letto = false
    private var identita: IdentitaDispositivo? = null
    private val voci = LinkedHashMap<String, Voce>()
    private val elenco = MutableStateFlow<List<Abbinamento>>(emptyList())
    private val elencoRimandate = MutableStateFlow<Set<String>>(emptySet())
    private val elencoInsieme = MutableStateFlow<Pair<List<Abbinamento>, List<Abbinamento>>>(emptyList<Abbinamento>() to emptyList())

    /** I telefoni abbinati, senza quelli tolti; cambia a ogni [salva]. */
    val abbinati: StateFlow<List<Abbinamento>>
        get() {
            synchronized(this) { carica() }
            return elenco.asStateFlow()
        }

    /** I telefoni tolti qui e non ancora avvisati: il PC li chiama solo per dirglielo. Letti da [tuttiDaChiamare]. */
    val daAvvisare: List<Abbinamento> get() = tuttiDaChiamare.value.second

    /**
     * Gli abbinati e i tolti da avvisare in un valore solo, cambiato nello stesso momento: chi tiene i collegamenti (e
     * chi decide se cercare) non vede mai metà di un "Togli" (il telefono sparito da tutti e due gli elenchi chiuderebbe
     * il collegamento che deve dirglielo). [abbinati] lo segue, per le righe della sezione.
     */
    val tuttiDaChiamare: StateFlow<Pair<List<Abbinamento>, List<Abbinamento>>>
        get() {
            synchronized(this) { carica() }
            return elencoInsieme.asStateFlow()
        }

    /** Gli id con la prima unione rimandata ("Non ora"). */
    val rimandate: StateFlow<Set<String>>
        get() {
            synchronized(this) { carica() }
            return elencoRimandate.asStateFlow()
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

    /** Anche i telefoni tolti e non ancora avvisati: la loro chiave apre la sessione in cui lo si dice. */
    @Synchronized
    override fun trova(idAltro: String): Abbinamento? {
        carica()
        return voci[idAltro]?.abbinamento
    }

    @Synchronized
    override fun tolto(idAltro: String): Boolean {
        carica()
        return voci[idAltro]?.toltoIl != null
    }

    /** Il nome del telefono [idAltro] se è abbinato davvero (non tolto): per "Abbina un telefono". */
    @Synchronized
    fun nomeAbbinato(idAltro: String): String? {
        carica()
        return voci[idAltro]?.takeIf { it.toltoIl == null }?.abbinamento?.nomeAltro
    }

    /** Un abbinamento nuovo prende il posto di uno tolto e non ancora avvisato con lo stesso telefono, e riparte da capo. */
    @Synchronized
    override fun salva(abbinamento: Abbinamento) {
        carica()
        if (identita == null) identita = IdentitaDispositivo(IdentitaDispositivo.nuovoId(), nomePredefinito())
        voci[abbinamento.idAltro] = Voce(abbinamento, voci[abbinamento.idAltro]?.ultima)
        scrivi()
        pubblica()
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
        voci[idAltro] = voce.con(abbinamento = Abbinamento(idAltro, nomePredefinito(nome), chiave))
        chiave.fill(0)
        scrivi()
        pubblica()
    }

    /** "Togli abbinamento" con il telefono [idAltro] non ancora avvisato (Z8b): resta solo per dirglielo. */
    @Synchronized
    fun segnaTolto(idAltro: String) {
        carica()
        val voce = voci[idAltro] ?: return
        if (voce.toltoIl != null) return
        voci[idAltro] = voce.con(toltoIl = adesso(), rimandata = false)
        scrivi()
        pubblica()
    }

    /** "Non ora" ([rimandata] vero) o "Unisci" (falso) della prima unione con [idAltro]; si scrive solo se cambia. */
    @Synchronized
    fun rimanda(idAltro: String, rimandata: Boolean) {
        carica()
        val voce = voci[idAltro] ?: return
        if (voce.rimandata == rimandata || voce.toltoIl != null) return
        voci[idAltro] = voce.con(rimandata = rimandata)
        scrivi()
        pubblica()
    }

    /** Toglie davvero l'abbinamento con [idAltro] (Z8): la chiave sparisce dal file; l'identità del PC resta. */
    @Synchronized
    fun togli(idAltro: String) {
        carica()
        if (voci.remove(idAltro) == null) return
        scrivi()
        pubblica()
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
        voci[idAltro] = voce.con(ultima = testo)
        scrivi()
    }

    private fun pubblica() {
        val validi = voci.values.filter { it.toltoIl == null }.map { it.abbinamento }
        val tolti = voci.values.filter { it.toltoIl != null }.map { it.abbinamento }
        elencoInsieme.value = validi to tolti
        elenco.value = validi
        elencoRimandate.value = voci.values.filter { it.rimandata }.map { it.abbinamento.idAltro }.toSet()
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
        var scaduti = false
        try {
            val o = Json.parseToJsonElement(testo).jsonObject
            val id = o["id"]?.jsonPrimitive?.contentOrNull
            val nome = o["nome"]?.jsonPrimitive?.contentOrNull
            if (id != null && nome != null) identita = IdentitaDispositivo(id, nome)
            o["abbinati"]?.jsonArray?.forEach { e ->
                val a = e.jsonObject
                val idAltro = a["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val toltoIl = a["tolto"]?.jsonPrimitive?.longOrNull
                if (toltoIl != null && adesso() - toltoIl > SCADENZA_TOLTI_MS) {
                    scaduti = true
                    return@forEach
                }
                val chiave = a["chiave"]?.jsonPrimitive?.contentOrNull?.let { Base64.getDecoder().decode(it) } ?: return@forEach
                if (chiave.size != 32) return@forEach
                val abbinamento = Abbinamento(idAltro, a["nome"]?.jsonPrimitive?.contentOrNull.orEmpty(), chiave)
                chiave.fill(0)
                val rimandata = a["rimandata"]?.jsonPrimitive?.booleanOrNull == true
                voci[idAltro] = Voce(abbinamento, a["ultima"]?.jsonPrimitive?.contentOrNull, toltoIl, rimandata)
            }
        } catch (_: Exception) {
            // Il messaggio dell'errore ripeterebbe il testo letto, chiavi comprese: nel registro solo che non si legge.
            Registro.w(ETICHETTA, "$FILE non leggibile: vale come nessun abbinamento")
            identita = null
            voci.clear()
            scaduti = false
        }
        pubblica()
        if (scaduti) riscriviSeSiPuo()
    }

    /**
     * La scadenza dei "tolti" vale anche con il PC acceso per giorni (Z9): [AllineamentoPc] la controlla a ogni giro di
     * chiamate, non solo alla prima lettura. Un telefono scaduto sparisce da [tuttiDaChiamare] e il suo collegamento si chiude.
     */
    @Synchronized
    fun togliScaduti() {
        carica()
        val ora = adesso()
        if (!voci.values.removeIf { v -> v.toltoIl != null && ora - v.toltoIl > SCADENZA_TOLTI_MS }) return
        pubblica()
        riscriviSeSiPuo()
    }

    /**
     * Dopo aver tolto gli scaduti: una scrittura che fallisce (antivirus, disco pieno) non deve lasciare la sessione senza
     * gli abbinamenti già letti; il file si sistema alla prossima scrittura, che riscrive tutto.
     */
    private fun riscriviSeSiPuo() {
        try {
            scrivi()
        } catch (e: Exception) {
            Registro.w(ETICHETTA, "$FILE non riscritto (${e::class.simpleName})")
        }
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
                    v.toltoIl?.let { put("tolto", JsonPrimitive(it)) }
                    if (v.rimandata) put("rimandata", JsonPrimitive(true))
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

        /** Un telefono tolto qui che non si fa più vedere: dopo 30 giorni la sua chiave si cancella senza avvisarlo (alla lettura del file e a ogni giro di chiamate, [togliScaduti]). */
        const val SCADENZA_TOLTI_MS = 30L * 24 * 60 * 60 * 1000

        /** Il nome del computer, finché nell'interfaccia (Z8) non se ne sceglie un altro: corto e senza caratteri di controllo. */
        fun nomePredefinito(nomeComputer: String? = System.getenv("COMPUTERNAME")): String =
            nomeComputer?.filterNot { it.isISOControl() }?.trim()?.take(64)?.takeIf { it.isNotEmpty() } ?: "PC"
    }
}
