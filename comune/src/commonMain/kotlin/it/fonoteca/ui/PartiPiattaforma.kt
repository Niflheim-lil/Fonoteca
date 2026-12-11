package it.fonoteca.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Le parti d'interfaccia che esistono su una sola piattaforma, inserite dalle schermate comuni nei loro punti: le
 * pagine Importa da Spotify e Accesso a YouTube Music, le sezioni delle Impostazioni con scaricamenti, copia di
 * sicurezza, aggiornamenti e musica a schermo spento, e la scelta delle immagini dalla galleria. null vuol dire che
 * la parte su questa piattaforma non c'è, e anche il suo ingresso non compare. Nessun valore predefinito: ogni
 * piattaforma le dichiara tutte, così sul telefono nessuna sparisce in silenzio. Fanno eccezione le parti nate per il
 * solo PC (dalla W11), che valgono null sul telefono e quindi hanno null come predefinito: il telefono non le passa.
 */
class PartiPiattaforma(
    val importaSpotify: (@Composable () -> Unit)?,
    val accessoYtm: (@Composable () -> Unit)?,
    val sezioneScaricamenti: (@Composable () -> Unit)?,
    val sezioneLibreria: (@Composable () -> Unit)?,
    val sezioneAggiornamenti: (@Composable () -> Unit)?,
    val sezioneSchermoSpento: (@Composable () -> Unit)?,
    /**
     * La scelta di un'immagine dalla galleria (compito 62): dà la funzione che apre il selettore; l'immagine arriva ad
     * alRisultato già quadrata e ridotta, come JPEG. Sul PC la finestra "Apri" di Windows (11/12). null dove il
     * selettore non c'è (prove e foto): "Cambia immagine" non compare.
     */
    val sceltaImmagine: (@Composable (alRisultato: (ByteArray) -> Unit) -> () -> Unit)?,
    /** Una sezione delle Impostazioni prima delle Informazioni: sul PC la finestra (puntina, area di notifica, motore grafico). */
    val sezioneFinestra: (@Composable () -> Unit)? = null,
    /** Righe in fondo alle Informazioni: sul PC le licenze dei caratteri, che il pacchetto per Windows porta con sé. */
    val informazioniPiattaforma: (@Composable () -> Unit)? = null,
    /**
     * La sezione "Telefono e PC" (fase 5, Z8), subito prima delle Informazioni, sul telefono e sul PC
     * (SezioneTelefonoPc con la regia della piattaforma). null: la sezione non c'è (le prove e le foto che non la usano).
     */
    val sezioneAllineamento: (@Composable () -> Unit)? = null,
)

/** Lo fornisce la radice dell'interfaccia, una volta sola: se manca ci si ferma subito invece di tacere. */
val LocalPartiPiattaforma = staticCompositionLocalOf<PartiPiattaforma> { error("PartiPiattaforma non fornite") }
