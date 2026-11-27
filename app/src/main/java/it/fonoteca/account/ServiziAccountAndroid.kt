package it.fonoteca.account

import android.app.Application
import kotlinx.coroutines.flow.StateFlow

/** L'account di YouTube Music del telefono per le schermate comuni: l'object Account di sempre, con l'applicationContext. */
class ServizioAccountAndroid(private val app: Application) : ServizioAccount {
    override val stato: StateFlow<StatoAccount> get() = Account.stato
    override val diario: StateFlow<String?> get() = Account.diario
    override fun esci() = Account.esci(app)
}

/** Il profilo SoundCloud del telefono per le schermate comuni: SoundCloudProfilo di sempre, con l'applicationContext. */
class ServizioSoundCloudAndroid(private val app: Application) : ServizioSoundCloud {
    override val stato: StateFlow<StatoSoundCloud> get() = SoundCloudProfilo.stato
    override fun collega(testo: String) = SoundCloudProfilo.collega(app, testo)
    override fun aggiorna() = SoundCloudProfilo.aggiorna(app)
    override fun scollega() = SoundCloudProfilo.scollega(app)
}
