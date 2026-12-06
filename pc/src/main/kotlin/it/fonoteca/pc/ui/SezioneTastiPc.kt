package it.fonoteca.pc.ui

import androidx.compose.runtime.Composable
import it.fonoteca.Marchio
import it.fonoteca.pc.multimedia.EsitoTasti
import it.fonoteca.pc.multimedia.TastiMultimediali
import it.fonoteca.pc.multimedia.TastoMedia
import it.fonoteca.ui.impostazioni.Nota
import it.fonoteca.ui.impostazioni.RigaInterruttore
import it.fonoteca.ui.impostazioni.Sezione

/** Le scritte della sezione dei tasti multimediali, in un posto solo: le usano la sezione, le prove e le foto. */
object TestiTastiPc {
    const val SEZIONE = "Tasti multimediali"
    const val PRENDI = "Prendi i tasti multimediali anche se un'altra app li usa"
    const val SPIEGAZIONE_PRENDI = "Finché l'app è aperta i tasti arrivano solo qui: le altre app (il browser, Spotify) non li ricevono più."

    /** Cosa fanno i tasti adesso, secondo se Windows ha la sessione di Brotify. */
    fun stato(smtcAttivo: Boolean): String =
        if (smtcAttivo) "Play/Pausa, Successivo e Precedente della tastiera e delle cuffie comandano ${Marchio.NOME} anche con la finestra " +
            "nascosta, se è l'ultima app che ha suonato. Windows mostra il brano accanto al volume."
        else "I controlli multimediali di Windows non rispondono: per usare i tasti accendi la scelta qui sotto."

    fun nome(t: TastoMedia): String = when (t) {
        TastoMedia.PLAY -> "Play"
        TastoMedia.PAUSA -> "Pausa"
        TastoMedia.PLAY_PAUSA -> "Play/Pausa"
        TastoMedia.SUCCESSIVO -> "Successivo"
        TastoMedia.PRECEDENTE -> "Precedente"
        TastoMedia.STOP -> "Stop"
    }

    /** La riga sotto la scelta accesa: quali tasti sono stati presi; true se qualcuno manca (si scrive in evidenza). */
    fun esito(e: EsitoTasti): Pair<String, Boolean> = when {
        e.nonPresi.isEmpty() -> "Tasti presi: ${e.presi.joinToString(", ") { nome(it) }}." to false
        e.presi.isEmpty() -> "Nessun tasto preso: li usa già un'altra app. Chiudila, poi spegni e riaccendi questa scelta." to true
        else -> "Non presi: ${e.nonPresi.joinToString(", ") { nome(it) }}. Li usa già un'altra app: chiudila, poi spegni e riaccendi questa scelta." to true
    }
}

/**
 * La sezione dei tasti multimediali, solo sul PC, dopo la sezione Finestra: cosa fanno i tasti con i controlli di
 * Windows e la scelta, spenta all'inizio, di prendere i tasti a tutte le altre app (RegisterHotKey), con l'esito.
 */
@Composable
fun SezioneTastiPc(finestra: FinestraPc, tasti: TastiMultimediali) {
    Sezione(TestiTastiPc.SEZIONE)
    Nota(TestiTastiPc.stato(tasti.smtcAttivo))
    RigaInterruttore(TestiTastiPc.PRENDI, TestiTastiPc.SPIEGAZIONE_PRENDI, finestra.prendiTasti, finestra::cambiaPrendiTasti)
    val esito = tasti.esitoTasti
    if (finestra.prendiTasti && esito != null) {
        val (testo, manca) = TestiTastiPc.esito(esito)
        Nota(testo, accento = manca)
    }
}
