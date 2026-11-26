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
                        override fun onPageFinished(v: WebView, url: String?) {
                            if (inCorso || url?.startsWith(AccountYtm.ORIGINE) != true) return
                            val cookie = CookieManager.getInstance().getCookie(AccountYtm.ORIGINE)
                            if (!AccountYtm.valido(cookie)) return
                            inCorso = true
                            messaggio = "Collego l'account…"
                            ambito.launch {
                                if (Account.collega(ctx, cookie!!)) nav.indietro()
                                else { inCorso = false; messaggio = "Non sono riuscito a collegare l'account. Riprova, oppure tocca indietro." }
                            }
                        }
                    }
                    loadUrl("https://accounts.google.com/ServiceLogin?hl=it&ltmpl=music&service=youtube&passive=true&continue=" +
                        java.net.URLEncoder.encode("https://www.youtube.com/signin?action_handle_signin=true&next=https://music.youtube.com/", "UTF-8"))
                }
            },
            onRelease = { it.stopLoading(); it.destroy() },
        )
    }
}
