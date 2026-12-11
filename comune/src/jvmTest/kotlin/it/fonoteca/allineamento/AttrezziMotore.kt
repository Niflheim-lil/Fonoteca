package it.fonoteca.allineamento

import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.FonotecaDb
import it.fonoteca.dati.PlaylistEntita
import it.fonoteca.dati.Preferenze
import it.fonoteca.dati.PreferitoBrano
import it.fonoteca.dati.VocePlaylist
import it.fonoteca.dati.apriDatabasePc
import it.fonoteca.dati.archivioPreferenzePc
import it.fonoteca.dati.branoDiProva
import it.fonoteca.dati.statoAllineato
import org.junit.Assert.assertEquals
import java.io.File
import java.io.IOException

/**
 * Un dispositivo delle prove del motore: database vero (SQLite incluso, come sul PC) nella sua cartella dei dati, un
 * motore con l'orologio spostato di [scarto] millisecondi. [id] è l'identità con cui gli altri lo conoscono.
 */
class DispositivoDiProva(
    val id: String,
    radice: File,
    var scarto: Long = 0,
    freno: Freno = Freno(),
    quantiPerBlocco: Int = MotoreAllineamento.QUANTI_PER_BLOCCO,
    tettoBlocco: Int = MotoreAllineamento.TETTO_BLOCCO,
    db: ((File) -> FonotecaDb)? = null,
    conPreferenze: Boolean = false,
) : AutoCloseable {
    val dati: File = File(radice, id).apply { mkdirs() }
    val db: FonotecaDb = db?.invoke(dati) ?: apriDatabasePc(File(dati, "fonoteca.db"))
    fun adesso() = System.currentTimeMillis() + scarto

    /** Come sul PC: le impostazioni cambiate qui lasciano il loro segno. */
    val preferenze: Preferenze? = if (!conPreferenze) null else
        Preferenze(archivioPreferenzePc(File(dati, "impostazioni.preferences_pb"))) { g, v -> this.db.allineamento().cambiaImpostazione(g, v) }
    val motore = MotoreAllineamento(this.db, dati, "0.10.0", preferenze, adesso = ::adesso, freno = freno,
        quantiPerBlocco = quantiPerBlocco, tettoBlocco = tettoBlocco)

    suspend fun impronta() = motore.impronta()
    suspend fun contatore() = db.allineamento().stato()!!.contatore

    /** L'orologio dei segni spostato come quello del motore (i segni li scrivono gli inneschi con l'ora di sistema). */
    suspend fun spostaOrologio() = db.allineamento().portaOrologio(adesso())

    suspend fun brani(vararg n: Int) = db.brani().salvaTutti(n.map(::branoDiProva))
    suspend fun cuore(n: Int) = db.preferiti().aggiungiBrano(PreferitoBrano("yt:id$n", adesso()))
    suspend fun togliCuore(n: Int) = db.preferiti().togliBrano("yt:id$n")
    suspend fun playlist(nome: String, vararg brani: Int): Long {
        val creata = oraDiCreazione(adesso())
        val id = db.playlist().crea(PlaylistEntita(nome = nome, origine = "fonoteca", creataIl = creata, modificataIl = creata))
        db.playlist().inserisciVoci(brani.mapIndexed { i, n -> VocePlaylist(id, i, "yt:id$n") })
        return id
    }
    /** Una playlist nuova con i brani [chiavi]; restituisce il suo codice. */
    suspend fun playlistDi(nome: String, chiavi: List<String>): String {
        val creata = oraDiCreazione(adesso())
        val id = db.playlist().crea(PlaylistEntita(nome = nome, origine = "fonoteca", creataIl = creata, modificataIl = creata))
        db.playlist().inserisciVoci(chiavi.mapIndexed { i, k -> VocePlaylist(id, i, k) })
        return db.copia().playlist().single { it.id == id }.uid!!
    }
    suspend fun idPlaylist(nome: String) = db.copia().playlist().single { it.nome == nome }.id
    suspend fun braniDi(nome: String) = db.playlist().voci(idPlaylist(nome)).map { it.chiaveBrano.removePrefix("yt:id").toInt() }
    suspend fun aggiungi(nome: String, vararg brani: Int) = db.playlistViste().aggiungiInFondo(idPlaylist(nome), brani.map { "yt:id$it" }, adesso())
    suspend fun ascolto(n: Int, inizio: Long) = db.ascolti().registra(Ascolto(chiaveBrano = "yt:id$n", inizio = inizio, secondi = 100, saltato = false))
    suspend fun cuori() = db.copia().preferitiBrani().map { it.chiaveBrano.removePrefix("yt:id").toInt() }.toSet()
    suspend fun nomi() = db.copia().playlist().map { it.nome }.sorted()

    override fun close() = db.close()
}

private var ultimaCreazione = 0L

/**
 * L'ora di creazione di una playlist, diversa per ogni playlist delle prove: il codice è "p:" più ora e numero, e due
 * dispositivi che creano la loro prima playlist nello stesso millisecondo darebbero lo stesso codice.
 */
@Synchronized
private fun oraDiCreazione(adesso: Long): Long = maxOf(ultimaCreazione + 1, adesso).also { ultimaCreazione = it }

/**
 * La sessione fra il motore del PC e quello di un telefono, in memoria, con lo stesso JSON e gli stessi limiti del
 * canale cifrato. [guastoDopo]: il collegamento cade al messaggio numero [guastoDopo] del PC (contando da zero), come un
 * telefono che esce dal Wi-Fi; il telefono vede il canale chiuso.
 */
class ConversazioneDiProva(
    private val telefono: DispositivoDiProva,
    private val pc: DispositivoDiProva,
    private val guastoDopo: Int? = null,
) : ConversazioneAllineamento {
    private val inArrivo = ArrayDeque<MessaggioAllineamento>()
    var mandati = 0
        private set
    var byteMassimi = 0
        private set
    val tipi = mutableListOf<String>()

    override suspend fun invia(messaggio: MessaggioAllineamento) {
        if (guastoDopo != null && mandati >= guastoDopo) {
            telefono.motore.chiuso(pc.id)
            throw IOException("collegamento caduto")
        }
        mandati++
        val risposta = telefono.motore.rispondi(pc.id, "PC di casa", viaggia(messaggio))
        inArrivo += viaggia(risposta)
    }

    override suspend fun ricevi(lunga: Boolean): MessaggioAllineamento =
        inArrivo.removeFirstOrNull() ?: throw IOException("nessuna risposta")

    /** Come il canale: JSON, tetto di byte del tipo e dei valori; chi riceve ha un oggetto nuovo. */
    private fun viaggia(m: MessaggioAllineamento): MessaggioAllineamento {
        val json = scriviJson(m)
        if (!lunghezzaAmmessa(json) || !valoriEntro(json, ProtocolloAllineamento.LIMITE_VALORI)) throw ErroreAllineamento(MotivoAllineamento.TROPPO_GRANDE)
        byteMassimi = maxOf(byteMassimi, json.size)
        tipi += m.tipo
        return leggiJson(json)
    }
}

/** Un giro del PC con il telefono. */
suspend fun allinea(pc: DispositivoDiProva, telefono: DispositivoDiProva, guastoDopo: Int? = null): EsitoAllineamento =
    pc.motore.chiama(ConversazioneDiProva(telefono, pc, guastoDopo), telefono.id, "Telefono ${telefono.id}")

/** La prima unione confermata: anteprima, "Unisci", poi il giro che unisce. Restituisce l'anteprima. */
suspend fun unisci(pc: DispositivoDiProva, telefono: DispositivoDiProva): AnteprimaPrimaUnione {
    val prima = allinea(pc, telefono)
    check(prima is EsitoAllineamento.PrimaUnioneDaConfermare) { "attesa l'anteprima, arrivato $prima" }
    pc.motore.confermaPrimaUnione(telefono.id)
    val dopo = allinea(pc, telefono)
    check(dopo is EsitoAllineamento.Allineati) { "attesa l'unione, arrivato $dopo" }
    return prima.anteprima
}

/** Le tabelle che chi usa l'app vede sono quelle della vista dei segni: niente in più, niente in meno. */
suspend fun controllaTabelle(db: FonotecaDb) {
    val v = vista(db.statoAllineato())
    val c = db.copia()
    assertEquals("cuori", v.preferitiBrani, c.preferitiBrani().map { it.chiaveBrano }.toSet())
    assertEquals("album", v.preferitiAlbum, c.preferitiAlbum().map { it.albumId }.toSet())
    val voci = c.vociPlaylist().groupBy({ it.playlistId }, { it.chiaveBrano })
    assertEquals("playlist", v.playlist.mapValues { (_, p) -> p.nome to p.brani },
        c.playlist().associate { it.uid!! to (it.nome to voci[it.id].orEmpty()) })
    assertEquals("ascolti", v.ascolti.keys, c.ascolti().map { chiaveAscolto(it.chiaveBrano, it.inizio) }.toSet())
    assertEquals("abbinamenti", v.abbinamenti.keys, c.abbinamenti().map { it.chiaveSpotify }.toSet())
    assertEquals("artisti", v.artisti.keys, c.artistiSeguiti().map { it.id }.toSet())
    assertEquals("fissate", v.fissate.keys, c.fissate().map { it.chiave }.toSet())
    assertEquals("ordini personalizzati", v.ordiniPersonali.keys, c.ordiniPersonali().map { it.elenco }.toSet())
    // Un gruppo che nessuno ha cambiato ha il segno senza valore (testo vuoto nella vista) e nessuna riga.
    assertEquals("impostazioni", v.impostazioni.filterValues { it.isNotEmpty() }, db.allineamento().impostazioni().associate { it.gruppo to it.valore })
}

/** Tutti con la stessa impronta, e ognuno con le tabelle uguali alla sua vista. */
suspend fun uguali(vararg dispositivi: DispositivoDiProva) {
    val impronte = dispositivi.map { it.impronta() }
    assertEquals("impronte ${dispositivi.map { it.id }}", 1, impronte.toSet().size)
    dispositivi.forEach { controllaTabelle(it.db) }
}
