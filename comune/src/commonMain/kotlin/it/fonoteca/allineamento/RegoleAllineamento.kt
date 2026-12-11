package it.fonoteca.allineamento

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

// Le regole dell'allineamento fra telefono e PC (fase 5, fetta Z1, parti 2.1-2.6 del piano): sole funzioni pure, su
// tipi propri di questo pacchetto e non sulle entità di Room, così il database (Z2) e il motore (Z4) le usano senza
// cambiarle. Il contratto che Z2 e Z4 devono rispettare è descritto in [Segno].

/**
 * Versione di una modifica: l'ora dell'orologio ibrido ([Orologio]) e il codice del dispositivo che l'ha fatta.
 * Vince l'ora più alta; a parità d'ora il codice più alto, così tutti i dispositivi decidono uguale.
 */
data class Versione(val ora: Long, val dispositivo: String) : Comparable<Versione> {
    override fun compareTo(other: Versione): Int =
        if (ora != other.ora) ora.compareTo(other.ora) else dispositivo.compareTo(other.dispositivo)
}

/** Contenuto di un elemento, quando non basta sapere che c'è. */
sealed interface Valore {
    /** Il resto della riga così come la scrive il dispositivo (per esempio in JSON): le regole non lo leggono. */
    data class Testo(val testo: String) : Valore

    /**
     * Dati di una playlist. [bloccoUnico] = playlist seguita (Spotify, SoundCloud, YouTube Music): si riscrive
     * intera a ogni aggiornamento, quindi i suoi brani sono il solo [Valore.Ordine] e vince l'ultima versione intera.
     * [dati]: il resto (origine, autore, idEsterno, copertina, ora di creazione), che le regole non leggono.
     */
    data class Playlist(val nome: String, val bloccoUnico: Boolean, val dati: String = "") : Valore

    /** Brani di una playlist nel loro ordine, con gli eventuali doppioni. */
    data class Ordine(val brani: List<String>) : Valore
}

/** Identità di un elemento: lo stesso su tutti i dispositivi. */
data class ChiaveElemento(val tipo: TipoElemento, val chiave: String)

/**
 * Il segno di un elemento: la sua ultima versione e se è cancellato. Un elemento ha un solo segno per dispositivo.
 *
 * **Contratto per la Z2 (segni nel database), come lo rispettano gli inneschi (riconciliato nella Z2u):**
 * - ogni riga di `allinea_righe` porta tipo ([TipoElemento.codice]), chiave (formato di VocabolarioAllineamento.kt,
 *   lo stesso in Kotlin e negli inneschi), ora **e codice del dispositivo** della versione (serve a decidere a parità
 *   d'ora), il segno di cancellazione, il numero progressivo locale e il valore. Il valore c'è dove le tabelle vere
 *   non lo conservano: le playlist cancellate (nome e dati, DatiPlaylist) e l'ordine di una playlist ([testoOrdine]).
 *   L'ordine può avere valore null, che vuol dire "l'ordine delle voci di adesso" (copiarlo a ogni brano costerebbe
 *   migliaia di scritture in un'importazione): il database lo fissa prima che le voci possano cambiare senza un segno
 *   nuovo (prima di scrivere le modifiche ricevute, AllineamentoDao.fissaOrdini; prima di cancellare la playlist,
 *   innesco allinea_pl_fissa), quindi il contenuto di una versione già letta da un altro dispositivo non cambia più.
 *   Per tutti gli altri elementi il valore si legge dalle tabelle (statoAllineato nel pacchetto dei dati);
 * - ogni modifica locale prende la versione da [Orologio.prossima] e porta l'orologio oltre ([Orologio.dopo]): le ore
 *   di un dispositivo crescono sempre. L'orologio di `allinea_stato` è sempre almeno l'ora più alta fra i segni, anche
 *   dopo la migrazione, che segna gli elementi esistenti con le ore che conosce e le impostazioni con l'ora zero;
 * - cancellando una playlist si scrive il suo segno di cancellazione con l'ultimo [Valore.Playlist]; i suoi brani e
 *   il suo ordine **restano come sono** (l'ordine solo fissato, con la stessa versione): la cascata della
 *   cancellazione non segna le voci (altrimenti una playlist cancellata su un dispositivo e poi rinominata o riordinata
 *   sull'altro tornerebbe vuota). Mai presenti con un'ora successiva alla cancellazione se nessuno li ha toccati
 *   (vedi [vista]);
 * - nelle playlist non seguite, un brano aggiunto scrive la sua voce presente e l'ordine nuovo; un brano tolto la sua
 *   voce cancellata (solo se non ne resta un'altra copia) e l'ordine nuovo; un riordino solo l'ordine. Le seguite non
 *   hanno voci: valgono come un blocco (playlist e ordine). Finché un segno d'ordine non è partito
 *   (AllineamentoDao.daInviare) le modifiche successive non lo rinumerano: tiene l'ora della prima (limite accettato
 *   nel piano, 2.7: si può perdere solo un riordino fatto lontano su tutti e due, mai un brano);
 * - **ascolti:** quelli nuovi non scrivono segni (un segno per ascolto costava troppo, misura della Z2): la tabella
 *   `ascolti` fa da registro (id mai riusato, AllineamentoDao.ascoltiDopo); modifiche e cancellazioni lasciano il
 *   segno. Nello stato letto dal database un ascolto c'è se c'è la sua riga, **anche sopra un segno di
 *   cancellazione**: la riga può esserci solo perché è stato aggiunto di nuovo dopo (l'aggiunta non lascia segno), ed
 *   è la strada che non perde ascolti. Prende la versione del suo segno se ce l'ha (a parità di versione la presenza
 *   vince, [vince]), altrimenti (inizio, questo dispositivo), che conta solo per la vista;
 * - uid delle playlist: [PREFISSO_ESTERNO] più idEsterno per importate e seguite, altrimenti [PREFISSO_A_MANO] più ora
 *   di creazione e numero, anche per quelle nuove (non a caso: una copia vecchia ripristinata darebbe due codici alla
 *   stessa playlist), con un suffisso a caso solo se il codice c'è già.
 *
 * **Contratto per la Z4 (motore):**
 * - un segno ricevuto si applica solo se [unisci] lo dice, e si salva **con la sua versione e il suo valore**, mai con
 *   una versione nuova (rimbalzerebbe per sempre fra i dispositivi), ma con un numero progressivo locale nuovo:
 *   altrimenti un terzo dispositivo che chiede "le novità dal numero N" non lo riceverebbe (catena telefono-PC-telefono);
 * - prima di applicare si porta l'orologio oltre tutte le versioni ricevute ([Orologio.dopo]): una modifica fatta dopo
 *   aver ricevuto vince sempre;
 * - le novità di un dispositivo sono i suoi segni (AllineamentoDao.daInviare) più i suoi ascolti nuovi (ascoltiDopo).
 *   Le righe di daInviare hanno valore null per ordini, playlist, abbinamenti, impostazioni e ascolti modificati: ogni
 *   segno presente si manda col valore letto dalle tabelle, come fa statoAllineato (ordine dalle voci, playlist da
 *   DatiPlaylist.comeValore, ascolto e abbinamento da comeValore, impostazioni da allinea_impostazioni), mai null.
 *   Un segno di cancellazione di playlist ricevuto o prodotto dalla prima unione si salva con DatiPlaylist.da(valore)
 *   .comeTesto(). L'immagine scelta a mano ha nel valore solo "file:": viaggia a parte e chi la riceve scrive il suo
 *   percorso. Chi riceve applica **prima i segni e poi gli ascolti nuovi**,
 *   inserendo un ascolto solo se manca (brano e inizio): così un ascolto aggiunto di nuovo dopo una cancellazione resta,
 *   come sul dispositivo che lo manda;
 * - le tabelle vere devono mostrare la [vista] dei segni; un blocco può portare le voci di una playlist prima della
 *   playlist stessa: i segni si tengono e la playlist compare quando arriva il suo;
 * - un allineamento si fa solo se [controllaOrologi] non dice [EsitoOrologi.Stop]; il [Freno] si misura su tutto
 *   quello che arriva in un allineamento, non sul singolo blocco.
 */
data class Segno(
    val tipo: TipoElemento,
    val chiave: String,
    val versione: Versione,
    val cancellato: Boolean = false,
    val valore: Valore? = null,
) {
    val id: ChiaveElemento get() = ChiaveElemento(tipo, chiave)
}

/** I segni di un dispositivo, uno per elemento. */
typealias StatoAllineato = Map<ChiaveElemento, Segno>

/** I tipi che descrivono una playlist, raccolti per uid. */
private val TIPI_PLAYLIST = setOf(TipoElemento.PLAYLIST, TipoElemento.VOCE_PLAYLIST, TipoElemento.ORDINE_PLAYLIST)

private fun uidDi(s: Segno): String = if (s.tipo == TipoElemento.VOCE_PLAYLIST) uidDellaVoce(s.chiave) else s.chiave

// ---------------------------------------------------------------------------------------------------------------------
// Chi vince

/**
 * Il segno che vince fra due versioni dello stesso elemento: la versione più alta. A versione identica (succede solo
 * se un dispositivo non rispetta il contratto) vince la presenza sulla cancellazione, che non perde dati, poi il
 * valore più grande: la scelta resta la stessa in qualunque ordine arrivino i segni.
 */
fun vince(a: Segno, b: Segno): Segno {
    require(a.id == b.id) { "Segni di elementi diversi: ${a.id} e ${b.id}" }
    val perVersione = a.versione.compareTo(b.versione)
    if (perVersione != 0) return if (perVersione > 0) a else b
    if (a.cancellato != b.cancellato) return if (a.cancellato) b else a
    return if (confrontaValori(a.valore, b.valore) >= 0) a else b
}

/** Il segno da salvare quando arriva [ricevuto] e c'è già [locale]; null se non cambia niente. */
fun unisci(locale: Segno?, ricevuto: Segno): Segno? = when {
    locale == null -> ricevuto
    locale == ricevuto -> null
    vince(locale, ricevuto) === ricevuto -> ricevuto
    else -> null
}

/** Risultato di [applica]: il nuovo stato e i segni che sono cambiati (prendono un numero progressivo nuovo). */
data class Applicazione(val stato: StatoAllineato, val cambiati: List<Segno>)

/** Applica [ricevuti] a [stato] con [unisci]. Rifarlo con gli stessi segni non cambia niente. */
fun applica(stato: StatoAllineato, ricevuti: Iterable<Segno>): Applicazione {
    val nuovo = LinkedHashMap(stato)
    val cambiati = LinkedHashMap<ChiaveElemento, Segno>()
    for (s in ricevuti) {
        val scelto = unisci(nuovo[s.id], s) ?: continue
        nuovo[s.id] = scelto
        cambiati[s.id] = scelto
    }
    return Applicazione(nuovo, cambiati.values.toList())
}

/** Lo stato che risulta da un insieme qualunque di segni, anche con più versioni dello stesso elemento. */
fun statoDi(segni: Iterable<Segno>): StatoAllineato = applica(emptyMap(), segni).stato

private fun confrontaValori(a: Valore?, b: Valore?): Int {
    fun genere(v: Valore?) = when (v) {
        null -> 0
        is Valore.Testo -> 1
        is Valore.Playlist -> 2
        is Valore.Ordine -> 3
    }
    if (genere(a) != genere(b)) return genere(a).compareTo(genere(b))
    return when (a) {
        null -> 0
        is Valore.Testo -> a.testo.compareTo((b as Valore.Testo).testo)
        is Valore.Playlist -> {
            val p = b as Valore.Playlist
            compareValuesBy(a, p, { it.nome }, { it.bloccoUnico }, { it.dati })
        }
        is Valore.Ordine -> {
            val altri = (b as Valore.Ordine).brani
            a.brani.zip(altri).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 }
                ?: a.brani.size.compareTo(altri.size)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Orologio ibrido

/**
 * Orologio ibrido di un dispositivo: [ultima] è l'ora più alta che conosce (sua o ricevuta). Una modifica prende
 * l'ora più grande fra quella del dispositivo e [ultima] più uno, quindi le ore di un dispositivo crescono sempre e
 * una modifica fatta dopo aver ricevuto vince anche con l'orologio del dispositivo indietro.
 */
data class Orologio(val dispositivo: String, val ultima: Long = 0) {
    /** La versione della prossima modifica; dopo averla usata, l'orologio va portato avanti con [dopo]. */
    fun prossima(adesso: Long): Versione = Versione(maxOf(adesso, ultima + 1), dispositivo)

    /** L'orologio dopo aver visto [versione] (propria o ricevuta). */
    fun dopo(versione: Versione): Orologio = if (versione.ora > ultima) copy(ultima = versione.ora) else this

    /** L'orologio dopo aver visto tutti i [segni]. */
    fun dopo(segni: Iterable<Segno>): Orologio {
        val piuAlta = segni.maxOfOrNull { it.versione.ora } ?: return this
        return if (piuAlta > ultima) copy(ultima = piuAlta) else this
    }
}

/** Esito del controllo degli orologi all'inizio di ogni allineamento. */
sealed interface EsitoOrologi {
    data object Ok : EsitoOrologi

    /** Differenza oltre 2 minuti: si avvisa ("controlla data e ora") ma si allinea. [differenzaMs] = remoto - locale. */
    data class Avviso(val differenzaMs: Long) : EsitoOrologi

    /**
     * Non si allinea: la differenza supera un giorno, oppure [modificaNelFuturo] è l'ora di una modifica ricevuta oltre
     * un giorno nel futuro (un telefono con la data sbagliata di un anno vincerebbe per sempre su tutto).
     */
    data class Stop(val differenzaMs: Long, val modificaNelFuturo: Long?) : EsitoOrologi
}

/** Oltre questa differenza fra gli orologi si avvisa. */
const val AVVISO_OROLOGI_MS: Long = 2 * 60 * 1000L

/** Oltre questa differenza, o con una modifica ricevuta oltre questo tempo nel futuro, non si allinea. */
const val LIMITE_OROLOGI_MS: Long = 24 * 60 * 60 * 1000L

/**
 * Controllo degli orologi: [adessoLocale] e [adessoRemoto] sono le ore dei due dispositivi scambiate all'inizio;
 * [ricevuti] le modifiche arrivate dall'altro (anche da un terzo, attraverso di lui), confrontate con l'ora locale.
 */
fun controllaOrologi(adessoLocale: Long, adessoRemoto: Long, ricevuti: Iterable<Segno> = emptyList()): EsitoOrologi {
    val differenza = adessoRemoto - adessoLocale
    val futura = ricevuti.maxOfOrNull { it.versione.ora }?.takeIf { it > adessoLocale + LIMITE_OROLOGI_MS }
    return when {
        abs(differenza) > LIMITE_OROLOGI_MS || futura != null -> EsitoOrologi.Stop(differenza, futura)
        abs(differenza) > AVVISO_OROLOGI_MS -> EsitoOrologi.Avviso(differenza)
        else -> EsitoOrologi.Ok
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Vista e impronta

/** Una playlist come si vede: [brani] nell'ordine in cui compaiono. */
data class PlaylistVista(
    val uid: String,
    val nome: String,
    val bloccoUnico: Boolean,
    val dati: String,
    val brani: List<String>,
)

/** Il contenuto allineato come lo vede chi usa l'app: è ciò che le tabelle vere devono contenere. */
data class Vista(
    val preferitiBrani: Set<String>,
    val preferitiAlbum: Set<String>,
    val playlist: Map<String, PlaylistVista>,
    val ascolti: Map<String, String>,
    val abbinamenti: Map<String, String>,
    val impostazioni: Map<String, String>,
    /** Gli artisti seguiti (v6): id e riga in JSON. */
    val artisti: Map<String, String> = emptyMap(),
    /** Le playlist e gli album fissati in cima (v7): chiave e riga in JSON. */
    val fissate: Map<String, String> = emptyMap(),
    /** Gli ordini personalizzati della Libreria (v7): elenco e riga in JSON. */
    val ordiniPersonali: Map<String, String> = emptyMap(),
)

/**
 * La vista di uno stato. Regole delle playlist:
 * - una playlist cancellata **torna** se dopo la cancellazione qualcuno vi ha aggiunto un brano o ne ha cambiato
 *   l'ordine (voce presente o ordine presente con versione più alta): vale l'ultima modifica e il brano aggiunto
 *   lontano non si perde. Torna con il nome conservato nel segno di cancellazione e con i soli brani non cancellati;
 * - playlist non seguita: i brani dell'ordine che hanno la voce presente (doppioni compresi), poi in fondo le voci
 *   presenti che l'ordine non ha, dalla più vecchia. Così un brano aggiunto sul telefono e uno sul PC restano tutti e
 *   due e un riordino non fa tornare un brano tolto altrove;
 * - playlist seguita ([Valore.Playlist.bloccoUnico]): i brani sono l'ordine, intero.
 */
fun vista(stato: StatoAllineato): Vista {
    val preferitiBrani = sortedSetOf<String>()
    val preferitiAlbum = sortedSetOf<String>()
    val ascolti = sortedMapOf<String, String>()
    val abbinamenti = sortedMapOf<String, String>()
    val impostazioni = sortedMapOf<String, String>()
    val artisti = sortedMapOf<String, String>()
    val fissate = sortedMapOf<String, String>()
    val ordiniPersonali = sortedMapOf<String, String>()
    val perPlaylist = HashMap<String, MutableList<Segno>>()
    for (s in stato.values) {
        if (s.tipo in TIPI_PLAYLIST) {
            perPlaylist.getOrPut(uidDi(s)) { mutableListOf() } += s
            continue
        }
        if (s.cancellato) continue
        when (s.tipo) {
            TipoElemento.PREFERITO_BRANO -> preferitiBrani += s.chiave
            TipoElemento.PREFERITO_ALBUM -> preferitiAlbum += s.chiave
            TipoElemento.ASCOLTO -> ascolti[s.chiave] = testoDi(s)
            TipoElemento.ABBINAMENTO_SPOTIFY -> abbinamenti[s.chiave] = testoDi(s)
            TipoElemento.IMPOSTAZIONI -> impostazioni[s.chiave] = testoDi(s)
            TipoElemento.ARTISTA_SEGUITO -> artisti[s.chiave] = testoDi(s)
            TipoElemento.FISSATA -> fissate[s.chiave] = testoDi(s)
            TipoElemento.ORDINE_PERSONALE -> ordiniPersonali[s.chiave] = testoDi(s)
            else -> Unit
        }
    }
    val playlist = sortedMapOf<String, PlaylistVista>()
    for ((uid, segni) in perPlaylist) playlistVista(uid, segni)?.let { playlist[uid] = it }
    return Vista(preferitiBrani, preferitiAlbum, playlist, ascolti, abbinamenti, impostazioni, artisti, fissate, ordiniPersonali)
}

private fun testoDi(s: Segno): String = (s.valore as? Valore.Testo)?.testo.orEmpty()

private fun playlistVista(uid: String, segni: List<Segno>): PlaylistVista? {
    val playlist = segni.firstOrNull { it.tipo == TipoElemento.PLAYLIST } ?: return null
    val ordine = segni.firstOrNull { it.tipo == TipoElemento.ORDINE_PLAYLIST && !it.cancellato }
    val voci = segni.filter { it.tipo == TipoElemento.VOCE_PLAYLIST && !it.cancellato }
    if (playlist.cancellato) {
        val modificataDopo = voci.any { it.versione > playlist.versione } ||
            (ordine != null && ordine.versione > playlist.versione)
        if (!modificataDopo) return null
    }
    val dati = playlist.valore as? Valore.Playlist ?: Valore.Playlist(nome = "", bloccoUnico = false)
    val elenco = (ordine?.valore as? Valore.Ordine)?.brani.orEmpty()
    val brani = if (dati.bloccoUnico) elenco else {
        val presenti = voci.mapTo(HashSet()) { branoDellaVoce(it.chiave) }
        val inOrdine = elenco.filter { it in presenti }
        val giaInOrdine = inOrdine.toHashSet()
        inOrdine + voci.filter { branoDellaVoce(it.chiave) !in giaInOrdine }
            .sortedWith(compareBy<Segno> { it.versione }.thenBy { it.chiave })
            .map { branoDellaVoce(it.chiave) }
    }
    return PlaylistVista(uid, dati.nome, dati.bloccoUnico, dati.dati, brani)
}

/**
 * L'impronta del contenuto allineato: SHA-256 in esadecimale della [vista]. È uguale solo se due librerie mostrano gli
 * stessi preferiti, playlist (nome, dati, brani e ordine), ascolti, abbinamenti e impostazioni; non dipende dalle
 * versioni né dai segni di cancellazione, quindi confronta ciò che si vede.
 */
fun impronta(stato: StatoAllineato): String = improntaDella(vista(stato))

/** L'impronta di una [vista] già calcolata. */
fun improntaDella(vista: Vista): String {
    val digest = MessageDigest.getInstance("SHA-256")
    // Ogni campo con la sua lunghezza davanti: due contenuti diversi non danno mai gli stessi byte.
    fun campo(testo: String) {
        val byte = testo.toByteArray(Charsets.UTF_8)
        digest.update(byteArrayOf((byte.size ushr 24).toByte(), (byte.size ushr 16).toByte(), (byte.size ushr 8).toByte(), byte.size.toByte()))
        digest.update(byte)
    }
    fun elenco(tipo: TipoElemento, chiavi: Collection<String>) {
        campo(tipo.codice)
        campo(chiavi.size.toString())
        chiavi.forEach(::campo)
    }
    fun mappa(tipo: TipoElemento, valori: Map<String, String>) {
        campo(tipo.codice)
        campo(valori.size.toString())
        valori.forEach { (k, v) -> campo(k); campo(v) }
    }
    elenco(TipoElemento.PREFERITO_BRANO, vista.preferitiBrani.sorted())
    elenco(TipoElemento.PREFERITO_ALBUM, vista.preferitiAlbum.sorted())
    campo(TipoElemento.PLAYLIST.codice)
    campo(vista.playlist.size.toString())
    for (p in vista.playlist.values.sortedBy { it.uid }) {
        campo(p.uid)
        campo(p.nome)
        campo(p.bloccoUnico.toString())
        campo(p.dati)
        elenco(TipoElemento.ORDINE_PLAYLIST, p.brani)
    }
    mappa(TipoElemento.ASCOLTO, vista.ascolti.toSortedMap())
    mappa(TipoElemento.ABBINAMENTO_SPOTIFY, vista.abbinamenti.toSortedMap())
    mappa(TipoElemento.IMPOSTAZIONI, vista.impostazioni.toSortedMap())
    // Solo se ce ne sono: senza artisti l'impronta resta quella della versione 5 (e di chi non li conosce ancora).
    if (vista.artisti.isNotEmpty()) mappa(TipoElemento.ARTISTA_SEGUITO, vista.artisti.toSortedMap())
    // Lo stesso per le fissate e gli ordini personalizzati (v7): senza, l'impronta è quella della versione 6.
    if (vista.fissate.isNotEmpty()) mappa(TipoElemento.FISSATA, vista.fissate.toSortedMap())
    if (vista.ordiniPersonali.isNotEmpty()) mappa(TipoElemento.ORDINE_PERSONALE, vista.ordiniPersonali.toSortedMap())
    return digest.digest().joinToString("") { "%02x".format(it) }
}

// ---------------------------------------------------------------------------------------------------------------------
// Prima unione

/** Numeri di una libreria per l'anteprima della prima unione. */
data class Conteggi(val playlist: Int, val preferitiBrani: Int, val preferitiAlbum: Int, val ascolti: Int)

/**
 * Anteprima della prima unione, prima di toccare qualunque cosa. [unitePerNome]: nomi delle playlist che diventano una
 * sola. [toltiDalLocale] e [toltiDalRemoto]: elementi che spariscono da quel dispositivo perché l'altro li ha
 * cancellati dopo (preferiti, album, playlist, ascolti, abbinamenti; le playlist unite per nome non ci sono).
 */
data class AnteprimaUnione(
    val locale: Conteggi,
    val remoto: Conteggi,
    val dopo: Conteggi,
    val unitePerNome: List<String>,
    val toltiDalLocale: List<ChiaveElemento>,
    val toltiDalRemoto: List<ChiaveElemento>,
)

/**
 * Risultato di [primaUnione]: le [modifiche] sono modifiche locali (con versione nuova) da applicare dopo i segni
 * ricevuti; tornano all'altro con l'allineamento normale. [orologio]: l'orologio locale dopo l'unione.
 */
data class PrimaUnione(val anteprima: AnteprimaUnione, val modifiche: List<Segno>, val orologio: Orologio)

/**
 * La prima unione fra due dispositivi che hanno già dati (parte 2.5 del piano). La calcola il PC: [locale] è il suo
 * stato prima di applicare quello ricevuto, [remoto] tutto lo stato del telefono (le novità dal numero zero).
 *
 * Oltre alla regola normale ([vince]), che già dà l'unione di preferiti e ascolti senza doppioni e una sola playlist
 * per uid:
 * - le playlist fatte a mano (non seguite e senza uid [PREFISSO_ESTERNO]) con lo stesso nome, senza badare a
 *   maiuscole e spazi, una da una parte e una dall'altra con uid diversi, diventano una: resta quella modificata più di
 *   recente (a parità l'uid più piccolo), con il suo ordine e poi in fondo i brani che le mancavano, nell'ordine
 *   delle altre; le altre si cancellano con un segno, così un terzo dispositivo fa lo stesso. Se il gruppo comprende
 *   più playlist con quel nome sullo stesso dispositivo, diventano una anche quelle (nessun brano si perde);
 * - impostazioni che nessuno ha cambiato dopo l'aggiornamento (ora zero da tutte e due le parti): quelle del telefono.
 */
fun primaUnione(locale: StatoAllineato, remoto: StatoAllineato, orologio: Orologio, adesso: Long): PrimaUnione {
    val oraUnione = orologio.dopo(locale.values).dopo(remoto.values)
    val versione = oraUnione.prossima(adesso)
    val unito = applica(locale, remoto.values).stato
    val vistaLocale = vista(locale)
    val vistaRemota = vista(remoto)
    val vistaUnita = vista(unito)
    val modifiche = mutableListOf<Segno>()
    val unitePerNome = mutableListOf<String>()
    val assorbite = HashSet<String>()

    val ultimaModifica = HashMap<String, Versione>()
    for (s in unito.values) {
        if (s.tipo !in TIPI_PLAYLIST) continue
        ultimaModifica.merge(uidDi(s), s.versione) { a, b -> maxOf(a, b) }
    }
    for (gruppo in gruppiStessoNome(vistaLocale, vistaRemota, vistaUnita)) {
        val perRecenza = gruppo.sortedWith(compareByDescending<String> { ultimaModifica.getValue(it) }.thenBy { it })
        val tenuta = vistaUnita.playlist.getValue(perRecenza.first())
        val brani = tenuta.brani.toMutableList()
        val presenti = brani.toHashSet()
        for (uid in perRecenza.drop(1)) for (b in vistaUnita.playlist.getValue(uid).brani) if (presenti.add(b)) brani += b
        if (brani.size > tenuta.brani.size) {
            for (b in brani.drop(tenuta.brani.size)) modifiche += Segno(TipoElemento.VOCE_PLAYLIST, chiaveVoce(tenuta.uid, b), versione)
            modifiche += Segno(TipoElemento.ORDINE_PLAYLIST, tenuta.uid, versione, valore = Valore.Ordine(brani))
        }
        for (uid in perRecenza.drop(1)) {
            val dati = unito[ChiaveElemento(TipoElemento.PLAYLIST, uid)]?.valore
            modifiche += Segno(TipoElemento.PLAYLIST, uid, versione, cancellato = true, valore = dati)
            assorbite += uid
        }
        unitePerNome += tenuta.nome
    }

    for ((chiave, delTelefono) in remoto) {
        if (chiave.tipo != TipoElemento.IMPOSTAZIONI || delTelefono.cancellato) continue
        val delPc = locale[chiave] ?: continue
        if (delPc.versione.ora != 0L || delTelefono.versione.ora != 0L) continue
        val scelto = unito.getValue(chiave)
        if (scelto.cancellato || scelto.valore != delTelefono.valore) {
            modifiche += Segno(TipoElemento.IMPOSTAZIONI, chiave.chiave, versione, valore = delTelefono.valore)
        }
    }

    val vistaFinale = vista(applica(unito, modifiche).stato)
    fun tolti(prima: Vista): List<ChiaveElemento> = buildList {
        prima.preferitiBrani.filter { it !in vistaFinale.preferitiBrani }.forEach { add(ChiaveElemento(TipoElemento.PREFERITO_BRANO, it)) }
        prima.preferitiAlbum.filter { it !in vistaFinale.preferitiAlbum }.forEach { add(ChiaveElemento(TipoElemento.PREFERITO_ALBUM, it)) }
        prima.playlist.keys.filter { it !in vistaFinale.playlist && it !in assorbite }.forEach { add(ChiaveElemento(TipoElemento.PLAYLIST, it)) }
        prima.ascolti.keys.filter { it !in vistaFinale.ascolti }.forEach { add(ChiaveElemento(TipoElemento.ASCOLTO, it)) }
        prima.abbinamenti.keys.filter { it !in vistaFinale.abbinamenti }.forEach { add(ChiaveElemento(TipoElemento.ABBINAMENTO_SPOTIFY, it)) }
        prima.artisti.keys.filter { it !in vistaFinale.artisti }.forEach { add(ChiaveElemento(TipoElemento.ARTISTA_SEGUITO, it)) }
    }
    val anteprima = AnteprimaUnione(
        locale = conteggiDi(vistaLocale),
        remoto = conteggiDi(vistaRemota),
        dopo = conteggiDi(vistaFinale),
        unitePerNome = unitePerNome,
        toltiDalLocale = tolti(vistaLocale),
        toltiDalRemoto = tolti(vistaRemota),
    )
    return PrimaUnione(anteprima, modifiche, if (modifiche.isEmpty()) oraUnione else oraUnione.dopo(versione))
}

private fun conteggiDi(v: Vista) = Conteggi(v.playlist.size, v.preferitiBrani.size, v.preferitiAlbum.size, v.ascolti.size)

private fun normalizzaNome(nome: String): String = nome.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

private fun fattaAMano(p: PlaylistVista): Boolean = !p.bloccoUnico && !p.uid.startsWith(PREFISSO_ESTERNO)

/**
 * Gruppi di uid (almeno due) da unire per nome. Il nome è quello che la playlist ha dopo l'unione normale, così una
 * playlist rinominata da una parte non fa da ponte fra due playlist che ora hanno nomi diversi. Un gruppo si forma solo
 * fra uid che stanno da una parte sola: quelli presenti su tutti e due i dispositivi sono già una playlist e non si
 * toccano, e due playlist omonime sullo stesso dispositivo restano due se l'altro non ha nessuna playlist omonima nuova.
 */
private fun gruppiStessoNome(locale: Vista, remota: Vista, unita: Vista): List<Set<String>> {
    val perNome = unita.playlist.values
        .filter { fattaAMano(it) && (it.uid in locale.playlist || it.uid in remota.playlist) }
        .groupBy({ normalizzaNome(it.nome) }, { it.uid })
    val gruppi = mutableListOf<Set<String>>()
    for (uids in perNome.values) {
        val soloLocali = uids.filter { it in locale.playlist && it !in remota.playlist }
        val soloRemoti = uids.filter { it in remota.playlist && it !in locale.playlist }
        if (soloLocali.isNotEmpty() && soloRemoti.isNotEmpty()) gruppi += (soloLocali + soloRemoti).toSet()
    }
    return gruppi.sortedBy { it.min() }
}

// ---------------------------------------------------------------------------------------------------------------------
// Freno sulle cancellazioni grandi

/**
 * Gli elementi che un allineamento toglierebbe dalla [vista] locale, per tipo ([TipoElemento.VOCE_PLAYLIST]: brani
 * tolti da playlist non seguite che restano; i brani di una playlist che sparisce contano come la sola playlist), e
 * quanti ce n'erano prima.
 */
data class Cancellazioni(val chiavi: Map<TipoElemento, List<String>>, val presentiPrima: Map<TipoElemento, Int>) {
    val nessuna: Boolean get() = chiavi.values.all { it.isEmpty() }
}

/** Cosa toglierebbe dal dispositivo l'applicazione di [ricevuti] a [locale]. */
fun cancellazioni(locale: StatoAllineato, ricevuti: Iterable<Segno>): Cancellazioni {
    val prima = vista(locale)
    val dopo = vista(applica(locale, ricevuti).stato)
    val voci = buildList {
        for ((uid, p) in prima.playlist) {
            val ora = dopo.playlist[uid] ?: continue
            if (p.bloccoUnico || ora.bloccoUnico) continue
            val restano = ora.brani.toHashSet()
            p.brani.distinct().filter { it !in restano }.forEach { add(chiaveVoce(uid, it)) }
        }
    }
    val chiavi = mapOf(
        TipoElemento.PREFERITO_BRANO to prima.preferitiBrani.filter { it !in dopo.preferitiBrani },
        TipoElemento.PREFERITO_ALBUM to prima.preferitiAlbum.filter { it !in dopo.preferitiAlbum },
        TipoElemento.PLAYLIST to prima.playlist.keys.filter { it !in dopo.playlist },
        TipoElemento.VOCE_PLAYLIST to voci,
        TipoElemento.ASCOLTO to prima.ascolti.keys.filter { it !in dopo.ascolti },
        TipoElemento.ABBINAMENTO_SPOTIFY to prima.abbinamenti.keys.filter { it !in dopo.abbinamenti },
        TipoElemento.ARTISTA_SEGUITO to prima.artisti.keys.filter { it !in dopo.artisti },
    ).filterValues { it.isNotEmpty() }
    val presentiPrima = mapOf(
        TipoElemento.PREFERITO_BRANO to prima.preferitiBrani.size,
        TipoElemento.PREFERITO_ALBUM to prima.preferitiAlbum.size,
        TipoElemento.PLAYLIST to prima.playlist.size,
        TipoElemento.VOCE_PLAYLIST to prima.playlist.values.filterNot { it.bloccoUnico }.sumOf { it.brani.distinct().size },
        TipoElemento.ASCOLTO to prima.ascolti.size,
        TipoElemento.ABBINAMENTO_SPOTIFY to prima.abbinamenti.size,
        TipoElemento.ARTISTA_SEGUITO to prima.artisti.size,
    )
    return Cancellazioni(chiavi, presentiPrima)
}

/**
 * Il freno (parte 2.6, con la decisione di Claudio dell'08/12/2026: "va bene da 3 elementi in su"): scatta se un
 * allineamento toglierebbe più di [massimoPerTipo] elementi dello stesso tipo, oppure ALMENO [minimo] elementi e anche
 * più del [percentuale] per cento dei preferiti (brani o album) o delle playlist. Il minimo evita la domanda per un
 * solo cuore tolto da una libreria piccola (5 preferiti e 1 tolto: non scatta; 20 preferiti e 3 tolti: scatta).
 */
data class Freno(val massimoPerTipo: Int = 20, val percentuale: Int = 10, val minimo: Int = 3) {
    fun scatta(c: Cancellazioni): Boolean = c.chiavi.any { (tipo, chiavi) ->
        chiavi.size > massimoPerTipo ||
            (tipo in TIPI_IN_PERCENTUALE && chiavi.size >= minimo &&
                chiavi.size * 100L > percentuale.toLong() * (c.presentiPrima[tipo] ?: 0))
    }

    private companion object {
        val TIPI_IN_PERCENTUALE = setOf(TipoElemento.PREFERITO_BRANO, TipoElemento.PREFERITO_ALBUM, TipoElemento.PLAYLIST, TipoElemento.ARTISTA_SEGUITO)
    }
}

/** Risposta "No, tienili" al freno: [segni] sono modifiche locali da applicare dopo i ricevuti. */
data class Rifiuto(val segni: List<Segno>, val orologio: Orologio)

/**
 * "No, tienili": gli elementi di [cancellazioni] tornano presenti con una versione nuova, più alta di tutte quelle
 * ricevute, e quindi tornano anche sull'altro dispositivo. Una playlist torna con nome, dati e brani di prima; un
 * brano tolto da una playlist torna in fondo, se l'ordine ricevuto non lo ha più.
 */
fun rifiutaCancellazioni(
    locale: StatoAllineato,
    ricevuti: Iterable<Segno>,
    cancellazioni: Cancellazioni,
    orologio: Orologio,
    adesso: Long,
): Rifiuto {
    val ora = orologio.dopo(locale.values).dopo(ricevuti)
    val versione = ora.prossima(adesso)
    val prima = vista(locale)
    val segni = buildList {
        for ((tipo, chiavi) in cancellazioni.chiavi) for (chiave in chiavi) when (tipo) {
            TipoElemento.PLAYLIST -> {
                val p = prima.playlist.getValue(chiave)
                add(Segno(TipoElemento.PLAYLIST, chiave, versione, valore = Valore.Playlist(p.nome, p.bloccoUnico, p.dati)))
                add(Segno(TipoElemento.ORDINE_PLAYLIST, chiave, versione, valore = Valore.Ordine(p.brani)))
                if (!p.bloccoUnico) p.brani.distinct().forEach { add(Segno(TipoElemento.VOCE_PLAYLIST, chiaveVoce(chiave, it), versione)) }
            }
            TipoElemento.VOCE_PLAYLIST -> add(Segno(TipoElemento.VOCE_PLAYLIST, chiave, versione))
            else -> add(Segno(tipo, chiave, versione, valore = locale[ChiaveElemento(tipo, chiave)]?.valore))
        }
    }
    return Rifiuto(segni, if (segni.isEmpty()) ora else ora.dopo(versione))
}
