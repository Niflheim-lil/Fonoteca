package it.fonoteca.pc.accesso

import java.io.File

/**
 * Una finta finestra B per le prove di [accediConFinestraB]: un processo Java vero che scrive sul canale come la
 * finestra di accesso, senza SWT né WebView2. Argomenti: il profilo, poi il modo: "chiave" (la variabile della porta
 * DevTools come tappa, la chiave inventata, l'esito), "appesa" (una tappa, poi aspetta per sempre: tetto e Indietro),
 * "muta" (esce senza esito). Lascia un file nel profilo, come il browser: dopo si deve cancellare.
 */
fun main(argomenti: Array<String>) {
    File(argomenti[0], "Cookies").writeText("come il browser")
    println(CanaleB.tappa("variabile: ${System.getenv("WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS")}"))
    when (argomenti[1]) {
        "chiave" -> CanaleB.esito(EsitoAccesso.ChiaveArrivata("SAPISID=finestraInventata1; HSID=finestraInventata2")).forEach(::println)
        "appesa" -> { System.out.flush(); Thread.sleep(Long.MAX_VALUE) }
    }
    System.out.flush()
}
