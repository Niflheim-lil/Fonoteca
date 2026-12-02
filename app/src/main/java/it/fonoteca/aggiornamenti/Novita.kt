package it.fonoteca.aggiornamenti

import android.content.Context

/**
 * Le novità della versione, scritte per chi usa l'app (P7a, Claudio: "fai uscire un avviso con i cambiamenti nella
 * nuova versione sull'avvio dell'aggiornamento"). Stanno qui perché valgono anche senza rete; lo stesso elenco va
 * nelle note del rilascio su GitHub (`tasks/rilascio <versione>.txt`, una prova controlla che siano uguali), che chi ha
 * la versione vecchia legge nell'avviso "È disponibile un aggiornamento".
 */
object Novita {
    const val VERSIONE = "0.9.0"

    val ELENCO = listOf(
        "Ricerca su SoundCloud più precisa, e solo per i brani che YouTube Music non ha.",
        "Spotify: c'è il tasto \"Ricontrolla i non trovati\", e le importazioni cercano anche su SoundCloud.",
        "La Coda si aggiorna subito quando cambi la radio o tocchi Mescola.",
        "Dissolvenza senza vuoti: per i secondi che scegli i due brani si sentono insieme, e quello nuovo non attacca mai a volume pieno.",
        "Il brano dopo si può caricare in anticipo, così Successivo parte subito. Scegli tu se con il Wi-Fi, anche con i dati o mai.",
        "Il cambio di tema è più morbido e le scritte non saltano più.",
        "Immagini delle playlist: puoi sceglierle dalla galleria, e le playlist importate portano la loro immagine originale.",
        "Telefoni con Android da 8 a 12: l'app non si chiude più al primo brano e il player si apre.",
        "Cuffie che mettevano in pausa appena partiva un brano: ora la musica continua.",
    )

    private const val CHIAVE = "novita_viste"

    /**
     * Mostrare le novità? Solo dopo un aggiornamento ([aggiornata]), non a chi installa l'app per la prima volta, e una
     * volta sola per queste novità: [viste] è la versione delle ultime novità già chiuse (null se mai).
     */
    fun daMostrare(aggiornata: Boolean, viste: String?): Boolean = aggiornata && viste != VERSIONE

    /**
     * Le novità all'avvio: aggiornata = installata prima di quest'ultima installazione (le due ore di Android
     * differiscono). Alla prima installazione queste novità si segnano già viste: non compaiono a un aggiornamento
     * successivo che non ne porta di nuove.
     */
    fun daMostrare(ctx: Context): Boolean {
        val pref = preferenze(ctx)
        val pacchetto = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val aggiornata = pacchetto.firstInstallTime != pacchetto.lastUpdateTime
        if (!aggiornata) segnaViste(ctx)
        return daMostrare(aggiornata, pref.getString(CHIAVE, null))
    }

    fun segnaViste(ctx: Context) = preferenze(ctx).edit().putString(CHIAVE, VERSIONE).apply()

    /** Le stesse Preferenze delle altre finestre che compaiono una volta sola (guida della batteria). */
    private fun preferenze(ctx: Context) = ctx.getSharedPreferences("primo_avvio", Context.MODE_PRIVATE)
}
