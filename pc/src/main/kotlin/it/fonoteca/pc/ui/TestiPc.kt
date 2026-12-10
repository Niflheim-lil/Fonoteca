package it.fonoteca.pc.ui

import it.fonoteca.Marchio
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.TestiPiattaforma
import it.fonoteca.ui.tema.ScalaSfondi

/**
 * Le frasi delle schermate comuni sul PC: niente tocchi, batteria, auto, dati del telefono né scaricamenti, che qui non
 * ci sono. Dalla fase 3 (X3) l'accesso a YouTube Music c'è anche sul PC: niente più riga "arriva più avanti"
 * (accessoYtmInArrivo resta null), il pannello dell'account come sul telefono. La
 * scelta della precarica resta nascosta anche dopo la W13: le sue tre voci (comuni) parlano di Wi-Fi e di dati, che sul
 * PC non fanno differenza; il PC chiede comunque l'indirizzo del brano dopo in anticipo, salvo "Mai". Una sola
 * istanza: le schermate la leggono da [it.fonoteca.ui.LocalTestiPiattaforma].
 */
val TESTI_PC = TestiPiattaforma(
    riduciAnimazioni = "Fondo fermo e passaggi calmi: il PC lavora meno.",
    riduciAnimazioniAspetto = "Fondo fermo e passaggi calmi: il PC lavora meno. Vale per tutti i temi.",
    compressione = "Avvicina i passaggi piano e forte: utile a volume basso.",
    compressioneAudio = "Avvicina i passaggi piano e forte: utile a volume basso e con i brani di SoundCloud",
    equalizzatore = "10 bande, vale per tutti i brani",
    precarica = null,
    modoRadio = { m -> if (m == ModoRadio.PREFERITI) "I tuoi preferiti, mescolati." else m.spiegazione },
    chiudiDiario = "Fai clic per chiudere",
    scollegaYtm = "${Marchio.NOME} dimentica la chiave di accesso. Libreria e playlist su questo PC restano.",
    playlistQui = "Su questo PC",
    preferitiVuoti = "Fai clic sul cuore di un brano: lo ritrovi qui, anche senza account.",
    albumPreferitiVuoti = "Fai clic sul cuore nella pagina di un album: lo ritrovi qui.",
    playlistVuote = "Creane una, o aggiungi brani dal menu ⋯. Le playlist di Spotify arrivano da Impostazioni, Importa da Spotify. Quelle di altri (link) compaiono tra le Seguite.",
    eliminaPlaylist = "La playlist sparisce dalla Libreria. I brani preferiti restano tra i preferiti.",
    codaVuota = "Fai partire un brano: quelli dopo diventano la coda.",
    senzaReteSenzaScaricati = "Intanto puoi usare la Libreria.",
)

/**
 * La pagina di accesso a YouTube Music del PC (fase 3, X3): il testo del telefono (Accesso.kt) con le parole del PC,
 * "su questo PC resta una chiave cifrata", e le frasi delle strade del PC (finestra del browser, finestra di Brotify,
 * chiave incollata a mano).
 */
object TestiAccessoPc {
    const val ETICHETTA = "IL TUO ACCOUNT"
    const val TITOLO = "Accedi a YouTube Music"
    val SPIEGAZIONE = "Accedi con il tuo account Google nella finestra che si apre a parte: ${Marchio.NOME} vedrà le tue playlist " +
        "e i brani che ti piacciono. Google può scrivere \"YouTube\": è normale, YouTube Music usa lo stesso account. " +
        "Google può anche avvisarti di un nuovo accesso da Windows. " +
        "La password la vede solo Google; su questo PC resta una chiave cifrata, che puoi cancellare quando vuoi."
    const val APRI = "Apri l'accesso"
    const val ANNULLA = "Annulla"

    /** Mentre la finestra si apre ([dove] null) e poi aperta, con il nome del browser o di Brotify. */
    fun attesa(dove: String?) = if (dove == null) "Apro la finestra di accesso…" else "Aspetto l'accesso nella finestra di $dove…"
    const val IN_ATTESA = "Accedi nella finestra che si è aperta: appena YouTube Music ha la chiave, la finestra si chiude da sola."
    /** La strada A (ACC): Edge o Chrome come un browser normale, che chiude chi accede. */
    fun chiudiTu(dove: String) = "Accedi con il tuo account Google nella finestra di $dove. Quando vedi YouTube Music con il tuo " +
        "account, chiudi la finestra di $dove: ${Marchio.NOME} legge la chiave da solo. Se Google scrive che il browser " +
        "potrebbe non essere sicuro, chiudi $dove lo stesso: si apre la finestra di ${Marchio.NOME}."
    fun leggo(dove: String) = "Finestra di $dove chiusa: leggo la chiave (al massimo un minuto)…"
    val LETTURA_FERMA = "Edge si è chiuso, ma ${Marchio.NOME} non riesce a leggere la chiave. Puoi collegare l'account " +
        "incollando la chiave a mano: premi «Incolla la chiave» e segui i passi."
    /** La riga sopra la finestra di Brotify aperta da sola dopo Edge o Chrome. */
    fun rifiutatoA(dove: String) = "Google non ha accettato l'accesso da $dove: riprova nella finestra di ${Marchio.NOME}."
    fun senzaChiaveA(dove: String) = "In $dove l'accesso non è arrivato fino a YouTube Music: riprova nella finestra di ${Marchio.NOME}."
    val RIFIUTATO_B = "Google non ha accettato l'accesso neanche nella finestra di ${Marchio.NOME}. Puoi collegare l'account " +
        "incollando la chiave a mano: premi «$INCOLLA_ORA» e segui i passi."
    const val COLLEGO = "Collego l'account…"
    const val TAPPE = "ULTIMO TENTATIVO"

    const val NON_COMPLETATO = "Accesso non completato"
    const val RIPROVA = "Riprova"
    const val INDIETRO = "Indietro"
    const val INCOLLA_ORA = "Incolla la chiave"
    val FINESTRA_B = "Usa la finestra di ${Marchio.NOME}"
    const val FINESTRA_CHIUSA = "La finestra di accesso si è chiusa prima che YouTube Music avesse la chiave."
    const val TEMPO_SCADUTO = "Dieci minuti senza accesso: la finestra si è chiusa da sola."
    /** Le parole del telefono (Accesso.kt): qui non parlano né di tocchi né di telefono. */
    const val FERMO_SU_YOUTUBE = "Google ha aperto YouTube, ma senza l'accesso al tuo account. Riprova: se succede ancora, " +
        "manda a Claudio una schermata di Impostazioni → Account → «Ultimo tentativo»."
    fun nonParte(motivo: String) = "La finestra di accesso non si apre ($motivo). Puoi incollare la chiave a mano, qui sotto."

    const val INCOLLA = "Non riesci? Incolla la chiave a mano"
    val COME_INCOLLARE = "In un browser dove hai già fatto l'accesso a music.youtube.com premi F12, scegli Rete, ricarica la " +
        "pagina e fai clic su una richiesta a music.youtube.com: copia il valore dell'intestazione «cookie» e incollalo qui. " +
        "${Marchio.NOME} lo verifica e lo tiene cifrato su questo PC."
    const val CAMPO = "il valore dell'intestazione cookie"
    const val COLLEGA = "Collega"
    const val SENZA_CHIAVE = "Nel testo incollato manca la chiave di accesso: copia tutto il valore dell'intestazione «cookie»."
}

/** La densità del telefono di Claudio, su cui gli sfondi sono tarati in pixel. */
private const val DENSITA_TELEFONO = 2.75f

/**
 * La scala degli sfondi per una finestra con [densita] (1 con Windows al 100 %, 1,25 al 125 %, 1,5 al 150 %): i pixel
 * del telefono diventano pixel della finestra nella stessa proporzione dei dp, e numero dei puntini, luci, vignetta e
 * onde si misurano sulla finestra (la misura la prende lo sfondo stesso, a ogni disegno).
 */
fun scalaSfondiPc(densita: Float): ScalaSfondi = ScalaSfondi(pixel = densita / DENSITA_TELEFONO, suMisura = true)
