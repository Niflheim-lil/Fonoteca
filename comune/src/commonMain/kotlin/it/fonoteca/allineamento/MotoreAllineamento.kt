package it.fonoteca.allineamento

import it.fonoteca.Registro
import it.fonoteca.dati.Allegati
import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.CopieAutomatiche
import it.fonoteca.dati.DispositivoAllineato
import it.fonoteca.dati.DopoLaScrittura
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.ImmaginiPlaylist
import it.fonoteca.dati.ImpostazioniAllineate
import it.fonoteca.dati.MotivoCopia
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.applicaAscolti
import it.fonoteca.dati.applicaSegni
import it.fonoteca.dati.braniDel
import it.fonoteca.dati.comeSegno
import it.fonoteca.dati.comeValore
import it.fonoteca.dati.inTransazione
import it.fonoteca.dati.leggiStatoAllineato
import it.fonoteca.dati.scriviRicevuti
import it.fonoteca.dati.statoAllineato
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.encoding.Base64
import kotlin.math.abs

/**
 * La sessione cifrata con l'altro dispositivo vista dal motore: un messaggio alla volta, in tutti e due i versi.
 * [ricevi] con [lunga] vero aspetta di più: l'altro sta applicando tutto quello che ha ricevuto.
 */
interface ConversazioneAllineamento {
    suspend fun invia(messaggio: MessaggioAllineamento)
    suspend fun ricevi(lunga: Boolean = false): MessaggioAllineamento
}

/** Com'è finito l'ultimo allineamento con un dispositivo: l'interfaccia (Z8) ne fa i suoi testi e le sue domande. */
sealed interface EsitoAllineamento {
    /** Fatto: [ricevuti] e [mandati] elementi; [differenzaOrologiMs] se gli orologi differiscono di oltre 2 minuti. */
    data class Allineati(val ricevuti: Int, val mandati: Int, val differenzaOrologiMs: Long? = null) : EsitoAllineamento

    /** Prima unione da confermare (Unisci / Non ora): niente è cambiato su nessuno dei due. */
    data class PrimaUnioneDaConfermare(val anteprima: AnteprimaPrimaUnione) : EsitoAllineamento

    /** Il freno è scattato: niente è cambiato finché chi usa l'app non risponde ([MotoreAllineamento.rispondiFreno]). */
    data class FrenoDaConfermare(val domanda: DomandaFreno) : EsitoAllineamento

    /** Orologi oltre un giorno di differenza, o una modifica oltre un giorno nel futuro: niente è cambiato. */
    data class OrologiDiversi(val differenzaMs: Long, val modificaNelFuturo: Long?) : EsitoAllineamento

    /** L'altro si è fermato da sé ([Esito.FRENO] o [Esito.OROLOGI]): qui è arrivato tutto, lì niente è cambiato. */
    data class FermoDallAltro(val motivo: String) : EsitoAllineamento
}

/**
 * L'anteprima della prima unione (piano 2.5), calcolata sul PC senza toccare niente: i numeri delle regole ([unione]),
 * più quanti elementi arrivano sul PC ([arrivano]) e quanti partono verso il telefono ([partono]).
 */
data class AnteprimaPrimaUnione(
    val idAltro: String,
    val nomeAltro: String,
    val unione: AnteprimaUnione,
    val arrivano: Conteggi,
    val partono: Conteggi,
)

/** La domanda del freno (piano 2.6): cosa toglierebbe da questo dispositivo l'allineamento con [nomeAltro]. */
data class DomandaFreno(val idAltro: String, val nomeAltro: String, val cancellazioni: Cancellazioni)

/** A che punto è un allineamento lungo: [fatti] elementi su [totale] (Z8, "Allineo… 1.200 di 3.400"). */
data class Avanzamento(val fatti: Int, val totale: Int)

/**
 * Il motore dell'allineamento fra telefono e PC (fase 5, fetta Z4, piano 2 e 3.6), senza rete: parla con l'altro
 * attraverso una [ConversazioneAllineamento] (sul PC l'adattatore della sessione della Z6, nelle prove una in memoria).
 * Un motore per database; i giri con dispositivi diversi possono andare insieme, con lo stesso uno alla volta.
 *
 * **Il PC ([chiama]), un giro:**
 * 1. chiede al telefono le novità dopo il suo punto di arrivo ([TipiMotore.DAI]); il telefono risponde a blocchi
 *    ([BloccoAllineamento], tetto [TETTO_BLOCCO], molto sotto gli 8 MB del protocollo) finché un blocco non dice che è
 *    l'ultimo. Un giro senza novità costa così un messaggio per verso;
 * 2. solo con l'ultimo blocco in mano applica: controllo degli orologi, freno su tutto quello che è arrivato (prima
 *    unione la prima volta), poi ogni blocco in una transazione insieme al suo punto di arrivo. Un collegamento caduto
 *    prima dell'ultimo blocco non cambia niente; rifare un blocco non cambia niente;
 * 3. manda al telefono le sue novità dopo il punto di arrivo che il telefono ha detto, allo stesso modo: il telefono
 *    risponde [TipiMotore.RICEVUTO] a ogni blocco e [TipiMotore.FATTO] all'ultimo, dopo averli applicati tutti.
 *
 * **Il telefono ([rispondi]), fatto in [CicloTelefono] (Z4t):** dopo `RisponditoreAllineamento.rispondi` (sessione
 * aperta) il telefono legge un messaggio alla volta dal canale e manda la risposta di [rispondi]: sempre una, anche a un
 * tipo che non conosce.
 * ```
 * try { while (true) canale.invia(motore.rispondi(canale.idAltro, canale.nomeAltro, canale.ricevi())) }
 * finally { motore.chiuso(canale.idAltro); canale.close() }
 * ```
 * Per le impostazioni la Z7 deve anche costruire le Preferenze dell'app con l'aggancio dei segni, come fa il PC in
 * ServiziPc (`Preferenze(ds) { g, v -> db.allineamento().cambiaImpostazione(g, v) }`, per esempio con un secondo
 * parametro della fabbrica androidMain, predefinito null), e passare quelle stesse Preferenze (la stessa istanza che
 * usa MotoreTemi) a questo motore come [preferenze]: senza l'aggancio un tema cambiato sul telefono non lascia un
 * segno e il PC non lo riceve mai; con un'altra istanza il tema ricevuto non si vede fino al riavvio.
 * Quando il database cambia (un cuore, una playlist) il telefono può mandare da solo [avviso]: il PC fa un giro subito.
 * L'avviso si può mandare in ogni momento (da un altro thread, [CanaleSicuro.invia] è sicuro): durante un giro il PC lo
 * mette da parte e, finito il giro, ne fa un altro.
 *
 * **Regole che il motore rispetta** (contratto di [Segno], piano 2.6 e 2.7): un segno ricevuto si salva con la sua
 * versione e il suo valore ma con un numero progressivo nuovo; l'orologio va oltre le versioni ricevute prima di
 * applicare; gli inneschi tacciono mentre si applica ([scriviRicevuti]); prima i segni e poi gli ascolti nuovi, inseriti
 * solo se mancano; un ordine senza valore si manda con le voci di adesso; l'immagine scelta a mano viaggia nel blocco e
 * chi la riceve la scrive nella sua cartella. Mai una richiesta a YouTube o SoundCloud: il motore scrive il database
 * senza passare da Libreria (un cuore ricevuto non manda il "mi piace") e la Home non si rifà.
 *
 * **Momenti rischiosi:** prima della prima unione (sul PC dopo la conferma, [confermaPrimaUnione]; sul telefono dopo
 * l'ultimo blocco dal PC, prima di applicarlo) e prima di applicare quando scatta il freno si fa una copia automatica
 * ([CopieAutomatiche]); se non riesce, non si applica niente. Il freno non scatta nella prima unione, che ha la sua anteprima.
 *
 * **Per l'interfaccia (Z8):** [esiti], [giri] e [avanzamento]; un [AvvisiSessione.tolto] arrivato durante un giro
 * ferma il giro con [AbbinamentoToltoDallAltro].
 *
 * [preferenze]: le impostazioni ricevute si scrivono lì (senza, restano solo nel database); i gruppi che nessuno ha
 * cambiato da quando ci sono i segni (ora zero) prendono il valore di adesso, così la prima unione sceglie quelle del
 * telefono come dice il piano.
 */
class MotoreAllineamento(
    private val db: FonotecaDb,
    private val cartellaDati: File,
    versioneApp: String,
    private val preferenze: Preferenze? = null,
    private val adesso: () -> Long = System::currentTimeMillis,
    private val freno: Freno = Freno(),
    private val quantiPerBlocco: Int = QUANTI_PER_BLOCCO,
    private val tettoBlocco: Int = TETTO_BLOCCO,
) : MotoreVisto {
    private val copie = CopieAutomatiche(cartellaDati, versioneApp, adesso)
    private val blocchi = ConcurrentHashMap<String, Mutex>()
    private val ricezioni = ConcurrentHashMap<String, MutableList<BloccoLetto>>()
    private val anteprime = ConcurrentHashMap<String, AnteprimaPrimaUnione>()
    private val unioniConfermate: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val domande = ConcurrentHashMap<String, DomandaFreno>()
    private val risposte = ConcurrentHashMap<String, Pair<Boolean, Cancellazioni>>()
    private val _esiti = MutableStateFlow<Map<String, EsitoAllineamento>>(emptyMap())
    private val _giri = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val _avanzamento = MutableStateFlow<Map<String, Avanzamento>>(emptyMap())
    private val _domandeFreno = MutableStateFlow<Map<String, DomandaFreno>>(emptyMap())

    /** Sul telefono: i PC a cui l'ultima risposta a DAI non era l'ultimo blocco (flusso a metà). */
    private val datiAMeta: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** L'esito dell'ultimo allineamento con ogni dispositivo, per id. */
    override val esiti: StateFlow<Map<String, EsitoAllineamento>> = _esiti.asStateFlow()

    /**
     * Quanti giri sono finiti con ogni dispositivo (Z8): cresce anche quando l'esito resta uguale, così una risposta al
     * freno nasconde la domanda fino al giro dopo.
     */
    override val giri: StateFlow<Map<String, Int>> = _giri.asStateFlow()

    /** Gli allineamenti lunghi in corso (più di un blocco), per id; finito il giro, l'id sparisce. */
    override val avanzamento: StateFlow<Map<String, Avanzamento>> = _avanzamento.asStateFlow()

    /**
     * Le domande del freno ancora senza risposta, per id (Z8b): sul telefono la notifica, che sparisce appena c'è una
     * risposta, anche se l'esito cambia solo al giro dopo.
     */
    val domandeFreno: StateFlow<Map<String, DomandaFreno>> = _domandeFreno.asStateFlow()

    /** L'impronta dei dati allineati di questo database ([impronta] delle regole). */
    suspend fun impronta(): String = impronta(db.statoAllineato())

    /** "Unisci" nell'anteprima: la prima unione con [idAltro] si fa al giro dopo, sui dati di quel momento. */
    override fun confermaPrimaUnione(idAltro: String) {
        unioniConfermate += idAltro
    }

    /**
     * La risposta alla domanda del freno: [togli] vero è "Sì, togli", falso "No, tienili" (quegli elementi tornano
     * presenti con l'ora di adesso, anche sull'altro). Vale al giro dopo, per le cancellazioni della domanda.
     */
    override fun rispondiFreno(idAltro: String, togli: Boolean) {
        val domanda = domande[idAltro] ?: return
        risposte[idAltro] = togli to domanda.cancellazioni
        aggiornaDomande()
    }

    /** Dopo ogni cambio di [domande] o [risposte]. */
    private fun aggiornaDomande() {
        _domandeFreno.value = domande.filterKeys { risposte[it] == null }
    }

    /** L'avviso "ho novità" che il telefono manda da solo. */
    fun avviso(): MessaggioAllineamento = MessaggioAllineamento(TipiMotore.NOVITA, VUOTO)

    /** Il collegamento con [idAltro] è caduto: i blocchi ricevuti a metà di un flusso non valgono. */
    fun chiuso(idAltro: String) {
        ricezioni.remove(idAltro)
        datiAMeta.remove(idAltro)
        finito(idAltro)
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Il PC

    /** Un giro con il telefono [idAltro] (vedi la classe). Gli errori di protocollo e di rete escono come IOException. */
    suspend fun chiama(conversazione: ConversazioneAllineamento, idAltro: String, nomeAltro: String): EsitoAllineamento =
        bloccoDi(idAltro).withLock {
            val c = AscoltoDegliAvvisi(conversazione)
            var esito: EsitoAllineamento
            var giri = 0
            try {
                do {
                    c.avvisi = 0
                    esito = giro(c, idAltro, nomeAltro)
                    giri++
                } while (c.avvisi > 0 && esito is EsitoAllineamento.Allineati && giri < GIRI_PER_CHIAMATA)
            } finally {
                finito(idAltro)
            }
            esito.also { registra(idAltro, it) }
        }

    private suspend fun giro(c: AscoltoDegliAvvisi, idAltro: String, nomeAltro: String): EsitoAllineamento {
        preparaImpostazioni()
        val d = dispositivo(idAltro, nomeAltro, TIPO_TELEFONO)
        // In attesa di una risposta di chi usa l'app: solo il controllo che il telefono c'è, niente dati.
        val inAttesa = anteprime[idAltro]?.takeIf { d.primaUnioneIl == null && idAltro !in unioniConfermate }
            ?.let { EsitoAllineamento.PrimaUnioneDaConfermare(it) }
            ?: domande[idAltro]?.takeIf { risposte[idAltro] == null }?.let { EsitoAllineamento.FrenoDaConfermare(it) }
        if (inAttesa != null) {
            c.invia(MessaggioAllineamento(TipiMotore.PING, VUOTO))
            c.ricevi(TipiMotore.PONG)
            return inAttesa
        }
        val letti = scarica(c, d)
        val ultimo = letti.last().blocco
        val ricevuto = if (d.primaUnioneIl == null) unisciLaPrimaVolta(idAltro, nomeAltro, letti) else ricevi(idAltro, nomeAltro, letti, primaVolta = false)
        if (ricevuto !is EsitoAllineamento.Allineati) return ricevuto
        if (ultimo.freno) return EsitoAllineamento.FermoDallAltro(Esito.FRENO)
        val (risposta, mandati) = spingi(c, idAltro, ultimo.ricevutoFino ?: -1, ultimo.ascoltiRicevutiFino ?: 0)
        if (risposta != null && risposta != Esito.OK) return EsitoAllineamento.FermoDallAltro(risposta)
        db.allineamento().segnaAllineato(idAltro, adesso())
        return ricevuto.copy(mandati = mandati)
    }

    /** I blocchi del telefono fino all'ultimo (o fino al primo, se gli orologi sono già oltre il limite), senza applicare niente. */
    private suspend fun scarica(c: AscoltoDegliAvvisi, d: DispositivoAllineato): List<BloccoLetto> {
        var segniDa = d.ricevutoFino
        var ascoltiDa = d.ascoltiFino
        val letti = mutableListOf<BloccoLetto>()
        while (true) {
            val ultimoAscolto = db.allineamento().ultimoAscolto() ?: 0
            c.invia(messaggio(TipiMotore.DAI, Richiesta.serializer(), Richiesta(segniDa, ascoltiDa, statoDb().contatore, ultimoAscolto, adesso())))
            val blocco = c.ricevi(MessaggioAllineamento.BLOCCO).leggi(BloccoAllineamento.serializer())
            aggiungi(letti, BloccoLetto(blocco))
            avanza(d.id, letti)
            if (blocco.ultimo) return letti
            // Orologi oltre il limite: chi chiama si ferma sul primo blocco, senza chiedere (e buttare) tutti gli altri.
            if (abs(letti.first().blocco.ora - adesso()) > LIMITE_OROLOGI_MS) return letti
            if (blocco.segni.isEmpty() && blocco.ascolti.isEmpty()) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
            segniDa = blocco.segniFino
            ascoltiDa = blocco.ascoltiFino
        }
    }

    /**
     * La prima unione (piano 2.5) con tutto quello che il telefono ha mandato: senza conferma restituisce l'anteprima e
     * non tocca niente; con la conferma fa la copia automatica, applica i blocchi e le modifiche dell'unione in una sola
     * transazione (o tutto o niente: una prima unione a metà non deve restare).
     */
    private suspend fun unisciLaPrimaVolta(idAltro: String, nomeAltro: String, letti: List<BloccoLetto>): EsitoAllineamento {
        val orologi = controllaOrologiDi(letti)
        if (orologi is EsitoOrologi.Stop) return EsitoAllineamento.OrologiDiversi(orologi.differenzaMs, orologi.modificaNelFuturo)
        val remoto = statoRemoto(letti)
        val locale = db.statoAllineato()
        val unione = primaUnione(locale, remoto, orologio(), adesso())
        val finale = vista(applica(applica(locale, remoto.values).stato, unione.modifiche).stato)
        val anteprima = AnteprimaPrimaUnione(
            idAltro, nomeAltro, unione.anteprima,
            arrivano = nuoviIn(finale, vista(locale)), partono = nuoviIn(finale, vista(remoto)),
        )
        if (idAltro !in unioniConfermate) {
            anteprime[idAltro] = anteprima
            return EsitoAllineamento.PrimaUnioneDaConfermare(anteprima)
        }
        copie.fai(db, MotivoCopia.PRIMA_UNIONE)
        val ricevuti = scrivi(idAltro, letti, unione.modifiche, emptyMap(), primaUnione = true)
        unioniConfermate -= idAltro
        anteprime -= idAltro
        return EsitoAllineamento.Allineati(ricevuti, 0, (orologi as? EsitoOrologi.Avviso)?.differenzaMs)
    }

    /** Lo stato del telefono come lo vedono le regole: i suoi segni più i suoi ascolti (che non hanno segno). */
    private fun statoRemoto(letti: List<BloccoLetto>): StatoAllineato {
        val stato = LinkedHashMap(statoDi(letti.flatMap { it.segni }))
        for (x in letti.flatMap { it.ascolti }) {
            val id = ChiaveElemento(TipoElemento.ASCOLTO, chiaveAscolto(x.chiaveBrano, x.inizio))
            stato[id] = Segno(id.tipo, id.chiave, stato[id]?.versione ?: Versione(x.inizio, ""), valore = x.comeValore())
        }
        return stato
    }

    /**
     * Gli orologi: l'ora dell'altro, i segni ricevuti e anche gli ascolti (non hanno segno ma portano avanti l'orologio
     * fino al loro inizio): uno oltre il limite nel futuro ferma tutto come un segno.
     */
    private fun controllaOrologiDi(letti: List<BloccoLetto>): EsitoOrologi {
        val ora = letti.first().blocco.ora
        val esito = controllaOrologi(adesso(), ora, letti.flatMap { it.segni })
        if (esito is EsitoOrologi.Stop) return esito
        val futuro = letti.flatMap { it.ascolti }.maxOfOrNull { it.inizio }?.takeIf { it > adesso() + LIMITE_OROLOGI_MS }
        return if (futuro != null) EsitoOrologi.Stop(ora - adesso(), futuro) else esito
    }

    private fun nuoviIn(finale: Vista, prima: Vista) = Conteggi(
        playlist = finale.playlist.keys.count { it !in prima.playlist },
        preferitiBrani = finale.preferitiBrani.count { it !in prima.preferitiBrani },
        preferitiAlbum = finale.preferitiAlbum.count { it !in prima.preferitiAlbum },
        ascolti = finale.ascolti.keys.count { it !in prima.ascolti },
    )

    /** Le novità del PC al telefono; la risposta all'ultimo blocco (null se non c'era niente da mandare) e quanti elementi. */
    private suspend fun spingi(c: AscoltoDegliAvvisi, idAltro: String, segniDa: Long, ascoltiDa: Long): Pair<String?, Int> {
        val contatore = statoDb().contatore
        if (segniDa == contatore && (db.allineamento().ultimoAscolto() ?: 0) <= ascoltiDa) return null to 0
        var s = segniDa
        var a = ascoltiDa
        var primo = true
        var mandati = 0
        var totale: Int? = null
        while (true) {
            val blocco = componi(s, a, primo, risposta = null)
            c.invia(bloccoComeMessaggio(blocco))
            mandati += blocco.segni.size + blocco.ascolti.size
            if (totale == null) totale = blocco.restano
            mostraAvanzamento(idAltro, mandati, totale, ultimo = blocco.ultimo)
            if (blocco.ultimo) return c.ricevi(TipiMotore.FATTO, lunga = true).leggi(Esito.serializer()).esito to mandati
            c.ricevi(TipiMotore.RICEVUTO)
            s = blocco.segniFino
            a = blocco.ascoltiFino
            primo = false
        }
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Il telefono

    /**
     * La risposta del telefono al messaggio [messaggio] del PC [idAltro] (vedi la classe): un blocco di novità a
     * [TipiMotore.DAI], [TipiMotore.RICEVUTO] o [TipiMotore.FATTO] ai blocchi del PC, [TipiMotore.PONG] a
     * [TipiMotore.PING], [TipiMotore.IGNOTO] a ogni altro tipo. Un blocco che non si legge esce come [ErroreAllineamento].
     */
    suspend fun rispondi(idAltro: String, nomeAltro: String, messaggio: MessaggioAllineamento): MessaggioAllineamento =
        bloccoDi(idAltro).withLock {
            when (messaggio.tipo) {
                TipiMotore.DAI -> {
                    val r = messaggio.leggi(Richiesta.serializer())
                    ricezioni.remove(idAltro)
                    preparaImpostazioni()
                    val d = dispositivo(idAltro, nomeAltro, TIPO_PC)
                    val blocco = componi(r.segniDa, r.ascoltiDa, primo = false, risposta = d)
                    // Un blocco vuoto dopo altri dello stesso flusso: il PC deve ancora applicarli, e poi li rimanda.
                    val seguito = idAltro in datiAMeta
                    if (blocco.ultimo) datiAMeta -= idAltro else datiAMeta += idAltro
                    if (!seguito && giroSenzaNovita(d, blocco, r)) db.allineamento().segnaAllineato(idAltro, adesso())
                    bloccoComeMessaggio(blocco)
                }
                MessaggioAllineamento.BLOCCO -> riceviDalPc(idAltro, nomeAltro, messaggio.leggi(BloccoAllineamento.serializer()))
                TipiMotore.PING -> MessaggioAllineamento(TipiMotore.PONG, VUOTO)
                else -> MessaggioAllineamento(TipiMotore.IGNOTO, VUOTO)
            }
        }

    /**
     * Un giro senza novità in tutti e due i versi (Z8b, Z9): la risposta a DAI è un blocco solo e vuoto, dopo la prima
     * unione e senza una domanda del freno in sospeso, e la richiesta [r] dice che il PC non ha niente da mandare (il suo
     * contatore è quello già ricevuto qui, nessun ascolto nuovo) con un orologio entro il limite. Allora il telefono è
     * allineato adesso, come il PC alla fine del suo giro: senza blocchi del PC la sua riga resterebbe ferma. Se il PC ha
     * qualcosa da mandare, il telefono si dice allineato solo dopo il suo ultimo blocco ([riceviDalPc]). Il PING (il PC
     * aspetta "Unisci" o una risposta) non conta: lì non si è allineato niente.
     */
    private fun giroSenzaNovita(d: DispositivoAllineato, b: BloccoAllineamento, r: Richiesta): Boolean {
        val vuoto = b.ultimo && b.segni.isEmpty() && b.ascolti.isEmpty() && d.primaUnioneIl != null && !b.freno
        val pcSenzaNovita = r.contatore == d.ricevutoFino && r.ultimoAscolto != null && r.ultimoAscolto <= d.ascoltiFino
        val orologiVicini = r.ora != null && abs(r.ora - adesso()) <= LIMITE_OROLOGI_MS
        return vuoto && pcSenzaNovita && orologiVicini
    }

    private suspend fun riceviDalPc(idAltro: String, nomeAltro: String, blocco: BloccoAllineamento): MessaggioAllineamento {
        if (blocco.primo) ricezioni[idAltro] = mutableListOf()
        val letti = ricezioni[idAltro] ?: throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
        aggiungi(letti, BloccoLetto(blocco))
        if (!blocco.ultimo) {
            avanza(idAltro, letti)
            return MessaggioAllineamento(TipiMotore.RICEVUTO, VUOTO)
        }
        finito(idAltro)
        ricezioni.remove(idAltro)
        val d = dispositivo(idAltro, nomeAltro, TIPO_PC)
        val esito = ricevi(idAltro, nomeAltro, letti, primaVolta = d.primaUnioneIl == null)
        if (esito is EsitoAllineamento.Allineati) {
            db.allineamento().segnaAllineato(idAltro, adesso())
        }
        registra(idAltro, esito)
        val parola = when (esito) {
            is EsitoAllineamento.FrenoDaConfermare -> Esito.FRENO
            is EsitoAllineamento.OrologiDiversi -> Esito.OROLOGI
            else -> Esito.OK
        }
        return messaggio(TipiMotore.FATTO, Esito.serializer(), Esito(parola))
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Ricevere e applicare (tutti e due)

    /**
     * Tutto quello che è arrivato in un allineamento, dopo l'ultimo blocco: orologi, freno (non nella [primaVolta], che
     * ha la sua copia automatica), poi i blocchi. Restituisce [EsitoAllineamento.Allineati] o perché si è fermato.
     */
    private suspend fun ricevi(idAltro: String, nomeAltro: String, letti: List<BloccoLetto>, primaVolta: Boolean): EsitoAllineamento {
        val segni = letti.flatMap { it.segni }
        val orologi = controllaOrologiDi(letti)
        if (orologi is EsitoOrologi.Stop) return EsitoAllineamento.OrologiDiversi(orologi.differenzaMs, orologi.modificaNelFuturo)
        val avviso = (orologi as? EsitoOrologi.Avviso)?.differenzaMs
        if (primaVolta) {
            copie.fai(db, MotivoCopia.PRIMA_UNIONE)
            return EsitoAllineamento.Allineati(scrivi(idAltro, letti, emptyList(), emptyMap(), primaUnione = true), 0, avviso)
        }
        val locale = db.statoAllineato()
        val c = cancellazioni(locale, segni)
        if (c.nessuna || !freno.scatta(c)) {
            // Una risposta vale solo per il giro che la usa: se il freno non scatta più, non resta per una volta futura.
            domande -= idAltro
            risposte -= idAltro
            aggiornaDomande()
            return EsitoAllineamento.Allineati(scrivi(idAltro, letti, emptyList(), emptyMap()), 0, avviso)
        }
        val risposta = risposte[idAltro]
        if (risposta == null || !c.chiavi.all { (tipo, chiavi) -> risposta.second.chiavi[tipo].orEmpty().containsAll(chiavi) }) {
            risposte -= idAltro
            val domanda = DomandaFreno(idAltro, nomeAltro, c)
            domande[idAltro] = domanda
            aggiornaDomande()
            return EsitoAllineamento.FrenoDaConfermare(domanda)
        }
        copie.fai(db, MotivoCopia.FRENO)
        val (togli, _) = risposta
        // "No, tienili": le playlist tornano con la loro immagine scelta a mano, letta prima che la cancellazione la tolga.
        val tenuti = if (togli) emptyList() else rifiutaCancellazioni(locale, segni, c, orologio(), adesso()).segni
        val immagini = if (togli) emptyMap() else immaginiDi(c.chiavi[TipoElemento.PLAYLIST].orEmpty())
        val ricevuti = scrivi(idAltro, letti, tenuti, immagini)
        domande -= idAltro
        risposte -= idAltro
        aggiornaDomande()
        return EsitoAllineamento.Allineati(ricevuti, 0, avviso)
    }

    /**
     * Scrive i blocchi [letti], ognuno in una transazione con il suo punto di arrivo; con modifiche locali ([locali]:
     * prima unione, "No, tienili") tutto in una transazione sola, perché a metà non deve restare. Prima di tutto
     * l'orologio va oltre ogni versione ricevuta. Restituisce quanti elementi sono cambiati. La [primaUnione] è sempre
     * in una transazione sola, che segna anche la prima unione fatta: chiudere l'app a metà non lascia metà dei dati.
     */
    private suspend fun scrivi(
        idAltro: String, letti: List<BloccoLetto>, locali: List<Segno>, immagini: Map<String, ByteArray>, primaUnione: Boolean = false,
    ): Int {
        val oraMassima = letti.flatMap { it.segni }.maxOfOrNull { it.versione.ora }
        if (locali.isEmpty() && !primaUnione) return letti.withIndex().sumOf { (i, l) -> scriviInsieme(idAltro, listOf(l), emptyList(), emptyMap(), oraMassima.takeIf { i == 0 }) }
        return scriviInsieme(idAltro, letti, locali, immagini, oraMassima, primaUnione)
    }

    private suspend fun scriviInsieme(
        idAltro: String, letti: List<BloccoLetto>, locali: List<Segno>, immagini: Map<String, ByteArray>, oraMassima: Long?,
        primaUnione: Boolean = false,
    ): Int {
        val dopo = DopoLaScrittura()
        val cambiati = try {
            db.scriviRicevuti {
                val a = db.allineamento()
                oraMassima?.let { a.portaOrologio(it) }
                var n = 0
                for (l in letti) n += db.applicaSegni(l.segni, l.allegati, cartellaDati, dopo)
                for (l in letti) n += db.applicaAscolti(l.ascolti)
                if (locali.isNotEmpty()) n += db.applicaSegni(locali, Allegati(emptyList(), emptyList(), immagini), cartellaDati, dopo)
                val ultimo = letti.last().blocco
                a.segnaRicevuto(idAltro, ultimo.segniFino, ultimo.ascoltiFino, adesso())
                if (primaUnione) a.segnaPrimaUnione(idAltro, adesso())
                n
            }
        } catch (e: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { dopo.fileNuovi.forEach { it.delete() } }
            throw e
        }
        // Dopo il commit niente si annulla a metà: le tabelle dicono già "allineato", il DataStore e i file devono seguirle.
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) { dopo.fileVecchi.forEach { it.delete() } }
            preferenze?.let { p -> dopo.impostazioni.forEach { (gruppo, valore) -> p.applicaAllineato(gruppo, valore) } }
        }
        return cambiati
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Comporre un blocco

    /**
     * Il blocco delle novità dopo [segniDa] e [ascoltiDa]: al massimo [quantiPerBlocco] segni (con il valore letto dalle
     * tabelle quando la riga non lo porta), poi, finiti i segni, gli ascolti; sotto [tettoBlocco] byte e
     * [ProtocolloAllineamento.LIMITE_VALORI] valori, togliendo elementi a metà finché non ci sta. Un numero oltre il
     * contatore (database rimesso da una copia, altro dispositivo con dati vecchi) fa ripartire da capo.
     * [risposta]: il dispositivo che chiede, per dirgli fin dove ha già ricevuto da qui (solo il telefono).
     */
    private suspend fun componi(segniDa: Long, ascoltiDa: Long, primo: Boolean, risposta: DispositivoAllineato?): BloccoAllineamento {
        val letto = db.inTransazione {
            val a = db.allineamento()
            val contatore = statoDb().contatore
            val da = if (segniDa > contatore) -1 else segniDa
            val righe = a.daInviare(da, quantiPerBlocco)
            val stato = if (righe.isEmpty()) emptyMap() else db.leggiStatoAllineato()
            val segni = righe.map { r ->
                val tipo = TipoElemento.daCodice(r.tipo)
                val dalleTabelle = if (r.cancellato || tipo == null) null else stato[ChiaveElemento(tipo, r.chiave)]?.valore
                r.numero to r.comeSegno(dalleTabelle)
            }
            val ascolti = if (righe.size < quantiPerBlocco) a.ascoltiDopo(ascoltiDa, quantiPerBlocco * 2) else emptyList()
            // Il totale serve solo quando c'è più di un blocco: un giro senza novità non conta niente.
            val restano = if (righe.size < quantiPerBlocco && ascolti.size < quantiPerBlocco * 2) null else a.quanteNovita(da, ascoltiDa)
            Novita(da, contatore, segni, ascolti, restano)
        }
        val chiaviBrani = (letto.segni.mapNotNull { it.second }.flatMap(::braniDel) + letto.ascolti.map { it.chiaveBrano }).distinct()
        val brani = chiaviBrani.chunked(900).flatMap { db.allineamento().brani(it) }.associateBy { it.chiave }
        val idAlbum = letto.segni.mapNotNull { it.second }.filter { it.tipo == TipoElemento.PREFERITO_ALBUM && !it.cancellato }.map { it.chiave }
        val album = idAlbum.chunked(900).flatMap { db.allineamento().album(it) }.associateBy { it.id }
        val immagini = immaginiDi(letto.segni.mapNotNull { it.second }.filter { it.tipo == TipoElemento.PLAYLIST && !it.cancellato }.map { it.chiave })
            .mapValues { (_, jpeg) -> Base64.encode(jpeg) }

        fun blocco(n: Int, m: Int): BloccoAllineamento {
            val segni = letto.segni.take(n)
            val altriSegni = n < letto.segni.size || letto.segni.size == quantiPerBlocco
            val ascolti = if (altriSegni) emptyList() else letto.ascolti.take(m)
            val conValore = segni.mapNotNull { it.second }
            return BloccoAllineamento(
                ora = adesso(),
                segni = conValore.map { it.inViaggio() },
                segniFino = if (altriSegni) segni.last().first else maxOf(letto.contatore, letto.da),
                altriSegni = altriSegni,
                ascolti = ascolti.map { AscoltoInViaggio(it.chiaveBrano, it.inizio, it.secondi, it.saltato) },
                ascoltiFino = ascolti.lastOrNull()?.id ?: ascoltiDa,
                altriAscolti = !altriSegni && (m < letto.ascolti.size || letto.ascolti.size == quantiPerBlocco * 2),
                brani = (conValore.flatMap(::braniDel) + ascolti.map { it.chiaveBrano }).distinct().mapNotNull { brani[it] },
                album = conValore.filter { it.tipo == TipoElemento.PREFERITO_ALBUM && !it.cancellato }.mapNotNull { album[it.chiave] },
                immagini = conValore.filter { it.tipo == TipoElemento.PLAYLIST && !it.cancellato }
                    .mapNotNull { s -> immagini[s.chiave]?.let { ImmagineInViaggio(s.chiave, it) } },
                primo = primo,
                ricevutoFino = risposta?.ricevutoFino,
                ascoltiRicevutiFino = risposta?.ascoltiFino,
                freno = risposta != null && domande[risposta.id] != null && risposte[risposta.id] == null,
                restano = letto.restano,
            )
        }

        var n = letto.segni.size
        var m = letto.ascolti.size
        var b = blocco(n, m)
        while (!entra(b, tettoBlocco) && m > 0) { m /= 2; b = blocco(n, m) }
        while (!entra(b, tettoBlocco) && n > 1) { n /= 2; b = blocco(n, 0) }
        // Un elemento solo che non ci sta (una playlist seguita enorme): fino al tetto più alto, poi senza una parte dei
        // dati dei brani, che chi riceve salta. Meglio un brano in meno che un allineamento fermo per sempre.
        while (!entra(b, TETTO_BLOCCO_MASSIMO) && b.brani.isNotEmpty()) {
            Registro.w(ETICHETTA, "blocco troppo grande: mando ${b.brani.size / 2} brani su ${b.brani.size}")
            b = b.copy(brani = b.brani.take(b.brani.size / 2))
        }
        return b
    }

    private class Novita(val da: Long, val contatore: Long, val segni: List<Pair<Long, Segno?>>, val ascolti: List<Ascolto>, val restano: Int?)

    private fun entra(b: BloccoAllineamento, tetto: Int): Boolean {
        val json = scriviJson(bloccoComeMessaggio(b))
        return json.size <= tetto && valoriEntro(json, ProtocolloAllineamento.LIMITE_VALORI)
    }

    /** Le immagini scelte a mano delle playlist [uid] di questo database, per uid (solo quelle con il file). */
    private suspend fun immaginiDi(uid: List<String>): Map<String, ByteArray> {
        val a = db.allineamento()
        val file = uid.mapNotNull { u -> ImmaginiPlaylist.file(a.playlist(u)?.copertina, cartellaDati)?.let { u to it } }
        return withContext(Dispatchers.IO) { file.filter { it.second.isFile }.associate { (u, f) -> u to f.readBytes() } }
    }

    // -----------------------------------------------------------------------------------------------------------------
    // Aiuti

    /** Un blocco ricevuto, letto una volta: i segni per le regole, gli ascolti e gli allegati per le tabelle. */
    private class BloccoLetto(val blocco: BloccoAllineamento) {
        val segni: List<Segno> = blocco.segni.mapNotNull { it.comeSegno() }
        val ascolti: List<Ascolto> = blocco.ascolti.map { Ascolto(chiaveBrano = it.chiaveBrano, inizio = it.inizio, secondi = it.secondi, saltato = it.saltato) }
        val allegati = Allegati(blocco.brani, blocco.album, blocco.immagini.mapNotNull { i ->
            val jpeg = try { Base64.decode(i.jpeg) } catch (e: IllegalArgumentException) { throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO, causa = e) }
            // Solo JPEG (come le immagini scelte a mano): altri byte non finiscono nella cartella delle immagini.
            if (jpeg.size >= 3 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte() && jpeg[2] == 0xFF.toByte()) i.uid to jpeg else null
        }.toMap())
        val elementi: Int get() = blocco.segni.size + blocco.ascolti.size + blocco.brani.size + blocco.album.size + blocco.immagini.size
    }

    /** Aggiunge un blocco a quelli di un allineamento, entro [MASSIMO_ELEMENTI] in memoria. */
    private fun aggiungi(letti: MutableList<BloccoLetto>, blocco: BloccoLetto) {
        letti += blocco
        if (letti.sumOf { it.elementi } > MASSIMO_ELEMENTI) throw ErroreAllineamento(MotivoAllineamento.TROPPO_GRANDE)
    }

    /** La conversazione del PC: salta gli avvisi del telefono arrivati durante il giro e li conta. */
    private class AscoltoDegliAvvisi(private val c: ConversazioneAllineamento) {
        var avvisi = 0

        suspend fun invia(m: MessaggioAllineamento) = c.invia(m)

        suspend fun ricevi(tipo: String, lunga: Boolean = false): MessaggioAllineamento {
            while (true) {
                val m = c.ricevi(lunga)
                if (m.tipo == TipiMotore.NOVITA) { avvisi++; continue }
                if (m.tipo == TipiMotore.TOLTO) throw AbbinamentoToltoDallAltro()
                if (m.tipo != tipo) throw ErroreAllineamento(MotivoAllineamento.PROTOCOLLO)
                return m
            }
        }
    }

    private fun bloccoDi(idAltro: String): Mutex = blocchi.getOrPut(idAltro) { Mutex() }

    /** L'avanzamento di chi riceve: il totale lo dice il primo blocco ([BloccoAllineamento.restano]). */
    private fun avanza(idAltro: String, letti: List<BloccoLetto>) {
        val fatti = letti.sumOf { it.blocco.segni.size + it.blocco.ascolti.size }
        mostraAvanzamento(idAltro, fatti, letti.first().blocco.restano, ultimo = letti.last().blocco.ultimo)
    }

    /** Solo per gli allineamenti di più blocchi; l'ultimo blocco toglie la riga, che torna allo stato normale. */
    private fun mostraAvanzamento(idAltro: String, fatti: Int, totale: Int?, ultimo: Boolean) {
        if (ultimo || totale == null || totale <= quantiPerBlocco) return finito(idAltro)
        _avanzamento.update { it + (idAltro to Avanzamento(fatti.coerceAtMost(totale), totale)) }
    }

    private fun finito(idAltro: String) {
        if (idAltro in _avanzamento.value) _avanzamento.update { it - idAltro }
    }

    private fun registra(idAltro: String, esito: EsitoAllineamento) {
        val prima = _esiti.value[idAltro]
        _esiti.update { it + (idAltro to esito) }
        _giri.update { it + (idAltro to ((it[idAltro] ?: 0) + 1)) }
        // Una riga sola finché la differenza c'è: il giro si ripete ogni 30 secondi.
        val avvisatoGia = prima is EsitoAllineamento.Allineati && prima.differenzaOrologiMs != null
        if (esito is EsitoAllineamento.Allineati && esito.differenzaOrologiMs != null && !avvisatoGia) {
            Registro.w(ETICHETTA, "orologi diversi di ${esito.differenzaOrologiMs / 1000} secondi")
        }
    }

    private suspend fun statoDb() = requireNotNull(db.allineamento().stato()) { "Stato dell'allineamento mancante" }

    private suspend fun orologio(): Orologio = statoDb().let { Orologio(it.dispositivo, it.orologio) }

    /** La riga del dispositivo abbinato: creata al primo allineamento (mai ricevuto niente, prima unione da fare). */
    private suspend fun dispositivo(id: String, nome: String, tipo: String): DispositivoAllineato {
        val a = db.allineamento()
        a.dispositivo(id)?.let { return it }
        a.aggiungiDispositivo(DispositivoAllineato(id = id, nome = nome, tipo = tipo, abbinatoIl = adesso()))
        return requireNotNull(a.dispositivo(id))
    }

    /**
     * I gruppi di impostazioni che nessuno ha ancora cambiato (segno di questo dispositivo con l'ora zero) prendono il
     * valore di adesso, senza segno nuovo: così la prima unione li confronta davvero e, se sono diversi, sceglie quelli
     * del telefono (piano 2.5). Senza [preferenze] non cambia niente.
     */
    private suspend fun preparaImpostazioni() {
        val p = preferenze ?: return
        val a = db.allineamento()
        val io = statoDb().dispositivo
        val daScrivere = GRUPPI_IMPOSTAZIONI.mapNotNull { g ->
            val s = a.segno(TipoElemento.IMPOSTAZIONI.codice, g)
            if (s == null || s.ora != 0L || s.dispositivo != io) return@mapNotNull null
            p.valoreAllineato(g)?.takeIf { it != a.impostazione(g) }?.let { g to it }
        }
        if (daScrivere.isNotEmpty()) db.scriviRicevuti { daScrivere.forEach { (g, v) -> a.scriviImpostazione(ImpostazioniAllineate(g, v)) } }
    }

    companion object {
        /** Segni in un blocco (piano 3.6); gli ascolti, più piccoli, il doppio. */
        const val QUANTI_PER_BLOCCO = 500

        /** I byte del JSON di un blocco: molto sotto gli 8 MB del protocollo, anche per la memoria del telefono. */
        const val TETTO_BLOCCO = 1024 * 1024

        /** Solo per un elemento che da solo non sta in [TETTO_BLOCCO]. */
        const val TETTO_BLOCCO_MASSIMO = 6 * 1024 * 1024

        /** Elementi tenuti in memoria in un allineamento prima di applicarli: oltre, è un errore. */
        const val MASSIMO_ELEMENTI = 300_000

        /** Giri di fila in una chiamata, se il telefono avvisa di novità durante il giro. */
        private const val GIRI_PER_CHIAMATA = 3

        const val TIPO_TELEFONO = "telefono"
        const val TIPO_PC = "pc"
        private const val ETICHETTA = "Allineamento"
    }
}
