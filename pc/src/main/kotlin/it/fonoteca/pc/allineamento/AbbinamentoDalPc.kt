package it.fonoteca.pc.allineamento

import it.fonoteca.allineamento.Abbinamento
import it.fonoteca.allineamento.CodiceAbbinamento
import it.fonoteca.allineamento.ErroreAllineamento
import it.fonoteca.allineamento.MotivoAllineamento
import it.fonoteca.allineamento.PassoAbbinamento
import it.fonoteca.allineamento.ProtocolloAllineamento
import it.fonoteca.allineamento.TelefonoPronto
import it.fonoteca.allineamento.TestiAllineamento
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.InetSocketAddress
import java.security.SecureRandom

/**
 * "Abbina un telefono" sul PC (fase 5, fetta Z8, parte 4 del piano e revisione di sicurezza della Z5):
 * 1. [apri]: la ricerca dei telefoni con lo sportello aperto ([pronti], "Telefoni pronti");
 * 2. [scegli]: per quel telefono soltanto, un [CodiceAbbinamento] nuovo per ogni tentativo, mostrato grande, e il
 *    tentativo con [prova] (bloccante finché sul telefono scrivono il codice o il codice scade);
 * 3. codice sbagliato: un codice nuovo, mai con le stesse cifre del precedente, e un tentativo nuovo; troppi tentativi
 *    (il telefono ha chiuso lo sportello): "Troppi tentativi: ricomincia dall'inizio." e basta. Ogni altro esito si
 *    ferma con il suo testo: si ricomincia dall'inizio, a mano.
 *
 * I rifiuti arrivano in chiaro (chiunque sulla rete può mandarli): qui cambiano solo il testo, non toccano mai gli
 * abbinamenti che ci sono. [chiudi] (Annulla, pagina chiusa) ferma il tentativo e la ricerca.
 */
class AbbinamentoDalPc internal constructor(
    private val ambito: CoroutineScope,
    private val pronti: StateFlow<List<TelefonoPronto>>,
    private val cerca: (Boolean) -> Unit,
    private val prova: suspend (TelefonoPronto, CodiceAbbinamento) -> Abbinamento,
    /** Il nome di un telefono già abbinato, per "togli prima l'abbinamento con «nome»". */
    private val nomeAbbinato: (String) -> String?,
    private val adesso: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    private val _passo = MutableStateFlow<PassoAbbinamento?>(null)
    val passo: StateFlow<PassoAbbinamento?> = _passo.asStateFlow()
    private var lavoro: Job? = null
    /**
     * Il giro in corso: apri, scegli e chiudi lo cambiano. Un lavoro vecchio (annullato, ma ancora a metà di
     * un'assegnazione su un altro thread) non può più scrivere il passo: senza, sotto carico, un "Cerca telefoni"
     * arrivava dopo chiudi() (prova AbbinamentoDalPcTest, fallita nei controlli di GitHub il 10/12).
     */
    private var giro = 0L

    @Synchronized
    private fun imposta(mio: Long, valore: PassoAbbinamento?) {
        if (mio == giro) _passo.value = valore
    }

    @Synchronized
    fun apri() {
        lavoro?.cancel()
        val mio = ++giro
        cerca(true)
        lavoro = ambito.launch { pronti.collect { imposta(mio, PassoAbbinamento.CercaTelefoni(it)) } }
    }

    @Synchronized
    fun scegli(id: String) {
        val telefono = pronti.value.firstOrNull { it.id == id } ?: return
        lavoro?.cancel()
        val mio = ++giro
        lavoro = ambito.launch { abbina(telefono) { imposta(mio, it) } }
    }

    /**
     * "Non lo trovi? Scrivi l'indirizzo" (0.10.1): lo stesso abbinamento di [scegli], con il telefono all'[indirizzo]
     * scritto a mano invece che trovato dalla ricerca. La ricerca resta aperta come con [scegli].
     */
    @Synchronized
    fun collegaA(indirizzo: InetSocketAddress) {
        lavoro?.cancel()
        val mio = ++giro
        val telefono = TelefonoPronto(PREFISSO_A_MANO + indirizzo.inTesto(), indirizzo.inTesto())
        lavoro = ambito.launch { abbina(telefono) { imposta(mio, it) } }
    }

    @Synchronized
    fun chiudi() {
        lavoro?.cancel()
        lavoro = null
        giro++
        _passo.value = null
        cerca(false)
    }

    /** I tentativi con [telefono], fino all'abbinamento o a un esito che ferma; [mostra] scrive il passo del giro. */
    internal suspend fun abbina(telefono: TelefonoPronto, mostra: (PassoAbbinamento?) -> Unit) {
        var errore: String? = null
        var cifrePrima: String? = null
        var sbagliati = 0
        while (true) {
            val codice = nuovoCodice(cifrePrima)
            cifrePrima = codice.cifre
            mostra(PassoAbbinamento.MostraCodice(telefono.nome, codice.cifre, errore))
            val fine = try {
                PassoAbbinamento.Riuscito(prova(telefono, codice).nomeAltro)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ErroreAllineamento) {
                currentCoroutineContext().ensureActive()
                if (e.motivo == MotivoAllineamento.CODICE_SBAGLIATO) {
                    // Il telefono vero chiude da solo dopo ERRORI_MASSIMI; un dispositivo finto no: tetto anche qui.
                    if (++sbagliati > ProtocolloAllineamento.ERRORI_MASSIMI) {
                        mostra(PassoAbbinamento.Fermo(TestiAllineamento.TROPPI_TENTATIVI))
                        return
                    }
                    errore = TestiAllineamento.CODICE_NUOVO_SUL_PC
                    continue
                }
                PassoAbbinamento.Fermo(testo(e.motivo, telefono))
            } catch (_: IOException) {
                // Annulla chiude il socket: l'IOException che ne nasce non deve rimettere un passo dopo chiudi().
                currentCoroutineContext().ensureActive()
                PassoAbbinamento.Fermo(if (telefono.id.startsWith(PREFISSO_A_MANO)) TestiAllineamento.NON_RISPONDE_ALL_INDIRIZZO else TestiAllineamento.RETE)
            }
            currentCoroutineContext().ensureActive()
            mostra(fine)
            return
        }
    }

    /** Un codice nuovo, con cifre diverse da quelle di prima (revisione Z5: mai le stesse cifre). */
    private fun nuovoCodice(cifrePrima: String?): CodiceAbbinamento {
        while (true) {
            val c = CodiceAbbinamento.nuovo(adesso(), random)
            if (c.cifre != cifrePrima) return c
        }
    }

    private fun testo(motivo: MotivoAllineamento, telefono: TelefonoPronto): String = when (motivo) {
        MotivoAllineamento.TROPPI_TENTATIVI -> TestiAllineamento.TROPPI_TENTATIVI
        MotivoAllineamento.CODICE_SCADUTO -> TestiAllineamento.CODICE_SCADUTO
        MotivoAllineamento.ANNULLATO -> TestiAllineamento.ANNULLATO
        MotivoAllineamento.ABBINAMENTO_CHIUSO -> TestiAllineamento.SPORTELLO_CHIUSO
        MotivoAllineamento.OCCUPATO -> TestiAllineamento.OCCUPATO
        MotivoAllineamento.ID_GIA_ABBINATO -> TestiAllineamento.giaAbbinato(nomeAbbinato(telefono.id))
        MotivoAllineamento.VERSIONE -> TestiAllineamento.VERSIONE
        else -> TestiAllineamento.NON_RIUSCITO
    }
}
