package it.fonoteca.pc

import com.sun.jna.WString
import com.sun.jna.platform.win32.Shell32

/**
 * L'AppUserModelID di Brotify (fase 4): una parola, senza spazi né versione, come chiede Microsoft; è anche quello del
 * collegamento nel menu Start che mette l'installatore (pc/installatore/brotify.iss).
 */
const val ID_APP_WINDOWS = "Brotify"

/**
 * Dà a questo processo l'identità di Brotify per Windows, prima di qualunque finestra: il riquadro del volume e la barra
 * delle applicazioni mostrano Brotify invece di java.exe, anche nelle anteprime senza collegamento. Restituisce null
 * se riuscito (o fuori da Windows), altrimenti il motivo da scrivere nel registro.
 */
fun impostaIdentitaWindows(): String? {
    if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
    return runCatching { Shell32.INSTANCE.SetCurrentProcessExplicitAppUserModelID(WString(ID_APP_WINDOWS)).toInt() }
        .fold({ if (it == 0) null else "HRESULT 0x%08X".format(it) }, { it.toString() })
}
