package it.fonoteca.ui.account

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import it.fonoteca.account.Account
import it.fonoteca.sorgenti.AccountYtm
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.tema.LocalTema
import kotlinx.coroutines.launch

/**
 * Accesso a YouTube Music (compito 18): la pagina di accesso di Google dentro l'app. Appena si arriva su
 * music.youtube.com si prendono i cookie, si salvano cifrati e si cancellano dal browser interno.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SchermataAccesso() {
    val tema = LocalTema.current
    val ctx = LocalContext.current
    val nav = LocalNavigazione.current
    val ambito = rememberCoroutineScope()
    var messaggio by remember { mutableStateOf<String?>(null) }
    var inCorso by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Accedi a YouTube Music", style = tema.stileTitolo(22.sp))
            Text(messaggio ?: "Accedi con il tuo account Google: Fonoteca vedrà le tue playlist e i brani che ti piacciono. " +
                "Google può scrivere \"YouTube\": è normale, YouTube Music usa lo stesso account. " +
                "La password la vede solo Google; sul telefono resta una chiave di accesso cifrata, che puoi cancellare quando vuoi.",
                style = tema.stileTesto(13.sp, FontWeight.Normal, tema.colori.testoTenue), modifier = Modifier.padding(vertical = 6.dp))
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { c ->
                Account.dimenticaBrowser()
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        // Finito l'accesso Google può riportare su www o m.youtube.com invece che su YouTube Music
                        // (bug della 0.6.0): i cookie valgono per tutto .youtube.com, quindi basta una pagina di YouTube.
                        fun controlla(url: String?) {
                            if (inCorso || !AccountYtm.paginaYouTube(url)) return
                            val cookie = CookieManager.getInstance().getCookie(AccountYtm.ORIGINE)
                            if (!AccountYtm.valido(cookie)) return
                            inCorso = true
                            messaggio = "Collego l'account…"
                            ambito.launch {
                                if (Account.collega(ctx, cookie!!)) nav.indietro()
                                else { inCorso = false; messaggio = "Non sono riuscito a collegare l'account. Riprova, oppure tocca indietro." }
                            }
                        }
                        override fun onPageFinished(v: WebView, url: String?) = controlla(url)
                        // YouTube cambia pagina anche senza ricaricarla: si controlla anche lì.
                        override fun doUpdateVisitedHistory(v: WebView, url: String?, ricarica: Boolean) = controlla(url)
                        // Gli inviti ad aprire l'app di YouTube o il Play Store non devono portare fuori dall'accesso.
                        override fun shouldOverrideUrlLoading(v: WebView, r: android.webkit.WebResourceRequest) =
                            !AccountYtm.navigazioneConsentita(r.url.toString())
                    }
                    loadUrl(AccountYtm.INDIRIZZO_ACCESSO)
                }
            },
            onRelease = { it.stopLoading(); it.destroy() },
        )
    }
}
