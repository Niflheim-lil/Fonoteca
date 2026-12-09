package it.fonoteca.allineamento

import it.fonoteca.Registro
import it.fonoteca.dati.FonotecaDb
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * L'identità del telefono per l'allineamento: un solo codice, che è sia l'id del protocollo (quello che il PC conosce
 * dall'abbinamento e trova nel TXT della pubblicazione) sia `allinea_stato.dispositivo` di fonoteca.db (quello dei segni).
 *
 * fonoteca.db finisce nel backup di Google, la cartella `allineamento` no (backup_regole.xml ed estrazione_dati.xml,
 * anche nel passaggio a un telefono nuovo). Per questo il codice ha una copia in [FILE], nella cartella esclusa: se
 * all'avvio la copia manca o non coincide con il database, questo telefono non è quello che ha scritto il database (un
 * telefono nuovo ripristinato dal backup, o il primo avvio con l'allineamento) e prende un'identità nuova, creata con
 * [IdentitaDispositivo.nuovoId]. Gli abbinamenti NON passano con il backup: le loro chiavi stanno nella stessa cartella,
 * cifrate con una chiave del Keystore che non esce dal telefono; con l'identità nuova si cancellano anche quelli rimasti,
 * che parlavano a nome del codice di prima. Il telefono ripristinato si abbina di nuovo.
 */
class IdentitaTelefono(private val cartella: File, private val db: FonotecaDb) {
    @Serializable
    private class Copia(val id: String, val nome: String)

    private val file = File(cartella, FILE)

    /**
     * L'identità di questo telefono: quella conservata, o una nuova scritta nel database e nella copia. null se il
     * database non ha la riga dello stato dell'allineamento (inneschi non creati all'apertura): senza, il codice non si
     * potrebbe scrivere, e una copia scritta da sola non coinciderebbe più al prossimo avvio. Niente allineamento finché
     * il database non è a posto.
     */
    suspend fun prepara(nomePredefinito: String, archivio: ArchivioAbbinamentiTelefono): IdentitaDispositivo? {
        val copia = leggiCopia()
        val codiceDb = db.allineamento().stato()?.dispositivo
        if (codiceDb == null) {
            Registro.w(ETICHETTA_TELEFONO, "stato dell'allineamento assente nel database: telefono non raggiungibile")
            return null
        }
        decidi(copia, codiceDb)?.let { return it }
        val nuova = IdentitaDispositivo(IdentitaDispositivo.nuovoId(), copia?.nome ?: nomePredefinito)
        // Prima il database: se l'app si ferma qui, al prossimo avvio la copia non coincide e si rifà tutto.
        db.allineamento().cambiaDispositivo(nuova.id)
        archivio.dimenticaTutti()
        scriviCopia(nuova)
        Registro.i(ETICHETTA_TELEFONO, if (copia == null) "identità nuova del telefono" else "identità nuova: il database non è di questo telefono")
        return nuova
    }

    /** "Cambia nome" di questo telefono (Z8): stesso codice, nome nuovo nella copia. */
    fun cambiaNome(io: IdentitaDispositivo, nome: String): IdentitaDispositivo =
        IdentitaDispositivo(io.id, nome).also { scriviCopia(it, tieniLaVecchia = true) }

    /** [tieniLaVecchia]: la copia buona non si cancella mai (c'è già e ha abbinamenti); se la rinomina fallisce si lancia IOException. */
    private fun scriviCopia(io: IdentitaDispositivo, tieniLaVecchia: Boolean = false) {
        cartella.mkdirs()
        val temp = File(cartella, "$FILE.nuovo")
        temp.writeText(Json.encodeToString(Copia.serializer(), Copia(io.id, io.nome)))
        if (!temp.renameTo(file)) {
            if (tieniLaVecchia) {
                temp.delete()
                throw java.io.IOException("copia dell'identità non sostituita")
            }
            file.delete()
            temp.renameTo(file)
        }
    }

    private fun leggiCopia(): IdentitaDispositivo? = try {
        if (!file.isFile) null else Json.decodeFromString(Copia.serializer(), file.readText()).let { IdentitaDispositivo(it.id, it.nome) }
    } catch (e: Exception) {
        Registro.w(ETICHETTA_TELEFONO, "copia dell'identità illeggibile (${e::class.simpleName})")
        null
    }

    companion object {
        const val FILE = "identita.json"

        /**
         * La regola: la copia vale solo se c'è, ha un id ben fatto e coincide con il codice del database. null: serve
         * un'identità nuova.
         */
        fun decidi(copia: IdentitaDispositivo?, codiceDb: String): IdentitaDispositivo? {
            if (copia == null) return null
            val idBuono = copia.id.length in 1..64 && copia.id.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }
            if (!idBuono) return null
            return copia.takeIf { codiceDb == it.id }
        }
    }
}
