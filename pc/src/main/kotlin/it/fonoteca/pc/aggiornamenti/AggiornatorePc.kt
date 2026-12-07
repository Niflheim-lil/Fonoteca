package it.fonoteca.pc.aggiornamenti

import it.fonoteca.pc.cartellaCache
import it.fonoteca.pc.eCartellaVera
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties

/** Come è finita la preparazione di un aggiornamento: installatore pronto, file scartato dai controlli, rete. */
sealed interface EsitoPreparazione {
    data class Pronto(val installatore: File) : EsitoPreparazione
    data class Scartato(val motivo: String) : EsitoPreparazione
    data class NonRiuscito(val causa: Throwable) : EsitoPreparazione
}

/**
 * L'aggiornatore di Brotify per Windows (fase 4), gemello di Aggiornamenti.kt del telefono: all'apertura, al massimo
 * ogni [RegoleAggiornamenti.OGNI_MS], legge l'ultimo rilascio dalla [sorgente]; se è più nuovo di [versioneInstallata]
 * lo mette in [trovato] e la finestra mostra l'avviso. Con "Aggiorna e riavvia" l'installatore arriva in [cartella]
 * (prima come .parziale, rinominato solo dopo i controlli), si lancia staccato con [lancia] e Brotify si chiude con
 * [chiudi], dalla stessa strada della X. [sorgente] null vuol dire spento (programma non installato, indirizzo vuoto):
 * nessuna richiesta. L'ora dell'ultimo controllo riuscito sta nel DataStore del PC ([leggiUltimo], [segnaUltimo]).
 */
class AggiornatorePc(
    val versioneInstallata: String,
    private val sorgente: SorgenteAggiornamenti?,
    private val cartella: File,
    private val leggiUltimo: suspend () -> Long,
    private val segnaUltimo: suspend (Long) -> Unit,
    private val lancia: (List<String>) -> Unit = ::lanciaStaccato,
    private val chiudi: () -> Unit = {},
    private val orologio: () -> Long = System::currentTimeMillis,
    private val diario: (String) -> Unit = {},
) {
    /** false: la sezione delle Impostazioni dice che il controllo è spento, e all'apertura non si chiede niente. */
    val acceso: Boolean get() = sorgente != null

    /** L'aggiornamento trovato, da mostrare nell'avviso (all'apertura o con "Controlla adesso" nelle Impostazioni). */
    val trovato = MutableStateFlow<RilascioPc?>(null)

    /** All'apertura: il rilascio più nuovo, oppure null (spento, controllato da poco, già aggiornato, rete). [forza] ignora le 6 ore. */
    suspend fun controlla(forza: Boolean = false): RilascioPc? {
        if (sorgente == null) return null
        if (!forza && orologio() - leggiUltimo() < RegoleAggiornamenti.OGNI_MS) return null
        return cercaAdesso().getOrNull()?.also { trovato.value = it }
    }

    /** Chiede subito: successo con null = è già l'ultima versione; fallimento = rete o GitHub non rispondono. */
    suspend fun cercaAdesso(): Result<RilascioPc?> = withContext(Dispatchers.IO) {
        val s = sorgente ?: return@withContext Result.success(null)
        val esito = try {
            Result.success(RegoleAggiornamenti.leggi(s.ultimo()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        if (esito.isSuccess) try {
            segnaUltimo(orologio())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diario("ora del controllo non salvata: ${e.message}")
        }
        esito.map { r -> r?.takeIf { RegoleAggiornamenti.piuNuova(it.versione, versioneInstallata) } }.also { e ->
            diario(e.fold({ r -> if (r == null) "controllo: niente di più nuovo di $versioneInstallata" else "controllo: disponibile la ${r.versione}" },
                { "controllo non riuscito: ${it.message}" }))
        }
    }

    /**
     * Fa arrivare l'installatore di [r] con l'avanzamento (0..1) e lo controlla (dimensione, SHA-256, "MZ", versione).
     * Il file resta .parziale finché i controlli non passano; se non passano, o la rete si interrompe, si cancella.
     */
    suspend fun prepara(r: RilascioPc, avanzamento: (Float) -> Unit): EsitoPreparazione = withContext(Dispatchers.IO) {
        val s = sorgente ?: return@withContext EsitoPreparazione.NonRiuscito(IllegalStateException("aggiornamenti spenti"))
        pulisci()
        cartella.mkdirs()
        val finale = File(cartella, "${RegoleAggiornamenti.PREFISSO_INSTALLATORE}${r.versione.filter { it.isLetterOrDigit() || it in ".-" }}.exe")
        val parziale = File(cartella, finale.name + ".parziale")
        val sha = MessageDigest.getInstance("SHA-256")
        val inizio = ByteArray(2)
        var arrivati = 0L
        try {
            s.apri(r.urlInstallatore).use { flusso ->
                val totale = flusso.lunghezza.takeIf { it > 0 } ?: r.byte
                parziale.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = flusso.ingresso.read(buf)
                        if (n < 0) break
                        for (i in 0 until minOf(n, 2)) if (arrivati + i < 2) inizio[(arrivati + i).toInt()] = buf[i]
                        out.write(buf, 0, n); sha.update(buf, 0, n); arrivati += n
                        if (totale > 0) avanzamento((arrivati.toFloat() / totale).coerceAtMost(1f))
                    }
                }
            }
        } catch (e: CancellationException) {
            parziale.delete()
            throw e
        } catch (e: Exception) {
            parziale.delete()
            diario("download della ${r.versione} non riuscito dopo $arrivati byte: ${e.message}")
            return@withContext EsitoPreparazione.NonRiuscito(e)
        }
        val impronta = sha.digest().joinToString("") { "%02x".format(it) }
        val motivo = RegoleAggiornamenti.problema(r, arrivati, impronta, inizio.copyOf(minOf(arrivati, 2L).toInt()), versioneInstallata)
        if (motivo != null) {
            parziale.delete()
            diario("installatore della ${r.versione} scartato: $motivo")
            return@withContext EsitoPreparazione.Scartato(motivo)
        }
        Files.move(parziale.toPath(), finale.toPath(), StandardCopyOption.REPLACE_EXISTING)
        diario("installatore della ${r.versione} pronto: $arrivati byte, SHA-256 $impronta")
        EsitoPreparazione.Pronto(finale)
    }

    /**
     * Lancia l'installatore staccato da Brotify e chiude Brotify in ordine (coda salvata, FFmpeg chiuso, blocco di
     * istanza rilasciato): Inno Setup trova i file liberi e alla fine riapre Brotify. Solo un .exe di [cartella].
     */
    fun installaERiavvia(installatore: File) {
        require(installatore.parentFile?.canonicalFile == cartella.canonicalFile && installatore.name.endsWith(".exe")) {
            "installatore fuori dalla cartella degli aggiornamenti: $installatore"
        }
        diario("lancio l'installatore ${installatore.name} e chiudo")
        lancia(RegoleAggiornamenti.comando(installatore))
        chiudi()
    }

    /** Toglie gli installatori rimasti (decine di MB ciascuno): all'avvio e prima di ogni nuovo download. */
    fun pulisci() {
        cartella.listFiles()?.forEach { f -> if (f.isFile && !f.delete()) diario("non riesco a cancellare ${f.name}: è ancora aperto?") }
    }

    companion object {
        /** Un aggiornatore spento (le prove e le foto che non lo usano): nessuna richiesta, nessun file. */
        fun spento(versione: String) = AggiornatorePc(versione, null, File(System.getProperty("java.io.tmpdir"), "brotify-aggiornamenti-spento"), { 0L }, {})
    }
}

/** Avvia un programma staccato da Brotify: direttamente (nessun cmd /c), uscite buttate, nessuna attesa. */
fun lanciaStaccato(comando: List<String>) {
    ProcessBuilder(comando)
        .directory(File(comando.first()).parentFile)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
}

/** Da dove arrivano gli aggiornamenti e perché (la riga del registro all'avvio). */
data class SceltaSorgente(val sorgente: SorgenteAggiornamenti?, val spiegazione: String)

/**
 * La sorgente degli aggiornamenti: nessuna se il programma non è installato ([installato], cioè brotify.installato
 * della configurazione di Brotify.exe: anteprime e prove non si aggiornano da sole) o se l'[indirizzo] è vuoto; la
 * [cartellaProva] (-Dbrotify.aggiornamenti.prova) solo quando i dati stanno in una cartella di prova; altrimenti GitHub.
 */
fun sceltaSorgente(installato: Boolean, indirizzo: String, cartellaProva: String?, cartellaDati: File): SceltaSorgente = when {
    !installato -> SceltaSorgente(null, "spenti: il programma non è installato (brotify.installato)")
    !cartellaProva.isNullOrBlank() && !eCartellaVera(cartellaDati) ->
        SceltaSorgente(SorgenteCartella(File(cartellaProva)), "dalla cartella di prova $cartellaProva")
    indirizzo.isBlank() -> SceltaSorgente(null, "spenti: nessun indirizzo in questa versione")
    else -> SceltaSorgente(SorgenteGitHub(indirizzo), "da $indirizzo")
}

/**
 * Il programma installato con l'installatore: la proprietà brotify.installato=true che il pacchetto con Java incluso
 * scrive nella configurazione di Brotify.exe (la stessa che sceglie %APPDATA%\Brotify come cartella dei dati).
 */
fun programmaInstallato(proprieta: String? = System.getProperty("brotify.installato")): Boolean = proprieta.toBoolean()

/**
 * L'indirizzo di "releases/latest" scritto dal build nelle risorse (variabile FONOTECA_AGGIORNAMENTI_URL del rilascio,
 * come AGGIORNAMENTI_URL dell'APK); vuoto in locale.
 */
fun indirizzoAggiornamenti(): String = AggiornatorePc::class.java.getResourceAsStream("/brotify-aggiornamenti.properties")
    ?.use { Properties().apply { load(it) }.getProperty("indirizzo") }.orEmpty().trim()

/** L'aggiornatore della finestra: sorgente scelta da [sceltaSorgente], installatori in %LOCALAPPDATA%\Brotify\aggiornamenti. */
fun aggiornatoreDelPc(
    cartellaDati: File, versione: String, leggiUltimo: suspend () -> Long, segnaUltimo: suspend (Long) -> Unit,
    chiudi: () -> Unit, diario: (String) -> Unit,
): AggiornatorePc {
    val scelta = sceltaSorgente(programmaInstallato(), indirizzoAggiornamenti(), System.getProperty("brotify.aggiornamenti.prova"), cartellaDati)
    diario(scelta.spiegazione)
    return AggiornatorePc(versione, scelta.sorgente, File(cartellaCache(), "aggiornamenti"), leggiUltimo, segnaUltimo, chiudi = chiudi, diario = diario)
        .also { if (it.acceso) it.pulisci() }
}
