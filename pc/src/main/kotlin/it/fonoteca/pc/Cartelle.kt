package it.fonoteca.pc

import java.io.File

/**
 * La cartella dei dati di Brotify per il PC (database, impostazioni, Home, registro). -Dbrotify.dati (o --dati= di
 * Brotify.exe) vince sempre; poi Brotify installato ([installato]: brotify.installato, scritta solo nella
 * configurazione di Brotify.exe) usa quella vera, %APPDATA%\Brotify; tutto il resto (installDist, prove, run) usa
 * %APPDATA%\Brotify-prova, così una prova dimenticata non tocca la libreria vera.
 */
fun cartellaDati(
    proprieta: String? = System.getProperty("brotify.dati"),
    appData: String? = System.getenv("APPDATA"),
    installato: Boolean = System.getProperty("brotify.installato").toBoolean(),
): File =
    proprieta?.takeIf { it.isNotBlank() }?.let(::File)
        ?: File(appData?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home"), if (installato) "Brotify" else "Brotify-prova")

/**
 * La cartella dei dati veri di Claudio: %APPDATA%\Brotify, oppure qualunque cartella che si chiami Brotify (come per la
 * cache delle copertine). Tutte le altre sono cartelle di prova: lì il socket accetta i comandi di prova e il suono
 * va all'uscita finta.
 */
fun eCartellaVera(dati: File, appData: String? = System.getenv("APPDATA")): Boolean {
    if (dati.name.equals("Brotify", ignoreCase = true)) return true
    val vera = appData?.takeIf { it.isNotBlank() }?.let { File(it, "Brotify") } ?: return false
    return dati.canonicalFile.path.equals(vera.canonicalFile.path, ignoreCase = true)
}

/** Le cose che si possono rifare (copertine), in %LOCALAPPDATA%\Brotify accanto a FFmpeg: non vanno nella copia dei dati. */
fun cartellaCache(localAppData: String? = System.getenv("LOCALAPPDATA")): File =
    File(localAppData?.takeIf { it.isNotBlank() } ?: System.getProperty("java.io.tmpdir"), "Brotify")

/**
 * La cache delle copertine per la cartella [dati]: "copertine" per quella vera (%APPDATA%\Brotify), "copertine-prova"
 * per tutte le altre. Un'anteprima con i dati veri e una prova possono girare insieme, e due processi non devono
 * scrivere la stessa cache su disco di Coil (il suo journal non regge due scrittori).
 */
fun cartellaCopertine(dati: File, cache: File = cartellaCache()): File =
    File(cache, if (dati.name.equals("Brotify", ignoreCase = true)) "copertine" else "copertine-prova")

/**
 * Le copertine in PNG per i controlli multimediali di Windows, accanto a quelle di Coil ("copertine-windows",
 * "copertine-prova-windows"): il disinstallatore deve toglierle insieme alle altre (InstallatoreTest).
 */
fun cartellaCopertineWindows(dati: File, cache: File = cartellaCache()): File =
    cartellaCopertine(dati, cache).let { File(it.parentFile, it.name + "-windows") }
