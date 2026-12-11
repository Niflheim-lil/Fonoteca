package it.fonoteca.dati

import it.fonoteca.allineamento.braniDiTesto

/** Come è andato "Fissa in cima": fissata, c'era già, o ce ne sono già [RegoleLibreria.MASSIMO_FISSATE]. */
enum class EsitoFissa { FISSATA, GIA_FISSATA, TROPPE }

/**
 * Le regole della Libreria per le fissate in cima e per l'ordine personalizzato dei preferiti (11/12/2026, richiesta
 * di Claudio: "fissare 10 playlist/album in cima alla visualizzazione" e "ordinare quelli già esistenti"). Sole
 * funzioni pure, le stesse per il telefono e per il PC, così si provano senza schermo e senza database.
 */
object RegoleLibreria {
    /** Quante playlist e album si possono fissare in cima, come su Spotify. */
    const val MASSIMO_FISSATE = 10

    /**
     * Le chiavi delle fissate che valgono, nell'ordine in cui stanno in cima: dalla prima fissata (a parità d'ora la
     * chiave, così tutti i dispositivi vedono lo stesso ordine), solo quelle di elementi che ci sono ([esistenti]:
     * una playlist eliminata o un album tolto dai preferiti altrove non lascia un posto vuoto), al massimo
     * [MASSIMO_FISSATE]. Più di dieci succede solo unendo due dispositivi che ne hanno fissate tante: valgono le prime.
     */
    fun fissateAttive(fissate: List<Fissata>, esistenti: Set<String>): List<String> =
        fissate.asSequence().filter { it.chiave in esistenti }
            .sortedWith(compareBy<Fissata> { it.quando }.thenBy { it.chiave })
            .map { it.chiave }.take(MASSIMO_FISSATE).toList()

    /**
     * [elementi] (già filtrati dalla ricerca e ordinati) con le fissate davanti, nell'ordine di [attive]
     * ([fissateAttive]), e poi gli altri nel loro ordine. Una fissata che la ricerca ha tolto resta fuori. [chiave]
     * null: l'elemento non si fissa (resta fra gli altri).
     */
    fun <T> inCima(elementi: List<T>, attive: List<String>, chiave: (T) -> String?): List<T> {
        if (attive.isEmpty()) return elementi
        val posto = attive.withIndex().associate { (i, k) -> k to i }
        val (fissati, altri) = elementi.partition { e -> chiave(e)?.let { it in posto } == true }
        return fissati.sortedBy { posto.getValue(chiave(it)!!) } + altri
    }

    /** Se [chiave] si può fissare adesso, con le [fissate] che ci sono e gli elementi [esistenti]. */
    fun puoFissare(chiave: String, fissate: List<Fissata>, esistenti: Set<String>): EsitoFissa = when {
        fissate.any { it.chiave == chiave } -> EsitoFissa.GIA_FISSATA
        fissate.count { it.chiave in esistenti } >= MASSIMO_FISSATE -> EsitoFissa.TROPPE
        else -> EsitoFissa.FISSATA
    }

    /**
     * I preferiti nell'ordine personalizzato. [elementi] arrivano dal più recente (l'ordine del database); [quando] è
     * l'ora in cui ognuno è diventato preferito. Davanti quelli che l'[ordine] non ha o che sono diventati preferiti
     * dopo il riordino (un cuore nuovo, o tolto e rimesso, va in cima, come su Spotify), dal più recente; poi gli altri
     * nell'ordine trascinato. Le chiavi dell'ordine che non sono più preferite non contano. Senza ordine salvato resta
     * quello di arrivo.
     */
    fun <T> ordinePersonale(elementi: List<T>, chiave: (T) -> String, quando: Map<String, Long>, ordine: OrdinePersonale?): List<T> {
        if (ordine == null) return elementi
        val posto = HashMap<String, Int>()
        braniDiTesto(ordine.chiavi).forEachIndexed { i, k -> posto.putIfAbsent(k, i) }
        val (nuovi, ordinati) = elementi.partition { e ->
            val k = chiave(e)
            k !in posto || (quando[k] ?: Long.MIN_VALUE) > ordine.quando
        }
        return nuovi + ordinati.sortedBy { posto.getValue(chiave(it)) }
    }
}
