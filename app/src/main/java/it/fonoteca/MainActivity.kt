package it.fonoteca

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import it.fonoteca.ui.Avvisatore
import it.fonoteca.ui.Guscio
import it.fonoteca.ui.LocalAvvisi
import it.fonoteca.ui.LocalPartiPiattaforma
import it.fonoteca.ui.PartiPiattaforma
import it.fonoteca.ui.account.SchermataAccesso
import it.fonoteca.ui.importa.SchermataImporta
import it.fonoteca.ui.impostazioni.SezioneAggiornamenti
import it.fonoteca.ui.impostazioni.SezioneLibreria
import it.fonoteca.ui.impostazioni.SezioneScaricamenti
import it.fonoteca.ui.impostazioni.SezioneSchermoSpento
import it.fonoteca.ui.impostazioni.SezioneTelefonoPc
import it.fonoteca.ui.libreria.SceltaImmagineGalleria
import it.fonoteca.ui.tema.RadiceTema
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** Vero dopo un tocco sulla notifica del freno (Z8b): il guscio apre Impostazioni, Telefono e PC e lo rimette falso. */
    private val apriTelefonoPc = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) daNotifica(intent) else riapriAbbinamento()
        // Tutti e tre i temi sono scuri: icone di sistema (ora, batteria) sempre chiare.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val app = application as FonotecaApp
        // Gli avvisi brevi delle schermate comuni: Toast con l'Activity, creato una volta (fuori da setContent).
        val avvisatore = Avvisatore { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        // Le pagine e le sezioni delle Impostazioni che esistono solo sul telefono, tutte presenti: create una volta,
        // come l'avvisatore, perché un valore nuovo a ogni ricomposizione farebbe ricomporre tutto l'albero.
        val parti = PartiPiattaforma(
            importaSpotify = { SchermataImporta() },
            accessoYtm = { SchermataAccesso() },
            sezioneScaricamenti = { SezioneScaricamenti() },
            sezioneLibreria = { SezioneLibreria() },
            sezioneAggiornamenti = { SezioneAggiornamenti() },
            sezioneSchermoSpento = { SezioneSchermoSpento() },
            sceltaImmagine = { alRisultato -> SceltaImmagineGalleria(alRisultato) },
            sezioneAllineamento = { SezioneTelefonoPc(app.regiaAllineamento) },
        )
        // Se in Android le animazioni sono spente (accessibilità), anche Fonoteca le riduce.
        val sistemaSenzaAnimazioni = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        app.riproduzione.collega()
        // Android 13+: permesso per la notifica di riproduzione (comandi a schermo spento). Chiesto una volta.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
                .launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            // Livello vero della musica, dal processore audio del player (niente microfono): muove gli sfondi.
            RadiceTema(app.temi, sistemaSenzaAnimazioni, { it.fonoteca.player.audio.LivelloAudio.valore }) {
                CompositionLocalProvider(
                    it.fonoteca.player.LocalRiproduzione provides app.riproduzione,
                    LocalServizi provides app,
                    LocalAvvisi provides avvisatore,
                    LocalPartiPiattaforma provides parti,
                ) {
                    Guscio(apriTelefonoPc)
                    // Avvisi all'apertura: aggiornamento disponibile, novità della versione appena installata, guida per
                    // i telefoni che fermano la musica.
                    it.fonoteca.ui.AvvisoAggiornamento()
                    it.fonoteca.ui.AvvisoNovita()
                    it.fonoteca.ui.GuidaBatteria()
                }
            }
        }
    }

    // Telefono e PC: con un PC abbinato il telefono si fa trovare mentre Brotify è sullo schermo; in onStop si spegne
    // (salvo musica o lavoro periodico), perché su Android 14 l'app ferma viene congelata e non risponderebbe più.
    override fun onStart() {
        super.onStart()
        (application as FonotecaApp).allineamento.visibile(true)
    }

    override fun onStop() {
        (application as FonotecaApp).allineamento.visibile(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        daNotifica(intent)
    }

    /**
     * Una ricreazione dell'Activity (lingua, caratteri di sistema; la rotazione no, vedi configChanges nel manifest) fa
     * ripartire vuota la pila delle pagine: con l'abbinamento in corso ("Abbina un PC"
     * con lo sportello aperto) si riapre la sezione, che entro la grazia di [RegiaAllineamento.RITARDO_CHIUSURA_MS] dice
     * di nuovo "pagina aperta" e lo sportello resta com'è.
     */
    private fun riapriAbbinamento() {
        val app = application as FonotecaApp
        if (app.allineamento.domanda.passo.value == null) return
        app.regiaAllineamento.portaInVista()
        apriTelefonoPc.value = true
    }

    /** Aperta dalla notifica del freno: la sezione "Telefono e PC", portata in vista. Una volta sola per tocco. */
    private fun daNotifica(intent: Intent?) {
        if (intent?.getBooleanExtra(APRI_TELEFONO_PC, false) != true) return
        // Riaperta da Recenti con lo stesso intent della notifica: non è un nuovo tocco.
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        intent.removeExtra(APRI_TELEFONO_PC)
        (application as FonotecaApp).regiaAllineamento.portaInVista()
        apriTelefonoPc.value = true
    }

    companion object {
        /** L'extra della notifica del freno (NotificaAllineamento). */
        const val APRI_TELEFONO_PC = "it.fonoteca.apri_telefono_pc"
    }
}
