package it.fonoteca.pc.importa

import it.fonoteca.Marchio
import it.fonoteca.conNumero
import it.fonoteca.importa.testoRicontrollo
import it.fonoteca.pc.importa.StatoImportazionePc.Fase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Le frasi della pagina Importa del PC: quelle del telefono (ui/importa/Importa.kt) con il clic al posto del tocco,
 * il PC al posto del telefono e l'avvertenza di non importare insieme dai due. Lo stato del lavoro ha le stesse frasi
 * di StatoLavoro del telefono; in più il PC sa perché è in pausa e quando riparte, e quante importazioni aspettano.
 */
object TestiImportaPc {
    const val SCEGLI = "Scegli il file zip di Spotify"
    const val INTERROMPI = "Interrompi"
    const val COME_AVERE = "Come avere il file"
    val PASSI = listOf(
        "1. Su spotify.com entra nel tuo account e apri Privacy, poi \"Scarica i tuoi dati\".",
        "2. Spunta \"Dati dell'account\" e chiedi i dati: Spotify manda un'email di conferma.",
        "3. In pochi giorni arriva un'altra email con il file zip: salvalo su questo PC.",
        "4. Qui sopra fai clic su \"Scegli il file zip\": brani piaciuti, playlist, album salvati e brani più ascoltati arrivano in ${Marchio.NOME}.",
    )
    val CON_CALMA = "Ogni brano si cerca su YouTube Music, con calma per non farsi bloccare da YouTube: con 2000 brani ci vuole circa mezz'ora. " +
        "Quelli che non ci sono si cercano anche su SoundCloud. Il lavoro continua anche con la finestra ridotta a icona; se chiudi " +
        "${Marchio.NOME}, riprende da dove era alla prossima apertura. Per una sola playlist basta incollare il suo link nella ricerca."
    const val UNA_ALLA_VOLTA = "Non importare insieme sul telefono e sul PC: le ricerche partono dalla stessa rete di casa e, se sono " +
        "troppe, YouTube blocca la rete per ore. Un'importazione alla volta."
    const val DA_CONTROLLARE = "Abbinamenti non sicuri: sono già nei preferiti e nelle playlist. Fai clic per ascoltare, \"Togli\" se è il brano sbagliato."
    const val SU_SOUNDCLOUD = "Non sono su YouTube Music: si ascoltano da SoundCloud. Fai clic sul titolo per vederli."
    const val NON_TROVATI = "Fai clic sul titolo per vederli. Il ricontrollo li cerca di nuovo su YouTube Music in modo più semplice e, se lì non ci sono, su SoundCloud; " +
        "con calma, come l'importazione (qualche centinaio di brani: una decina di minuti). Si possono anche cercare a mano dalla ricerca."
    const val RIGA_IMPOSTAZIONI = "Brani che ti piacciono e playlist, dall'esportazione dei dati di Spotify."

    fun ricontrolla(nonTrovati: Int) = if (nonTrovati == 1) "Ricontrolla il brano non trovato" else "Ricontrolla i $nonTrovati non trovati"

    fun fileNonLeggibile(motivo: String?) = "Non riesco a leggere il file: $motivo"

    /** La frase dello stato del lavoro; null se non c'è ancora stato nessun lavoro. [ora] scrive l'ora di una ripresa. */
    fun stato(s: StatoImportazionePc, ora: (Long) -> String = ::oraBreve): String? {
        val p = s.avanzamento
        val fatti = p?.fatti ?: 0
        val totale = p?.totale ?: 0
        val testo = when (s.fase) {
            Fase.NESSUNA -> return null
            Fase.ATTESA_RETE -> "In attesa della rete…"
            Fase.IN_PAUSA -> when {
                s.ricontrollo -> "In pausa: troppe ricerche di fila, riprendo da solo alle ${ora(s.riprendeAlle)} (i brani trovati restano)."
                s.motivo != null -> "In pausa: ${s.motivo} ha chiesto di rallentare, riprendo da solo alle ${ora(s.riprendeAlle)} (le ricerche fatte restano)."
                else -> "In pausa: alcune ricerche non sono riuscite, riprendo da solo alle ${ora(s.riprendeAlle)} (le ricerche fatte restano)."
            }
            Fase.IN_CORSO -> when (p?.fase) {
                "abbino" -> "Cerco i brani su YouTube Music: $fatti di $totale"
                "album" -> "Cerco gli album salvati: $fatti di $totale"
                "ricontrollo" -> "Ricontrollo i non trovati su YouTube Music e SoundCloud: $fatti di $totale"
                "salvo" -> "Salvo preferiti, playlist e cronologia…"
                "pausa" -> "${p.nome ?: "YouTube Music"} chiede di rallentare: un minuto di pausa, poi riprendo ($fatti di $totale)."
                else -> if (s.ricontrollo) "Preparo il ricontrollo…" else "Leggo il file di Spotify…"
            }
            Fase.FATTA -> buildString {
                val e = p ?: return null
                if (e.fase == "ricontrollato") append(testoRicontrollo(e.totale, e.certi, e.suYtm, e.suSc))
                else if (e.nome != null) append("Playlist \"${e.nome}\" importata: ${conNumero(e.certi, "brano trovato", "brani trovati")}")
                else {
                    append("Fatto. ${e.preferiti} preferiti, ${e.playlist} playlist, ${e.album} album")
                    e.ascolti.takeIf { it > 0 }?.let { append(", $it ascolti nella cronologia") }
                    append(". Trovati con certezza ${e.certi}, da controllare ${e.incerti}, non trovati ${e.nessuno}.")
                }
            }
            Fase.NON_RIUSCITA -> "${if (s.ricontrollo) "Ricontrollo non riuscito" else "Importazione non riuscita"}: ${s.motivo ?: "riprova più tardi"}."
            Fase.INTERROTTA -> if (s.ricontrollo) "Ricontrollo interrotto. I brani trovati fin qui restano."
                else "Importazione interrotta. Le ricerche già fatte restano: riscegliendo il file si riparte da lì."
        }
        // Le frasi dell'avanzamento finiscono con i numeri, come sul telefono: prima della riga della fila ci vuole il punto.
        val chiusa = if (testo.last() in ".…") testo else "$testo."
        return if (s.inCoda > 0) "$chiusa ${if (s.inCoda == 1) "Poi parte un'altra importazione già chiesta." else "Poi partono altre ${s.inCoda} importazioni già chieste."}" else testo
    }

    /** La barra di avanzamento: solo mentre cerca, con un totale. */
    fun frazione(s: StatoImportazionePc): Float? {
        val p = s.avanzamento ?: return null
        return if (s.fase == Fase.IN_CORSO && p.totale > 0) (p.fatti.toFloat() / p.totale).coerceIn(0f, 1f) else null
    }

    /** La riga dell'importazione nel suggerimento dell'area di notifica; null se non c'è un lavoro in corso. */
    fun suggerimento(s: StatoImportazionePc): String? {
        val p = s.avanzamento
        return when (s.fase) {
            Fase.IN_CORSO -> if (p != null && p.totale > 0 && p.fase in setOf("abbino", "album", "ricontrollo", "pausa")) "Spotify: ${p.fatti} di ${p.totale}" else "Spotify: importazione in corso"
            Fase.IN_PAUSA, Fase.ATTESA_RETE -> "Spotify: importazione in pausa"
            else -> null
        }
    }

    private val FORMATO_ORA = DateTimeFormatter.ofPattern("HH:mm")

    fun oraBreve(ms: Long): String = FORMATO_ORA.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
}
