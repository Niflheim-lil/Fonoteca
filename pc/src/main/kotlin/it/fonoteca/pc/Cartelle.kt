package it.fonoteca.pc

import java.io.File

/**
 * La cartella dei dati di Brotify per il PC (database, impostazioni, Home, registro). Senza -Dbrotify.dati è
 * %APPDATA%\Brotify-prova, mai %APPDATA%\Brotify: quella vera la sceglie solo chi avvia le anteprime di Claudio,
 * così una prova dimenticata non tocca la libreria vera.
 */
fun cartellaDati(proprieta: String? = System.getProperty("brotify.dati"), appData: String? = System.getenv("APPDATA")): File =
    proprieta?.takeIf { it.isNotBlank() }?.let(::File)
        ?: File(appData?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home"), "Brotify-prova")

/** Le cose che si possono rifare (copertine), in %LOCALAPPDATA%\Brotify accanto a FFmpeg: non vanno nella copia dei dati. */
fun cartellaCache(localAppData: String? = System.getenv("LOCALAPPDATA")): File =
    File(localAppData?.takeIf { it.isNotBlank() } ?: System.getProperty("java.io.tmpdir"), "Brotify")
