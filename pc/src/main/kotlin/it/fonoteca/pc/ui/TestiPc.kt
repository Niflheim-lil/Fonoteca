package it.fonoteca.pc.ui

import it.fonoteca.Marchio
import it.fonoteca.sorgenti.ModoRadio
import it.fonoteca.ui.TestiPiattaforma
import it.fonoteca.ui.tema.ScalaSfondi

/**
 * Le frasi delle schermate comuni sul PC: niente tocchi, batteria, auto, dati del telefono né scaricamenti, che qui non
 * ci sono. Quello che sul PC non funziona ancora si nasconde o dice che arriva (l'accesso a YouTube Music, fase 3). La
 * scelta della precarica resta nascosta anche dopo la W13: le sue tre voci (comuni) parlano di Wi-Fi e di dati, che sul
 * PC non fanno differenza; il PC chiede comunque l'indirizzo del brano dopo in anticipo, salvo "Mai". Le frasi che compaiono solo con l'account collegato o con il diario
 * dell'accesso sono pronte per la fase 3. Una sola istanza: le schermate la leggono da [it.fonoteca.ui.LocalTestiPiattaforma].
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
    accessoYtmInArrivo = "L'accesso a YouTube Music arriva sul PC più avanti.",
    scollegaYtm = "${Marchio.NOME} dimentica la chiave di accesso. Libreria e playlist su questo PC restano.",
    playlistQui = "Su questo PC",
    preferitiVuoti = "Fai clic sul cuore di un brano: lo ritrovi qui, anche senza account.",
    albumPreferitiVuoti = "Fai clic sul cuore nella pagina di un album: lo ritrovi qui.",
    playlistVuote = "Creane una, o aggiungi brani dal menu ⋯. Le playlist di Spotify arrivano da Impostazioni, Importa da Spotify. Quelle di altri (link) compaiono tra le Seguite.",
    eliminaPlaylist = "La playlist sparisce dalla Libreria. I brani preferiti restano tra i preferiti.",
    codaVuota = "Fai partire un brano: quelli dopo diventano la coda.",
    senzaReteSenzaScaricati = "Intanto puoi usare la Libreria.",
)

/** La densità del telefono di Claudio, su cui gli sfondi sono tarati in pixel. */
private const val DENSITA_TELEFONO = 2.75f

/**
 * La scala degli sfondi per una finestra con [densita] (1 con Windows al 100 %, 1,25 al 125 %, 1,5 al 150 %): i pixel
 * del telefono diventano pixel della finestra nella stessa proporzione dei dp, e numero dei puntini, luci, vignetta e
 * onde si misurano sulla finestra (la misura la prende lo sfondo stesso, a ogni disegno).
 */
fun scalaSfondiPc(densita: Float): ScalaSfondi = ScalaSfondi(pixel = densita / DENSITA_TELEFONO, suMisura = true)
