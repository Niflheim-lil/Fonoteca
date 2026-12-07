package it.fonoteca.pc.multimedia

import it.fonoteca.dati.chiave
import it.fonoteca.player.StatoPlayer
import java.io.File
import kotlin.math.abs

/** Come Windows deve mostrare la musica: suona, in pausa, o niente da suonare (la sessione sparisce dal riquadro). */
enum class Riproduzione { SUONA, PAUSA, NIENTE }

/**
 * Quello che i controlli multimediali di Windows mostrano del lettore: titolo, artista, album, copertina (un file: la
 * DLL dei controlli legge solo file), stato, posizione e durata, e quali pulsanti si possono premere. [chiave] distingue due
 * brani con lo stesso titolo.
 */
data class InfoMultimediali(
    val chiave: String?,
    val titolo: String,
    val artista: String,
    val album: String,
    val copertina: File?,
    val riproduzione: Riproduzione,
    val posizioneMs: Long,
    val durataMs: Long,
    val successivo: Boolean,
)

/** Lo stato del lettore per Windows, con la [copertina] già su file (o null). */
fun infoMultimediali(s: StatoPlayer, copertina: File?): InfoMultimediali {
    val b = s.brano
    return InfoMultimediali(
        chiave = b?.chiave(),
        titolo = b?.titolo.orEmpty(),
        artista = b?.artisti?.joinToString(", ").orEmpty(),
        album = b?.album.orEmpty(),
        copertina = copertina,
        riproduzione = when { b == null -> Riproduzione.NIENTE; s.inRiproduzione -> Riproduzione.SUONA; else -> Riproduzione.PAUSA },
        posizioneMs = s.posizioneMs,
        durataMs = s.durataMs.takeIf { it > 0 } ?: ((b?.durataSecondi ?: 0) * 1000L),
        successivo = s.haSuccessivo,
    )
}

/**
 * I controlli multimediali del sistema (su Windows SMTC: riquadro del volume, schermata di blocco, tasti della
 * tastiera e delle cuffie instradati da Windows all'ultima app che ha suonato). I pulsanti premuti arrivano a chi li
 * ha aperti, su un thread qualunque.
 */
interface ControlliMultimediali : AutoCloseable {
    /** Windows ha la sessione di Brotify. */
    val attivi: Boolean

    /** Mostra [info]; dal thread dell'interfaccia, senza aspettare Windows. */
    fun mostra(info: InfoMultimediali)

    /** Toglie la sessione e libera il suo thread. */
    override fun close()
}

/** Dove i controlli di Windows non ci sono (altri sistemi, DLL che non si carica, foto e prove): non fa niente. */
object ControlliVuoti : ControlliMultimediali {
    override val attivi = false
    override fun mostra(info: InfoMultimediali) {}
    override fun close() {}
}

/** Uno scarto oltre il quale la posizione mostrata da Windows va corretta (un salto nel brano). */
private const val SCARTO_MS = 2_000L

/** Ogni quanto la posizione si riallinea comunque mentre suona. */
private const val RIALLINEA_MS = 5_000L

/**
 * Se la linea del tempo di Windows va aggiornata passando da [prima] (inviata [trascorsiMs] fa) a [ora]: a ogni cambio
 * di brano, di durata o di stato, a un salto nel brano, e ogni 5 s mentre suona. La posizione arriva dal lettore 4
 * volte al secondo: mandarla tutta a Windows non serve.
 */
fun lineaDaAggiornare(prima: InfoMultimediali?, ora: InfoMultimediali, trascorsiMs: Long): Boolean {
    if (prima == null || prima.chiave != ora.chiave || prima.durataMs != ora.durataMs || prima.riproduzione != ora.riproduzione) return true
    if (ora.riproduzione != Riproduzione.SUONA) return abs(ora.posizioneMs - prima.posizioneMs) > SCARTO_MS
    return trascorsiMs >= RIALLINEA_MS || abs(ora.posizioneMs - (prima.posizioneMs + trascorsiMs)) > SCARTO_MS
}
