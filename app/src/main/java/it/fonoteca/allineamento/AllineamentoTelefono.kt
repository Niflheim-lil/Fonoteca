package it.fonoteca.allineamento

import android.content.Context
import android.os.Build
import it.fonoteca.BuildConfig
import it.fonoteca.Registro
import it.fonoteca.dati.FonotecaDb
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Il telefono che si fa trovare dal PC (fase 5, fetta Z7): pubblicazione NSD `_brotify._tcp` e una porta che risponde
 * con il protocollo della Z5, accese e spente con le regole di [AccensioneAllineamento]:
 * - con zero abbinamenti e lo sportello chiuso non fa niente: niente pubblicazione, niente porta, niente lavoro
 *   periodico, nemmeno l'osservazione del Wi-Fi. Per chi aggiorna non cambia nulla;
 * - con un PC abbinato si accende sul Wi-Fi o con l'hotspot, mentre Brotify è sullo schermo, mentre suona, o durante il
 *   lavoro periodico [LavoroAllineamento]; si spegne (dopo [AccensioneAllineamento.RITARDO_SPEGNIMENTO_MS]) quando
 *   nessuna delle tre vale più o quando il Wi-Fi si perde, chiudendo anche i collegamenti aperti.
 *
 * Tutto lo stato cambia su un solo filo ([seriale]); i collegamenti hanno i loro thread nella [PortaAllineamento].
 * Uno per processo, in FonotecaApp. Dalla Z8 serve anche la sezione "Telefono e PC" ([PiattaformaTelefono]): PC
 * abbinati e collegati, "Abbina un PC" con la [domanda] del codice, nomi, "Togli abbinamento" e "Allinea adesso".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AllineamentoTelefono(
    private val context: Context,
    private val db: () -> FonotecaDb,
    private val motore: MotoreTelefono,
) {
    private val cartella = File(context.filesDir, CARTELLA)
    val archivio = ArchivioAbbinamentiTelefono(cartella)
    private val seriale = Dispatchers.IO.limitedParallelism(1)
    private val ambito = CoroutineScope(SupervisorJob() + seriale)

    // Lo stato qui sotto si tocca solo da [seriale], in tratti senza sospensioni (fra una sospensione e l'altra
    // [seriale] esegue altro).
    private var condizioni = CondizioniAllineamento()
    private var identita: IdentitaDispositivo? = null
    private var porta: PortaAllineamento? = null
    private var portaAperta = 0
    private var pubblicatoConSportello = false
    private var portaDiProva = false
    private var rete: ReteTelefono? = null
    private var nsd: PubblicazioneNsd? = null
    private var spegnimento: Job? = null

    // Letto anche dai thread dei collegamenti della porta.
    @Volatile
    private var sportelloAperto: SportelloTelefono? = null
    private var chiusuraSportello: Job? = null
    private var controlloRete: Job? = null

    /** I giri riusciti con un PC da quando il processo è vivo (per il registro). */
    private val giri = AtomicInteger()

    /** Per ogni PC, quando ha finito l'ultimo giro: il lavoro periodico aspetta tutti quelli collegati (11/12). */
    private val ultimoGiro = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Completo quando [avvia] ha preparato l'identità (o ha rinunciato). */
    private val pronto = CompletableDeferred<Unit>()

    private val _sportello = MutableStateFlow(false)

    /** Lo sportello dell'abbinamento è aperto (per la pagina "Abbina un PC" della Z8). */
    val sportello: StateFlow<Boolean> = _sportello.asStateFlow()

    /** "Abbina un PC" (Z8): la domanda del codice che la sezione mostra. */
    val domanda = DomandaCodice()

    private val _abbinati = MutableStateFlow<List<Abbinamento>>(emptyList())
    private val _collegati = MutableStateFlow<Set<String>>(emptySet())
    private val _nome = MutableStateFlow("")
    private val _messaggio = MutableStateFlow<String?>(null)

    /** I PC abbinati, per la sezione "Telefono e PC" (Z8): letti all'avvio solo se il file degli abbinamenti c'è. */
    val abbinati: StateFlow<List<Abbinamento>> = _abbinati.asStateFlow()

    /** Gli id dei PC con una sessione aperta adesso. */
    val collegati: StateFlow<Set<String>> = _collegati.asStateFlow()

    /** Il nome di questo telefono, come lo vede il PC. */
    val nome: StateFlow<String> = _nome.asStateFlow()

    /** "«Casa» non riconosce più questo telefono: abbinamento tolto." */
    val messaggio: StateFlow<String?> = _messaggio.asStateFlow()

    private val _indirizzo = MutableStateFlow<String?>(null)

    /**
     * "192.168.1.23:41234": l'indirizzo locale con la porta accesa, da scrivere sul PC quando la rete blocca la ricerca
     * (0.10.1); null a porta spenta o senza un IPv4 locale.
     */
    val indirizzo: StateFlow<String?> = _indirizzo.asStateFlow()

    /**
     * All'avvio dell'app: prepara l'identità (vedi [IdentitaTelefono]) e, solo se c'è già un PC abbinato, pianifica il
     * lavoro periodico e comincia a seguire il Wi-Fi.
     */
    fun avvia() {
        ambito.launch {
            try {
                identita = try {
                    IdentitaTelefono(cartella, db()).prepara(AccensioneAllineamento.nomeTelefono(Build.MODEL), archivio)
                } catch (e: Exception) {
                    Registro.w(ETICHETTA_TELEFONO, "identità non pronta (${e::class.simpleName})")
                    null
                }
                _nome.value = identita?.nome ?: AccensioneAllineamento.nomeTelefono(Build.MODEL)
                _abbinati.value = archivio.elenco()
                if (archivio.haAbbinamenti()) {
                    condizioni = condizioni.copy(abbinamenti = true)
                    LavoroAllineamento.pianifica(context)
                }
                valuta()
            } finally {
                pronto.complete(Unit)
            }
        }
    }

    private val _visibile = MutableStateFlow(false)

    /** Brotify è sullo schermo (Z8b: la notifica del freno serve solo in secondo piano). */
    val sulloSchermo: StateFlow<Boolean> = _visibile.asStateFlow()

    /** Brotify sullo schermo (onStart e onStop dell'attività). */
    fun visibile(valore: Boolean) {
        _visibile.value = valore
        cambia { copy(visibile = valore) }
    }

    /** Suona musica (dal servizio di riproduzione). */
    fun musica(valore: Boolean) = cambia { copy(musica = valore) }

    /**
     * Apre lo sportello dell'abbinamento: lo chiama solo "Abbina un PC" (Z8), mai il telefono da solo. Resta aperto finché
     * non si abbina un PC, finché non arrivano 3 codici sbagliati (e non si riapre da solo), finché Brotify resta sullo
     * schermo o fino a [chiudiSportello]. [chiediCodice] deve restituire le cifre scritte o null; oltre la durata del
     * codice del PC la domanda si annulla.
     */
    fun apriSportello(chiediCodice: suspend (nomePc: String) -> String?) {
        ambito.launch { apriAdesso(chiediCodice) }
    }

    private fun apriAdesso(chiediCodice: suspend (nomePc: String) -> String?, generazione: Int = 0) {
        sportelloAperto?.sportello?.chiudi()
        sportelloAperto = SportelloTelefono(SportelloAbbinamento(), generazione, chiediCodice)
        _sportello.value = true
        condizioni = condizioni.copy(sportello = true)
        valuta()
    }

    fun chiudiSportello() {
        ambito.launch {
            dimenticaSportello()
            valuta()
        }
    }

    // ------------------------------------------------------------------ Sezione "Telefono e PC" (Z8)

    /**
     * "Abbina un PC": la pagina mostra la [domanda] e lo sportello si apre. Solo da qui, mai da solo. Sul filo
     * [seriale], come la chiusura: Annulla e subito "Abbina un PC" non si scavalcano.
     */
    fun abbinaUnPc() {
        ambito.launch {
            // Fino a 3 PC (11/12): oltre, la pagina dice di toglierne uno e lo sportello non si apre.
            if (archivio.elenco().size >= ProtocolloAllineamento.PC_MASSIMI) {
                dimenticaSportello()
                domanda.ferma(TestiAllineamento.TROPPI_PC)
                valuta()
                return@launch
            }
            val generazione = domanda.apri()
            apriAdesso({ nome -> domanda.chiedi(nome, generazione) }, generazione)
        }
    }

    /** Uscendo dalla pagina o con Annulla: la domanda in corso riceve null e lo sportello si chiude. */
    fun chiudiAbbinamento() {
        ambito.launch {
            domanda.chiudi()
            dimenticaSportello()
            valuta()
        }
    }

    /**
     * "Togli abbinamento" (Z8b, parte 4 del piano): da subito il PC non compare più e non si allinea più niente con lui;
     * la chiave resta solo per dirglielo. Se il PC è collegato glielo dice subito nella sessione cifrata, altrimenti alla
     * prossima volta che si collega ([CicloTelefono], `daCongedare`); quando il PC conferma, [toltoDalPc] cancella la
     * chiave. Con l'ultimo PC avvisato il telefono torna com'era senza abbinamenti (niente porta, niente lavoro periodico).
     */
    fun togli(idPc: String) {
        ambito.launch {
            archivio.segnaTolto(idPc)
            _abbinati.value = archivio.elenco()
            porta?.sessione(idPc)?.let { s ->
                withContext(Dispatchers.IO) {
                    try {
                        s.invia(AvvisiSessione.tolto())
                    } catch (_: IOException) {
                        // Il collegamento è caduto: il PC lo saprà alla prossima sessione.
                    }
                }
            }
            Registro.i(ETICHETTA_TELEFONO, "PC ${idPc.take(8)}: abbinamento tolto")
        }
    }

    /** Dal ciclo: l'abbinamento con il PC [idPc] è tolto qui e il PC non lo sa ancora. */
    fun daCongedare(idPc: String): Boolean = archivio.tolto(idPc)

    /**
     * Dal ciclo, con [AvvisiSessione.tolto] arrivato nella sessione cifrata: il PC non riconosce più questo telefono
     * (si toglie e si dice), oppure conferma il "tolto" partito da qui (si cancella la chiave e basta).
     */
    fun toltoDalPc(idPc: String) {
        ambito.launch {
            val nomePc = archivio.trova(idPc)?.nomeAltro ?: return@launch
            val confermaDelNostro = archivio.tolto(idPc)
            toglieQui(idPc)
            if (confermaDelNostro) Registro.i(ETICHETTA_TELEFONO, "PC ${idPc.take(8)}: avvisato, chiave cancellata")
            else _messaggio.value = TestiAllineamento.nonRiconosce(nomePc, sulPc = false)
        }
    }

    private fun toglieQui(idPc: String) {
        archivio.togli(idPc)
        _abbinati.value = archivio.elenco()
        if (!archivio.haAbbinamenti() && condizioni.abbinamenti) {
            condizioni = condizioni.copy(abbinamenti = false)
            LavoroAllineamento.togli(context)
        }
        valuta()
    }

    /** Il nome con cui il telefono mostra il PC [idPc]. */
    fun rinomina(idPc: String, nome: String) {
        ambito.launch {
            archivio.rinomina(idPc, AccensioneAllineamento.nomeTelefono(nome))
            _abbinati.value = archivio.elenco()
        }
    }

    /** "Cambia nome" di questo telefono: la porta riparte, così la pubblicazione e i PC vedono il nome nuovo subito. */
    fun cambiaNome(nome: String) {
        ambito.launch {
            val io = identita ?: return@launch
            val nuova = try {
                IdentitaTelefono(cartella, db()).cambiaNome(io, AccensioneAllineamento.nomeTelefono(nome))
            } catch (e: IOException) {
                Registro.w(ETICHETTA_TELEFONO, "nome non salvato (${e::class.simpleName})")
                return@launch
            }
            identita = nuova
            _nome.value = nuova.nome
            if (porta != null) chiudiPorta()
            valuta()
        }
    }

    /** "Allinea adesso": l'avviso "ho novità" al PC collegato, che fa un giro subito. */
    fun allineaAdesso(idPc: String) {
        ambito.launch {
            val s = porta?.sessione(idPc) ?: return@launch
            withContext(Dispatchers.IO) {
                try {
                    s.invia(AvvisiSessione.novita())
                } catch (_: IOException) {
                    // Il collegamento è caduto: lo vede anche il ciclo, che chiude.
                }
            }
        }
    }

    fun dimenticaMessaggio() {
        _messaggio.value = null
    }

    /**
     * Il lavoro periodico: accende (se le regole lo permettono), aspetta il PC al massimo
     * [AccensioneAllineamento.ATTESA_PC_MS] e un giro riuscito, poi lascia spegnere. Senza abbinamenti toglie se stesso.
     */
    suspend fun lavora() {
        // Il lavoro può far partire il processo: prima l'identità (il database si legge sospendendo, e [seriale] nel
        // frattempo esegue altro).
        pronto.await()
        val conAbbinamenti = withContext(seriale) { rileggiAbbinamenti() }
        if (!conAbbinamenti) {
            LavoroAllineamento.togli(context)
            return
        }
        val inizio = System.currentTimeMillis()
        withContext(seriale) {
            condizioni = condizioni.copy(abbinamenti = true, lavoro = true)
            valuta()
        }
        try {
            while (true) {
                val (acceso, collegati) = withContext(seriale) { (porta != null) to (porta?.collegati ?: 0) }
                val adesso = System.currentTimeMillis()
                val girati = ultimoGiro.values.filter { it >= inizio }
                val abbinati = withContext(seriale) { archivio.elenco().size }
                if (AccensioneAllineamento.lavoroFinito(adesso - inizio, girati.size, collegati, acceso, abbinati,
                        girati.minOrNull()?.let { adesso - it })) break
                delay(500)
            }
        } finally {
            withContext(seriale + NonCancellable) {
                condizioni = condizioni.copy(lavoro = false)
                valuta()
            }
        }
    }

    /**
     * A ogni lavoro periodico (Z9): l'archivio toglie i PC "tolti, da avvisare" scaduti nel frattempo, e l'ultimo di
     * loro non tiene più acceso il telefono.
     */
    private fun rileggiAbbinamenti(): Boolean {
        val ci = archivio.haAbbinamenti()
        if (!ci && condizioni.abbinamenti) {
            condizioni = condizioni.copy(abbinamenti = false)
            valuta()
        }
        return ci
    }

    // ------------------------------------------------------------------ Interruttore di prova (prova e misura)

    /** L'interruttore di prova: porta fissa e codice fisso. Esiste solo nelle varianti prova e misura. */
    private fun interruttoreProva(): Boolean = BuildConfig.ALLINEAMENTO_PROVA && File(cartella, FILE_PROVA).isFile

    /** Accende o spegne l'interruttore di prova (solo varianti prova e misura; nel rilascio non fa nulla). */
    fun impostaProva(acceso: Boolean) {
        if (!BuildConfig.ALLINEAMENTO_PROVA) return
        ambito.launch {
            val f = File(cartella, FILE_PROVA)
            if (acceso) {
                cartella.mkdirs()
                f.writeText("1")
            } else {
                f.delete()
            }
            valuta()
        }
    }

    /** Lo sportello con il codice fisso di prova: solo nelle varianti di prova e con l'interruttore acceso. */
    fun apriSportelloDiProva(): Boolean {
        val codice = AccensioneAllineamento.codiceDiProva(BuildConfig.ALLINEAMENTO_PROVA, interruttoreProva()) ?: return false
        apriSportello { codice }
        return true
    }

    /** Una riga per il registro delle prove: mai chiavi né codici. */
    suspend fun descrizione(): String = withContext(seriale) {
        "acceso ${porta != null}, porta $portaAperta, prova ${interruttoreProva()}, $condizioni, collegati ${porta?.collegati ?: 0}, " +
            "giri ${giri.get()}, id ${identita?.id?.take(8)}"
    }

    // ------------------------------------------------------------------ Accensione e spegnimento

    private fun cambia(modifica: CondizioniAllineamento.() -> CondizioniAllineamento) {
        ambito.launch {
            condizioni = condizioni.modifica()
            valuta()
        }
    }

    /** Il cuore: confronta le condizioni con com'è adesso, e accende, ripubblica o (dopo un poco) spegne. */
    private fun valuta() {
        val serveRete = condizioni.abbinamenti || condizioni.sportello
        if (serveRete && rete == null) rete = ReteTelefono(context) { ambito.launch { valuta() } }
        if (!serveRete) {
            rete?.close()
            rete = null
        }
        condizioni = condizioni.copy(reteLocale = rete?.presente() == true)
        valutaControlloRete(serveRete)
        valutaChiusuraSportello()
        val io = identita
        if (AccensioneAllineamento.acceso(condizioni) && io != null) {
            spegnimento?.cancel()
            spegnimento = null
            accendi(io)
        } else if (porta != null && spegnimento == null) {
            spegnimento = ambito.launch {
                delay(AccensioneAllineamento.RITARDO_SPEGNIMENTO_MS)
                spegnimento = null
                spegni()
            }
        }
        aggiornaIndirizzo()
    }

    /** Dopo ogni valutazione e alla chiusura della porta: la rete o la porta possono essere cambiate. */
    private fun aggiornaIndirizzo() {
        _indirizzo.value = if (porta == null) null else rete?.indirizzoLocale()?.let { "$it:$portaAperta" }
    }

    /**
     * L'hotspot e un Wi-Fi che si perde non sempre avvisano le app (e a volte l'interfaccia ha ancora l'indirizzo quando
     * il richiamo dice che la rete è persa): finché la rete serve e il telefono ha motivo di rispondere, la si riguarda
     * ogni [INTERVALLO_RETE_MS] e si rivaluta solo se è cambiata.
     */
    private fun valutaControlloRete(serveRete: Boolean) {
        val serve = serveRete && (condizioni.visibile || condizioni.musica || condizioni.lavoro)
        if (!serve) {
            controlloRete?.cancel()
            controlloRete = null
        } else if (controlloRete == null) {
            controlloRete = ambito.launch {
                while (true) {
                    delay(INTERVALLO_RETE_MS)
                    if ((rete?.presente() == true) != condizioni.reteLocale) valuta()
                }
            }
        }
    }

    /**
     * Lo sportello si chiude quando Brotify esce dallo schermo, anche se la porta resta accesa per la musica o per il
     * lavoro periodico (revisione di sicurezza Z5). Il ritardo è quello dello spegnimento; tornare sullo schermo lo annulla.
     */
    private fun valutaChiusuraSportello() {
        if (sportelloAperto == null || condizioni.visibile) {
            chiusuraSportello?.cancel()
            chiusuraSportello = null
        } else if (chiusuraSportello == null) {
            chiusuraSportello = ambito.launch {
                delay(AccensioneAllineamento.RITARDO_SPEGNIMENTO_MS)
                chiusuraSportello = null
                if (!condizioni.visibile) {
                    dimenticaSportello()
                    valuta()
                }
            }
        }
    }

    private fun accendi(io: IdentitaDispositivo) {
        val prova = interruttoreProva()
        if (porta != null && portaDiProva != prova) chiudiPorta()
        if (porta == null) {
            val p = PortaAllineamento(
                io, archivio, motore, { sportelloAperto }, ::dopoAbbinamento, { idPc -> giri.incrementAndGet(); ultimoGiro[idPc] = System.currentTimeMillis() },
                alCambioSessioni = ::aggiornaCollegati,
            )
            val numero = p.apri(AccensioneAllineamento.porte(prova, leggiUltimaPorta())) ?: return
            porta = p
            portaAperta = numero
            portaDiProva = prova
            if (!prova) salvaUltimaPorta(numero)
            pubblicatoConSportello = sportelloAperto != null
            pubblica(io)
            Registro.i(ETICHETTA_TELEFONO, "telefono raggiungibile${if (prova) " (porta di prova)" else ""}")
        } else if (pubblicatoConSportello != (sportelloAperto != null)) {
            // Il TXT cambia con lo sportello (abbina=1): si ripubblica, la porta resta.
            pubblicatoConSportello = sportelloAperto != null
            pubblica(io)
        }
    }

    private fun pubblica(io: IdentitaDispositivo) {
        val n = nsd ?: PubblicazioneNsd(context).also { nsd = it }
        n.pubblica(portaAperta, io.id, pubblicatoConSportello, io.nome)
    }

    /** Il controllo che spegne: pubblicazione, porta e collegamenti. */
    private fun spegni() {
        if (AccensioneAllineamento.acceso(condizioni)) return
        if (porta != null) {
            chiudiPorta()
            Registro.i(ETICHETTA_TELEFONO, "telefono non più raggiungibile")
        }
    }

    private fun chiudiPorta() {
        nsd?.togli()
        porta?.chiudi()
        porta = null
        portaAperta = 0
        _collegati.value = emptySet()
        aggiornaIndirizzo()
    }

    /** Dai thread dei collegamenti: le sessioni della porta di adesso (una porta già chiusa non conta più). */
    private fun aggiornaCollegati() {
        ambito.launch { _collegati.value = porta?.idCollegati.orEmpty() }
    }

    private fun dimenticaSportello() {
        // Lo sportello chiuso da solo (Brotify fuori dallo schermo): la pagina non resta ad aspettare un PC che non
        // può più entrare. Riuscito e Fermo restano da leggere.
        val p = domanda.passo.value
        if (p is PassoAbbinamento.AttesaPc || p is PassoAbbinamento.ScriviCodice) domanda.chiudi()
        sportelloAperto?.sportello?.chiudi()
        sportelloAperto = null
        _sportello.value = false
        condizioni = condizioni.copy(sportello = false)
    }

    /**
     * Da un thread di un collegamento, dopo un tentativo di abbinamento allo [sportello]: [motivo] se non è riuscito e lo
     * si sa. L'esito va alla pagina solo se è ancora quella dello sportello (Z8b: dopo Annulla e una pagina riaperta no).
     */
    private fun dopoAbbinamento(sportello: SportelloTelefono?, abbinamento: Abbinamento?, motivo: MotivoAllineamento?) {
        ambito.launch {
            domanda.esito(abbinamento, motivo, sportello?.generazione ?: 0)
            // Riuscito (lo sportello si è chiuso), terzo codice sbagliato o un esito che ferma la pagina: lo sportello
            // non si riapre da solo.
            if (sportelloAperto?.sportello?.aperto() == false || domanda.passo.value is PassoAbbinamento.Fermo) dimenticaSportello()
            if (abbinamento != null) {
                // Anche al posto di un abbinamento tolto e non ancora avvisato con lo stesso PC (Z8b).
                _abbinati.value = archivio.elenco()
                if (!condizioni.abbinamenti) {
                    condizioni = condizioni.copy(abbinamenti = true)
                    LavoroAllineamento.pianifica(context)
                }
            }
            valuta()
        }
    }

    private fun leggiUltimaPorta(): Int? = runCatching { File(cartella, FILE_PORTA).readText().trim().toInt() }.getOrNull()

    private fun salvaUltimaPorta(numero: Int) {
        runCatching {
            cartella.mkdirs()
            File(cartella, FILE_PORTA).writeText(numero.toString())
        }
    }

    companion object {
        /** La cartella esclusa dal backup di Google (backup_regole.xml ed estrazione_dati.xml). */
        const val CARTELLA = "allineamento"
        private const val INTERVALLO_RETE_MS = 10_000L
        private const val FILE_PORTA = "porta"
        private const val FILE_PROVA = "prova"
    }
}
