package it.fonoteca.pc

/**
 * Gli argomenti della riga di comando di Brotify (fase 4). Brotify.exe passa al programma gli argomenti ma non le -D,
 * quindi le proprietà che servono alle prove hanno un argomento gemello: `--dati=<cartella>` (brotify.dati),
 * `--esci-dopo=<secondi>` (brotify.esciDopo), `--motore-grafico=<SOFTWARE_FAST|OPENGL|...>` (skiko.renderApi) e
 * `--aggiornamenti-prova=<cartella>` (brotify.aggiornamenti.prova: la sorgente di prova degli aggiornamenti per Windows
 * Sandbox, che vale solo con i dati in una cartella di prova, sceltaSorgente). Dalla fase 7 `--all-avvio=nascosto|finestra`
 * (brotify.allAvvio): Brotify aperto da Windows all'accensione (AvvioConWindows).
 * [proprieta] sono le proprietà di sistema da impostare prima di tutto il resto (se un argomento si ripete vince
 * l'ultimo); [sconosciuti] gli altri argomenti, che finiscono solo nel registro. [rifiutati] sono quelli che
 * sembrano una cartella dei dati o una -D ma non valgono ("--dati=" vuoto, "--dati", "-Dbrotify.dati=..."): il
 * programma non parte, altrimenti Brotify.exe ripiegherebbe in silenzio sui dati veri.
 */
/** Il modo dell'avvio con Windows (--all-avvio=), solo quando Brotify l'ha aperto Windows all'accensione. */
const val PROPRIETA_ALL_AVVIO = "brotify.allAvvio"

class ArgomentiExe(val proprieta: Map<String, String>, val sconosciuti: List<String>) {
    val rifiutati: List<String> get() = sconosciuti.filter { it.startsWith("--dati") || it.startsWith("-D") }

    /** Aperto da Windows all'accensione con "resta nell'area di notifica": la finestra parte nascosta. */
    val nascostoAllAvvio: Boolean get() = proprieta[PROPRIETA_ALL_AVVIO] == ModoAvvio.NASCOSTO.argomento

    companion object {
        private val GEMELLI = mapOf(
            "--dati=" to "brotify.dati",
            "--esci-dopo=" to "brotify.esciDopo",
            "--motore-grafico=" to RENDER_API,
            "--aggiornamenti-prova=" to "brotify.aggiornamenti.prova",
        AvvioConWindows.ARGOMENTO to PROPRIETA_ALL_AVVIO,
        )

        fun leggi(argomenti: Array<String>): ArgomentiExe {
            val proprieta = mutableMapOf<String, String>()
            val sconosciuti = mutableListOf<String>()
            for (argomento in argomenti) {
                val gemello = GEMELLI.entries.firstOrNull { argomento.startsWith(it.key) }
                val valore = gemello?.let { argomento.removePrefix(it.key).trim() }
                if (gemello == null || valore.isNullOrEmpty()) sconosciuti += argomento else proprieta[gemello.value] = valore
            }
            return ArgomentiExe(proprieta, sconosciuti)
        }
    }
}
