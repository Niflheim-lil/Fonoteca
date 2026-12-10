package it.fonoteca.pc.accesso

import java.net.URI

/**
 * Il canale fra la finestra B (finestra WebView2, processo a parte) e Brotify ([accediConFinestraB]): righe di testo
 * sull'uscita del processo, mai su disco. `TAPPA <testo>` per il diario, `CHIAVE <riga dei cookie>`, `ESITO <tipo> [<testo>]`.
 */
object CanaleB {
    fun tappa(testo: String) = "TAPPA " + testo.replace('\n', ' ').replace('\r', ' ')

    fun esito(e: EsitoAccesso): List<String> = when (e) {
        is EsitoAccesso.ChiaveArrivata -> listOf("CHIAVE ${e.cookie}", "ESITO chiave")
        EsitoAccesso.FinestraChiusa -> listOf("ESITO chiusa")
        EsitoAccesso.TempoScaduto -> listOf("ESITO tempo")
        EsitoAccesso.LetturaFerma -> listOf("ESITO lettura")
        EsitoAccesso.FermoSuYouTube -> listOf("ESITO fermo")
        is EsitoAccesso.Rifiutato -> listOf("ESITO rifiutato ${if (e.pagina) "pagina" else "chiave"}")
        EsitoAccesso.NessunBrowser -> listOf("ESITO nessuno")
        is EsitoAccesso.NonParte -> listOf("ESITO nonparte ${e.motivo}")
        is EsitoAccesso.PaginaRaggiunta -> listOf("ESITO pagina ${e.tappa}")
    }

    /**
     * Le righe della finestra B fino all'esito; le tappe vanno a [diario]. Le righe sconosciute si ignorano e non si
     * mostrano: potrebbero contenere qualunque cosa.
     */
    fun leggi(righe: Sequence<String>, diario: (String) -> Unit): EsitoAccesso {
        var chiave: String? = null
        for (r in righe) {
            when {
                r.startsWith("TAPPA ") -> diario(r.removePrefix("TAPPA "))
                r.startsWith("CHIAVE ") -> chiave = r.removePrefix("CHIAVE ")
                r.startsWith("ESITO ") -> {
                    val resto = r.removePrefix("ESITO ")
                    val testo = resto.substringAfter(' ', "")
                    return when (resto.substringBefore(' ')) {
                        "chiave" -> chiave?.let { EsitoAccesso.ChiaveArrivata(it) } ?: EsitoAccesso.NonParte("chiave annunciata ma non arrivata")
                        "chiusa" -> EsitoAccesso.FinestraChiusa
                        "tempo" -> EsitoAccesso.TempoScaduto
                        "lettura" -> EsitoAccesso.LetturaFerma
                        "fermo" -> EsitoAccesso.FermoSuYouTube
                        "rifiutato" -> EsitoAccesso.Rifiutato(pagina = testo == "pagina")
                        "nessuno" -> EsitoAccesso.NessunBrowser
                        "pagina" -> EsitoAccesso.PaginaRaggiunta(testo)
                        else -> EsitoAccesso.NonParte(testo.ifEmpty { "esito sconosciuto" })
                    }
                }
            }
        }
        return EsitoAccesso.NonParte("la finestra di accesso si è chiusa senza dire com'è andata")
    }
}

/** La pagina di accesso di Google: le prove degli agenti si fermano qui, senza accedere. */
fun paginaGoogle(url: String): Boolean = runCatching { URI(url).host == "accounts.google.com" }.getOrDefault(false)
