package it.fonoteca.pc.scatti

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowState
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import it.fonoteca.allineamento.TestiAllineamento
import it.fonoteca.ui.libreria.OrdineLibreria
import it.fonoteca.dati.Copia
import it.fonoteca.pc.ui.AvvisiFinestra
import it.fonoteca.pc.ui.CopiaFinestra
import it.fonoteca.pc.ui.GuscioPc
import it.fonoteca.pc.ui.Linguetta
import it.fonoteca.pc.ui.PaginaAccessoPc
import it.fonoteca.pc.ui.PaginaImportaPc
import it.fonoteca.pc.importa.TestiImportaPc
import androidx.compose.ui.geometry.Offset
import it.fonoteca.pc.ui.FinestraPc
import it.fonoteca.pc.ui.StatoGuscioPc
import it.fonoteca.pc.ui.TestiFinestraPc
import it.fonoteca.pc.ui.TestiTastiPc
import it.fonoteca.pc.FinestraSalvata
import it.fonoteca.pc.aggiornamenti.AggiornatorePc
import it.fonoteca.pc.aggiornamenti.FlussoInstallatore
import it.fonoteca.pc.aggiornamenti.RilascioPc
import it.fonoteca.pc.aggiornamenti.SorgenteAggiornamenti
import it.fonoteca.pc.aggiornamenti.TestiAggiornamentiPc
import it.fonoteca.pc.multimedia.EsitoTasti
import it.fonoteca.pc.multimedia.TastiMultimediali
import it.fonoteca.pc.multimedia.TastoMedia
import it.fonoteca.player.audio.TimerSpegnimento
import it.fonoteca.playlist.RicercaPerPlaylist
import it.fonoteca.sorgenti.Album
import it.fonoteca.sorgenti.Artista
import it.fonoteca.sorgenti.Brano
import it.fonoteca.sorgenti.Elemento
import it.fonoteca.sorgenti.Fonte
import it.fonoteca.sorgenti.PaginaAlbum
import it.fonoteca.sorgenti.PaginaArtista
import it.fonoteca.sorgenti.PlaylistTrovata
import it.fonoteca.sorgenti.Rilevanza
import it.fonoteca.sorgenti.RisultatiRicerca
import it.fonoteca.ui.Scheda
import it.fonoteca.ui.pagine.Destinazione
import it.fonoteca.ui.pagine.LocalNavigazione
import it.fonoteca.ui.pagine.PaginaAlbumVista
import it.fonoteca.ui.pagine.PaginaArtistaVista
import it.fonoteca.ui.pagine.PaginaDestinazione
import it.fonoteca.ui.pagine.PaginaPlaylistEsterna
import it.fonoteca.ui.schermate.CercaViewModel
import it.fonoteca.ui.schermate.StatoCerca
import it.fonoteca.ui.tema.Icone
import it.fonoteca.ui.tema.TastoIcona
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.time.LocalDate

/**
 * Le schermate fotografate: ognuna prepara la sua navigazione e, se serve, i dati finti dopo la prima composizione
 * (la scena compone già quando nasce); la scena li mostra dal fotogramma successivo. [nome] finisce nel nome del file.
 * Album e artista sono pagine di YouTube Music con dati finti; la playlist è una playlist locale del database di prova.
 */
enum class SchermataScatto(val nome: String) {
    HOME("home"), CERCA("cerca"), CERCA_RISULTATI("cerca risultati"), LIBRERIA("libreria"), ALBUM("album"),
    ARTISTA("artista"), PLAYLIST("playlist"), IMPOSTAZIONI("impostazioni"),
    /** La Cerca con il pannello aperto sulla Coda dell'album finto: accanto da 880 dp, a tutta pagina sotto. */
    CODA("coda"),
    /** L'album con la Coda aperta (W15b): quanto resta alla tabella dei brani con il pannello accanto. */
    ALBUM_CODA("album coda"),
    /** La playlist propria con la Coda aperta (W16): la tabella senza la colonna Album, con Togli e Trascina. */
    PLAYLIST_CODA("playlist coda"),
    /** S3: la playlist propria con la ricerca dei brani da aggiungere aperta su "strada" (accanto nel largo, sopra nello stretto). */
    PLAYLIST_CERCA("playlist cerca"),
    /** S3: la playlist propria scorsa fino ai brani consigliati per lei. */
    PLAYLIST_CONSIGLI("playlist consigli"),
    /** S2: la playlist di altri da YouTube Music (dati finti), non ancora nella Libreria: Salva prima di Casuale. */
    PLAYLIST_ESTERNA("playlist esterna"),
    /** S2: la stessa pagina per "Seguita di prova", già nella Libreria del database di prova: Salvata. */
    PLAYLIST_ESTERNA_SALVATA("playlist esterna salvata"),
    /** Le Impostazioni scorse fino alla copia di sicurezza, dopo un "Salva una copia" (il messaggio sotto i tasti). */
    IMPOSTAZIONI_COPIA("impostazioni copia"),
    /** La Home con un brano in ascolto: la barra del lettore piena e, nella striscia, la riga cantata. */
    LETTORE("lettore"),
    /** La Cerca con il pannello aperto sul Testo del brano in ascolto. */
    TESTO("testo"),
    /** La vista In ascolto sopra la Cerca (nella striscia non si vede: resta la striscia). */
    IN_ASCOLTO("in ascolto"),
    /** La Cerca con il pannello aperto sulla linguetta In ascolto, la versione piccola della vista. */
    LINGUETTA_IN_ASCOLTO("linguetta in ascolto"),
    /** La vista In ascolto con la pagina Timer al posto del player (nessun timer attivo). */
    TIMER("timer"),
    /** La pagina Timer nella linguetta In ascolto, con "Alla fine del brano" attivo (la riga con Annulla). */
    TIMER_LINGUETTA("timer linguetta"),
    /** La pagina Audio aperta dal player: equalizzatore, compressione, volume uniforme e dissolvenza. */
    AUDIO("audio"),
    /** L'album (le scene del mouse usano la prima riga, visibile anche a 1000 x 460) con "Accensione" selezionato da un clic e il mouse sopra "Frequenza notturna" (il play al passaggio). */
    RIGA_SELEZIONATA("riga selezionata"),
    /** L'album con il menu della riga "Accensione" aperto dal tasto destro. */
    MENU_DESTRO("menu tasto destro"),
    /** La Home con il mouse sulla fila "Ascoltati di recente", scorsa di una pagina: le frecce ‹ ›. */
    FRECCE_FILA("frecce fila"),
    /** L'album con "Accensione" trascinato sopra la Coda, il mouse ancora premuto. */
    TRASCINAMENTO("trascinamento"),
    /** La Cerca con il Testo staccato: accanto alla Coda da 1560 dp, sotto una linguetta del pannello come prima. */
    TESTO_ACCANTO("testo accanto"),
    /** Le Impostazioni scorse fino alla sezione Finestra del PC (puntina, area di notifica, motore grafico). */
    IMPOSTAZIONI_FINESTRA("impostazioni finestra"),
    /** Le Impostazioni in fondo, con aperte nelle Informazioni le licenze dei caratteri e i programmi di terzi. */
    INFORMAZIONI("informazioni"),
    /** Le Impostazioni scorse fino ai tasti multimediali, con i controlli di Windows attivi e la scelta spenta. */
    IMPOSTAZIONI_TASTI("impostazioni tasti"),
    /** Come sopra con "Prendi i tasti multimediali" accesa e Stop già preso da un'altra app. */
    IMPOSTAZIONI_TASTI_PRESI("impostazioni tasti presi"),
    /** Le Impostazioni scorse fino al pannello SoundCloud, non collegato: il campo e Collega. */
    IMPOSTAZIONI_SOUNDCLOUD("impostazioni soundcloud"),
    /** Il pannello SoundCloud collegato a un profilo di prova (soundcloud.json nella cartella delle foto). */
    IMPOSTAZIONI_SOUNDCLOUD_COLLEGATO("impostazioni soundcloud collegato"),
    /** La Libreria con la scorciatoia di SoundCloud collegato al profilo di prova (non collegato è la foto "libreria"). */
    LIBRERIA_SOUNDCLOUD_COLLEGATO("libreria soundcloud collegato"),
    /** Fase 3: le Impostazioni scorse fino alla riga Importa da Spotify, sotto la copia di sicurezza. */
    IMPOSTAZIONI_IMPORTA("impostazioni importa"),
    /** La pagina Importa da Spotify (ImportaDiScena) prima di ogni importazione: istruzioni e "Scegli il file zip". */
    IMPORTA("importa"),
    /** In attesa della rete. */
    IMPORTA_RETE("importa attesa rete"),
    /** Mentre cerca (120 di 300, la barra) con un ricontrollo in fila e gli elenchi sotto. */
    IMPORTA_IN_CORSO("importa in corso"),
    /** YouTube Music ha rifiutato una ricerca: il minuto di pausa del motore. */
    IMPORTA_PAUSA("importa pausa"),
    /** Sospesa dopo quattro rifiuti: riprende da sola all'ora scritta. */
    IMPORTA_SOSPESA("importa sospesa"),
    /** Finita, con gli elenchi chiusi: da controllare, su SoundCloud, non trovati con Ricontrolla. */
    IMPORTA_FATTA("importa fatta"),
    /** Come sopra con gli elenchi su SoundCloud e dei non trovati aperti da un clic. */
    IMPORTA_ELENCHI("importa elenchi aperti"),
    /** Finita l'importazione di una playlist da un link. */
    IMPORTA_LINK("importa link"),
    /** Finito il ricontrollo dei non trovati. */
    IMPORTA_RICONTROLLATA("importa ricontrollata"),
    /** Non riuscita dopo tutti i tentativi. */
    IMPORTA_NON_RIUSCITA("importa non riuscita"),
    /** Interrotta con Interrompi. */
    IMPORTA_INTERROTTA("importa interrotta"),
    /** Fase 3 (X3): la pagina di accesso a YouTube Music prima di ogni tentativo (AccessoDiScena). */
    ACCESSO("accesso"),
    /** Mentre aspetta l'accesso nella finestra di Edge (da chiudere dopo l'accesso, ACC), con Annulla e le tappe. */
    ACCESSO_ATTESA("accesso in attesa"),
    /** ACC: Edge chiuso, si legge la chiave. */
    ACCESSO_LEGGO("accesso leggo"),
    /** ACC: Google ha rifiutato Edge, la finestra di Brotify si è aperta da sola con la riga che lo dice. */
    ACCESSO_PASSAGGIO_B("accesso passaggio finestra"),
    /** ACC: Google ha rifiutato anche la finestra di Brotify, riquadro con "Incolla la chiave" in evidenza. */
    ACCESSO_RIFIUTATO("accesso rifiutato"),
    /** La chiave è arrivata: "Collego l'account…". */
    ACCESSO_COLLEGO("accesso collego"),
    /** Il riquadro di errore dopo la strada A (Edge chiuso prima di accedere), con la finestra di Brotify. */
    ACCESSO_ERRORE("accesso errore"),
    /** Il riquadro di errore della finestra di Brotify (né Edge né Chrome, WebView2 che manca). */
    ACCESSO_ERRORE_FINESTRA("accesso errore finestra"),
    /** La voce per incollare la chiave a mano, aperta. */
    ACCESSO_INCOLLA("accesso incolla"),
    /** Le Impostazioni scorse fino al pannello di YouTube Music, senza account. */
    IMPOSTAZIONI_ACCOUNT("impostazioni account"),
    /** Lo stesso con l'account finto collegato. */
    IMPOSTAZIONI_ACCOUNT_COLLEGATO("impostazioni account collegato"),
    /** Lo stesso con l'account finto da ricollegare e il diario dell'ultimo tentativo aperto. */
    IMPOSTAZIONI_ACCOUNT_RICOLLEGARE("impostazioni account da ricollegare"),
    /** La Libreria con la scorciatoia di YouTube Music collegato all'account finto (senza account è la foto "libreria"). */
    LIBRERIA_ACCOUNT_COLLEGATO("libreria account collegato"),
    /** Fase 4: le Impostazioni scorse fino alla sezione Aggiornamenti, dopo "Controlla adesso" (già l'ultima versione). */
    IMPOSTAZIONI_AGGIORNAMENTI("impostazioni aggiornamenti"),
    /** L'avviso all'apertura con una versione più nuova, sopra la Home. */
    AGGIORNAMENTO("aggiornamento"),
    /** Fase 5 (Z8b, AllineamentoDiScena): la sezione "Telefono e PC" senza abbinamenti e senza copie automatiche. */
    TELEFONO_PC("telefono e pc"),
    /** "Abbina un telefono" con due telefoni pronti. */
    TELEFONO_PC_PRONTI("telefono e pc telefoni pronti"),
    /** 0.10.1: nessun telefono pronto e il campo di "Non lo trovi? Scrivi l'indirizzo" aperto. */
    TELEFONO_PC_INDIRIZZO("telefono e pc indirizzo"),
    /** Il codice grande da scrivere sul telefono. */
    TELEFONO_PC_CODICE("telefono e pc codice"),
    /** Il codice nuovo dopo un codice sbagliato. */
    TELEFONO_PC_CODICE_SBAGLIATO("telefono e pc codice sbagliato"),
    /** Fermo dopo troppi tentativi. */
    TELEFONO_PC_TROPPI("telefono e pc troppi tentativi"),
    /** L'anteprima della prima unione con [Unisci] [Non ora]. */
    TELEFONO_PC_UNIONE("telefono e pc prima unione"),
    /** La domanda del freno con [Sì, togli] [No, tienili]. */
    TELEFONO_PC_FRENO("telefono e pc freno"),
    /** Le righe di stato: adesso, oggi alle, ieri alle, non raggiungibile, Allineo… 1.200 di 3.400, unione da confermare. */
    TELEFONO_PC_STATO("telefono e pc stato"),
    /** La conferma di "Togli abbinamento", aperta toccando la riga. */
    TELEFONO_PC_TOGLI("telefono e pc togli"),
    /** Le copie automatiche senza abbinamenti, con "Torna a questa copia". */
    TELEFONO_PC_COPIE("telefono e pc copie"),
    /** Le copie automatiche con un telefono abbinato: si torna solo senza abbinamenti. */
    TELEFONO_PC_COPIE_ABBINATO("telefono e pc copie con abbinamenti"),
    /** La Home con la riga in fondo alla barra laterale: "Allineato con Redmi 12". */
    BARRA_ALLINEAMENTO("barra allineamento"),
    /** R2: la Home del primo avvio, senza ascolti e senza playlist (serviziVuoti): il benvenuto e la Home di YouTube Music senza account. */
    HOME_VUOTA("home vuota"),
    /** R2: la Home con la libreria di prova scorsa fino alle sezioni del solo PC (le playlist a griglia, i preferiti recenti). */
    HOME_PIENA("home piena"),
    /** R2: la Home con il pannello aperto sulla Coda senza brano: le proposte da ascoltare con un clic. */
    CODA_VUOTA("coda vuota"),
    /** 11/12: la Libreria con una playlist e un album fissati in cima, nella scheda e nella libreria a sinistra. */
    LIBRERIA_FISSATE("libreria fissate"),
    /** 11/12: il menu degli ordini della Libreria aperto. */
    LIBRERIA_ORDINE("libreria menu ordine"),
    /** 11/12: il tasto destro su una playlist della libreria a sinistra, con "Fissa in cima". */
    LIBRERIA_MENU_FISSA("libreria menu fissa"),
    /** 11/12: la pagina dei Preferiti nell'ordine personalizzato, con le maniglie per trascinare. */
    PREFERITI_PERSONALIZZATO("preferiti personalizzato");

    /** Le scene con playlist e album fissati in cima (fissateDiProva); le altre senza. */
    val conFissate: Boolean get() = this == LIBRERIA_FISSATE || this == LIBRERIA_MENU_FISSA

    /** L'ordine della Libreria salvato per la scena: il personalizzato solo dove si vedono le maniglie. */
    val ordine: OrdineLibreria get() = if (this == PREFERITI_PERSONALIZZATO) OrdineLibreria.PERSONALIZZATO else OrdineLibreria.RECENTI

    /** La scena del primo avvio, con i servizi della libreria vuota; le altre con il database di prova. */
    val libreriaVuota: Boolean get() = this == HOME_VUOTA

    /** Le scene con la sezione "Telefono e PC" e la riga della barra laterale (AllineamentoDiScena); le altre senza. */
    val allineamento: Boolean get() = name.startsWith("TELEFONO_PC") || this == BARRA_ALLINEAMENTO

    /** Le scene con le copie automatiche nella cartella della regia. */
    val conCopie: Boolean get() = this == TELEFONO_PC_COPIE || this == TELEFONO_PC_COPIE_ABBINATO

    /** Le scene della pagina Importa, con il loro lavoro dell'importazione (ImportaDiScena). */
    val importa: Boolean get() = name.startsWith("IMPORTA")

    /** Le scene della pagina Importa con gli elenchi nel database; le altre senza righe. */
    val conElenchi: Boolean get() = this == IMPORTA_IN_CORSO || this == IMPORTA_FATTA || this == IMPORTA_ELENCHI || this == IMPORTA_RICONTROLLATA

    /** Le scene della pagina di accesso, con il loro giro (AccessoDiScena). */
    val accesso: Boolean get() = name.startsWith("ACCESSO")

    /** L'account di YouTube Music della foto; le altre senza. */
    val account: AccountDiScena get() = when (this) {
        IMPOSTAZIONI_ACCOUNT_COLLEGATO, LIBRERIA_ACCOUNT_COLLEGATO -> AccountDiScena.COLLEGATO
        IMPOSTAZIONI_ACCOUNT_RICOLLEGARE -> AccountDiScena.DA_RICOLLEGARE
        else -> AccountDiScena.NESSUNO
    }

    /** Con il profilo SoundCloud di prova collegato; le altre senza. */
    val soundCloudCollegato: Boolean get() = this == IMPOSTAZIONI_SOUNDCLOUD_COLLEGATO || this == LIBRERIA_SOUNDCLOUD_COLLEGATO

    /** Con un brano finto in ascolto (SuonoDiScena); le altre hanno la barra senza brano. */
    val conBrano: Boolean get() = this == CODA || this == ALBUM_CODA || this == PLAYLIST_CODA || this == LETTORE || this == TESTO || this == IN_ASCOLTO || this == LINGUETTA_IN_ASCOLTO ||
        this == TIMER || this == TIMER_LINGUETTA || this == AUDIO || this == TESTO_ACCANTO

    /** Lo stato del guscio per questa schermata: scheda, pagina aperta, pannello. */
    fun guscio(): StatoGuscioPc = when (this) {
        HOME, LETTORE, FRECCE_FILA, AGGIORNAMENTO, BARRA_ALLINEAMENTO, HOME_VUOTA, HOME_PIENA -> StatoGuscioPc(Scheda.HOME)
        CODA_VUOTA -> StatoGuscioPc(Scheda.HOME).apply { pannello.scegli(Linguetta.CODA) }
        RIGA_SELEZIONATA, MENU_DESTRO, TRASCINAMENTO -> StatoGuscioPc(Scheda.HOME).apply { nav.navigazione.apri(ALBUM_FINTO) }
        CERCA, CERCA_RISULTATI -> StatoGuscioPc(Scheda.CERCA)
        LIBRERIA, LIBRERIA_SOUNDCLOUD_COLLEGATO, LIBRERIA_ACCOUNT_COLLEGATO, LIBRERIA_FISSATE, LIBRERIA_ORDINE, LIBRERIA_MENU_FISSA ->
            StatoGuscioPc(Scheda.LIBRERIA)
        PREFERITI_PERSONALIZZATO -> StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(Destinazione.Preferiti) }
        ALBUM -> StatoGuscioPc(Scheda.HOME).apply { nav.navigazione.apri(ALBUM_FINTO) }
        ALBUM_CODA -> StatoGuscioPc(Scheda.HOME).apply { nav.navigazione.apri(ALBUM_FINTO); pannello.scegli(Linguetta.CODA) }
        PLAYLIST_CODA -> StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(PLAYLIST_DI_PROVA); pannello.scegli(Linguetta.CODA) }
        ARTISTA -> StatoGuscioPc(Scheda.HOME).apply { nav.navigazione.apri(ARTISTA_FINTO) }
        PLAYLIST, PLAYLIST_CERCA, PLAYLIST_CONSIGLI -> StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(PLAYLIST_DI_PROVA) }
        PLAYLIST_ESTERNA -> StatoGuscioPc(Scheda.CERCA).apply { nav.navigazione.apri(PLAYLIST_ESTERNA_FINTA) }
        PLAYLIST_ESTERNA_SALVATA -> StatoGuscioPc(Scheda.CERCA).apply { nav.navigazione.apri(PLAYLIST_SALVATA_FINTA) }
        IMPOSTAZIONI, IMPOSTAZIONI_COPIA, IMPOSTAZIONI_FINESTRA, INFORMAZIONI, IMPOSTAZIONI_TASTI, IMPOSTAZIONI_TASTI_PRESI,
        IMPOSTAZIONI_SOUNDCLOUD, IMPOSTAZIONI_SOUNDCLOUD_COLLEGATO, IMPOSTAZIONI_IMPORTA, IMPOSTAZIONI_AGGIORNAMENTI,
        IMPOSTAZIONI_ACCOUNT, IMPOSTAZIONI_ACCOUNT_COLLEGATO, IMPOSTAZIONI_ACCOUNT_RICOLLEGARE,
        TELEFONO_PC, TELEFONO_PC_PRONTI, TELEFONO_PC_INDIRIZZO, TELEFONO_PC_CODICE, TELEFONO_PC_CODICE_SBAGLIATO, TELEFONO_PC_TROPPI, TELEFONO_PC_UNIONE,
        TELEFONO_PC_FRENO, TELEFONO_PC_STATO, TELEFONO_PC_TOGLI, TELEFONO_PC_COPIE, TELEFONO_PC_COPIE_ABBINATO ->
            StatoGuscioPc(Scheda.HOME).apply { nav.apriImpostazioni() }
        ACCESSO, ACCESSO_ATTESA, ACCESSO_LEGGO, ACCESSO_PASSAGGIO_B, ACCESSO_RIFIUTATO, ACCESSO_COLLEGO, ACCESSO_ERRORE,
        ACCESSO_ERRORE_FINESTRA, ACCESSO_INCOLLA ->
            StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(Destinazione.AccessoYtm) }
        IMPORTA, IMPORTA_RETE, IMPORTA_IN_CORSO, IMPORTA_PAUSA, IMPORTA_SOSPESA, IMPORTA_FATTA, IMPORTA_ELENCHI, IMPORTA_LINK,
        IMPORTA_RICONTROLLATA, IMPORTA_NON_RIUSCITA, IMPORTA_INTERROTTA ->
            StatoGuscioPc(Scheda.LIBRERIA).apply { nav.navigazione.apri(Destinazione.ImportaSpotify) }
        TESTO_ACCANTO -> StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.TESTO); pannello.staccaTesto() }
        CODA -> StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.CODA) }
        TESTO -> StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.TESTO) }
        IN_ASCOLTO -> StatoGuscioPc(Scheda.CERCA).apply { apriInAscolto() }
        LINGUETTA_IN_ASCOLTO -> StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.IN_ASCOLTO) }
        TIMER -> StatoGuscioPc(Scheda.CERCA).apply { apriInAscolto(); apriTimer() }
        TIMER_LINGUETTA -> StatoGuscioPc(Scheda.CERCA).apply { pannello.scegli(Linguetta.IN_ASCOLTO); apriTimer() }
        AUDIO -> StatoGuscioPc(Scheda.CERCA).apply { apriInAscolto(); navigazione.apri(Destinazione.Audio) }
    }

    /**
     * Il contenuto della radice per questa schermata: il guscio della finestra con il suo stato e una finestra con le
     * scelte di partenza (la puntina nella colonna si vede come nella finestra vera). Con [misuraFinestra] la finestra
     * ha quella misura esterna, da cui si decidono pannello accanto e tabella; senza, li decide il contenuto.
     */
    fun contenuto(avvisi: AvvisiFinestra, guscio: StatoGuscioPc = guscio(), misuraFinestra: DpSize? = null): @Composable () -> Unit {
        if (importa) ImportaDiScena.prepara(this)
        if (accesso) AccessoDiScena.prepara(this)
        return {
            val finestra = remember { FinestraPc().apply { if (misuraFinestra != null) stato = WindowState(size = misuraFinestra) } }
            GuscioPc(guscio, avvisi, finestra = finestra, pagina = { d -> PaginaSenzaRete(d) })
        }
    }

    /** La finestra delle Impostazioni del PC: le scelte di partenza, con i tasti presi solo nella foto che li mostra. */
    fun finestraPc(): FinestraPc = FinestraPc(FinestraSalvata(prendiTasti = this == IMPOSTAZIONI_TASTI_PRESI))

    /** I tasti multimediali come su Windows 11 con i controlli attivi; nella foto dei tasti presi Stop l'ha un'altra app. */
    fun tasti(): TastiMultimediali = TastiMultimediali(
        smtcAttivo = true,
        esitoTasti = EsitoTasti(listOf(TastoMedia.PLAY_PAUSA, TastoMedia.SUCCESSIVO, TastoMedia.PRECEDENTE), listOf(TastoMedia.STOP))
            .takeIf { this == IMPOSTAZIONI_TASTI_PRESI },
    )

    /**
     * Gli aggiornamenti della foto, senza rete: per la sezione un GitHub finto con la versione installata come ultima,
     * per l'avviso uno spento con una versione più nuova già trovata; per le altre uno spento.
     */
    fun aggiornatore(versione: String): AggiornatorePc = when (this) {
        IMPOSTAZIONI_AGGIORNAMENTI -> AggiornatorePc(versione, GitHubFinto(versione), File(System.getProperty("java.io.tmpdir"), "brotify-aggiornamenti-foto"), { 0L }, {})
        AGGIORNAMENTO -> AggiornatorePc.spento(versione).apply { trovato.value = RILASCIO_FINTO }
        else -> AggiornatorePc.spento(versione)
    }

    /**
     * Dopo la prima composizione: per i risultati della ricerca, una ricerca già fatta nel ViewModel di Cerca (che la
     * prima composizione ha già creato vuoto); per la copia, un salvataggio vero di [copia] nella [cartella] (in
     * un file dal nome fisso, così la foto non cambia con la data) e la pagina scorsa fino alla sezione.
     */
    fun prepara(scena: ScenaSenzaSchermo, copia: CopiaFinestra, cartella: File) {
        when (this) {
            CERCA_RISULTATI -> statoDi(cercaViewModel(scena.proprietari)).value = RICERCA_FINTA
            TIMER_LINGUETTA -> TimerSpegnimento.fineBrano()
            IMPOSTAZIONI_COPIA -> {
                // La sezione deve essere già composta: con la pagina aperta l'esito sta solo sotto i tasti, senza avviso.
                scena.scorriFinoA("Copia di sicurezza")
                runBlocking { copia.salva(File(cartella, Copia.nomeFile(LocalDate.of(2026, 12, 3)))) }
                scena.assesta()
            }
            // La prima riga della sezione: il titolo sopra di lei in Segnale è in maiuscolo.
            IMPOSTAZIONI_FINESTRA -> scena.scorriFinoA(TestiFinestraPc.PRIMO_PIANO)
            IMPOSTAZIONI_TASTI, IMPOSTAZIONI_TASTI_PRESI -> scena.scorriFinoA(TestiTastiPc.stato(true))
            IMPOSTAZIONI_SOUNDCLOUD, IMPOSTAZIONI_SOUNDCLOUD_COLLEGATO -> scena.scorriFinoA("SOUNDCLOUD")
            IMPOSTAZIONI_IMPORTA -> scena.scorriFinoA("Importa da Spotify")
            IMPOSTAZIONI_ACCOUNT, IMPOSTAZIONI_ACCOUNT_COLLEGATO -> scena.scorriFinoA("YOUTUBE MUSIC")
            IMPOSTAZIONI_ACCOUNT_RICOLLEGARE -> {
                scena.scorriFinoA("YOUTUBE MUSIC")
                // Nella striscia le Impostazioni non si vedono: niente da aprire.
                if (DIARIO_ACCESSO in scena.testi()) {
                    scena.clicSu(DIARIO_ACCESSO)
                    scena.assesta()
                    scena.scorriFinoA("YOUTUBE MUSIC")
                }
            }
            ACCESSO, ACCESSO_ATTESA, ACCESSO_LEGGO, ACCESSO_PASSAGGIO_B, ACCESSO_RIFIUTATO, ACCESSO_COLLEGO, ACCESSO_ERRORE,
            ACCESSO_ERRORE_FINESTRA, ACCESSO_INCOLLA -> {
                AccessoDiScena.attesa(this)
                scena.assesta()
            }
            IMPOSTAZIONI_AGGIORNAMENTI -> {
                scena.scorriFinoA(TestiAggiornamentiPc.SPIEGAZIONE)
                // Nella striscia le Impostazioni non si vedono: niente da premere.
                if (TestiAggiornamentiPc.CONTROLLA in scena.testi()) {
                    scena.clicSu(TestiAggiornamentiPc.CONTROLLA)
                    scena.assesta()
                }
            }
            IMPORTA_ELENCHI -> {
                ImportaDiScena.attesa(this)
                scena.assesta()
                // Gli elenchi stanno in fondo alla pagina: rotella fino in fondo (sopra il riquadro delle istruzioni), poi un
                // clic sui due titoli, prima quello più in basso, e di nuovo in fondo. Nella striscia la pagina non c'è.
                if (TestiImportaPc.COME_AVERE in scena.testi()) {
                    val punto = scena.centroDi(TestiImportaPc.COME_AVERE)
                    fun inFondo() { repeat(8) { scena.rotella(punto, Offset(0f, 4f)) }; scena.assesta() }
                    inFondo()
                    for (titolo in listOf("Non trovati", "Trovati su SoundCloud")) {
                        scena.testi().firstOrNull { it.equals(titolo, ignoreCase = true) }?.let { scena.clicSu(it); scena.assesta() }
                    }
                    inFondo()
                }
            }
            IMPORTA, IMPORTA_RETE, IMPORTA_IN_CORSO, IMPORTA_PAUSA, IMPORTA_SOSPESA, IMPORTA_FATTA, IMPORTA_LINK, IMPORTA_RICONTROLLATA,
            IMPORTA_NON_RIUSCITA, IMPORTA_INTERROTTA -> { ImportaDiScena.attesa(this); scena.assesta() }
            INFORMAZIONI -> {
                scena.scorriFinoA(TestiFinestraPc.LICENZE)
                // Nella striscia le Impostazioni non si vedono: niente da aprire.
                if (TestiFinestraPc.LICENZE in scena.testi()) {
                    scena.clicSu(TestiFinestraPc.LICENZE)
                    scena.scorriFinoA(TestiFinestraPc.LICENZE)
                    scena.scorriFinoA(TestiFinestraPc.TERZE_PARTI)
                    scena.clicSu(TestiFinestraPc.TERZE_PARTI)
                    scena.scorriFinoA(TestiFinestraPc.TERZE_PARTI)
                }
            }
            TELEFONO_PC, TELEFONO_PC_PRONTI, TELEFONO_PC_INDIRIZZO, TELEFONO_PC_CODICE, TELEFONO_PC_CODICE_SBAGLIATO, TELEFONO_PC_TROPPI, TELEFONO_PC_UNIONE,
            TELEFONO_PC_FRENO, TELEFONO_PC_STATO, TELEFONO_PC_TOGLI, TELEFONO_PC_COPIE, TELEFONO_PC_COPIE_ABBINATO -> {
                scena.assesta()
                // Senza la regia (le prove dei testi) la sezione non c'è: niente da aspettare, scorrere o toccare.
                val inVista = TestiAllineamento.SPIEGAZIONE in scena.testi()
                AllineamentoDiScena.attesa(this, inVista)
                if (inVista) scena.scorriFinoA(if (conCopie) TestiAllineamento.COPIE_AUTOMATICHE else TestiAllineamento.SPIEGAZIONE)
                if (this == TELEFONO_PC_INDIRIZZO && inVista) {
                    scena.clicSu(TestiAllineamento.NON_LO_TROVI)
                    scena.scorriFinoA(TestiAllineamento.SPIEGAZIONE)
                }
                if (this == TELEFONO_PC_TOGLI && inVista) {
                    scena.clicSu(TestiAllineamento.nome("Redmi 12"))
                    scena.assesta()
                    // Una riga a misura zero (la striscia) non si apre: la foto resta senza la conferma.
                    if (TestiAllineamento.TOGLI_ABBINAMENTO in scena.testi()) {
                        scena.clicSu(TestiAllineamento.TOGLI_ABBINAMENTO)
                        scena.scorriFinoA(TestiAllineamento.SPIEGAZIONE)
                    }
                }
            }
            BARRA_ALLINEAMENTO -> {
                scena.assesta()
                // La barra laterale c'è solo nelle finestre larghe: lì si aspetta la riga, nelle altre no.
                val fine = System.currentTimeMillis() + 2_000
                while (RIGA_BARRA !in scena.testi() && System.currentTimeMillis() < fine) Thread.sleep(50)
                scena.assesta()
            }
            // La prima sezione del solo PC in alto (in Segnale il titolo è in maiuscolo); nella striscia la Home non c'è.
            // Nella striscia la pagina non si vede: niente da aprire né da scorrere.
            PLAYLIST_CERCA -> {
                scena.assesta()
                if (CAMPO_AGGIUNGI in scena.testi()) {
                    scena.clicSu(CAMPO_AGGIUNGI)
                    scena.assesta()
                    scena.scriviNelCampo("strada")
                    // La ricerca parte dopo la pausa di chi scrive, come nel programma.
                    Thread.sleep(RicercaPerPlaylist.ATTESA_MS + 300)
                    scena.assesta()
                }
            }
            PLAYLIST_CONSIGLI -> {
                scena.assesta()
                scena.testi().firstOrNull { it.equals(TITOLO_CONSIGLI, ignoreCase = true) }?.let(scena::scorriFinoA)
            }
            // Dalla fase 7 la libreria sta nelle scorciatoie in cima alla Home: niente da scorrere.
            HOME_PIENA -> scena.assesta()
            // Il tasto dell'ordine accanto alla ricerca (nella striscia la Libreria non si vede: niente da aprire).
            LIBRERIA_ORDINE -> {
                scena.assesta()
                if ("Recenti" in scena.testi()) { scena.clicSu("Recenti"); scena.assesta() }
            }
            // Il tasto destro sulla playlist seguita nella libreria a sinistra (c'è solo nelle finestre larghe).
            LIBRERIA_MENU_FISSA -> {
                scena.assesta()
                if (PLAYLIST_DA_FISSARE in scena.testi()) { scena.clicDestroSu(PLAYLIST_DA_FISSARE); scena.assesta() }
            }
            // I gesti del mouse (W10), sulla scena già misurata: nella striscia le righe non ci sono, e la foto resta
            // quella della striscia.
            RIGA_SELEZIONATA, MENU_DESTRO, FRECCE_FILA, TRASCINAMENTO -> {
                scena.assesta()
                gestiDelMouse(scena)
            }
            else -> {}
        }
    }

    /** Il clic, il passaggio del mouse, il tasto destro o il trascinamento della foto. */
    private fun gestiDelMouse(scena: ScenaSenzaSchermo) {
        when (this) {
            RIGA_SELEZIONATA -> if ("Accensione" in scena.testi()) {
                scena.clicIn(scena.centroDi("Accensione"))
                scena.assesta()
                if ("Frequenza notturna" in scena.testi()) scena.passaSopra("Frequenza notturna")
            }
            MENU_DESTRO -> if ("Accensione" in scena.testi()) scena.clicDestroSu("Accensione")
            FRECCE_FILA -> {
                // La prima carta della fila è il testo che segue il titolo della sezione (in Segnale in maiuscolo).
                val t = scena.testi()
                val titolo = t.indexOfFirst { it.equals("Ascoltati di recente", ignoreCase = true) }
                val carta = t.getOrNull(titolo + 1)?.takeIf { titolo >= 0 } ?: return
                scena.passaSopra(carta)
                scena.assesta()
                if ("Scorri avanti" in scena.descrizioni()) {
                    scena.clicIn(scena.centroDi("Scorri avanti"))
                    scena.assesta()
                }
            }
            TRASCINAMENTO -> if ("Accensione" in scena.testi()) {
                val bersaglio = listOf("Coda vuota", "Coda").firstOrNull { it in scena.testi() || it in scena.descrizioni() }
                if (bersaglio != null) scena.trascina(scena.centroDi("Accensione"), scena.centroDi(bersaglio), lascia = false)
            }
            else -> {}
        }
    }
}

/**
 * Lo stesso ViewModel che SchermataCerca prende con viewModel { CercaViewModel() } (stessa chiave predefinita), creato
 * prima così le prove e le foto possono metterci dentro una ricerca.
 */
fun cercaViewModel(proprietari: ProprietariFinti): CercaViewModel =
    ViewModelProvider.create(proprietari.viewModelStore, viewModelFactory { initializer { CercaViewModel() } })[CercaViewModel::class]

/**
 * Lo stato della ricerca, che CercaViewModel tiene privato: solo per le foto e le prove, che non vanno in rete e non
 * possono fare una ricerca vera. Se il campo cambia nome, lo strumento si ferma con un errore chiaro.
 */
@Suppress("UNCHECKED_CAST")
fun statoDi(vm: CercaViewModel): MutableStateFlow<StatoCerca> =
    CercaViewModel::class.java.getDeclaredField("_stato").apply { isAccessible = true }.get(vm) as MutableStateFlow<StatoCerca>

private fun branoFinto(n: Int, titolo: String, artista: String, album: String) = Brano(
    Fonte.YOUTUBE_MUSIC, "finto$n", titolo, listOf(artista), album, 180 + n * 7, "finto://copertina/$n",
    idArtisti = listOf("UCfinto1"), albumId = "MPREbfinto1",
)

private val ALBUM = Album("MPREbfinto1", "Onde corte", "I Segnali Lontani", "2024", "finto://copertina/album", "Album", "UCfinto1")
val BRANI_ALBUM = listOf("Accensione", "Onde corte", "Frequenza notturna", "Cromo e ruggine", "Statico", "Ultima trasmissione", "Rumore bianco", "Ritorno")
    .mapIndexed { i, t -> branoFinto(i + 1, t, "I Segnali Lontani", "Onde corte") }

private val ARTISTA = Artista("UCfinto1", "I Segnali Lontani", "finto://copertina/artista", "1,2 Mln ascoltatori")
private val EP = Album("MPREbfinto2", "Lontano dal centro", "I Segnali Lontani", "2021", "finto://copertina/album2", "EP", "UCfinto1")

val ALBUM_FINTO = Destinazione.DiAlbum(ALBUM.id, ALBUM)
val ARTISTA_FINTO = Destinazione.DiArtista(ARTISTA.id, ARTISTA.nome)

/** La versione più nuova dell'avviso nelle foto: novità su due righe, installatore con dimensione e impronta. */
val RILASCIO_FINTO = RilascioPc("0.11.0", "Novità: la finestra ricorda il volume di ogni brano.\nPiù veloce l'apertura della Libreria.",
    "finto://Brotify-Setup-0.11.0.exe", 84_000_000, "0".repeat(64))

/** GitHub finto della foto della sezione: l'ultimo rilascio è la versione installata. Nessun file da far arrivare. */
private class GitHubFinto(private val versione: String) : SorgenteAggiornamenti {
    override fun ultimo() = """{"tag_name":"v$versione","assets":[{"name":"Brotify-Setup-$versione.exe","browser_download_url":"finto://x","size":1}]}"""
    override fun apri(url: String): FlussoInstallatore = error("le foto non fanno arrivare installatori")
}

/** La playlist del database di prova che la foto del menu fissa in cima (non è già fissata). */
private const val PLAYLIST_DA_FISSARE = "Prova riordinata"

/** Il campo che apre la ricerca nella pagina di una playlist propria (CercaPerPlaylist.kt del comune). */
private const val CAMPO_AGGIUNGI = "Cerca brani da aggiungere"

/** Il titolo della sezione dei consigli in fondo alla playlist propria (in Segnale in maiuscolo). */
private const val TITOLO_CONSIGLI = "Consigliati per questa playlist"

/** La riga in fondo alla barra laterale della foto BARRA_ALLINEAMENTO. */
private const val RIGA_BARRA = "Allineato con Redmi 12"

/** La riga delle Impostazioni con il diario dell'ultimo accesso (DiarioAccesso del comune). */
private const val DIARIO_ACCESSO = "Ultimo tentativo di accesso"

/** "Prova riordinata", la playlist propria del database di prova del comune (quattro brani). */
val PLAYLIST_DI_PROVA = Destinazione.DiPlaylistLocale(1)

/** La playlist di YouTube Music della ricerca finta, di un altro utente: i brani dell'album finto. */
val PLAYLIST_ESTERNA_FINTA = Destinazione.DiPlaylist("VLfinto1", "Segnali per la notte", "finto://copertina/playlist", "Brotify")

/** "Seguita di prova" aperta da YouTube Music: il suo idEsterno (VLprova-seguita) è già nel database di prova. */
val PLAYLIST_SALVATA_FINTA = Destinazione.DiPlaylist("VLprova-seguita", "Seguita di prova", null, "Autore di prova")

/**
 * Le pagine come PaginaDestinazione le mostra dopo averle caricate: album e artista con dati finti al posto di
 * YouTube Music, le altre (playlist locali, Impostazioni) quelle vere, che non vanno in rete.
 */
@Composable
private fun PaginaSenzaRete(d: Destinazione) {
    when (d) {
        ALBUM_FINTO -> PaginaFinta { PaginaAlbumVista(PaginaAlbum(ALBUM, BRANI_ALBUM, "8 brani · 31 min")) }
        // Le playlist di YouTube Music delle foto, con i brani dell'album finto al posto di quelli della rete.
        is Destinazione.DiPlaylist -> PaginaFinta { PaginaPlaylistEsterna(d, BRANI_ALBUM) }
        ARTISTA_FINTO -> PaginaFinta {
            PaginaArtistaVista(PaginaArtista(
                ARTISTA, "Quattro amici e una radio a onde corte trovata in soffitta: dal 2016 suonano quello che sentono di notte fra una stazione e l'altra.",
                braniTop = BRANI_ALBUM.take(5), album = listOf(ALBUM), singoli = listOf(EP),
                simili = listOf(Artista("UCfinto2", "Ruggine", "finto://copertina/simile1"), Artista("UCfinto3", "Le Antenne", "finto://copertina/simile2")),
                playlist = emptyList(),
            ))
        }
        // La pagina di accesso con il giro della scena: strade finte, nessun browser.
        Destinazione.AccessoYtm -> PaginaFinta { AccessoDiScena.giro?.let { PaginaAccessoPc(it, incollaAperta = AccessoDiScena.incollaAperta) } }
        // La pagina Importa con il lavoro e il database della scena, senza la finestra di scelta del file.
        Destinazione.ImportaSpotify -> PaginaFinta {
            val importazione = ImportaDiScena.importazione
            val db = ImportaDiScena.db
            if (importazione != null && db != null) PaginaImportaPc(importazione, db, scegliZip = { null })
        }
        else -> PaginaDestinazione(d)
    }
}

/** La riga con "indietro" che PaginaDestinazione mette sopra le pagine caricate. */
@Composable
private fun PaginaFinta(vista: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TastoIcona(Icone.indietro, "Indietro", alTocco = LocalNavigazione.current.indietro)
        }
        vista()
    }
}

/** Una ricerca già fatta: un artista in cima, i suoi brani, album e una playlist. */
val RICERCA_FINTA: StatoCerca = run {
    val testo = "segnali lontani"
    val album = listOf(ALBUM, EP)
    val playlist = PlaylistTrovata("VLfinto1", "Segnali per la notte", "Brotify", "finto://copertina/playlist", "12 brani")
    val r = RisultatiRicerca(
        brani = BRANI_ALBUM.take(5), album = album, artisti = listOf(ARTISTA), playlist = listOf(playlist),
        principaleYtm = Elemento.DiArtista(ARTISTA), correlatiPrincipale = BRANI_ALBUM.take(4),
        misti = listOf(Elemento.DiArtista(ARTISTA)) + BRANI_ALBUM.take(5).map { Elemento.DiBrano(it) } + album.map { Elemento.DiAlbum(it) } + Elemento.DiPlaylist(playlist),
    )
    StatoCerca(testo = testo, risultati = r, generale = Rilevanza.generale(r, testo))
}
