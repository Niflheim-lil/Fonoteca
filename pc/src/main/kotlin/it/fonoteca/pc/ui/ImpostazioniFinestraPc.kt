package it.fonoteca.pc.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.fonoteca.Marchio
import it.fonoteca.pc.AvvioConWindows
import it.fonoteca.pc.ModoAvvio
import it.fonoteca.pc.MotoreGrafico
import it.fonoteca.ui.impostazioni.Nota
import it.fonoteca.ui.impostazioni.RigaApri
import it.fonoteca.ui.impostazioni.RigaInterruttore
import it.fonoteca.ui.impostazioni.RigaScelta
import it.fonoteca.ui.impostazioni.Sezione
import it.fonoteca.ui.tema.Caratteri
import it.fonoteca.ui.tema.LocalTema

/** Le scritte delle scelte della finestra, in un posto solo: le usano la sezione e le prove. */
object TestiFinestraPc {
    const val SEZIONE = "Finestra"
    const val PRIMO_PIANO = "Sempre in primo piano"
    const val VASSOIO = "Chiudi nell'area di notifica"
    const val AVVIO = "Avvia Brotify con Windows"
    const val AVVIO_NASCOSTO = "All'avvio di Windows resta nell'area di notifica"
    const val LICENZE = "Licenze dei caratteri"
    const val TERZE_PARTI = "Programmi di terzi"

    fun motore(m: MotoreGrafico): Pair<String, String> = when (m) {
        MotoreGrafico.AUTOMATICO -> "Automatico" to "Direct3D, il più veloce: va bene quasi sempre."
        MotoreGrafico.OPENGL -> "OpenGL" to "Se mentre allarghi la finestra compaiono strisce o sfarfallii."
        MotoreGrafico.SOFTWARE -> "Software" to "Il più lento e il più sicuro: se la finestra resta nera o vuota."
    }
}

/**
 * La sezione Finestra delle Impostazioni, solo sul PC: la puntina (la stessa del tasto nella colonna), "Chiudi
 * nell'area di notifica" (solo se Windows ha l'area di notifica: senza, la X deve poter chiudere) e il motore grafico,
 * che vale dal prossimo avvio. Ogni scelta si scrive subito. Dalla fase 7 "Avvia Brotify con Windows" (solo nel
 * programma installato: [avvio] non disponibile con Brotify.bat e nelle prove), scritto nel registro di Windows, che
 * resta l'unica fonte; con l'area di notifica si sceglie anche se partire nascosti lì o con la finestra.
 */
@Composable
fun SezioneFinestraPc(finestra: FinestraPc, vassoio: Boolean, avvio: AvvioConWindows = remember { AvvioConWindows() }) {
    Sezione(TestiFinestraPc.SEZIONE)
    if (avvio.disponibile) {
        var modo by remember(avvio) { mutableStateOf(avvio.modo()) }
        fun scegli(nuovo: ModoAvvio?) { if (avvio.imposta(nuovo)) modo = nuovo else modo = avvio.modo() }
        RigaInterruttore(TestiFinestraPc.AVVIO, "${Marchio.NOME} si apre da solo quando accendi il PC ed entri in Windows.", modo != null) { acceso ->
            scegli(if (acceso) (if (vassoio) ModoAvvio.NASCOSTO else ModoAvvio.FINESTRA) else null)
        }
        if (vassoio && modo != null) {
            RigaInterruttore(TestiFinestraPc.AVVIO_NASCOSTO, "Parte senza aprire la finestra: la trovi con l'icona vicino all'orologio.",
                modo == ModoAvvio.NASCOSTO) { acceso -> scegli(if (acceso) ModoAvvio.NASCOSTO else ModoAvvio.FINESTRA) }
        }
    }
    RigaInterruttore(TestiFinestraPc.PRIMO_PIANO, "La finestra resta sopra le altre, anche mentre lavori in un altro programma.",
        finestra.sempreInPrimoPiano) { finestra.cambiaSempreInPrimoPiano() }
    if (vassoio) {
        RigaInterruttore(TestiFinestraPc.VASSOIO, "La X nasconde la finestra e la musica continua. Per uscire: Esci dall'icona vicino all'orologio.",
            finestra.chiudiNelVassoio, finestra::cambiaChiudiNelVassoio)
    }
    Nota("Motore grafico, dal prossimo avvio di ${Marchio.NOME}:")
    MotoreGrafico.entries.forEach { m ->
        val (titolo, spiegazione) = TestiFinestraPc.motore(m)
        RigaScelta(titolo, spiegazione, finestra.motoreGrafico == m) { finestra.cambiaMotoreGrafico(m) }
    }
}

/** Un testo del pacchetto (cartella licenze, dal jar del PC), letto una volta sola; null se manca. */
private fun testoLicenza(nome: String): String? =
    LicenzeCaratteri::class.java.getResourceAsStream("/licenze/$nome")?.use { it.readBytes().toString(Charsets.UTF_8).trim() }

/**
 * I testi delle licenze dei caratteri (SIL Open Font License 1.1: il testo va con ogni copia), dal jar del PC: gli
 * stessi file della cartella licenze del pacchetto. null se mancano.
 */
object LicenzeCaratteri {
    val testo: String? by lazy {
        val parti = listOf("CARATTERI.txt", "OFL-Oxanium.txt").map { testoLicenza(it) ?: return@lazy null }
        parti.joinToString("\n\n")
    }
}

/**
 * L'elenco dei programmi di terzi con la loro licenza (FFmpeg, NewPipe Extractor, SMTCAdapter.dll, JNA, Compose...),
 * dal file TERZE-PARTI.txt: i testi completi (LGPL v3, GPL v3, MPL 2.0, Apache 2.0, MIT, BSD) stanno nella cartella licenze del
 * pacchetto.
 */
object LicenzeTerzeParti {
    val testo: String? by lazy { testoLicenza("TERZE-PARTI.txt") }
}

/** Un testo lungo aperto con un clic sotto la sua riga, come il diario dell'accesso. */
@Composable
private fun RigaLicenze(titolo: String, sottotitolo: String, testo: String) {
    var aperto by remember { mutableStateOf(false) }
    RigaApri(titolo, if (aperto) TESTI_PC.chiudiDiario else sottotitolo) { aperto = !aperto }
    if (aperto) {
        Text(testo, style = TextStyle(fontFamily = Caratteri.jetbrainsMono, fontSize = 11.sp, color = LocalTema.current.colori.testoTenue),
            modifier = Modifier.padding(bottom = 8.dp))
    }
}

/** In fondo alle Informazioni, solo sul PC: le licenze dei caratteri e quelle dei programmi di terzi. */
@Composable
fun InformazioniPc() {
    LicenzeCaratteri.testo?.let { RigaLicenze(TestiFinestraPc.LICENZE, "Tutti liberi, con licenza SIL Open Font License 1.1", it) }
    LicenzeTerzeParti.testo?.let { RigaLicenze(TestiFinestraPc.TERZE_PARTI, "FFmpeg, NewPipe Extractor e le altre librerie, con le loro licenze", it) }
}
