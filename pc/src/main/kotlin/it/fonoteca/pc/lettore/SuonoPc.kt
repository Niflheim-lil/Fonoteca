package it.fonoteca.pc.lettore

import it.fonoteca.dati.Ascolto
import it.fonoteca.dati.ImpostazioniAudio
import it.fonoteca.pc.eCartellaVera
import it.fonoteca.pc.suono.Linea
import it.fonoteca.pc.suono.LineaFinta
import it.fonoteca.pc.suono.LineaJavaSound
import it.fonoteca.pc.suono.MotivoFermata
import it.fonoteca.pc.suono.Motore
import it.fonoteca.pc.ui.SuonoFinestra
import it.fonoteca.pc.ui.VolumePc
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.sorgenti.Rete
import it.fonoteca.ui.Avvisatore
import it.fonoteca.ui.tema.MotoreTemi
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Il suono della finestra (L4 della mappa lettore-pc): un solo Motore e un solo LettorePc per processo, creati da Main
 * prima della finestra e chiusi all'uscita. Stato, eventi e `alCambioBrano` stanno sul thread [principale] (sul PC
 * Dispatchers.Main di Swing, nelle prove uno di prova); la posizione arriva dal Motore quattro volte al secondo. Qui si
 * collegano anche il volume dell'app, il livello della musica per gli sfondi, i temi "a ogni brano" e l'avviso della
 * fermata, la radio e le impostazioni Audio. Nessuna richiesta finché non si preme play: crearlo non apre niente.
 */
class SuonoPc(
    val motore: Motore,
    private val principale: CoroutineDispatcher,
    volumeIniziale: Int = 100,
    salvaVolume: (Int) -> Unit = {},
    avvisi: Avvisatore? = null,
    orologio: () -> Long = System::currentTimeMillis,
    /** Coda salvata e cronologia (W7a); senza, il lettore non ricorda niente (le prove del solo suono). */
    private val memoria: MemoriaLettore? = null,
    /** La radio (W7b); quella predefinita non cerca niente (le prove del solo suono). */
    private val radio: RadioPc = RadioPc.senzaRete(),
    /**
     * Le impostazioni Audio (W7c): `preferenze.audio` del PC, le stesse che scrive la pagina Audio del comune; senza,
     * il Motore resta con le sue (le prove del solo suono).
     */
    audio: Flow<ImpostazioniAudio> = emptyFlow(),
) : AutoCloseable {
    val lettore = LettorePc(motore, principale, GanciFinestra(avvisi, orologio, memoria, radio), orologio = orologio)
    val volume = VolumePc(volumeIniziale, applica = { motore.volume = it }, salva = salvaVolume)
    val finestra = SuonoFinestra(lettore, volume) { motore.livelloMusica }
    private val ambito = CoroutineScope(SupervisorJob() + principale)

    init {
        // La coda di prima torna ferma, senza chiedere niente: il primo play la fa suonare dal punto salvato.
        memoria?.avvia(lettore)
        // Come il servizio del telefono: ogni cambio delle impostazioni Audio arriva subito al Motore, anche a metà brano.
        ambito.launch { audio.collect { applicaAudio(motore, it) } }
    }

    /** I temi "a ogni brano": come FonotecaApp sul telefono, con la stessa chiave ("FONTE:id"). */
    fun collegaTemi(temi: MotoreTemi) {
        lettore.alCambioBrano += { b -> temi.cambioBrano(b?.let { "${it.fonte.name}:${it.id}" }) }
    }

    /**
     * Prima la coda e il punto di adesso, poi il lettore chiude l'ascolto in corso (come il servizio del telefono che si
     * ferma) e smette di seguire il Motore, il Motore chiude FFmpeg, i suoi thread e la linea audio; infine si aspetta
     * che coda e cronologia siano scritte, prima che chi chiama chiuda il database. Chi chiama è il thread di main, non
     * quello di Swing: le due prime cose toccano lo stato del lettore e girano sul thread [principale], dove arrivano
     * anche gli eventi del Motore, così nessun ascolto si scrive due volte o col brano sbagliato.
     */
    override fun close() {
        ambito.cancel()
        runBlocking(principale) {
            memoria?.salvaOra()
            lettore.close()
        }
        motore.close()
        radio.close()
        memoria?.close()
    }

    /**
     * Quello che il lettore lascia fare alla finestra: la radio, la cronologia e l'avviso della fermata. Non privata:
     * le prove della radio la montano sopra il Motore finto.
     */
    internal class GanciFinestra(
        private val avvisi: Avvisatore?,
        private val orologio: () -> Long,
        private val memoria: MemoriaLettore?,
        private val radio: RadioPc,
    ) : GanciLettore {
        override val modoRadio: Flow<ModoRadio> = radio.modoRadio
        override fun salvaModoRadio(m: ModoRadio) = radio.salvaModo(m)
        override fun radioAFineCoda(seme: Brano, presenti: List<Brano>, modo: ModoRadio?, risposta: (List<Brano>) -> Unit) =
            radio.aFineCoda(seme, presenti, modo, risposta)
        override fun rifaiRadio(seme: Brano, presenti: List<Brano>, modo: ModoRadio, risposta: (List<Brano>) -> Unit) =
            radio.rifai(seme, presenti, modo, risposta)
        override fun ascolto(a: Ascolto, brano: Brano) { memoria?.registra(a, brano) }
        override fun fermata(motivo: MotivoFermata) { avvisi?.avvisa(testoFermata(motivo, Rete.vigile.pausaFinoA, orologio())) }
    }

    companion object {
        /**
         * Le impostazioni Audio sul Motore, come le applica il servizio del telefono: equalizzatore (i guadagni prima
         * dell'interruttore, così il primo blocco acceso ha già i suoi), compressione, volume uniforme e durata della
         * dissolvenza. Il Motore li legge a ogni blocco: valgono subito, anche a metà brano. La precarica (W13) decide se
         * l'indirizzo del successivo si chiede in anticipo: sul PC non c'è la rete a consumo, quindi solo "Mai" la spegne.
         */
        fun applicaAudio(m: Motore, a: ImpostazioniAudio) {
            m.effetti.guadagni = a.guadagni.copyOf()
            m.effetti.eqAttivo = a.eqAttivo
            m.effetti.compressione = a.compressione
            m.volumeUniforme = a.volumeUniforme
            m.dissolvenzaSecondi = a.dissolvenzaSecondi
            m.anticipo = a.precarica.permessa(aConsumo = false)
        }

        /**
         * Il testo dell'avviso quando il Motore si ferma da solo. Il telefono si ferma in silenzio: per la pausa di
         * YouTube si riprende la frase delle sue Informazioni, con l'ora fino a cui vale ([pausaFinoA], se è ancora
         * avanti rispetto ad [adesso]).
         */
        fun testoFermata(motivo: MotivoFermata, pausaFinoA: Long, adesso: Long): String = when (motivo) {
            MotivoFermata.TRE_BRANI_ROTTI -> "Tre brani di fila non si aprono: mi fermo qui. Premi play per riprovare."
            MotivoFermata.USCITA_AUDIO -> "Uscita audio non disponibile: controlla cuffie o casse e premi play."
            MotivoFermata.YOUTUBE_IN_PAUSA ->
                if (pausaFinoA > adesso) "YouTube ha chiesto una pausa a questa rete: riprova dopo le %tR.".format(java.util.Date(pausaFinoA))
                else "YouTube ha chiesto una pausa a questa rete: riprova fra qualche minuto."
        }

        /**
         * Le casse vere per la cartella [dati]? Sì in quella vera, no nelle cartelle di prova, dove si lavora anche di
         * notte; [casse] (-Dbrotify.casse=si|no) sceglie a mano.
         */
        fun casseVere(dati: File, casse: String? = System.getProperty("brotify.casse"), appData: String? = System.getenv("APPDATA")): Boolean =
            when (casse?.trim()?.lowercase()) {
                "si", "sì" -> true
                "no" -> false
                else -> eCartellaVera(dati, appData)
            }

        /**
         * Come si apre l'uscita del suono: le casse di Windows (l'uscita predefinita) se [vere], altrimenti l'uscita finta
         * (silenziosa, con l'orologio di una vera). Il Motore la apre al primo play e di nuovo dopo averla persa; se le
         * casse non si aprono si ferma e avvisa, invece di suonare in silenzio sull'uscita finta.
         */
        fun uscita(vere: Boolean): () -> Linea = if (vere) { { LineaJavaSound() } } else { { LineaFinta() } }
    }
}
