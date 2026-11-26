package it.fonoteca.ui.account

import it.fonoteca.Marchio
import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import it.fonoteca.account.Account
import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.player.AzioneTesto
import it.fonoteca.ui.tema.LocalTema
import it.fonoteca.ui.tema.Pannello
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Accesso a YouTube Music (compito 18): la pagina di accesso di Google dentro l'app. Appena YouTube ha la chiave
 * di accesso (cookie SAPISID) si prendono i cookie, si provano con YouTube Music, si salvano cifrati e si cancellano
 * dal browser interno.
 *
 * 26/11, riscontro di Claudio sulla 0.6.x: "ti porta su YouTube e resta bloccato con YouTube aperto". Due casi:
 * Google riporta su YouTube senza che YouTube abbia ancora la chiave (allora l'app ripassa da sola dall'accesso di
 * YouTube Music, che con la sessione Google già aperta si completa senza chiedere nulla), oppure la verifica
 * dell'account non riusciva e l'errore restava scritto in piccolo sopra la pagina. Ora: controllo anche a tempo (non
 * solo a fine pagina), un riquadro chiaro con "Riprova", e il diario del tentativo nelle Impostazioni.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SchermataAccesso() {
    val tema = LocalTema.current
    val ctx = LocalContext.current
    val nav = LocalNavigazione.current
    val ambito = rememberCoroutineScope()
    var stato by remember { mutableStateOf("Accedi con il tuo account Google: ${Marchio.NOME} vedrà le tue playlist e i brani che ti piacciono. " +
        "Google può scrivere \"YouTube\": è normale, YouTube Music usa lo stesso account. " +
        "La password la vede solo Google; sul telefono resta una chiave di accesso cifrata, che puoi cancellare quando vuoi.") }
    var errore by remember { mutableStateOf<String?>(null) }
    var inCorso by remember { mutableStateOf(false) }
    var vista by remember { mutableStateOf<WebView?>(null) }
    var ripassato by remember { mutableStateOf(false) }
    var ultimoUrl by remember { mutableStateOf<String?>(null) }

    fun ricomincia() {
        errore = null; inCorso = false; ripassato = false
        Account.nuovoTentativo(); Account.tappa("ricomincio")
        vista?.loadUrl(AccountYtm.INDIRIZZO_ACCESSO)
    }

    /** Il cuore: se siamo su YouTube e c'è la chiave, si collega; se manca, si ripassa una volta dall'accesso. */
    fun controlla(url: String?) {
        if (inCorso || errore != null || !AccountYtm.paginaYouTube(url)) return
        val cookie = CookieManager.getInstance().getCookie(AccountYtm.ORIGINE)
        if (!AccountYtm.valido(cookie)) {
            Account.tappa("su YouTube senza chiave")
            return
        }
        inCorso = true
        stato = "Collego l'account…"
        Account.tappa("chiave trovata, verifico con YouTube Music")
        ambito.launch {
            val motivo = Account.collega(ctx, cookie!!)
            Account.tappa(if (motivo == null) "collegato" else "non collegato: $motivo")
            Account.salvaDiario(ctx)
            if (motivo == null) nav.indietro()
            else { inCorso = false; errore = motivo }
        }
    }

    // Controllo a tempo: alcune pagine di YouTube non avvisano quando hanno finito. Se dopo qualche secondo su YouTube
    // la chiave non c'è, si ripassa (una volta) dall'accesso di YouTube Music, che completa la sessione.
    LaunchedEffect(Unit) {
        var suYouTubeDa = 0
        while (true) {
            delay(1500)
            val url = ultimoUrl
            if (AccountYtm.paginaYouTube(url) && !inCorso && errore == null) {
                controlla(url)
                suYouTubeDa++
                if (!inCorso && suYouTubeDa >= 3) {
                    if (!ripassato) {
                        ripassato = true; suYouTubeDa = 0
                        stato = "Completo l'accesso a YouTube Music…"
                        Account.tappa("ripasso dall'accesso di YouTube Music")
                        vista?.loadUrl(AccountYtm.INDIRIZZO_ACCESSO)
                    } else if (suYouTubeDa >= 4) {
                        errore = "Google ha aperto YouTube, ma senza l'accesso al tuo account. Riprova: se succede ancora, " +
                            "manda a Claudio una schermata di Impostazioni → Account → «Ultimo tentativo»."
                        Account.tappa("fermo su YouTube senza chiave")
                        Account.salvaDiario(ctx)
                    }
                }
            } else suYouTubeDa = 0
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("Accedi a YouTube Music", style = tema.stileTitolo(22.sp))
                Text(stato, style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 6.dp))
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { c ->
                    Account.dimenticaBrowser()
                    Account.nuovoTentativo()
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(v: WebView, url: String?, icona: android.graphics.Bitmap?) {
                                ultimoUrl = url; Account.tappa(tappa(url))
                            }
                            override fun onPageFinished(v: WebView, url: String?) { ultimoUrl = url; controlla(url) }
                            // YouTube cambia pagina anche senza ricaricarla: si controlla anche lì.
                            override fun doUpdateVisitedHistory(v: WebView, url: String?, ricarica: Boolean) { ultimoUrl = url; controlla(url) }
                            // Gli inviti ad aprire l'app di YouTube o il Play Store non devono portare fuori dall'accesso.
                            override fun shouldOverrideUrlLoading(v: WebView, r: android.webkit.WebResourceRequest): Boolean {
                                val consentita = AccountYtm.navigazioneConsentita(r.url.toString())
                                if (!consentita) Account.tappa("bloccato invito: ${r.url.scheme}")
                                return !consentita
                            }
                        }
                        vista = this
                        Account.tappa("apro l'accesso di Google")
                        loadUrl(AccountYtm.INDIRIZZO_ACCESSO)
                    }
                },
                onRelease = { Account.salvaDiario(ctx); it.stopLoading(); it.destroy(); vista = null },
            )
        }
        // L'errore non resta più in piccolo sopra la pagina: un riquadro chiaro, con cosa fare.
        errore?.let { e ->
            Box(Modifier.fillMaxSize().background(tema.colori.fondo.copy(alpha = 0.82f)), contentAlignment = Alignment.Center) {
                Pannello(Modifier.padding(24.dp).fillMaxWidth()) {
                    Column(Modifier.padding(18.dp)) {
                        Text("Accesso non completato", style = tema.stileTitolo(20.sp))
                        Text(e, style = tema.stileTesto(14.sp), modifier = Modifier.padding(vertical = 8.dp))
                        Row(Modifier.offset(x = (-8).dp)) {
                            AzioneTesto("Riprova") { ricomincia() }
                            AzioneTesto("Indietro") { nav.indietro() }
                        }
                    }
                }
            }
        }
    }
}

/** Una tappa del diario: solo host e percorso, mai i parametri (ci possono essere dati dell'accesso). */
private fun tappa(url: String?): String {
    val u = url?.let { runCatching { java.net.URI(it) }.getOrNull() } ?: return "pagina sconosciuta"
    val chiave = if (AccountYtm.paginaYouTube(url)) {
        if (AccountYtm.valido(CookieManager.getInstance().getCookie(AccountYtm.ORIGINE))) " (chiave: sì)" else " (chiave: no)"
    } else ""
    return "${u.host}${u.path.orEmpty().take(40)}$chiave"
}
