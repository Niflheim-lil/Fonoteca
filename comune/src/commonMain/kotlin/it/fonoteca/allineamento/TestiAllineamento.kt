package it.fonoteca.allineamento

import it.fonoteca.Marchio
import it.fonoteca.conNumero
import it.fonoteca.dati.CopiaAutomatica
import it.fonoteca.dati.MotivoCopia
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * I testi della sezione "Telefono e PC" (fase 5, fetta Z8), parola per parola quelli della parte 4 del piano; dove il
 * piano non dice niente, frasi brevi nello stesso tono. Le stesse frasi sul telefono e sul PC: cambia solo chi è "qui"
 * ([sulPc]). Mai trattini lunghi.
 */
object TestiAllineamento {
    const val TITOLO = "Telefono e PC"
    const val SPIEGAZIONE =
        "Preferiti, playlist, cronologia e impostazioni restano uguali sul telefono e sul PC, quando sono sulla stessa rete Wi-Fi."
    const val ABBINA_UN_PC = "Abbina un PC"
    const val ABBINA_UN_TELEFONO = "Abbina un telefono"

    // ---- Abbinare, sul telefono
    const val ISTRUZIONI_TELEFONO = "Apri Brotify sul PC: Impostazioni, Telefono e PC, Abbina un telefono."
    fun questoTelefono(nome: String) = "Questo telefono si chiama «$nome»."
    fun pcVuoleAbbinarsi(nomePc: String) = "Il PC «$nomePc» vuole abbinarsi. Scrivi il codice di 6 cifre che vedi sul PC."
    const val ABBINA = "Abbina"
    const val CODICE_SBAGLIATO = "Codice sbagliato. Sul PC c'è un codice nuovo: riprova."
    const val SEI_CIFRE = "Scrivi le 6 cifre del codice."
    const val IN_ATTESA_DEL_PC = "In attesa del PC…"

    // ---- Abbinare, sul PC
    const val ISTRUZIONI_PC = "Sul telefono apri Brotify: Impostazioni, Telefono e PC, Abbina un PC."
    fun questoPc(nome: String) = "Questo PC si chiama «$nome»."
    const val TELEFONI_PRONTI = "Telefoni pronti:"
    const val NESSUN_TELEFONO_PRONTO = "Nessun telefono pronto per ora."
    const val SCEGLI = "Scegli"
    const val SCRIVILO = "Scrivilo sul telefono. Il codice vale 5 minuti."
    const val CODICE_NUOVO_SUL_PC = "Codice sbagliato. Ecco un codice nuovo: scrivilo sul telefono."

    // ---- L'indirizzo scritto a mano (0.10.1): reti che bloccano la ricerca
    fun indirizzoQuestoTelefono(indirizzo: String) = "Indirizzo di questo telefono: $indirizzo"
    const val NON_LO_TROVI = "Non lo trovi? Scrivi l'indirizzo"
    const val DOVE_INDIRIZZO_ABBINA = "Sul telefono, in «Abbina un PC», c'è l'indirizzo da scrivere qui."
    const val DOVE_INDIRIZZO_ABBINATO = "L'indirizzo è sul telefono, in Impostazioni, Telefono e PC, quando il PC non si collega."
    const val SCRIVI_L_INDIRIZZO = "Scrivi l'indirizzo"
    const val COLLEGA = "Collega"
    const val ESEMPIO_INDIRIZZO = "192.168.1.23:41234"
    const val INDIRIZZO_NON_VALIDO = "Indirizzo non valido: scrivi i numeri che vedi sul telefono, per esempio 192.168.1.23:41234."
    const val NON_RISPONDE_ALL_INDIRIZZO = "Il telefono non risponde a quell'indirizzo: controlla che «Abbina un PC» sia aperto sul telefono."

    /** Il codice grande, in due gruppi da tre: "482 913". */
    fun codiceGrande(cifre: String) = if (cifre.length == 6) "${cifre.take(3)} ${cifre.drop(3)}" else cifre

    // ---- Abbinare, tutti e due
    const val TROPPI_TENTATIVI = "Troppi tentativi: ricomincia dall'inizio."

    /** Revisione di sicurezza della Z5: chi è sulla stessa rete può occupare lo sportello o consumare i 3 errori. */
    const val RETE_CONDIVISA =
        "Se qualcuno sulla stessa rete prova codici a caso, l'abbinamento può non riuscire: basta ricominciare."
    const val CODICE_SCADUTO = "Il codice è scaduto: ricomincia dall'inizio."
    const val ANNULLATO = "Sul telefono l'abbinamento è stato chiuso: ricomincia dall'inizio."
    const val SPORTELLO_CHIUSO = "Sul telefono l'abbinamento non è aperto: tocca «Abbina un PC» e riprova."
    const val OCCUPATO = "Il telefono sta già facendo un abbinamento: riprova fra poco."
    const val NON_RIUSCITO = "L'abbinamento non è riuscito: ricomincia dall'inizio."
    fun abbinato(nome: String) = "Abbinato con «$nome»."
    fun giaAbbinato(nome: String?) =
        if (nome == null) "L'altro dispositivo ha una versione vecchia di Brotify e ha ancora l'abbinamento: aggiornalo, oppure togli lì l'abbinamento (Impostazioni, Telefono e PC) e riprova."
        else "«$nome» ha una versione vecchia di Brotify e ha ancora l'abbinamento: aggiornalo, oppure togli lì l'abbinamento e riprova."

    // ---- Altri messaggi
    const val RETE = "Il telefono e il PC non si vedono: sono sullo stesso Wi-Fi? Alcune reti per ospiti tengono separati i dispositivi."

    /**
     * Quando solo alcuni dispositivi non si vedono (11/12: «TIMBALLO» non raggiungibile con «Biscotto» collegato, e la
     * nota della rete non compariva).
     */
    fun nonSiVedono(nomi: List<String>, sulPc: Boolean): String {
        val chi = nomi.joinToString(", ") { "«$it»" }
        val verbo = if (nomi.size == 1) "non si vede" else "non si vedono"
        return if (sulPc) "$chi $verbo: se è acceso sullo stesso Wi-Fi, fai clic sul suo nome qui sopra e scegli «Scrivi l'indirizzo»: l'indirizzo è sul telefono, nella stessa pagina."
        else "$chi $verbo: se è acceso sullo stesso Wi-Fi, sul PC apri Impostazioni, Telefono e PC, e scrivi l'indirizzo qui sotto."
    }

    /** Il telefono ha già [ProtocolloAllineamento.PC_MASSIMI] PC abbinati (11/12, Claudio: fino a 3). */
    val TROPPI_PC = "Questo telefono ha già ${ProtocolloAllineamento.PC_MASSIMI} PC abbinati, il massimo: togline uno per abbinarne un altro."
    const val VERSIONE = "Il telefono ha una versione di Brotify troppo vecchia per allinearsi: aggiornalo."
    const val OLTRE_UN_GIORNO = "La differenza supera un giorno: non allineo finché non la sistemi."
    const val MODIFICA_NEL_FUTURO = "Una modifica ha una data oltre un giorno nel futuro: controlla data e ora."

    /** "L'ora del PC e quella del telefono sono diverse di 3 ore: controlla data e ora." */
    fun orologi(differenzaMs: Long): String = "L'ora del PC e quella del telefono sono diverse di ${durata(differenzaMs)}: controlla data e ora."

    private fun durata(ms: Long): String {
        val minuti = (abs(ms) / 60_000.0).roundToLong().toInt()
        val ore = (abs(ms) / 3_600_000.0).roundToLong().toInt()
        return when {
            minuti < 60 -> conNumero(minuti, "minuto", "minuti")
            ore < 48 -> conNumero(ore, "ora", "ore")
            else -> conNumero(ore / 24, "giorno", "giorni")
        }
    }

    /** Il messaggio dell'esito che non va (orologi, freno dell'altro), null se è andato bene o non c'è niente da dire. */
    fun esito(e: EsitoAllineamento?, sulPc: Boolean): String? = when (e) {
        is EsitoAllineamento.Allineati -> e.differenzaOrologiMs?.let(::orologi)
        is EsitoAllineamento.OrologiDiversi ->
            if (e.modificaNelFuturo != null && abs(e.differenzaMs) <= LIMITE_OROLOGI_MS) "$MODIFICA_NEL_FUTURO $OLTRE_UN_GIORNO"
            else "${orologi(e.differenzaMs)} $OLTRE_UN_GIORNO"
        is EsitoAllineamento.FermoDallAltro -> when (e.motivo) {
            Esito.FRENO -> if (sulPc) "Sul telefono c'è una domanda: apri Brotify sul telefono, Impostazioni, Telefono e PC."
                else "Sul PC c'è una domanda: apri Brotify sul PC, Impostazioni, Telefono e PC."
            Esito.OROLOGI -> OLTRE_UN_GIORNO
            else -> null
        }
        else -> null
    }

    // ---- Togliere l'abbinamento
    const val ALLINEA_ADESSO = "Allinea adesso"
    const val CAMBIA_NOME = "Cambia nome"
    const val TOGLI_ABBINAMENTO = "Togli abbinamento"
    const val TOGLI = "Togli"
    const val ANNULLA = "Annulla"
    /** Parte 4 del piano: se l'altro non è collegato lo saprà alla prossima volta (Z8b), non serve toglierlo a mano. */
    fun togliDomanda(nome: String) =
        "Togli l'abbinamento con «$nome»? Su tutti e due resta tutto quello che c'è adesso; da ora le modifiche non passano più."

    /** Solo per un rifiuto firmato ([AvvisiSessione.tolto] nella sessione cifrata), mai per un rifiuto in chiaro. */
    fun nonRiconosce(nomeAltro: String, sulPc: Boolean) =
        "«$nomeAltro» non riconosce più questo ${if (sulPc) "PC" else "telefono"}: abbinamento tolto."
    fun nonRaggiungibileAdesso(nome: String) = "«$nome» non è raggiungibile adesso: si allinea appena c'è."

    // ---- Prima unione (sul PC)
    const val PRIMA_DI_UNIRE = "Prima di unire, Brotify salva una copia di tutti e due."
    const val UNISCI = "Unisci"
    const val NON_ORA = "Non ora"
    fun primaUnioneCon(nome: String) = "Prima unione con «$nome»"

    /** L'anteprima di 2.5: i numeri del telefono, del PC e dopo l'unione, le playlist unite per nome e cosa si toglie. */
    fun anteprima(a: AnteprimaPrimaUnione): List<String> = buildList {
        val u = a.unione
        add("Sul telefono: ${conteggi(u.remoto)}.")
        add("Sul PC: ${conteggi(u.locale)}.")
        add("Dopo l'unione: ${conteggi(u.dopo)}.")
        if (u.unitePerNome.isNotEmpty()) add("Queste playlist hanno lo stesso nome e diventano una sola: ${u.unitePerNome.joinToString(", ")}.")
        if (u.toltiDalLocale.isNotEmpty()) add("Tolti sul telefono, si tolgono anche dal PC: ${elementi(u.toltiDalLocale.groupingBy { it.tipo }.eachCount())}.")
        if (u.toltiDalRemoto.isNotEmpty()) add("Tolti sul PC, si tolgono anche dal telefono: ${elementi(u.toltiDalRemoto.groupingBy { it.tipo }.eachCount())}.")
    }

    private fun conteggi(c: Conteggi): String = buildList {
        add(conNumero(c.playlist, "playlist", "playlist"))
        add(conNumero(c.preferitiBrani, "preferito", "preferiti").conMigliaia())
        if (c.preferitiAlbum > 0) add(conNumero(c.preferitiAlbum, "album preferito", "album preferiti"))
        add(conNumero(c.ascolti, "ascolto", "ascolti").conMigliaia())
    }.joinToString(", ")

    // ---- Freno (piano 2.6)
    const val SI_TOGLI = "Sì, togli"
    const val NO_TIENILI = "No, tienili"

    /** La notifica del telefono in secondo piano quando scatta il freno (Z8b): l'unica notifica dell'allineamento. */
    fun notificaFreno(nomePc: String) = "${Marchio.NOME}: una domanda sull'allineamento con «$nomePc»"

    /** Il nome del canale delle notifiche nelle impostazioni di Android. */
    const val CANALE_NOTIFICHE = TITOLO

    /** "Il PC vuole togliere 150 preferiti da questo telefono. Va bene?" */
    fun freno(c: Cancellazioni, sulPc: Boolean): String {
        val chi = if (sulPc) "Il telefono" else "Il PC"
        val dove = if (sulPc) "questo PC" else "questo telefono"
        return "$chi vuole togliere ${elementi(c.chiavi.mapValues { it.value.size })} da $dove. Va bene?"
    }

    private fun elementi(quanti: Map<TipoElemento, Int>): String {
        val parti = TipoElemento.entries.mapNotNull { t ->
            val n = quanti[t]?.takeIf { it > 0 } ?: return@mapNotNull null
            when (t) {
                TipoElemento.PREFERITO_BRANO -> conNumero(n, "preferito", "preferiti")
                TipoElemento.PREFERITO_ALBUM -> conNumero(n, "album preferito", "album preferiti")
                TipoElemento.PLAYLIST -> conNumero(n, "playlist", "playlist")
                TipoElemento.VOCE_PLAYLIST -> conNumero(n, "brano dalle playlist", "brani dalle playlist")
                TipoElemento.ORDINE_PLAYLIST -> conNumero(n, "ordine di playlist", "ordini di playlist")
                TipoElemento.ASCOLTO -> conNumero(n, "ascolto", "ascolti")
                TipoElemento.ABBINAMENTO_SPOTIFY -> conNumero(n, "abbinamento con Spotify", "abbinamenti con Spotify")
                TipoElemento.ARTISTA_SEGUITO -> conNumero(n, "artista seguito", "artisti seguiti")
                TipoElemento.FISSATA -> conNumero(n, "elemento fissato in cima", "elementi fissati in cima")
                TipoElemento.ORDINE_PERSONALE -> conNumero(n, "ordine personalizzato", "ordini personalizzati")
                else -> conNumero(n, "elemento", "elementi")
            }.conMigliaia()
        }
        return if (parti.size <= 1) parti.joinToString() else parti.dropLast(1).joinToString(", ") + " e " + parti.last()
    }

    // ---- Righe di stato
    const val UNIONE_DA_CONFERMARE = "Unione da confermare"
    const val FERMO_CON_DOMANDA = "Allineamento fermo: c'è una domanda"
    const val COLLEGATO_NON_ALLINEATO = "Collegato, non ancora allineato"
    const val FINE = "Fine"
    const val SALVA = "Salva"
    const val UN_MOMENTO = "Un momento…"

    /** Il numero con il punto delle migliaia: 1.200, 3.400. */
    fun migliaia(n: Int): String = String.format(Locale.ITALY, "%,d", n)

    /** Il numero in testa a un testo di [conNumero], con il punto delle migliaia. */
    private fun String.conMigliaia(): String {
        val n = substringBefore(' ').toIntOrNull() ?: return this
        return migliaia(n) + substring(substringBefore(' ').length)
    }

    /** Quando, rispetto ad [adesso]: "adesso", "oggi alle 21:14", "ieri alle 22:03", altrimenti la data ("il 7 dicembre"). */
    fun quando(ms: Long, adesso: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        if (adesso - ms in -ADESSO_MS..ADESSO_MS) return "adesso"
        val t = Instant.ofEpochMilli(ms).atZone(zona)
        val oggi = Instant.ofEpochMilli(adesso).atZone(zona).toLocalDate()
        val ora = "%02d:%02d".format(t.hour, t.minute)
        return when (t.toLocalDate()) {
            oggi -> "oggi alle $ora"
            oggi.minusDays(1) -> "ieri alle $ora"
            else -> data(t.toLocalDate(), oggi)
        }
    }

    private fun data(d: LocalDate, oggi: LocalDate): String =
        "il ${d.dayOfMonth} ${MESI[d.monthValue - 1]}" + if (d.year != oggi.year) " ${d.year}" else ""

    /** Il nome di un dispositivo come lo mostra la sezione: «Redmi 12». */
    fun nome(nome: String) = "«$nome»"

    /**
     * La riga di un dispositivo abbinato: «PC di casa»: Allineato adesso / oggi alle 21:14 / Non raggiungibile. Ultimo
     * allineamento ieri alle 22:03 / Allineo… 1.200 di 3.400. La sezione la mostra su due righe: [nome] sopra, [stato] sotto.
     */
    fun rigaStato(d: DispositivoInSezione, adesso: Long, zona: ZoneId = ZoneId.systemDefault()): String = "${nome(d.nome)}: ${stato(d, adesso, zona)}"

    fun stato(d: DispositivoInSezione, adesso: Long, zona: ZoneId = ZoneId.systemDefault()): String {
        d.avanzamento?.let { return "Allineo… ${migliaia(it.fatti)} di ${migliaia(it.totale)}" }
        val ultimo = d.ultimoAllineamento
        if (!d.raggiungibile) return if (ultimo == null) "Non raggiungibile" else "Non raggiungibile. Ultimo allineamento ${quando(ultimo, adesso, zona)}"
        if (d.domanda is DomandaInSezione.PrimaUnione) return UNIONE_DA_CONFERMARE
        if (d.domanda is DomandaInSezione.Freno) return FERMO_CON_DOMANDA
        return if (ultimo == null) COLLEGATO_NON_ALLINEATO else "Allineato ${quando(ultimo, adesso, zona)}"
    }

    /**
     * La riga piccola in fondo alla barra laterale del PC e nel suggerimento dell'area di notifica: null senza
     * abbinamenti (allora restano quelle di prima). Il nome senza virgolette, come nel piano ("Allineato con Redmi 12").
     */
    fun rigaBreve(dispositivi: List<DispositivoInSezione>): String? {
        if (dispositivi.isEmpty()) return null
        dispositivi.firstOrNull { it.domanda != null && !it.domandaNascosta && it.raggiungibile }?.let { return "Una domanda da ${it.nome}" }
        dispositivi.firstOrNull { it.avanzamento != null }?.let { return "Allineo con ${it.nome}…" }
        val collegati = dispositivi.filter { it.raggiungibile }
        val allineati = collegati.filter { it.ultimoAllineamento != null }
        if (allineati.isNotEmpty()) return "Allineato con ${nomi(allineati)}"
        if (collegati.isNotEmpty()) return "Collegato con ${nomi(collegati)}"
        return "${nomi(dispositivi)} non raggiungibile"
    }

    private fun nomi(d: List<DispositivoInSezione>): String =
        if (d.size == 1) d.single().nome else d.dropLast(1).joinToString(", ") { it.nome } + " e " + d.last().nome

    // ---- Copie automatiche
    const val COPIE_AUTOMATICHE = "Copie automatiche"
    const val COPIE_SPIEGAZIONE =
        "Prima della prima unione e quando un allineamento toglierebbe molte cose, Brotify salva una copia della libreria. Si tengono le ultime 5."
    const val NESSUNA_COPIA = "Nessuna copia automatica per ora."
    const val TORNA_A_QUESTA_COPIA = "Torna a questa copia"
    const val APRI_LA_CARTELLA = "Apri la cartella"
    const val SOLO_SENZA_ABBINAMENTI = "Per tornare a una copia, togli prima tutti gli abbinamenti."
    const val TORNA = "Torna"
    const val SI_TORNA = "Sì, torna"
    fun tornaDomanda(c: CopiaAutomatica, adesso: Long, zona: ZoneId = ZoneId.systemDefault()) =
        "Torna alla copia di ${quandoCopia(c, adesso, zona)}? Preferiti, playlist e cronologia tornano come erano allora. Prima Brotify salva una copia di adesso."
    const val TORNA_SICURO = "Sei sicuro? Quello che hai cambiato dopo la copia sparisce dalla libreria (resta nella copia di adesso)."
    const val TORNATO = "Fatto: la libreria è tornata a quella copia."

    /** "8 dicembre alle 15:30, prima della prima unione". */
    fun copia(c: CopiaAutomatica, adesso: Long, zona: ZoneId = ZoneId.systemDefault()): String =
        quandoCopia(c, adesso, zona).replaceFirstChar { it.uppercase() } + ", " + when (c.motivo) {
            MotivoCopia.PRIMA_UNIONE -> "prima della prima unione"
            MotivoCopia.FRENO -> "prima di togliere molti elementi"
            MotivoCopia.TORNA -> "prima di tornare a una copia"
        }

    private fun quandoCopia(c: CopiaAutomatica, adesso: Long, zona: ZoneId): String {
        val t = Instant.ofEpochMilli(c.quando).atZone(zona)
        val q = quando(c.quando, adesso, zona)
        return if (q.startsWith("il ")) "${q.removePrefix("il ")} alle %02d:%02d".format(t.hour, t.minute) else q
    }

    /** Fin dove un allineamento vale ancora "adesso": il PC collegato fa un giro almeno ogni 30 secondi. */
    private const val ADESSO_MS = 2 * 60_000L

    private val MESI = listOf(
        "gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno",
        "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre",
    )
}
