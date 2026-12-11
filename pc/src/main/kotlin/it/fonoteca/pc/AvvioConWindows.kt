package it.fonoteca.pc

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import it.fonoteca.pc.aggiornamenti.programmaInstallato
import java.io.File

/**
 * Le voci del registro di Windows dell'utente che servono all'avvio con Windows, in un'interfaccia sola perché le
 * prove usino un registro finto. Tutte le chiavi sono sotto HKEY_CURRENT_USER: niente amministratore.
 */
interface RegistroUtente {
    fun leggiTesto(chiave: String, nome: String): String?
    fun scriviTesto(chiave: String, nome: String, valore: String)
    fun leggiBinario(chiave: String, nome: String): ByteArray?
    fun cancella(chiave: String, nome: String)
}

/** Il registro vero di Windows (HKEY_CURRENT_USER), con JNA. */
object RegistroWindows : RegistroUtente {
    private val radice = WinReg.HKEY_CURRENT_USER

    private fun esiste(chiave: String, nome: String) =
        Advapi32Util.registryKeyExists(radice, chiave) && Advapi32Util.registryValueExists(radice, chiave, nome)

    override fun leggiTesto(chiave: String, nome: String): String? =
        if (esiste(chiave, nome)) runCatching { Advapi32Util.registryGetStringValue(radice, chiave, nome) }.getOrNull() else null

    override fun scriviTesto(chiave: String, nome: String, valore: String) =
        Advapi32Util.registrySetStringValue(radice, chiave, nome, valore)

    override fun leggiBinario(chiave: String, nome: String): ByteArray? =
        if (esiste(chiave, nome)) runCatching { Advapi32Util.registryGetBinaryValue(radice, chiave, nome) }.getOrNull() else null

    override fun cancella(chiave: String, nome: String) {
        if (esiste(chiave, nome)) Advapi32Util.registryDeleteValue(radice, chiave, nome)
    }
}

/** Come si apre Brotify quando parte con Windows: solo l'icona vicino all'orologio, o con la finestra. */
enum class ModoAvvio(val argomento: String) { NASCOSTO("nascosto"), FINESTRA("finestra") }

/**
 * "Avvia Brotify con Windows", come Spotify: una voce "Brotify" in HKCU\...\Run con il percorso di Brotify.exe e
 * l'argomento --all-avvio=nascosto|finestra. Il registro è l'unica fonte: niente copia nelle impostazioni, così vale
 * anche quello che l'utente cambia da Impostazioni di Windows > App > Avvio (che scrive "spento" in StartupApproved
 * senza togliere la voce Run). Vale solo per il programma installato ([eseguibile] null con Brotify.bat e nelle prove:
 * la scelta non compare). La disinstallazione toglie la voce (installatore, sezione [Registry]).
 */
class AvvioConWindows(
    private val registro: RegistroUtente = RegistroWindows,
    /** Brotify.exe installato, o null se il programma non è installato (allora l'avvio con Windows non si offre). */
    val eseguibile: File? = eseguibileInstallato(),
) {
    val disponibile: Boolean get() = eseguibile != null

    /** Il modo con cui Brotify parte con Windows, o null se non parte (voce assente o spenta da Windows). */
    fun modo(): ModoAvvio? {
        val comando = registro.leggiTesto(CHIAVE_RUN, NOME) ?: return null
        if (spentoDaWindows(registro.leggiBinario(CHIAVE_APPROVATI, NOME))) return null
        return modoDalComando(comando) ?: ModoAvvio.NASCOSTO
    }

    /**
     * Accende (con [modo]) o spegne l'avvio con Windows. Accendere toglie anche lo "spento" di Windows, altrimenti la
     * voce resterebbe ferma. Restituisce false se il registro ha rifiutato.
     */
    fun imposta(modo: ModoAvvio?): Boolean = runCatching {
        if (modo == null) {
            registro.cancella(CHIAVE_RUN, NOME)
        } else {
            val exe = eseguibile ?: return false
            registro.scriviTesto(CHIAVE_RUN, NOME, comando(exe, modo))
        }
        registro.cancella(CHIAVE_APPROVATI, NOME)
        true
    }.getOrDefault(false)

    /**
     * All'avvio di Brotify: se la voce c'è ma punta a un altro Brotify.exe (programma spostato o reinstallato in
     * un'altra cartella), la riscrive col percorso di adesso, tenendo il modo.
     */
    fun riallinea() {
        val exe = eseguibile ?: return
        val comando = registro.leggiTesto(CHIAVE_RUN, NOME) ?: return
        val giusto = comando(exe, modoDalComando(comando) ?: ModoAvvio.NASCOSTO)
        if (comando != giusto) runCatching { registro.scriviTesto(CHIAVE_RUN, NOME, giusto) }
    }

    companion object {
        const val CHIAVE_RUN = """Software\Microsoft\Windows\CurrentVersion\Run"""
        const val CHIAVE_APPROVATI = """Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run"""
        const val NOME = "Brotify"
        const val ARGOMENTO = "--all-avvio="

        fun comando(exe: File, modo: ModoAvvio): String = "\"${exe.absolutePath}\" $ARGOMENTO${modo.argomento}"

        fun modoDalComando(comando: String): ModoAvvio? {
            val valore = comando.substringAfter(ARGOMENTO, "").substringBefore(' ').trim('"')
            return ModoAvvio.entries.firstOrNull { it.argomento == valore }
        }

        /**
         * Impostazioni di Windows > App > Avvio spegne un'app scrivendo in StartupApproved un valore binario col primo
         * byte dispari (03), e la riaccende col primo byte pari (02). Nessun valore = acceso.
         */
        fun spentoDaWindows(valore: ByteArray?): Boolean = valore != null && valore.isNotEmpty() && (valore[0].toInt() and 1) == 1

        /**
         * Brotify.exe del programma installato: jpackage scrive il suo percorso in jpackage.app-path; altrimenti il
         * comando del processo. null con Brotify.bat, con java.exe e nelle prove.
         */
        fun eseguibileInstallato(
            installato: Boolean = programmaInstallato(),
            percorso: String? = System.getProperty("jpackage.app-path")
                ?: ProcessHandle.current().info().command().orElse(null),
        ): File? = percorso?.takeIf { installato && it.endsWith(".exe", ignoreCase = true) && !File(it).name.equals("java.exe", true) && !File(it).name.equals("javaw.exe", true) }
            ?.let { File(it) }
    }
}
