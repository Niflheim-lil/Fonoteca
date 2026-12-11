package it.fonoteca.dati

import it.fonoteca.Registro
import it.fonoteca.allineamento.PlaylistVista
import it.fonoteca.allineamento.SEPARATORE_ALLINEAMENTO
import it.fonoteca.allineamento.Segno
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.Valore
import it.fonoteca.allineamento.applica
import it.fonoteca.allineamento.branoDellaVoce
import it.fonoteca.allineamento.testoOrdine
import it.fonoteca.allineamento.uidDellaVoce
import it.fonoteca.allineamento.vista
import kotlinx.serialization.json.Json
import java.io.File

// Le tabelle vere scritte dal motore dell'allineamento (fetta Z4): quello che arriva dall'altro dispositivo (o che la
// prima unione e il "No, tienili" del freno decidono) diventa righe di preferiti, playlist, cronologia, abbinamenti e
// impostazioni, sempre dentro scriviRicevuti (inneschi spenti) e senza mai passare da Libreria: un cuore ricevuto non
// va a YouTube Music, la Home non si rifà.

/** Brani, album e immagini delle playlist (per uid) arrivati con i segni: servono alle chiavi esterne e alle copertine. */
internal class Allegati(val brani: List<BranoEntita>, val album: List<AlbumEntita>, val immagini: Map<String, ByteArray>)

/** Quello che resta da fare dopo la transazione: le impostazioni per le Preferenze e i file delle immagini. */
internal class DopoLaScrittura {
    /** I gruppi di impostazioni cambiati, da scrivere nelle Preferenze a transazione chiusa. */
    val impostazioni = LinkedHashMap<String, String>()

    /** Immagini scritte adesso: si tolgono se la transazione non passa. */
    val fileNuovi = mutableListOf<File>()

    /** Immagini sostituite o di playlist tolte: si tolgono solo a transazione passata. */
    val fileVecchi = mutableListOf<File>()
}

private val jsonAbbinamenti = Json { ignoreUnknownKeys = true }

/**
 * Applica [segni] dentro la transazione di chi chiama, con gli inneschi spenti ([scriviRicevuti]), seguendo il
 * contratto di [Segno]:
 * - prima l'orologio va oltre le loro versioni;
 * - si applicano con le regole ([applica]: solo quelli che vincono) allo stato letto adesso dal database;
 * - le tabelle vere prendono la [vista] dello stato nuovo, elemento per elemento (una playlist intera se è cambiato
 *   qualunque suo segno);
 * - i segni cambiati si salvano con la loro versione e il loro valore (l'ordine e la playlist cancellata nella riga,
 *   gli altri nelle tabelle), con un numero progressivo locale nuovo, così arrivano anche a un terzo dispositivo.
 * Brani e album arrivati si aggiungono se mancano (come la copia), anche quelli che adesso non servono: una playlist
 * che torna più avanti li trova. Restituisce quanti segni sono cambiati; rifarlo con gli stessi segni non cambia niente.
 */
internal suspend fun FonotecaDb.applicaSegni(segni: List<Segno>, allegati: Allegati, cartellaDati: File, dopo: DopoLaScrittura): Int {
    val a = allineamento()
    if (allegati.brani.isNotEmpty()) brani().inserisciSeMancano(allegati.brani)
    if (allegati.album.isNotEmpty()) copia().mettiAlbum(allegati.album)
    if (segni.isEmpty()) return 0
    a.portaOrologio(segni.maxOf { it.versione.ora })
    val esito = applica(leggiStatoAllineato(), segni)
    if (esito.cambiati.isEmpty()) return 0
    val vistaNuova = vista(esito.stato)
    // Per playlist: l'ora della modifica più recente fra i suoi segni cambiati (diventa modificataIl, come in Libreria).
    val playlistToccate = LinkedHashMap<String, Long>()
    for (s in esito.cambiati) {
        val uid = when (s.tipo) {
            TipoElemento.PLAYLIST, TipoElemento.ORDINE_PLAYLIST -> s.chiave
            TipoElemento.VOCE_PLAYLIST -> uidDellaVoce(s.chiave)
            else -> continue
        }
        playlistToccate[uid] = maxOf(playlistToccate[uid] ?: Long.MIN_VALUE, s.versione.ora)
    }
    // Le chiavi esterne: si scrivono solo righe di brani che il database conosce (arrivati adesso o già presenti).
    val braniUsati = esito.cambiati.flatMap { s -> if (s.tipo in TIPI_PLAYLIST) emptyList() else braniDel(s) } +
        playlistToccate.keys.flatMap { vistaNuova.playlist[it]?.brani.orEmpty() }
    val noti = braniUsati.distinct().chunked(900).flatMap { a.braniPresenti(it) }.toHashSet()

    for (s in esito.cambiati) when (s.tipo) {
        TipoElemento.PREFERITO_BRANO -> when {
            s.cancellato -> preferiti().togliBrano(s.chiave)
            s.chiave in noti -> a.mettiPreferitoBrano(PreferitoBrano(s.chiave, s.versione.ora))
            else -> Registro.w(ETICHETTA, "preferito senza i dati del brano: non scritto")
        }
        TipoElemento.PREFERITO_ALBUM -> when {
            s.cancellato -> preferiti().togliAlbum(s.chiave)
            a.albumPresenti(listOf(s.chiave)).isNotEmpty() -> a.mettiPreferitoAlbum(PreferitoAlbum(s.chiave, s.versione.ora))
            else -> Registro.w(ETICHETTA, "album preferito senza i dati dell'album: non scritto")
        }
        TipoElemento.ASCOLTO -> scriviAscolto(s, noti)
        TipoElemento.ABBINAMENTO_SPOTIFY -> {
            val testo = (s.valore as? Valore.Testo)?.testo
            val riga = testo?.let { runCatching { jsonAbbinamenti.decodeFromString(AbbinamentoSpotify.serializer(), it) }.getOrNull() }
            when {
                s.cancellato -> a.togliAbbinamento(s.chiave)
                riga != null && riga.chiaveSpotify == s.chiave -> copia().mettiAbbinamenti(listOf(riga))
                else -> Registro.w(ETICHETTA, "abbinamento senza dati leggibili: non scritto")
            }
        }
        TipoElemento.ARTISTA_SEGUITO -> {
            val testo = (s.valore as? Valore.Testo)?.testo
            val riga = testo?.let { runCatching { jsonAbbinamenti.decodeFromString(ArtistaSeguito.serializer(), it) }.getOrNull() }
            when {
                s.cancellato -> preferiti().smettiDiSeguire(s.chiave)
                riga != null && riga.id == s.chiave -> preferiti().segui(riga)
                else -> Registro.w(ETICHETTA, "artista seguito senza dati leggibili: non scritto")
            }
        }
        TipoElemento.FISSATA -> {
            val testo = (s.valore as? Valore.Testo)?.testo
            val riga = testo?.let { runCatching { jsonAbbinamenti.decodeFromString(Fissata.serializer(), it) }.getOrNull() }
            when {
                s.cancellato -> preferiti().togliFissata(s.chiave)
                riga != null && riga.chiave == s.chiave -> preferiti().fissa(riga)
                else -> Registro.w(ETICHETTA, "fissata senza dati leggibili: non scritta")
            }
        }
        TipoElemento.ORDINE_PERSONALE -> {
            val testo = (s.valore as? Valore.Testo)?.testo
            val riga = testo?.let { runCatching { jsonAbbinamenti.decodeFromString(OrdinePersonale.serializer(), it) }.getOrNull() }
            when {
                s.cancellato -> preferiti().togliOrdine(s.chiave)
                riga != null && riga.elenco == s.chiave -> preferiti().salvaOrdine(riga)
                else -> Registro.w(ETICHETTA, "ordine personalizzato senza dati leggibili: non scritto")
            }
        }
        TipoElemento.IMPOSTAZIONI -> {
            val testo = (s.valore as? Valore.Testo)?.testo
            if (s.cancellato || testo == null) a.togliImpostazione(s.chiave) else {
                a.scriviImpostazione(ImpostazioniAllineate(s.chiave, testo))
                dopo.impostazioni[s.chiave] = testo
            }
        }
        TipoElemento.PLAYLIST, TipoElemento.ORDINE_PLAYLIST, TipoElemento.VOCE_PLAYLIST -> Unit
    }
    for ((uid, ultima) in playlistToccate) scriviPlaylist(uid, vistaNuova.playlist[uid], ultima, noti, allegati, cartellaDati, dopo)

    val contatore = requireNotNull(a.stato()) { "Stato dell'allineamento mancante" }.contatore
    a.scriviSegni(esito.cambiati.mapIndexed { i, s ->
        RigaAllineamento(s.tipo.codice, s.chiave, s.versione.ora, s.versione.dispositivo, s.cancellato, contatore + 1 + i, valoreDaSalvare(s))
    })
    a.impostaContatore(contatore + esito.cambiati.size)
    return esito.cambiati.size
}

private const val ETICHETTA = "Allineamento"

private val TIPI_PLAYLIST = setOf(TipoElemento.PLAYLIST, TipoElemento.ORDINE_PLAYLIST, TipoElemento.VOCE_PLAYLIST)

/**
 * Il valore che resta nella riga del segno: quello che le tabelle non conservano (l'ordine così com'è e i dati di una
 * playlist cancellata, come fanno gli inneschi); per gli altri si legge dalle tabelle appena scritte ([statoAllineato]).
 */
private fun valoreDaSalvare(s: Segno): String? = when {
    s.tipo == TipoElemento.ORDINE_PLAYLIST -> (s.valore as? Valore.Ordine)?.let { testoOrdine(it.brani) }
    s.tipo == TipoElemento.PLAYLIST && s.cancellato -> (s.valore as? Valore.Playlist)?.let { DatiPlaylist.da(it).comeTesto() }
    else -> null
}

/** Un ascolto con segno: le righe con quel brano e quell'ora di inizio diventano quella del segno, o spariscono. */
private suspend fun FonotecaDb.scriviAscolto(s: Segno, noti: Set<String>) {
    val a = allineamento()
    val brano = s.chiave.substringBefore(SEPARATORE_ALLINEAMENTO)
    val inizio = s.chiave.substringAfter(SEPARATORE_ALLINEAMENTO).toLongOrNull() ?: return
    if (s.cancellato) {
        a.togliAscolto(brano, inizio)
        return
    }
    val parti = (s.valore as? Valore.Testo)?.testo?.split(SEPARATORE_ALLINEAMENTO) ?: return
    val secondi = parti.getOrNull(0)?.toIntOrNull() ?: return
    val saltato = parti.getOrNull(1) == "1"
    val righe = a.ascoltiDi(brano, inizio)
    when {
        righe.isEmpty() -> if (brano in noti) a.mettiAscolto(Ascolto(chiaveBrano = brano, inizio = inizio, secondi = secondi, saltato = saltato))
        righe.any { it.secondi != secondi || it.saltato != saltato } -> a.cambiaAscolto(brano, inizio, secondi, saltato)
    }
}

/**
 * La playlist [uid] come la mostra la vista ([vista] null: non c'è più). Una riga che c'è già si aggiorna solo se
 * qualcosa è diverso; le voci si riscrivono solo se cambiano. L'immagine scelta a mano: quella arrivata si scrive nella
 * cartella di questo dispositivo con il suo indirizzo `file:` (se è uguale a quella che c'è, resta quella); senza
 * immagine arrivata resta quella locale, o, se non c'è, `file:` come dall'altra parte (l'impronta resta la stessa).
 */
private suspend fun FonotecaDb.scriviPlaylist(
    uid: String, vista: PlaylistVista?, ultimaModifica: Long, noti: Set<String>, allegati: Allegati, cartellaDati: File, dopo: DopoLaScrittura,
) {
    val a = allineamento()
    val locale = a.playlist(uid)
    if (vista == null) {
        if (locale != null) {
            ImmaginiPlaylist.file(locale.copertina, cartellaDati)?.let { dopo.fileVecchi += it }
            playlist().elimina(locale.id)
        }
        return
    }
    val dati = DatiPlaylist.da(Valore.Playlist(vista.nome, vista.bloccoUnico, vista.dati))
    val id = locale?.id ?: playlist().crea(PlaylistEntita(
        nome = dati.nome, origine = dati.origine, creataIl = dati.creataIl, modificataIl = ultimaModifica, seguita = dati.seguita,
        autore = dati.autore, idEsterno = dati.idEsterno, copertina = null, uid = uid,
    ))
    val copertina = copertinaNuova(id, locale?.copertina, dati.copertina, allegati.immagini[uid], cartellaDati, dopo)
    val nuova = PlaylistEntita(
        id = id, nome = dati.nome, origine = dati.origine, creataIl = dati.creataIl,
        modificataIl = maxOf(locale?.modificataIl ?: 0, ultimaModifica), seguita = dati.seguita, autore = dati.autore,
        idEsterno = dati.idEsterno, copertina = copertina, uid = uid,
    )
    val brani = vista.brani.filter { it in noti }
    if (brani.size < vista.brani.size) Registro.w(ETICHETTA, "playlist con brani senza dati: ${vista.brani.size - brani.size} non scritti")
    val voci = playlist().voci(id).map { it.chiaveBrano }
    if (locale == null || voci != brani || nuova != locale.copy(modificataIl = nuova.modificataIl)) a.aggiornaPlaylist(nuova)
    if (voci != brani) {
        playlist().svuota(id)
        playlist().inserisciVoci(brani.mapIndexed { i, k -> VocePlaylist(id, i, k) })
    }
}

/** La copertina da scrivere nella riga della playlist [id] (vedi [scriviPlaylist]). */
private fun copertinaNuova(id: Long, attuale: String?, voluta: String?, jpeg: ByteArray?, cartellaDati: File, dopo: DopoLaScrittura): String? {
    val fileAttuale = ImmaginiPlaylist.file(attuale, cartellaDati)
    if (voluta != DatiPlaylist.SCELTA_A_MANO) {
        fileAttuale?.let { dopo.fileVecchi += it }
        return voluta
    }
    if (jpeg == null) return attuale?.takeIf { ImmaginiPlaylist.sceltaAMano(it) } ?: DatiPlaylist.SCELTA_A_MANO
    if (fileAttuale != null && fileAttuale.isFile && fileAttuale.readBytes().contentEquals(jpeg)) return attuale
    fileAttuale?.let { dopo.fileVecchi += it }
    return ImmaginiPlaylist.scrivi(cartellaDati, id, jpeg).also { u -> ImmaginiPlaylist.file(u, cartellaDati)?.let { dopo.fileNuovi += it } }
}

/**
 * Gli ascolti nuovi arrivati (senza segno): ognuno si aggiunge solo se manca (brano e ora di inizio), altrimenti con un
 * id locale nuovo tornerebbe indietro a chi l'ha mandato. Dopo i segni dello stesso allineamento: un ascolto tolto e
 * poi aggiunto di nuovo resta, come dall'altra parte. L'orologio va oltre la loro ora di inizio: una cancellazione fatta
 * qui dopo averli ricevuti ha una versione più alta della loro (che è l'ora di inizio). Restituisce quanti ne ha aggiunti.
 */
internal suspend fun FonotecaDb.applicaAscolti(ascolti: List<Ascolto>): Int {
    if (ascolti.isEmpty()) return 0
    val a = allineamento()
    a.portaOrologio(ascolti.maxOf { it.inizio })
    val noti = ascolti.map { it.chiaveBrano }.distinct().chunked(900).flatMap { a.braniPresenti(it) }.toHashSet()
    var aggiunti = 0
    for (x in ascolti) {
        if (x.chiaveBrano !in noti || a.ascoltiDi(x.chiaveBrano, x.inizio).isNotEmpty()) continue
        a.mettiAscolto(x.copy(id = 0))
        aggiunti++
    }
    return aggiunti
}

/** Le chiavi dei brani che servono a scrivere [segno] da chi lo riceve. */
internal fun braniDel(segno: Segno): List<String> = if (segno.cancellato) emptyList() else when (segno.tipo) {
    TipoElemento.PREFERITO_BRANO -> listOf(segno.chiave)
    TipoElemento.VOCE_PLAYLIST -> listOf(branoDellaVoce(segno.chiave))
    TipoElemento.ORDINE_PLAYLIST -> (segno.valore as? Valore.Ordine)?.brani.orEmpty()
    TipoElemento.ASCOLTO -> listOf(segno.chiave.substringBefore(SEPARATORE_ALLINEAMENTO))
    else -> emptyList()
}
