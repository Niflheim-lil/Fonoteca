package it.fonoteca.player

import it.fonoteca.dati.Ascolto
import it.fonoteca.sorgenti.Brano

/** La riga di cronologia di un ascolto chiuso, con il brano da mettere nel database se manca. */
data class AscoltoChiuso(val brano: Brano, val riga: Ascolto)

/**
 * La cronologia del telefono conta solo i secondi suonati davvero (W14: la regola della W7d del PC, decisione di
 * Claudio del 03/12, confermata il 06/12). Il punto salvato della coda ripristinata non è un ascolto: aprire e chiudere
 * l'app senza play, o cambiare brano senza suonare, non scrive niente; un brano ripristinato a 2:00 e suonato 10 s vale
 * 10 s. Soglia dei 5 s, "saltato" e "completato" restano quelli di [RegolaAscolto]. Solo calcoli: gli eventi del
 * lettore li passa [ServizioFonoteca], sul thread principale.
 */
class AscoltoSuonato(private val orologio: () -> Long = System::currentTimeMillis) {
    private var aperto: AscoltoAperto? = null
    private var brano: Brano? = null
    /** Il mediaId della voce in ascolto: i campioni di un'altra voce non contano. */
    private var idVoce: String? = null
    /** Il brano ha suonato da quando è in ascolto: prima il campione non annota niente e chiudere non scrive. */
    private var haSuonato = false
    /** Da dove parte il tratto che suona: 0, o il punto salvato del brano ripristinato. Prima del play segue i salti. */
    private var daMs = 0L
    /** Il punto più avanti del tratto in corso. */
    private var massimoTrattoMs = 0L
    /** I millisecondi dei tratti già suonati e chiusi da un salto indietro. */
    private var suonatiPrimaMs = 0L

    /**
     * Entra in ascolto la voce [idVoce] ([brano], null se la voce non lo porta) al punto [posizioneMs]. [staSuonando]: il
     * lettore suona già (passaggio da solo, incrocio, brano dopo già pronto), quindi il brano parte dall'inizio.
     */
    fun apri(idVoce: String?, brano: Brano?, posizioneMs: Long, staSuonando: Boolean) {
        aperto = RegolaAscolto.apri(brano, orologio())
        this.brano = brano
        this.idVoce = idVoce
        haSuonato = staSuonando
        daMs = if (staSuonando) 0L else posizioneMs.coerceAtLeast(0L)
        massimoTrattoMs = daMs
        suonatiPrimaMs = 0L
    }

    /** Il lettore ha cominciato a suonare: la prima volta l'ascolto comincia adesso. */
    fun suona() {
        val a = aperto ?: return
        if (haSuonato) return
        haSuonato = true
        aperto = a.copy(inizio = orologio())
    }

    /** Il campione di ogni 2 s, anche in pausa: conta dopo il primo suono e se in ascolto c'è ancora la stessa voce. */
    fun campiona(idInAscolto: String?, posizioneMs: Long) {
        val a = aperto ?: return
        if (!haSuonato || idInAscolto != idVoce) return
        aperto = RegolaAscolto.campiona(a, a.chiave, posizioneMs)
        massimoTrattoMs = maxOf(massimoTrattoMs, posizioneMs)
    }

    /** Un salto dentro lo stesso brano da [daPosizioneMs] ad [aMs]: dopo il suono, un salto indietro chiude il tratto. */
    fun salto(daPosizioneMs: Long, aMs: Long) {
        if (aperto == null) return
        if (!haSuonato) {
            daMs = aMs
            massimoTrattoMs = aMs
        } else if (aMs < daMs) {
            suonatiPrimaMs += maxOf(0L, maxOf(massimoTrattoMs, daPosizioneMs) - daMs)
            daMs = aMs
            massimoTrattoMs = aMs
        }
    }

    /** Chiude l'ascolto, una volta sola: la riga da scrivere, o null se non ha suonato almeno 5 s. */
    fun chiudi(completato: Boolean): AscoltoChiuso? {
        val a = aperto
        val b = brano
        aperto = null
        brano = null
        if (a == null || b == null || !haSuonato) return null
        val suonati = ((suonatiPrimaMs + maxOf(0L, massimoTrattoMs - daMs)) / 1000).toInt()
        if (suonati < RegolaAscolto.SOGLIA_SECONDI) return null
        val riga = RegolaAscolto.chiudi(a, if (completato) PassaggioBrano.DA_SOLO else PassaggioBrano.A_MANO) ?: return null
        return AscoltoChiuso(b, riga.copy(secondi = suonati))
    }
}
