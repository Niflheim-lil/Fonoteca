package it.fonoteca.pc

import it.fonoteca.Registro
import it.fonoteca.pc.allineamento.StatoAllineamentoPc
import it.fonoteca.pc.multimedia.TastoMedia
import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.ui.Scheda
import java.io.File

/** Ciò che la finestra sa fare su richiesta del socket; i metodi chiamati da fuori si spostano da soli sul thread dell'interfaccia. */
interface AzioniFinestra {
    /** Finestra visibile, non ridotta a icona, in primo piano. */
    fun mostra()
    fun stato(): StatoFinestra
    /** Chiusura ordinata dell'applicazione (la stessa della X). */
    fun esci()
    fun scegliScheda(scheda: Scheda)
    /** Apre o chiude la vista In ascolto (come il clic sulla barra o F11, che da sé non si preme dal socket). */
    fun inAscolto(apri: Boolean)
    /**
     * Porta la finestra a [larghezza] x [altezza] dp (non più ingrandita), per provare i layout dal socket. È la misura
     * esterna, con bordi e barra del titolo: il layout si sceglie sul contenuto, più piccolo (circa 16 dp in larghezza e
     * 39 in altezza su Windows), quindi vicino a una soglia la finestra e il layout riportato da STATO possono differire.
     */
    fun misura(larghezza: Int, altezza: Int)
    /** Come "Salva una copia" delle Impostazioni, nel [file] dato invece che con la finestra di scelta. */
    fun salvaCopia(file: File): EsitoCopia
    /** Come "Ripristina" delle Impostazioni, dal [file] dato invece che con la finestra di scelta. */
    fun ripristinaCopia(file: File): EsitoCopia
    /**
     * Suona [cosa]: una chiave ("yt:<id>", "sc:<indirizzo>", dal database se c'è) o il percorso di un file del PC; vuoto
     * riprende il brano in pausa. "<chiave> <file>" suona il brano della chiave servito dal file invece che dalla rete:
     * un brano della libreria di prova entra così in coda salvata e cronologia senza richieste (i file da soli no, non
     * sono brani della libreria). Risponde "OK" o "ERRORE <motivo>".
     */
    fun suona(cosa: String): String
    /** Mette [cosa] (come per [suona], vuoto escluso) in fondo alla coda, come "In coda" del menu di un brano. */
    fun inCoda(cosa: String): String
    /** I secondi di "Passaggio tra i brani" (Impostazioni, Audio; 0 = senza pause), salvati come li salva la pagina. */
    fun dissolvenza(secondi: Int)
    /** Mette in pausa (se suona). */
    fun pausa()
    /** Riduce la finestra a icona (come il tasto della barra del titolo); MOSTRA la riporta su. */
    fun riduci()
    /** Nasconde la finestra nell'area di notifica, come la X con "Chiudi nell'area di notifica"; MOSTRA la riporta su. */
    fun nascondi()
    /** Porta la finestra a schermo intero o la riporta com'era (F11 lo fa insieme alla vista In ascolto). */
    fun schermoIntero(attivo: Boolean)
    /** Un tasto multimediale, per la stessa strada di quelli veri (si annota come ultimo tasto ricevuto). */
    fun tastoMedia(t: TastoMedia)
    /** Come la scelta "Prendi i tasti multimediali" delle Impostazioni. */
    fun prendiTasti(acceso: Boolean)
}

/**
 * Lo stato della finestra per la prova di fumo: misura esterna della finestra in dp (non quella del contenuto, su cui
 * si decide il layout), layout attivo (striscia, colonna, icone,
 * barra, largo; null prima del primo disegno), linguetta del pannello in vista (null se chiuso o nascosto), vista In
 * ascolto aperta, scheda attiva, pagine aperte, titolo del brano in ascolto e titoli della coda, brani conosciuti,
 * playlist e ascolti in cronologia della libreria (null se non letti). Del lettore (null senza suono): posizione in ms, in pausa, in caricamento e livello medio
 * dell'uscita nell'ultimo secondo in dBFS (-120 senza suono), per ascoltare senza casse. Della finestra: se è ferma
 * (ridotta a icona o nascosta, sfondi e animazioni fermi) e i fotogrammi disegnati dall'avvio, per provare che ferma
 * non ne disegna. Dalla W11: finestra visibile o nascosta nell'area di notifica, puntina "sempre in primo piano",
 * "Chiudi nell'area di notifica", posizione [x], [y] in dp, [posizione] (libera, ingrandita, schermo intero) e Testo
 * staccato accanto al pannello. Dalla W12a i tasti multimediali: [smtc] (Windows ha la sessione di Brotify),
 * [tastiPresi] (la scelta è accesa e almeno un tasto è registrato) e [ultimoTasto] ("successivo (windows)"). Dalla W13
 * il suono fra un brano e l'altro: [successivoPronto] (l'indirizzo del successivo è già pronto, Successivo costa solo
 * l'apertura di FFmpeg), [incrocio] (due brani suonano insieme) e [aperturaMs] (ms dall'ultimo play, Successivo o tocco
 * al primo suono del brano). Dalle correzioni della W15 [tabella]: i brani in tabella (la finestra è larga almeno 880 dp).
 * Dalla W15b [pannelloAccanto]: il pannello, se aperto, sta accanto al contenuto e non a tutta pagina (la stessa soglia).
 * Dalla Z6 (fase 5) [allineamento]: ricerca e telefoni abbinati, più l'impronta del motore; i due campi compaiono solo
 * quando lo stato c'è (nella finestra vera sempre).
 */
data class StatoFinestra(
    val larghezza: Int,
    val altezza: Int,
    val scheda: String,
    val pagine: List<String>,
    val layout: String? = null,
    val pannello: String? = null,
    val inAscolto: Boolean = false,
    val brano: String? = null,
    val coda: List<String> = emptyList(),
    val libreria: NumeriLibreria? = null,
    val posizioneMs: Long? = null,
    val inPausa: Boolean? = null,
    val inCaricamento: Boolean? = null,
    val livelloDb: Double? = null,
    val ferma: Boolean? = null,
    val fotogrammi: Long? = null,
    val visibile: Boolean? = null,
    val sempreInPrimoPiano: Boolean? = null,
    val chiudiNelVassoio: Boolean? = null,
    val x: Int? = null,
    val y: Int? = null,
    val posizione: String? = null,
    val testoAccanto: Boolean? = null,
    val smtc: Boolean? = null,
    val tastiPresi: Boolean? = null,
    val ultimoTasto: String? = null,
    val successivoPronto: Boolean? = null,
    val incrocio: Boolean? = null,
    val aperturaMs: Long? = null,
    val tabella: Boolean? = null,
    val pannelloAccanto: Boolean? = null,
    val allineamento: StatoAllineamentoPc? = null,
) {
    fun json(): String = buildString {
        append("{\"larghezza\":").append(larghezza).append(",\"altezza\":").append(altezza)
        append(",\"layout\":").append(layout?.let { testoJson(it) } ?: "null")
        append(",\"pannello\":").append(pannello?.let { testoJson(it) } ?: "null")
        append(",\"inAscolto\":").append(inAscolto)
        append(",\"scheda\":").append(testoJson(scheda))
        append(",\"pagine\":").append(pagine.joinToString(",", "[", "]") { testoJson(it) })
        append(",\"brano\":").append(brano?.let { testoJson(it) } ?: "null")
        append(",\"coda\":").append(coda.joinToString(",", "[", "]") { testoJson(it) })
        append(",\"libreria\":").append(libreria?.let { "{\"brani\":${it.brani},\"playlist\":${it.playlist},\"ascolti\":${it.ascolti}}" } ?: "null")
        append(",\"posizioneMs\":").append(posizioneMs ?: "null")
        append(",\"inPausa\":").append(inPausa ?: "null")
        append(",\"inCaricamento\":").append(inCaricamento ?: "null")
        append(",\"livelloDb\":").append(livelloDb?.let { "%.1f".format(java.util.Locale.ROOT, it) } ?: "null")
        append(",\"ferma\":").append(ferma ?: "null")
        append(",\"fotogrammi\":").append(fotogrammi ?: "null")
        append(",\"visibile\":").append(visibile ?: "null")
        append(",\"sempreInPrimoPiano\":").append(sempreInPrimoPiano ?: "null")
        append(",\"chiudiNelVassoio\":").append(chiudiNelVassoio ?: "null")
        append(",\"x\":").append(x ?: "null")
        append(",\"y\":").append(y ?: "null")
        append(",\"posizione\":").append(posizione?.let { testoJson(it) } ?: "null")
        append(",\"testoAccanto\":").append(testoAccanto ?: "null")
        append(",\"smtc\":").append(smtc ?: "null")
        append(",\"tastiPresi\":").append(tastiPresi ?: "null")
        append(",\"ultimoTasto\":").append(ultimoTasto?.let { testoJson(it) } ?: "null")
        append(",\"successivoPronto\":").append(successivoPronto ?: "null")
        append(",\"incrocio\":").append(incrocio ?: "null")
        append(",\"aperturaMs\":").append(aperturaMs ?: "null")
        append(",\"tabella\":").append(tabella ?: "null")
        append(",\"pannelloAccanto\":").append(pannelloAccanto ?: "null")
        allineamento?.let {
            append(",\"allineamento\":").append(it.json())
            append(",\"impronta\":").append(testoJson(it.impronta))
        }
        append('}')
    }

    private fun testoJson(s: String) = buildString {
        append('"')
        s.forEach {
            when {
                it == '"' -> append("\\\"")
                it == '\\' -> append("\\\\")
                it < ' ' -> append("\\u%04x".format(it.code))
                else -> append(it)
            }
        }
        append('"')
    }
}

/**
 * I comandi del socket, una riga ciascuno e una riga di risposta. MOSTRA c'è sempre. STATO, ESCI, SCHEDA
 * (home|cerca|libreria), IN_ASCOLTO apri|chiudi (la vista In ascolto; nella striscia non si apre), MISURA <larghezza> <altezza> (dp), SALVA <file> e RIPRISTINA <file> (la copia di sicurezza
 * senza la finestra di scelta; risposta "OK <esito>" o "ERRORE <esito>"), SUONA <chiave o file> (vuoto: riprende;
 * "SUONA <chiave> <file>": il brano della chiave servito dal file), RIDUCI (la finestra a icona, per provare che
 * ferma non disegna), NASCONDI (nell'area di notifica, come la X con l'impostazione accesa: si prova il vassoio senza
 * clic), SCHERMO_INTERO apri|chiudi, PAUSA (ascolto senza casse: nelle cartelle di prova il suono va all'uscita finta,
 * STATO ne dà il livello), TASTO_MEDIA play|pausa|playpausa|successivo|precedente|stop (un tasto multimediale per la
 * stessa strada di quelli veri, senza tastiera), PRENDI_TASTI si|no (la scelta delle Impostazioni), IN_CODA <chiave o
 * file> e DISSOLVENZA <secondi da 0 a 10> (per provare incroci e Successivo senza clic, W13), RIFIUTO_YTM (come una
 * risposta 401 di YouTube Music ai cookie dell'account, senza nessuna richiesta: l'account diventa da ricollegare)
 * solo nelle cartelle di prova, cioè diverse da %APPDATA%\Brotify: nella cartella vera nessuno può spegnere, spostare o
 * ridimensionare la finestra di Claudio, né toccarne la libreria o la musica, da fuori. Separati dal socket per poterli
 * provare uno per uno. STATO aggiunge lo stato dell'[allineamento] con i telefoni (fase 5), se c'è. ALLINEA <azione>
 * (Z9, [ProvaAllineamentoPc]) fa sul PC le azioni della prova con due istanze.
 */
class Comandi(
    private val azioni: AzioniFinestra,
    dati: File,
    appData: String? = System.getenv("APPDATA"),
    private val provaAllineamento: ((String) -> String)? = null,
    private val allineamento: () -> StatoAllineamentoPc? = { null },
) {
    private val consentitoDiProva = !eCartellaVera(dati, appData)

    fun esegui(riga: String): String {
        val parti = riga.trim().split(' ', limit = 2)
        val nome = parti[0].uppercase()
        val argomento = parti.getOrNull(1)?.trim().orEmpty()
        if (nome == "MOSTRA") return tenta { Registro.i("Brotify", "MOSTRA ricevuto"); azioni.mostra(); "OK" }
        if (nome !in COMANDI_DI_PROVA) return "ERRORE comando sconosciuto"
        if (!consentitoDiProva) return "ERRORE solo nelle cartelle di prova"
        return when (nome) {
            "STATO" -> tenta { azioni.stato().copy(allineamento = allineamento()).json() }
            "ESCI" -> tenta { azioni.esci(); "OK" }
            "MISURA" -> {
                val parti = argomento.split(' ').filter { it.isNotBlank() }
                val numeri = parti.mapNotNull { p -> p.toIntOrNull()?.takeIf { it in MISURE_AMMESSE } }
                if (parti.size != 2 || numeri.size != 2) {
                    return "ERRORE uso: MISURA <larghezza> <altezza> in dp, fra ${MISURE_AMMESSE.first} e ${MISURE_AMMESSE.last}"
                }
                tenta { azioni.misura(numeri[0], numeri[1]); "OK" }
            }
            "IN_ASCOLTO" -> {
                val apri = when (argomento.lowercase()) { "apri" -> true; "chiudi" -> false; else -> return "ERRORE uso: IN_ASCOLTO apri|chiudi" }
                tenta { azioni.inAscolto(apri); "OK" }
            }
            "SUONA" -> tenta { azioni.suona(argomento.removeSurrounding("\"").trim()) }
            "IN_CODA" -> {
                val cosa = argomento.removeSurrounding("\"").trim()
                if (cosa.isEmpty()) return "ERRORE uso: IN_CODA <chiave o file>"
                tenta { azioni.inCoda(cosa) }
            }
            "DISSOLVENZA" -> {
                val secondi = argomento.toIntOrNull()?.takeIf { it in 0..10 } ?: return "ERRORE uso: DISSOLVENZA <secondi da 0 a 10>"
                tenta { azioni.dissolvenza(secondi); "OK" }
            }
            "PAUSA" -> tenta { azioni.pausa(); "OK" }
            "RIFIUTO_YTM" -> tenta { AccountYtm.alRifiuto?.invoke(); "OK" }
            "ALLINEA" -> {
                val prova = provaAllineamento ?: return "ERRORE allineamento non disponibile"
                if (argomento.isEmpty()) return "ERRORE uso: ALLINEA <azione> [argomento]"
                tenta { prova(argomento).replace('\n', ' ') }
            }
            "RIDUCI" -> tenta { azioni.riduci(); "OK" }
            "NASCONDI" -> tenta { azioni.nascondi(); "OK" }
            "SCHERMO_INTERO" -> {
                val attivo = when (argomento.lowercase()) { "apri" -> true; "chiudi" -> false; else -> return "ERRORE uso: SCHERMO_INTERO apri|chiudi" }
                tenta { azioni.schermoIntero(attivo); "OK" }
            }
            "TASTO_MEDIA" -> {
                val tasto = TastoMedia.da(argomento) ?: return "ERRORE uso: TASTO_MEDIA ${TastoMedia.entries.joinToString("|") { it.parola }}"
                tenta { azioni.tastoMedia(tasto); "OK" }
            }
            "PRENDI_TASTI" -> {
                val acceso = when (argomento.lowercase()) { "si", "sì" -> true; "no" -> false; else -> return "ERRORE uso: PRENDI_TASTI si|no" }
                tenta { azioni.prendiTasti(acceso); "OK" }
            }
            "SALVA", "RIPRISTINA" -> {
                // Il percorso è il resto della riga, spazi compresi; le virgolette intorno si tolgono.
                val percorso = argomento.removeSurrounding("\"").trim()
                if (percorso.isEmpty()) return "ERRORE uso: $nome <percorso del file>"
                tenta {
                    val esito = if (nome == "SALVA") azioni.salvaCopia(File(percorso)) else azioni.ripristinaCopia(File(percorso))
                    (if (esito.riuscita) "OK " else "ERRORE ") + esito.testo.replace('\n', ' ')
                }
            }
            else -> {
                val scheda = Scheda.entries.firstOrNull { it.name.equals(argomento, ignoreCase = true) }
                    ?: return "ERRORE scheda sconosciuta"
                tenta { azioni.scegliScheda(scheda); "OK" }
            }
        }
    }

    private fun tenta(azione: () -> String) = try { azione() } catch (e: Exception) { "ERRORE ${e::class.simpleName}: ${e.message}" }

    private companion object {
        val COMANDI_DI_PROVA = setOf("STATO", "ESCI", "SCHEDA", "IN_ASCOLTO", "MISURA", "SALVA", "RIPRISTINA", "SUONA", "PAUSA", "RIDUCI", "NASCONDI",
            "SCHERMO_INTERO", "TASTO_MEDIA", "PRENDI_TASTI", "IN_CODA", "DISSOLVENZA", "RIFIUTO_YTM", "ALLINEA")

        /** Dalla finestra più piccola che Windows lascia fare a uno schermo 8K. */
        val MISURE_AMMESSE = 100..8000
    }
}

/** brotify.esciDopo=<secondi>: la chiusura automatica per la prova di fumo; null se manca o non è un numero positivo. */
fun esciDopoSecondi(proprieta: String? = System.getProperty("brotify.esciDopo")): Long? =
    proprieta?.trim()?.toLongOrNull()?.takeIf { it > 0 }
