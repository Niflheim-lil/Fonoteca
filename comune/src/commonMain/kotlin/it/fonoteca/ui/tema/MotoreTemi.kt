package it.fonoteca.ui.tema

import it.fonoteca.dati.GruppiImpostazioni
import it.fonoteca.dati.Preferenze
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import kotlin.random.Random

/**
 * Tiene il tema corrente mentre l'app è aperta: lo sceglie all'apertura, lo ricontrolla ogni minuto
 * (rotazioni a tempo), lo cambia al cambio brano e appena l'utente modifica la pagina Aspetto.
 */
class MotoreTemi(private val preferenze: Preferenze, private val ambito: CoroutineScope) {

    private val _tema = MutableStateFlow(IdTema.FREQUENZA)
    val tema: StateFlow<IdTema> = _tema.asStateFlow()

    /** False finché il tema dell'apertura non è stato scelto: intanto si mostra solo il fondo scuro. */
    private val _pronto = MutableStateFlow(false)
    val pronto: StateFlow<Boolean> = _pronto.asStateFlow()

    private val _impostazioni = MutableStateFlow(ImpostazioniAspetto())
    val impostazioni: StateFlow<ImpostazioniAspetto> = _impostazioni.asStateFlow()

    /** Da chiamare una volta all'apertura dell'app (prima di mostrare l'interfaccia, se possibile). */
    suspend fun avvia() {
        val imp = preferenze.aspetto.first()
        _impostazioni.value = imp
        val scelto = Rotazione.allApertura(imp, LocalDateTime.now(), preferenze.contaApertura(), preferenze.ultimoTema(), Random.Default)
        _tema.value = scelto
        preferenze.salvaUltimoTema(scelto)
        _pronto.value = true
        // L'Aspetto arrivato dall'altro dispositivo (allineamento): si rilegge, senza salvare. Dopo non è più "vecchio" in
        // memoria, che altrimenti il primo cambio fatto a mano lo rimetterebbe indietro su tutti e due.
        ambito.launch {
            preferenze.allineati.collect { if (it == GruppiImpostazioni.ASPETTO) applica(preferenze.aspetto.first()) }
        }
        ambito.launch {
            while (isActive) {
                delay(60_000)
                imposta(Rotazione.nelTempo(_impostazioni.value, LocalDateTime.now(), _tema.value))
            }
        }
    }

    /** L'utente ha cambiato qualcosa nella pagina Aspetto: si salva e si applica subito. */
    fun aggiorna(nuove: ImpostazioniAspetto) {
        applica(nuove)
        ambito.launch { preferenze.salvaAspetto(nuove) }
    }

    /** Mette [nuove] in memoria e sceglie il tema che ne segue, senza salvare niente. */
    private fun applica(nuove: ImpostazioniAspetto) {
        val vecchie = _impostazioni.value
        _impostazioni.value = nuove
        val tema = when {
            nuove.modo == ModoAspetto.FISSO -> nuove.temaFisso
            // Passando alla rotazione o cambiando il tipo si sceglie subito il tema giusto per adesso.
            vecchie.modo != nuove.modo || vecchie.tipo != nuove.tipo || vecchie.inRotazione != nuove.inRotazione ||
                vecchie.perFascia != nuove.perFascia ->
                Rotazione.allApertura(nuove, LocalDateTime.now(), 0, _tema.value, Random.Default)
                    .let { if (nuove.tipo == TipoRotazione.APERTURA || nuove.tipo == TipoRotazione.BRANO) _tema.value.takeIf { t -> t in nuove.attivi } ?: it else it }
            else -> _tema.value
        }
        imposta(tema)
    }

    private var ultimoBrano: String? = null

    /**
     * Chiamata dal player a ogni cambio di brano (compito 6). Il tema cambia solo se il brano è davvero un altro:
     * toccando due volte lo stesso brano cambiava due volte (riscontro di Claudio del 26/11). Il primo brano dopo
     * l'apertura non lo cambia: il tema dell'apertura è appena stato scelto.
     */
    fun cambioBrano(chiave: String?) {
        if (chiave == null || chiave == ultimoBrano) return
        val primo = ultimoBrano == null
        ultimoBrano = chiave
        if (!primo) imposta(Rotazione.alCambioBrano(_impostazioni.value, _tema.value))
    }

    private fun imposta(t: IdTema) {
        if (t == _tema.value) return
        _tema.value = t
        ambito.launch { preferenze.salvaUltimoTema(t) }
    }
}
