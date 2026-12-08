package it.fonoteca.dati

import it.fonoteca.Registro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Perché si fa una copia automatica (piano della fase 5, 2.6): i momenti rischiosi dell'allineamento. Il [codice] sta
 * nel nome del file e non si cambia mai.
 */
enum class MotivoCopia(val codice: String) {
    /** Prima della prima unione con un dispositivo (la chiama la Z4 su tutti e due i dispositivi). */
    PRIMA_UNIONE("prima-unione"),

    /** Prima di applicare un allineamento che fa scattare il freno (la chiama la Z4). */
    FRENO("freno"),

    /** Prima di "Torna a questa copia": quello che c'è adesso, per poterci tornare ([CopieAutomatiche.tornaAQuesta]). */
    TORNA("torna"),
}

/** Una copia automatica già salvata: [quando] è il momento in cui è stata fatta, in millisecondi dal 1970. */
data class CopiaAutomatica(val file: File, val quando: Long, val motivo: MotivoCopia)

/**
 * Le copie automatiche della libreria (piano della fase 5, 2.6): copie di sicurezza normali ([Copia]) in
 * `copie-allineamento` nella cartella dei dati dell'app, sul telefono e sul PC. Si tengono le ultime [TENUTE]; il nome
 * dice quando e perché: `copia-2026-12-08-153045-123-prima-unione.json` (ora UTC, millisecondi compresi, così l'ordine
 * dei nomi è l'ordine del tempo anche quando cambia l'ora legale).
 *
 * Le chiamano la Z4 (prima unione, freno) e la Z8 (elenco e "Torna a questa copia"); qui non c'è schermata. Una copia
 * automatica è una copia di sicurezza vera: contiene la libreria e non contiene mai abbinamenti né chiavi.
 *
 * [adesso] si passa dalle prove; [versioneApp] finisce nella copia come nel resto delle copie.
 */
class CopieAutomatiche(
    private val cartellaDati: File,
    private val versioneApp: String,
    private val adesso: () -> Long = System::currentTimeMillis,
) {
    val cartella: File get() = File(cartellaDati, CARTELLA)

    /**
     * Salva la copia della libreria di adesso e toglie le più vecchie oltre le ultime [TENUTE]. La copia nuova non si
     * toglie mai, anche se l'orologio è tornato indietro. Se non riesce a scrivere, lancia l'eccezione: chi chiama non
     * deve procedere con l'operazione rischiosa.
     */
    suspend fun fai(db: FonotecaDb, motivo: MotivoCopia): CopiaAutomatica = withContext(Dispatchers.IO) {
        val testo = Copia.esporta(db, versioneApp, cartellaDati)
        cartella.mkdirs()
        cartella.listFiles { f -> f.name.endsWith(PARZIALE) }?.forEach { it.delete() }
        // Due copie nello stesso millisecondo: la seconda prende il millisecondo dopo, il nome resta unico e in ordine.
        var quando = adesso()
        while (File(cartella, nome(quando, motivo)).exists()) quando++
        val file = File(cartella, nome(quando, motivo))
        val parziale = File(cartella, file.name + PARZIALE)
        // Scritta e sincronizzata sul disco prima della rinomina: dopo uno spegnimento non resta una copia troncata.
        FileOutputStream(parziale).use { it.write(testo.toByteArray()); it.fd.sync() }
        check(parziale.renameTo(file)) { "Copia automatica non salvata" }
        val nuova = CopiaAutomatica(file, quando, motivo)
        elenco().filter { it.file != file }.drop(TENUTE - 1).forEach { vecchia ->
            if (!vecchia.file.delete()) Registro.w("Copia", "Copia automatica vecchia non tolta: ${vecchia.file.name}")
        }
        nuova
    }

    /** Le copie che ci sono, dalla più recente: per l'elenco "Copie automatiche" della Z8. I file con un altro nome si ignorano. */
    fun elenco(): List<CopiaAutomatica> = cartella.listFiles().orEmpty().mapNotNull(::leggiNome)
        .sortedWith(compareByDescending<CopiaAutomatica> { it.quando }.thenByDescending { it.file.name })

    /**
     * "Torna a questa copia": prima salva una copia di quello che c'è adesso ([MotivoCopia.TORNA]), poi sostituisce la
     * libreria con [copia] in una sola transazione ([Copia.tornaAQuesta]: se non riesce la libreria resta intatta).
     * La copia scelta si legge prima di salvare quella nuova, così non può essere tolta dalle ultime [TENUTE]. Solo senza
     * abbinamenti attivi: lo decide chi chiama.
     */
    suspend fun tornaAQuesta(db: FonotecaDb, copia: CopiaAutomatica): EsitoRipristino {
        val testo = runCatching { withContext(Dispatchers.IO) { copia.file.readText() } }.getOrElse {
            return EsitoRipristino.FileNonValido("La copia non si legge più: non è cambiato niente.")
        }
        if (Copia.leggi(testo).first == null) return EsitoRipristino.FileNonValido("La copia non è leggibile: non è cambiato niente.")
        runCatching { fai(db, MotivoCopia.TORNA) }.onFailure {
            Registro.w("Copia", "Copia di sicurezza prima del ritorno non salvata", it)
            return EsitoRipristino.FileNonValido("Non riesco a salvare una copia di quello che c'è adesso: non è cambiato niente.")
        }
        return Copia.tornaAQuesta(db, testo, cartellaDati)
    }

    private fun nome(quando: Long, motivo: MotivoCopia): String {
        val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(quando), ZoneOffset.UTC)
        return "copia-%04d-%02d-%02d-%02d%02d%02d-%03d-%s.json".format(
            t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second, t.nano / 1_000_000, motivo.codice,
        )
    }

    private fun leggiNome(file: File): CopiaAutomatica? {
        val m = NOME.matchEntire(file.name) ?: return null
        val motivo = MotivoCopia.entries.firstOrNull { it.codice == m.groupValues[8] } ?: return null
        val n = m.groupValues.subList(1, 8).map { it.toInt() }
        val quando = runCatching {
            LocalDateTime.of(n[0], n[1], n[2], n[3], n[4], n[5], n[6] * 1_000_000).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull() ?: return null
        return CopiaAutomatica(file, quando, motivo)
    }

    companion object {
        /** La cartella delle copie automatiche dentro la cartella dei dati. */
        const val CARTELLA = "copie-allineamento"

        /** Quante copie automatiche si tengono. */
        const val TENUTE = 5

        private const val PARZIALE = ".parziale"
        private val NOME = Regex("""copia-(\d{4})-(\d{2})-(\d{2})-(\d{2})(\d{2})(\d{2})-(\d{3})-([a-z-]+)\.json""")
    }
}
