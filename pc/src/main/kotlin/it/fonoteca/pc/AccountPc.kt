package it.fonoteca.pc

import it.fonoteca.Registro
import it.fonoteca.account.CollegamentoYtm
import it.fonoteca.account.ServizioAccount
import java.io.File

/**
 * L'account di YouTube Music del PC (fase 3): la logica comune di [CollegamentoYtm] con la chiave nella cartella dei
 * dati, cifrata con DPAPI ([ArchivioAccountPc]). Main.kt collega [cookie] e [alRifiuto] ad AccountYtm prima della
 * prima richiesta a YouTube, come Account.inizializza sul telefono; la pagina di accesso (X3) usa [collegamento]
 * per il controllo e il diario. "Esci" dimentica la chiave del PC senza uscire da Google: il telefono resta collegato.
 */
class AccountPc(val collegamento: CollegamentoYtm) : ServizioAccount by collegamento {
    constructor(cartella: File) : this(CollegamentoYtm(ArchivioAccountPc(cartella)))

    init {
        collegamento.inizializza()
        val s = collegamento.stato.value
        Registro.i("Account", when {
            !s.collegato -> "nessun account di YouTube Music"
            s.daRicollegare -> "account di YouTube Music collegato, da ricollegare"
            else -> "account di YouTube Music collegato"
        })
    }

    /** I cookie per le richieste a YouTube Music (AccountYtm.cookie); null senza account. */
    fun cookie(): String? = collegamento.cookie()

    /** YouTube ha rifiutato la chiave (AccountYtm.alRifiuto): l'account resta, da ricollegare. */
    fun alRifiuto() = collegamento.rifiutato()

    /** Prova e salva i cookie arrivati dalla pagina di accesso: null se collegato, altrimenti il motivo. */
    suspend fun collega(cookie: String): String? = collegamento.collega(cookie)

    override fun esci() {
        collegamento.esci()
        Registro.i("Account", "uscito: la chiave di YouTube Music del PC è dimenticata")
    }
}
