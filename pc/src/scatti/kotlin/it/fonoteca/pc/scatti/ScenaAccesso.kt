package it.fonoteca.pc.scatti

import it.fonoteca.account.AccountYtmSalvato
import it.fonoteca.account.ArchivioAccount
import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.pc.ArchivioAccountPc
import it.fonoteca.pc.ServiziPc
import it.fonoteca.pc.accesso.EsitoAccesso
import it.fonoteca.pc.accesso.FaseAccesso
import it.fonoteca.pc.accesso.GiroAccesso
import it.fonoteca.pc.accesso.MomentoAccesso
import it.fonoteca.pc.accesso.StradaAccesso
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel

/** L'account di YouTube Music di una foto: nessuno, collegato, o scaduto con il diario dell'ultimo tentativo. */
enum class AccountDiScena { NESSUNO, COLLEGATO, DA_RICOLLEGARE }

/** La chiave inventata dell'account delle foto: ha la forma giusta (SAPISID) ma non apre niente. */
private const val CHIAVE_FINTA = "SAPISID=inventato-per-le-foto; HSID=inventato-anche-questo"

/** Il diario dell'ultimo tentativo nelle foto dell'account da ricollegare, con ore fisse. */
private val DIARIO_FINTO = listOf(
    "14:29:30 apro l'accesso di Google con Edge",
    "14:29:41 accounts.google.com/v3/signin/identifier",
    "14:30:02 accounts.google.com/v3/signin/challenge/pwd",
    "14:30:15 www.youtube.com/ (chiave: no)",
    "14:30:20 ripasso dall'accesso di YouTube Music",
    "14:30:31 fermo su YouTube senza chiave",
).joinToString("\n")

/**
 * L'account delle foto scritto nella cartella dei servizi (cifrato come quello vero, con la chiave inventata) e
 * riletto come a un nuovo avvio. Nessuna richiesta: le Impostazioni e la Libreria mostrano solo nome e stato.
 */
fun ServiziPc.accountDiProva(account: AccountDiScena) {
    val archivio = ArchivioAccountPc(cartellaDati)
    if (account == AccountDiScena.NESSUNO) archivio.cancella()
    else {
        archivio.salvaCookie(CHIAVE_FINTA)
        val ricollegare = account == AccountDiScena.DA_RICOLLEGARE
        archivio.salva(AccountYtmSalvato("Mario Rossi", ricollegare, DIARIO_FINTO.takeIf { ricollegare }))
    }
    this.account.collegamento.inizializza()
}

/** Un archivio dell'account solo in memoria: il giro delle foto e delle prove non scrive su disco. */
class ArchivioInMemoria : ArchivioAccount {
    @Volatile private var cookie: String? = null
    @Volatile private var account = AccountYtmSalvato()
    override fun cookie(): String? = cookie
    override fun leggi(): AccountYtmSalvato = account
    override fun salvaCookie(cookie: String) { this.cookie = cookie }
    override fun salva(account: AccountYtmSalvato) { this.account = account }
    override fun cancella() { cookie = null; account = AccountYtmSalvato() }
}

/**
 * La pagina di accesso nelle foto: un giro nuovo per ogni foto, con strade finte (nessun browser, nessuna rete) che
 * lo portano nello stato della scena e un collegamento suo in memoria. La verifica con YouTube Music non finisce mai
 * (la foto "collego" resta lì). Le prove possono mettere in [giro] uno loro.
 */
object AccessoDiScena {
    private var ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    var giro: GiroAccesso? = null
    /** La foto con il campo della chiave già aperto. */
    var incollaAperta = false
        private set

    /** Dall'ACC, mentre Edge è aperto Brotify non vede le pagine: c'è solo la riga dell'apertura. */
    private val TAPPE = listOf("apro l'accesso di Google con Edge")

    /** Le tappe della strada A a due tempi (ACC) quando Google rifiuta Edge, come nel diario di Claudio del 10/12. */
    private val TAPPE_RIFIUTO_A = listOf("apro l'accesso di Google con Edge", "finestra di Edge chiusa", "leggo la chiave",
        "accounts.google.com/v3/signin/rejected", "Google ha rifiutato l'accesso in Edge")

    /** La strada A rifiutata da Google: dopo, il giro apre da solo la finestra di Brotify. */
    private val RIFIUTATA_A = StradaAccesso { diario, momento ->
        momento(MomentoAccesso.Aperta("Edge"))
        TAPPE_RIFIUTO_A.forEach(diario)
        EsitoAccesso.Rifiutato(pagina = true)
    }

    fun prepara(scena: SchermataScatto) {
        giro?.chiudi()
        val aspetta = StradaAccesso { diario, momento -> TAPPE.forEach(diario); momento(MomentoAccesso.Aperta("Edge")); awaitCancellation() }
        val (a, b) = when (scena) {
            SchermataScatto.ACCESSO_COLLEGO -> StradaAccesso { diario, momento ->
                momento(MomentoAccesso.Aperta("Edge"))
                (TAPPE + listOf("finestra di Edge chiusa", "leggo la chiave", "chiave trovata, verifico con YouTube Music")).forEach(diario)
                EsitoAccesso.ChiaveArrivata(CHIAVE_FINTA)
            } to aspetta
            SchermataScatto.ACCESSO_LEGGO -> StradaAccesso { diario, momento ->
                momento(MomentoAccesso.Aperta("Edge"))
                (TAPPE + listOf("finestra di Edge chiusa", "leggo la chiave")).forEach(diario)
                momento(MomentoAccesso.Chiusa("Edge"))
                awaitCancellation()
            } to aspetta
            SchermataScatto.ACCESSO_PASSAGGIO_B -> RIFIUTATA_A to StradaAccesso { diario, momento ->
                momento(MomentoAccesso.Aperta("Brotify"))
                diario("apro l'accesso di Google nella finestra WebView2")
                awaitCancellation()
            }
            SchermataScatto.ACCESSO_RIFIUTATO -> RIFIUTATA_A to StradaAccesso { diario, momento ->
                momento(MomentoAccesso.Aperta("Brotify"))
                listOf("apro l'accesso di Google nella finestra WebView2", "accounts.google.com/v3/signin/identifier",
                    "accounts.google.com/v3/signin/rejected", "Google ha rifiutato l'accesso nella finestra di Brotify").forEach(diario)
                EsitoAccesso.Rifiutato(pagina = true)
            }
            SchermataScatto.ACCESSO_ERRORE -> StradaAccesso { diario, momento ->
                momento(MomentoAccesso.Aperta("Edge"))
                (TAPPE + listOf("finestra di Edge chiusa", "leggo la chiave")).forEach(diario)
                EsitoAccesso.FinestraChiusa
            } to aspetta
            SchermataScatto.ACCESSO_ERRORE_FINESTRA -> StradaAccesso { diario, _ -> diario("né Edge né Chrome sul PC"); EsitoAccesso.NessunBrowser } to
                StradaAccesso { diario, momento ->
                    momento(MomentoAccesso.Aperta("Brotify"))
                    diario("apro l'accesso di Google nella finestra WebView2")
                    EsitoAccesso.NonParte("WebView2 non disponibile")
                }
            else -> aspetta to aspetta
        }
        val nuovo = GiroAccesso(CollegamentoYtm(ArchivioInMemoria()), ambito, a, b, collega = { awaitCancellation() })
        giro = nuovo
        incollaAperta = scena == SchermataScatto.ACCESSO_INCOLLA
        if (scena != SchermataScatto.ACCESSO && scena != SchermataScatto.ACCESSO_INCOLLA) nuovo.apri()
    }

    /** Dopo la prima composizione: il giro è arrivato allo stato della scena. */
    fun attesa(scena: SchermataScatto) {
        val g = giro ?: return
        val arrivato: (FaseAccesso) -> Boolean = when (scena) {
            SchermataScatto.ACCESSO_ATTESA -> { f -> f == FaseAccesso.InAttesa("Edge", chiudiTu = true) }
            SchermataScatto.ACCESSO_LEGGO -> { f -> f == FaseAccesso.Leggo("Edge") }
            SchermataScatto.ACCESSO_PASSAGGIO_B -> { f -> f is FaseAccesso.InAttesa && f.dove == "Brotify" && f.nota != null }
            SchermataScatto.ACCESSO_COLLEGO -> { f -> f == FaseAccesso.Collego }
            SchermataScatto.ACCESSO_ERRORE, SchermataScatto.ACCESSO_ERRORE_FINESTRA, SchermataScatto.ACCESSO_RIFIUTATO -> { f -> f is FaseAccesso.Errore }
            else -> { f -> f == FaseAccesso.Pronta }
        }
        val fine = System.currentTimeMillis() + 5_000
        while (!arrivato(g.fase.value) && System.currentTimeMillis() < fine) Thread.sleep(20)
        check(arrivato(g.fase.value)) { "La scena ${scena.nome} non arriva al suo stato: ${g.fase.value}" }
    }

    fun chiudi() {
        giro?.chiudi()
        giro = null
        ambito.cancel()
        ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
