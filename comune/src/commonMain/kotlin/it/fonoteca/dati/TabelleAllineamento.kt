package it.fonoteca.dati

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import it.fonoteca.allineamento.NULLO_ALLINEAMENTO
import it.fonoteca.allineamento.SEPARATORE_ALLINEAMENTO
import it.fonoteca.allineamento.TipoElemento
import it.fonoteca.allineamento.Valore
import it.fonoteca.allineamento.testoOrdine
import kotlinx.coroutines.flow.Flow

// Le tabelle dell'allineamento fra telefono e PC (schema 5, piano della fase 5, 2.1-2.4). Le righe dei segni le
// scrive il database da solo con gli inneschi (InneschiAllineamento): il codice dell'app non le tocca.

/**
 * Il segno di un elemento allineato: l'ultima modifica che questo dispositivo conosce, o la sua cancellazione.
 * Una riga per elemento, chiave [tipo] più [chiave].
 *
 * - [tipo] e [chiave]: [TipoElemento.codice] e la chiave nel formato di VocabolarioAllineamento.kt (regole, Z1);
 * - [ora] e [dispositivo]: la versione della modifica (orologio ibrido, a parità d'ora vince il codice più alto);
 * - [numero]: progressivo di questo dispositivo, per chiedere "le novità dal numero N". I segni scritti dalla
 *   migrazione per gli elementi di prima hanno 0: la prima volta si chiede dal numero -1;
 * - [valore]: null quando il contenuto si legge dalle tabelle vere ([statoAllineato]). C'è nel segno di una playlist
 *   cancellata ([DatiPlaylist]) e nell'ordine di una playlist che ha ricevuto modifiche o è stata cancellata
 *   ([testoOrdine], vedi [AllineamentoDao.fissaOrdini] e l'innesco allinea_pl_fissa). Cancellando una playlist restano
 *   i segni dei suoi brani e del suo ordine, con l'ordine già fissato (contratto di Segno, nelle regole).
 */
@Entity(tableName = "allinea_righe", primaryKeys = ["tipo", "chiave"], indices = [Index("numero")])
data class RigaAllineamento(
    val tipo: String,
    val chiave: String,
    val ora: Long,
    val dispositivo: String,
    val cancellato: Boolean,
    val numero: Long,
    val valore: String?,
)

/**
 * Una riga sola (id 1): il codice di questo dispositivo usato dai segni, l'ultima ora dell'orologio ibrido, l'ultimo
 * numero progressivo, il numero più alto che un altro dispositivo può aver già letto ([inviato], lo scrive
 * [AllineamentoDao.daInviare]) e l'interruttore [applica]: acceso mentre si scrivono le modifiche arrivate dall'altro
 * dispositivo, che portano già il loro segno e non devono lasciarne uno nuovo (rimbalzerebbe per sempre).
 */
@Entity(tableName = "allinea_stato")
data class StatoAllineamento(
    @PrimaryKey val id: Int = 1,
    val dispositivo: String,
    val orologio: Long,
    val contatore: Long,
    val inviato: Long = 0,
    val applica: Boolean = false,
)

/**
 * Un dispositivo abbinato: [ricevutoFino] è l'ultimo numero dei suoi segni già ricevuto (-1: mai), [ascoltiFino]
 * l'id dell'ultimo dei suoi ascolti già ricevuto (0: nessuno; gli ascolti nuovi non hanno segni, vedi
 * InneschiAllineamento.NOMI). Le chiavi segrete dell'abbinamento non stanno qui ma nella cartella dell'allineamento
 * (fuori dalla copia e dal backup di Google). [tipo]: "telefono" o "pc". [primaUnioneIl] null finché la prima unione
 * con lui non è fatta.
 */
@Entity(tableName = "allinea_dispositivi")
data class DispositivoAllineato(
    @PrimaryKey val id: String,
    val nome: String,
    val tipo: String,
    val abbinatoIl: Long,
    val ricevutoFino: Long = -1,
    val ascoltiFino: Long = 0,
    val primaUnioneIl: Long? = null,
    val ultimoAllineamento: Long? = null,
    val ultimoIndirizzo: String? = null,
)

/** Il valore di un gruppo di impostazioni allineate ("aspetto", "audio", "radio"), scritto quando cambia. */
@Entity(tableName = "allinea_impostazioni")
data class ImpostazioniAllineate(@PrimaryKey val gruppo: String, val valore: String)

/**
 * I dati di una playlist come li vedono le regole ([Valore.Playlist]: nome, seguita come blocco unico, il resto nei
 * dati) e come li conserva il [RigaAllineamento.valore] del segno di una playlist cancellata, che servono se l'altro
 * dispositivo la riporta in vita aggiungendole un brano. Campi separati da [SEPARATORE_ALLINEAMENTO], null scritto come
 * [NULLO_ALLINEAMENTO]: lo stesso testo che scrive l'innesco allinea_pl_del (InneschiAllineamento.valorePlaylist).
 *
 * Un'immagine scelta a mano ([ImmaginiPlaylist.sceltaAMano]) ha un indirizzo locale, diverso su ogni dispositivo: nel
 * vocabolario ([comeValore], [comeTesto] e l'innesco) c'è solo [SCELTA_A_MANO], così due database con le stesse
 * playlist hanno la stessa impronta. L'immagine viaggia a parte, come nella copia, e chi la riceve scrive il suo percorso.
 */
data class DatiPlaylist(
    val nome: String,
    val origine: String,
    val seguita: Boolean,
    val autore: String?,
    val idEsterno: String?,
    val copertina: String?,
    val creataIl: Long,
) {
    /**
     * Per le regole: nome, seguita (blocco unico) e il resto (origine, autore, idEsterno, copertina, creazione: cinque
     * campi) in un solo testo. L'immagine scelta a mano vale [SCELTA_A_MANO], uguale su tutti i dispositivi.
     */
    fun comeValore(): Valore.Playlist {
        val c = if (ImmaginiPlaylist.sceltaAMano(copertina)) SCELTA_A_MANO else copertina
        return Valore.Playlist(nome, seguita, listOf(origine, autore, idEsterno, c, creataIl.toString()).joinToString(SEP) { it ?: NULLO })
    }

    /** Il testo del segno di una playlist cancellata (sette campi): quello che scrive l'innesco allinea_pl_del. */
    fun comeTesto(): String {
        val c = if (ImmaginiPlaylist.sceltaAMano(copertina)) SCELTA_A_MANO else copertina
        return listOf(nome, origine, if (seguita) "1" else "0", autore, idEsterno, c, creataIl.toString()).joinToString(SEP) { it ?: NULLO }
    }

    companion object {
        /** Il posto dell'indirizzo di un'immagine scelta a mano nel vocabolario: l'indirizzo vero è locale. */
        const val SCELTA_A_MANO = "file:"

        private const val SEP = "$SEPARATORE_ALLINEAMENTO"
        private const val NULLO = "$NULLO_ALLINEAMENTO"

        fun di(p: PlaylistEntita) = DatiPlaylist(p.nome, p.origine, p.seguita, p.autore, p.idEsterno, p.copertina, p.creataIl)

        /** L'inverso di [comeValore]: i dati di una playlist dal valore delle regole. */
        fun da(valore: Valore.Playlist): DatiPlaylist {
            val c = valore.dati.split(SEP)
            require(c.size == 5) { "Dati di playlist con ${c.size} campi invece di 5" }
            fun forse(s: String) = s.takeIf { it != NULLO }
            return DatiPlaylist(valore.nome, c[0], valore.bloccoUnico, forse(c[1]), forse(c[2]), forse(c[3]), c[4].toLong())
        }

        fun daValore(valore: String): DatiPlaylist {
            val c = valore.split(SEP)
            require(c.size == 7) { "Dati di playlist con ${c.size} campi invece di 7" }
            fun forse(s: String) = s.takeIf { it != NULLO }
            return DatiPlaylist(c[0], c[1], c[2] == "1", forse(c[3]), forse(c[4]), forse(c[5]), c[6].toLong())
        }
    }
}

@Dao
interface AllineamentoDao {
    @Query("SELECT * FROM allinea_stato WHERE id = 1") suspend fun stato(): StatoAllineamento?
    @Query("SELECT * FROM allinea_righe WHERE tipo = :tipo AND chiave = :chiave") suspend fun segno(tipo: String, chiave: String): RigaAllineamento?
    /** I segni scritti dopo il numero [dopo], in ordine. Per mandarli a un altro dispositivo: [daInviare]. */
    @Query("SELECT * FROM allinea_righe WHERE numero > :dopo ORDER BY numero LIMIT :quanti")
    suspend fun segniDopo(dopo: Long, quanti: Int): List<RigaAllineamento>
    @Query("UPDATE allinea_stato SET inviato = contatore WHERE id = 1") suspend fun segnaInviato()

    /**
     * "Le novità dal numero N", a blocchi di [quanti], per un altro dispositivo. Prima segna [StatoAllineamento.inviato]:
     * da qui in poi un ordine che cambia prende un numero nuovo (vedi l'innesco allinea_op_*), altrimenti chi ha già
     * letto non lo rileggerebbe più.
     */
    @Transaction
    suspend fun daInviare(dopo: Long, quanti: Int): List<RigaAllineamento> {
        segnaInviato()
        return segniDopo(dopo, quanti)
    }

    /** Gli ascolti aggiunti dopo l'id [dopo]: le loro novità (gli ascolti nuovi non hanno segni). */
    @Query("SELECT * FROM ascolti WHERE id > :dopo ORDER BY id LIMIT :quanti") suspend fun ascoltiDopo(dopo: Long, quanti: Int): List<Ascolto>

    @Query("UPDATE allinea_stato SET applica = :applica WHERE id = 1") suspend fun impostaApplica(applica: Boolean)

    /**
     * Il codice di questo dispositivo per i segni da qui in poi (quelli già scritti tengono il loro). Lo cambia il
     * telefono quando il database arriva dal backup di Google di un altro telefono (Z7, IdentitaTelefono dell'app).
     */
    @Query("UPDATE allinea_stato SET dispositivo = :codice WHERE id = 1") suspend fun cambiaDispositivo(codice: String)

    @Query("SELECT * FROM allinea_righe") suspend fun tutti(): List<RigaAllineamento>

    /** Scrive i segni così come sono (copia di sicurezza, [Copia]): sostituisce quello che c'è con la stessa chiave. */
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun scriviSegni(righe: List<RigaAllineamento>)
    @Query("DELETE FROM allinea_righe WHERE tipo = :tipo AND chiave = :chiave") suspend fun togliSegno(tipo: String, chiave: String)
    @Query("UPDATE allinea_stato SET contatore = :contatore WHERE id = 1") suspend fun impostaContatore(contatore: Long)

    /** L'orologio mai indietro rispetto ai segni che ci sono (contratto della Z1), come la migrazione. */
    @Query("UPDATE allinea_stato SET orologio = max(orologio, ifnull((SELECT max(ora) FROM allinea_righe), 0)) WHERE id = 1")
    suspend fun orologioOltreISegni()
    @Query("SELECT * FROM allinea_impostazioni") suspend fun impostazioni(): List<ImpostazioniAllineate>

    @Query("SELECT chiave FROM allinea_righe WHERE tipo = :tipo AND valore IS NULL") suspend fun senzaValore(tipo: String): List<String>
    @Query("SELECT v.chiaveBrano FROM voci_playlist v JOIN playlist p ON p.id = v.playlistId WHERE p.uid = :uid ORDER BY v.posizione")
    suspend fun braniInOrdine(uid: String): List<String>
    @Query("UPDATE allinea_righe SET valore = :valore WHERE tipo = :tipo AND chiave = :chiave") suspend fun scriviValore(tipo: String, chiave: String, valore: String)

    /**
     * Gli inneschi segnano l'ordine di una playlist senza copiarlo (valore null = "quello delle voci di adesso"):
     * copiarlo a ogni brano costerebbe migliaia di scritture in un'importazione. Prima di scrivere le voci arrivate
     * dall'altro dispositivo l'ordine va fissato, altrimenti il segno cambierebbe contenuto senza cambiare versione.
     */
    @Transaction
    suspend fun fissaOrdini() {
        val ordine = TipoElemento.ORDINE_PLAYLIST.codice
        for (uid in senzaValore(ordine)) scriviValore(ordine, uid, testoOrdine(braniInOrdine(uid)))
    }

    // ---- Motore dell'allineamento (fetta Z4): nessuna tabella nuova, solo letture e scritture di quelle che ci sono.

    /** L'orologio ibrido portato almeno a [ora] (versioni ricevute, piano 2.3): una modifica fatta dopo vince sempre. */
    @Query("UPDATE allinea_stato SET orologio = max(orologio, :ora) WHERE id = 1") suspend fun portaOrologio(ora: Long)

    @Query("SELECT * FROM allinea_dispositivi WHERE id = :id") suspend fun dispositivo(id: String): DispositivoAllineato?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun aggiungiDispositivo(d: DispositivoAllineato)
    @Query("UPDATE allinea_dispositivi SET ricevutoFino = :segni, ascoltiFino = :ascolti, ultimoAllineamento = :quando WHERE id = :id")
    suspend fun segnaRicevuto(id: String, segni: Long, ascolti: Long, quando: Long)
    @Query("UPDATE allinea_dispositivi SET primaUnioneIl = :quando WHERE id = :id") suspend fun segnaPrimaUnione(id: String, quando: Long)
    @Query("UPDATE allinea_dispositivi SET ultimoAllineamento = :quando WHERE id = :id") suspend fun segnaAllineato(id: String, quando: Long)

    // ---- Interfaccia (fetta Z8): solo letture.

    /** I dispositivi visti dal motore, per le righe di stato della sezione "Telefono e PC". */
    @Query("SELECT * FROM allinea_dispositivi") fun dispositiviOsservati(): Flow<List<DispositivoAllineato>>

    /** Quante novità restano da mandare dopo [segniDa] e [ascoltiDa]: il totale di "Allineo… 1.200 di 3.400". */
    @Query("SELECT (SELECT count(*) FROM allinea_righe WHERE numero > :segniDa) + (SELECT count(*) FROM ascolti WHERE id > :ascoltiDa)")
    suspend fun quanteNovita(segniDa: Long, ascoltiDa: Long): Int

    @Query("SELECT max(id) FROM ascolti") suspend fun ultimoAscolto(): Long?

    /**
     * Il numero più alto fra i segni con la versione di questo dispositivo: cresce solo con le modifiche fatte qui (un
     * segno ricevuto porta la versione di chi l'ha fatto). Per l'avviso del telefono senza eco (CicloTelefono).
     */
    @Query("SELECT ifnull(max(r.numero), 0) FROM allinea_righe r JOIN allinea_stato s ON s.id = 1 AND r.dispositivo = s.dispositivo")
    suspend fun ultimoSegnoMio(): Long
    @Query("SELECT * FROM brani WHERE chiave IN (:chiavi)") suspend fun brani(chiavi: List<String>): List<BranoEntita>
    @Query("SELECT chiave FROM brani WHERE chiave IN (:chiavi)") suspend fun braniPresenti(chiavi: List<String>): List<String>
    @Query("SELECT * FROM album WHERE id IN (:id)") suspend fun album(id: List<String>): List<AlbumEntita>
    @Query("SELECT id FROM album WHERE id IN (:id)") suspend fun albumPresenti(id: List<String>): List<String>
    @Query("SELECT * FROM playlist WHERE uid = :uid") suspend fun playlist(uid: String): PlaylistEntita?
    @Update suspend fun aggiornaPlaylist(p: PlaylistEntita)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mettiPreferitoBrano(p: PreferitoBrano)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun mettiPreferitoAlbum(p: PreferitoAlbum)
    @Query("DELETE FROM abbinamenti_spotify WHERE chiaveSpotify = :chiave") suspend fun togliAbbinamento(chiave: String)

    @Query("SELECT * FROM ascolti WHERE chiaveBrano = :brano AND inizio = :inizio") suspend fun ascoltiDi(brano: String, inizio: Long): List<Ascolto>
    @Query("UPDATE ascolti SET secondi = :secondi, saltato = :saltato WHERE chiaveBrano = :brano AND inizio = :inizio")
    suspend fun cambiaAscolto(brano: String, inizio: Long, secondi: Int, saltato: Boolean)
    @Query("DELETE FROM ascolti WHERE chiaveBrano = :brano AND inizio = :inizio") suspend fun togliAscolto(brano: String, inizio: Long)
    @Insert suspend fun mettiAscolto(a: Ascolto)

    @Query("SELECT valore FROM allinea_impostazioni WHERE gruppo = :gruppo") suspend fun impostazione(gruppo: String): String?
    @Upsert suspend fun scriviImpostazione(i: ImpostazioniAllineate)
    @Query("DELETE FROM allinea_impostazioni WHERE gruppo = :gruppo") suspend fun togliImpostazione(gruppo: String)

    /**
     * L'aggancio delle [Preferenze] (piano 2.1): scrive il gruppo solo se è cambiato, così risalvare le stesse
     * impostazioni non lascia segni nuovi (l'innesco segna ogni scrittura).
     */
    @Transaction
    suspend fun cambiaImpostazione(gruppo: String, valore: String) {
        if (impostazione(gruppo) != valore) scriviImpostazione(ImpostazioniAllineate(gruppo, valore))
    }
}

/**
 * Scrive le modifiche arrivate da un altro dispositivo (motore dell'allineamento, fetta Z4): in una transazione, con
 * l'interruttore [StatoAllineamento.applica] acceso, così gli inneschi non lasciano segni; i segni ricevuti li scrive
 * [blocco], con la loro versione. Se [blocco] fallisce non cambia niente, interruttore compreso.
 */
suspend fun <R> FonotecaDb.scriviRicevuti(blocco: suspend () -> R): R = inTransazione {
    val a = allineamento()
    a.impostaApplica(true)
    a.fissaOrdini()
    val risultato = blocco()
    a.impostaApplica(false)
    risultato
}
