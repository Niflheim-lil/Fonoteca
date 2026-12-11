package it.fonoteca.dati

import it.fonoteca.allineamento.ChiaveElemento
import it.fonoteca.allineamento.SEPARATORE_ALLINEAMENTO
import it.fonoteca.allineamento.Segno
import it.fonoteca.allineamento.StatoAllineato
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.Valore
import it.fonoteca.allineamento.Versione
import it.fonoteca.allineamento.braniDiTesto
import it.fonoteca.allineamento.chiaveAscolto
import kotlinx.serialization.json.Json

// I segni scritti dagli inneschi letti come li vogliono le regole (Z1): un solo passaggio dalle righe di
// `allinea_righe` e dalle tabelle vere a [Segno], senza altre traduzioni nel motore (Z4) o nelle prove.

/**
 * Il segno di questa riga per le regole. Il valore è quello scritto nella riga ([DatiPlaylist] per le playlist
 * cancellate, il testo dell'ordine, il testo così com'è per gli altri tipi) o, se la riga non lo porta, [dalleTabelle].
 * Null se il tipo non è di questa versione (arrivato da una più nuova): le regole non sanno cosa farne.
 */
fun RigaAllineamento.comeSegno(dalleTabelle: Valore? = null): Segno? {
    val t = TipoElemento.daCodice(tipo) ?: return null
    val scritto = valore?.let { testo ->
        when (t) {
            TipoElemento.PLAYLIST -> DatiPlaylist.daValore(testo).comeValore()
            TipoElemento.ORDINE_PLAYLIST -> Valore.Ordine(braniDiTesto(testo))
            else -> Valore.Testo(testo)
        }
    }
    return Segno(t, chiave, Versione(ora, dispositivo), cancellato, scritto ?: dalleTabelle)
}

/** Il resto della riga di un ascolto per le regole: secondi e saltato (1 o 0). L'id è locale e non viaggia. */
fun Ascolto.comeValore(): Valore.Testo = Valore.Testo("$secondi$SEPARATORE_ALLINEAMENTO${if (saltato) 1 else 0}")

/** Un artista seguito per le regole: la riga in JSON. */
fun ArtistaSeguito.comeValore(): Valore.Testo = Valore.Testo(Json.encodeToString(ArtistaSeguito.serializer(), this))

/** Una fissata in cima per le regole: la riga in JSON. */
fun Fissata.comeValore(): Valore.Testo = Valore.Testo(Json.encodeToString(Fissata.serializer(), this))

/** Un ordine personalizzato per le regole: la riga in JSON. */
fun OrdinePersonale.comeValore(): Valore.Testo = Valore.Testo(Json.encodeToString(OrdinePersonale.serializer(), this))

/** Il resto di un abbinamento con Spotify per le regole: la riga in JSON. */
fun AbbinamentoSpotify.comeValore(): Valore.Testo = Valore.Testo(Json.encodeToString(AbbinamentoSpotify.serializer(), this))

/**
 * Lo stato allineato di questo database, un segno per elemento, per [it.fonoteca.allineamento.vista],
 * [it.fonoteca.allineamento.impronta], la prima unione e il freno. Segue il contratto di [Segno]:
 * - i valori che la riga non porta si leggono dalle tabelle (playlist, voci in ordine, ascolti, abbinamenti,
 *   impostazioni);
 * - gli ascolti si prendono dalla tabella: uno per brano e ora di inizio, presente anche sopra un segno di
 *   cancellazione (vuol dire aggiunto di nuovo dopo), con la versione del suo segno o, se non ce l'ha, l'ora di inizio
 *   e il codice di questo dispositivo.
 */
suspend fun FonotecaDb.statoAllineato(): StatoAllineato = inTransazione { leggiStatoAllineato() }

/**
 * Come [statoAllineato] ma senza aprire una transazione: per chi sta già dentro una ([Copia.tornaAQuesta] lo legge prima
 * e dopo la sostituzione della libreria, nella stessa transazione).
 */
internal suspend fun FonotecaDb.leggiStatoAllineato(): StatoAllineato {
    val a = allineamento()
    val c = copia()
    val dispositivo = a.stato()?.dispositivo.orEmpty()
    val tutte = c.playlist()
    val playlist = tutte.filter { it.uid != null }.associateBy { it.uid!! }
    val uidPerId = tutte.associate { it.id to it.uid }
    val voci = c.vociPlaylist().groupBy({ uidPerId[it.playlistId] }, { it.chiaveBrano })
    // Lo stesso ascolto due volte (brano e inizio uguali) conta una volta: vale il resto più grande, così due database
    // con le stesse righe danno lo stesso valore in qualunque ordine le abbiano.
    val ascolti = c.ascolti().groupBy { chiaveAscolto(it.chiaveBrano, it.inizio) }
        .mapValues { (_, uguali) -> uguali.maxBy { it.comeValore().testo } }
    val abbinamenti = c.abbinamenti().associateBy { it.chiaveSpotify }
    val artisti = c.artistiSeguiti().associateBy { it.id }
    val fissate = c.fissate().associateBy { it.chiave }
    val ordini = c.ordiniPersonali().associateBy { it.elenco }
    val impostazioni = a.impostazioni().associate { it.gruppo to it.valore }
    val stato = LinkedHashMap<ChiaveElemento, Segno>()
    for (riga in a.tutti()) {
        val tipo = TipoElemento.daCodice(riga.tipo) ?: continue
        val dalleTabelle = if (riga.cancellato) null else when (tipo) {
            TipoElemento.PLAYLIST -> playlist[riga.chiave]?.let { DatiPlaylist.di(it).comeValore() }
            TipoElemento.ORDINE_PLAYLIST -> Valore.Ordine(voci[riga.chiave].orEmpty())
            TipoElemento.ASCOLTO -> ascolti[riga.chiave]?.comeValore()
            TipoElemento.ABBINAMENTO_SPOTIFY -> abbinamenti[riga.chiave]?.comeValore()
            TipoElemento.IMPOSTAZIONI -> impostazioni[riga.chiave]?.let(Valore::Testo)
            TipoElemento.ARTISTA_SEGUITO -> artisti[riga.chiave]?.comeValore()
            TipoElemento.FISSATA -> fissate[riga.chiave]?.comeValore()
            TipoElemento.ORDINE_PERSONALE -> ordini[riga.chiave]?.comeValore()
            TipoElemento.PREFERITO_BRANO, TipoElemento.PREFERITO_ALBUM, TipoElemento.VOCE_PLAYLIST -> null
        }
        val segno = riga.comeSegno(dalleTabelle) ?: continue
        stato[segno.id] = segno
    }
    for ((chiave, ascolto) in ascolti) {
        val id = ChiaveElemento(TipoElemento.ASCOLTO, chiave)
        val versione = stato[id]?.versione ?: Versione(ascolto.inizio, dispositivo)
        stato[id] = Segno(TipoElemento.ASCOLTO, chiave, versione, valore = ascolto.comeValore())
    }
    return stato
}
