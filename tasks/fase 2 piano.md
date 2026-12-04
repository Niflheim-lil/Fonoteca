# Fase 2: Brotify in una finestra di Windows (piano del 02/12/2026)

Richiesta di Claudio: "riprendiamo con la fase 2 di brotify per il PC", in regime di lavoro massivo. Piano costruito da
tre mappe a sola lettura (cartella `fase2-strumenti\mappe\` accanto al repository: `guscio-e-servizi.md`,
`lettore-pc.md`, `ricerca-compose-desktop.md` con le fonti) e corretto da due critici (telefono e dati; fattibilità e
verificabilità sul PC). Disegno della finestra: `tasks/layout PC 2026-11-26.md`. Regole fisse degli agenti:
`fase2-strumenti\regole.md`. Chi lavora a una fetta legge le regole, le Decisioni, la sua fetta e la mappa che la
riguarda.

**Regola di tutta la fase:** il telefono resta identico (aspetto, comportamento, dati di chi aggiorna), come nella fase 1.
Ogni fetta lascia l'app Android compilabile e pubblicabile. Il lavoro sta nel ramo `app-pc`.

## Scelte di Claudio (02/12/2026)

- Fette eseguite con un workflow per fetta come nella fase 1 (implementa, verifica, tre revisori, correzioni).
- Copia di sicurezza sul PC già nella fase 2: ponte per portare libreria e playlist dal telefono al PC.
- Area di notifica e tasti multimediali nella fase 2 (i tasti dopo una prova).
- Già decise prima: solo Windows, solo streaming (niente scaricamenti sul PC), accesso a YouTube Music e importazione
  da Spotify sul PC nella fase 3, aggiornatore e installatore nella fase 4.

## Decisioni

- **Compose Multiplatform 1.13.0 stabile** (uscita il 01/12/2026) al posto della rc01, come stabilito nella fase 1.
  Regola delle dipendenze della fase 1: cambiano solo gusci org.jetbrains.* senza codice; se un androidx.* cambia
  versione si resta sulla rc01.
- **La finestra sta nel modulo `pc`.** Dal comune arrivano già Window, application, Tray e WindowState (ui-desktop 1.13
  porta Skiko con le librerie native). In `pc` si aggiungono il plugin `kotlin.compose` e `kotlinx-coroutines-swing`;
  il plugin `org.jetbrains.compose` serve solo nella fase 4. Nuove dipendenze solo in `:pc` o nel jvmMain del comune.
- **Niente expect nuovi per cose del solo PC.** La copia di sicurezza, l'area di notifica, la finestra: tutto in `pc`
  (o nel jvmMain), e arriva alle schermate tramite PartiPiattaforma, come le sezioni solo del telefono.
- **Database:** schema 4 e identityHash invariati per tutta la fase; lo stato del solo PC va nel DataStore o in file.
- **Cartelle sul PC:** dati predefiniti in `%APPDATA%\Brotify-prova`; solo `Brotify.bat` delle anteprime di Claudio
  usa `%APPDATA%\Brotify`. Cache delle copertine (Coil, su disco) in `%LOCALAPPDATA%\Brotify`. Un solo DataStore e un
  solo database per processo, aperti una volta in `ServiziPc`.
- **Istanza singola:** blocco con `FileChannel.tryLock` nella cartella dei dati più un socket locale (Unix domain
  socket del JDK). Comandi: MOSTRA (porta in primo piano); nelle cartelle di prova anche STATO (risposta JSON con
  misura, scheda, brano, coda) ed ESCI, così finestra, area di notifica e chiusura si provano senza clic. Le azioni dei
  menu sono funzioni con prove unitarie.
- **Avvio come FonotecaApp.onCreate:** `Rete.inizializza()`, `temi.avvia()` (senza, la finestra resta sul fondo
  scuro), Libreria con `{ account.stato.value.collegato }`, MotoreHome su `home.json` (si aggiorna da sola oltre le 6
  ore). Il motore grafico scelto nelle impostazioni (`skiko.renderApi`) si legge in modo sincrono nel `main`, prima di
  `application {}`. Registro su file nella cartella dei dati; all'uscita una riga con `Rete.vigile.passate`.
- **Provider della finestra:** LocalServizi, LocalPartiPiattaforma, LocalAvvisi (avviso dentro la finestra al posto del
  Toast), LocalNavigazione, OspiteAzioniBrano, RadiceTema; LocalRiproduzione null finché non c'è LettorePc.
  ViewModelStoreOwner e Lifecycle li fornisce la Window (da confermare nella W1b); nelle foto senza schermo li fornisce
  a mano lo strumento delle foto.
- **Foto della finestra senza schermo:** task `:pc:scatti` fuori da `:pc:test`, con ServiziApp finti e senza rete,
  `ImageComposeScene` alle misure 400x300 (striscia), 560x800, 760x700, 1000x750, 1280x800, 1920x1080, densità 1, 1,25 e
  1,5, nei tre temi, "Riduci animazioni" acceso, fotogrammi resi finché la scena non ha più invalidazioni (con un
  tetto). Servono ai verificatori e ai revisori.
- **StatoNavigazione nel comune**, usata prima dal PC; il telefono la adotta solo nella W14. La pila resta in `remember`
  (Destinazione non è salvabile). Il guscio del PC tiene le schede composte (SaveableStateHolder).
- **LettorePc a strati:** Motore (pc, FFmpeg) che non decide la coda; LettorePc (pc) che decide la coda e implementa
  Lettore; regole pure nel comune (`RegoleLettore.kt`, file nuovo) con prove JVM che fissano il comportamento di oggi
  del telefono, stranezze comprese. Il telefono non le adotta nella fase 2, salvo la cronologia nella W14 e solo se le
  prove passano identiche. Stato e `alCambioBrano` sul thread dell'interfaccia; nelle prove il dispatcher si passa.
  Eccezione dalla W7d (decisione di Claudio del 03/12): la cronologia del PC conta solo i secondi suonati davvero, senza
  la stranezza del punto salvato; `RegolaAscolto` resta invariata.
- **YouTube sul PC:** nessuna risoluzione di brani all'avvio (ripristino pigro della coda), cache degli indirizzi di 4
  ore, un lucchetto per brano, stop al terzo brano rotto di fila e quando il Vigile chiede una pausa. Tetto unico di 60
  richieste per fetta, emulatore compreso (regole).
- **Suono nelle prove:** LineaFinta con registrazione WAV e controllo del livello; mai casse.
- **Misure e testi del PC come parametri o CompositionLocal con il predefinito di oggi;** gesti delle righe: il
  telefono tiene il suo modificatore, il PC passa il suo. Testi del telefono carattere per carattere uguali.
- **Pannello di YouTube Music sul PC:** nascosto (l'accesso arriva nella fase 3), con una riga che dice che arriverà.
  **SoundCloud:** logica nel comune nella W12b; fino ad allora il PC ha un servizio provvisorio che nasconde il
  collegamento.
- **Anteprime per Claudio** in `Musica personale\PC da provare\Brotify-anteprimaN\` (da `:pc:installDist`, avvio con
  `Brotify.bat`, dati in `%APPDATA%\Brotify`). Nessuna pubblicazione su GitHub. Con ogni anteprima un foglio di prove
  a mano: zoom di Windows 100/125/150 %, due schermi, ridimensionamento, caratteri, e dalla seconda cuffie e uscite audio.

## Le fette

Ordine: finestra e copia di sicurezza prima del suono, così la prima anteprima arriva presto con la libreria di
Claudio e scopre subito i problemi di Windows (zoom, schermi, ridimensionamento). Poi il suono a passi piccoli.

### W1a. Compose Multiplatform 1.13.0
Solo il catalogo (composeMultiplatform e composeMultiplatformMaterial3 a 1.13.0). Nessun codice del PC. Dipendenze di
rilascio con la regola della fase 1, controlla_api.py su release e misura. **Telefono:** verifica completa (foto nei
tre temi, prove strumentali, misura).

### W1b. ServiziPc, finestra minima e foto senza schermo
- `pc`: plugin kotlin.compose, coroutines-swing, `it.fonoteca.pc.Main.kt` con `main()` (ProvaSuono resta lanciabile
  con `-PprincipaleBrotify`), cartella dati predefinita `Brotify-prova`, registro su file, cache di Coil.
- `ServiziPc` (ServiziApp): database e preferenze (`apriDatabasePc`, `preferenzePc`), temi con `avvia()`, libreria,
  home, account fisso "non collegato", scaricamenti e importatoreSpotify null, osservatore della rete che guarda le
  interfacce (mai richieste a YouTube), SoundCloud provvisorio, versione.
- Provider della finestra, avviso dentro la finestra, contenuto provvisorio con Home, Cerca, Libreria e le pagine.
- Strumento delle foto (`:pc:scatti`) con servizi finti e i due proprietari forniti a mano; modello della cartella di
  prova `fase2-strumenti\modello-dati\` (home.json e database dalle risorse di prova del comune).
- Prove: Cerca conserva testo e risultati cambiando scheda (ViewModelStoreOwner), Invio nella ricerca, Esc che chiude
  finestre e menu ⋯, OspiteAzioniBrano (il menu si apre). Una sola ricerca dal vivo.

### W1c. Istanza singola e prova di fumo
Blocco e socket (MOSTRA; STATO ed ESCI solo nelle cartelle di prova), `brotify.esciDopo`, riga "istanza principale",
riga finale del Vigile. Prova di fumo come nelle regole (cartella nuova per esecuzione, SOFTWARE_FAST). Prove
unitarie: secondo avvio che manda MOSTRA ed esce; blocco preso che fa fallire la prova di fumo.

### W2. Navigazione e guscio adattivo
- `StatoNavigazione` nel comune con prove JVM (scheda, pagina, pila, apri-impostazioni, scelta della scheda che svuota
  la pila, regole dell'indietro). Guscio del telefono NON toccato.
- Layout: striscia (< 320 di altezza), una colonna con la navigazione in alto (< 640), icone a sinistra (640-1159),
  barra laterale da 240 dp con le scritte e le playlist (>= 1160), schermo largo (>= 1560); isteresi di 24 dp. Pannello
  a destra con linguette Coda, Testo, In ascolto (vuote senza lettore); quando due pannelli diventano uno resta
  l'ultimo usato. Barra del lettore in basso: occupa sempre la sua altezza (64/80/88 dp, fuori dalla striscia), con una riga
  sobria senza brano. Il contenuto resta sempre composto, anche sotto il pannello a tutta pagina e nella striscia (a misura
  zero): così un aggiornamento della Home non si annulla. Esc chiude prima il pannello a tutta pagina, poi la pila.
  Il rinvio del cambio di layout durante un trascinamento (o riordino) passa alla fetta che introduce il trascinamento
  nella Coda (W6): oggi non esiste nessun trascinamento. STATO riporta la misura esterna della finestra; il layout si decide
  sul contenuto, più piccolo di circa 16 x 39 dp.
- Esc: menu e viste sovrapposte, poi la pila, poi lo schermo intero. Schede composte (SaveableStateHolder).
- Verifica: foto a tutte le misure; STATO dal socket dopo un ridimensionamento con la ricerca aperta (non si perde nulla).

### W3. Copia di sicurezza sul PC
Sezione delle Impostazioni del PC in `pc` (tramite PartiPiattaforma): "Salva una copia" e "Ripristina" con la finestra
di scelta file di Windows. Logica separata (`ripristina(file)`, `salva(file)`) sopra `Copia` del comune, provata con
`fase1-strumenti\dati-emulatore\copia-F12.json` ripristinata in una cartella di prova: stessi numeri della Libreria
(19 playlist, 1939 brani). I brani archiviati del telefono sul PC sono brani in streaming. Il dialogo lo prova Claudio.
Da ricordare (non toccato per non cambiare il telefono): `Copia.ripristina` del comune azzera `byte` dei brani archiviati; una copia salvata dal PC dopo un ripristino, ripristinata su un telefono nuovo, dice "circa 0 MB" da riscaricare. Se si tocca il comune, conservare `byte`.
**Dopo la W3: prima anteprima per Claudio** (finestra, navigazione, la sua libreria; senza suono).

### W4. Motore del suono, seconda parte (L0 della mappa lettore-pc)
Due posti (in ascolto e successivo, scelto da chi comanda), eventi (cambio brano, fine, errore, posizione,
caricamento), volume dell'app, volume uniforme che vale subito, stop al terzo brano rotto di fila e alla pausa del
Vigile, nessun brano nullo a fine coda. Prove con i toni WAV e LineaFinta. Solo modulo pc.

### W5a. RisolutorePc (L1)
Cache di 4 ore, lucchetto per brano, "dimentica" dopo un indirizzo scaduto, nessuna richiesta senza play. Solo pc.

### W5b. Regole pure del lettore nel comune (L2)
`RegoleLettore.kt`: cronologia (posizione massima, soglia 5 s), radio a fine coda (serve? quale seme? cosa fare
all'arrivo), precedente oltre 3 s, brano già in ascolto, ordine della coda dopo "Suona dopo" e "In coda" (stranezza
compresa), errori. Prove JVM che fissano la tabella del telefono, lette da Riproduzione e ServizioFonoteca, che NON si
toccano. Telefono: solo dipendenze e build (nessun file dell'app cambia).

### W6a. LettorePc sopra un motore finto (L3)
Modello della coda e tutti i comandi di Lettore, con il dispatcher come parametro; prove in `pc/src/test` con gli
scenari del telefono. Nessuna finestra.

### W6b. Brotify suona (L4)
LettorePc sul Motore vero; stato e alCambioBrano sul thread dell'interfaccia; posizione 4 volte al secondo; livello
della musica per gli sfondi; temi "a ogni brano". Barra del lettore (80/88 dp, 64 nella colonna), mini player,
pannelli Coda e Testo, volume dell'app (rotella a passi del 5 %); nella striscia la riga cantata e "Coda"/"Testo" che
riaprono la finestra grande. Ascolto dal vivo di un brano su LineaFinta con controllo del livello.

### W6c. In ascolto e copertina del player
Vista In ascolto (clic sulla copertina, F11) con le soglie di altezza del layout; copertina del player limitata in
altezza come parametro di `Player.kt` del comune con il predefinito di oggi. **Telefono:** verifica completa.
**Dopo la W6c: seconda anteprima per Claudio** (suona; cuffie, uscite audio, pausa lunga, rete che cade).

### W7a. Coda salvata e cronologia (L5)
Coda e posizione salvate (dopo 500 ms e ogni 10 s di ascolto, nel DataStore o in un file del PC) e ripristinate senza
richieste a YouTube prima del play; cronologia con le regole della W5b.

### W7b. Radio (L6)
Radio a fine coda, cambio di modo, "Radio da questo brano", con il tetto delle richieste.

### W7c. Audio e timer (L7)
Equalizzatore, livellamento, dissolvenza come entrata che valgono subito (provati con le registrazioni WAV); timer a
minuti e "a fine brano".

### W7d. Ascolto in cronologia solo se il brano ha suonato
Solo modulo `pc` (LettorePc): un ascolto si scrive solo se il Motore ha mandato posizioni che avanzano; i secondi sono quelli
suonati (punto di partenza che segue i salti prima del play, tratti chiusi dai salti indietro), l'inizio è l'ora del primo
suono. `RegolaAscolto` nel comune invariata.

### W8. Misure del PC
Righe da 52 dp (56 nella colonna stretta), copertina di riga 36-40 dp, brani in tabella da 880 dp (numero, titolo e
artista, album, durata), liste fino a 1400 dp, griglie più larghe: parametri con il predefinito di oggi.
**Telefono:** verifica completa.

### W9. Testi e sfondi del PC
Varianti solo sul PC dei testi che parlano del telefono ("Tocca", "Sul telefono", "I brani che scarichi...", "si
importano con Importa", la Precarica sui dati del telefono, il pannello di YouTube Music): l'elenco proposto va nel
resoconto per Claudio. Fattore di scala degli sfondi (predefinito 1). Onde e animazioni ferme con la finestra ridotta
a icona o nascosta (flag nostro). **Telefono:** verifica completa.

### W10. Mouse e tastiera
Clic = seleziona (alla pressione), doppio clic o Invio = suona, play al passaggio del mouse (sempre visibile nella
colonna stretta); tasto destro = menu ⋯; trascinare un brano nella Coda lo accoda, Alt+↑/↓ nella Coda; scorciatoie
della tabella del layout in onPreviewKeyEvent (Spazio e frecce passano mentre si scrive); frecce ‹ › al passaggio del
mouse sulle file orizzontali. Il telefono tiene il suo modificatore (il PC passa il suo). **Telefono:** verifica
completa più prova a mano sull'emulatore, in prova (con i dati salvati e rimessi) e in misura: il tocco suona subito,
il trascinamento a destra accoda, il menu ⋯ e il riordino della Coda funzionano.

### W11. Finestra completa e area di notifica
Dimensione, posizione, misura, scheda, pannello e Testo staccato ricordati (controllando che lo schermo esista
ancora); il Testo che si stacca accanto alla Coda sopra 1560 dp; dimensione minima; puntina "sempre in primo piano";
F11; area di notifica (Apri, Play/Pausa, Successivo, Esci); impostazione "Chiudi nell'area di notifica" (la finestra
si nasconde, non si chiude); impostazione del motore grafico letta prima della finestra e
`skiko.rendering.windows.direct3DSynchronousLiveResize`; licenze dei caratteri (CARATTERI.txt, OFL-Oxanium.txt) nel
pacchetto del PC e nelle Informazioni solo sul PC. Verifica con STATO/ESCI dal socket.
**Dopo la W11: terza anteprima per Claudio.**

### W12a. Tasti multimediali
Prova di JMTC (controlli multimediali di Windows). Verifica da PowerShell con
`GlobalSystemMediaTransportControlsSessionManager` (titolo e stato della sessione) e il tasto Play/Pausa simulato. Se
non regge, RegisterHotKey come impostazione spenta per default. La scelta finale con Claudio. Solo pc.

### W12b. SoundCloud nel comune
Logica di SoundCloudProfilo nel comune (file con un nome nuovo); SharedPreferences "soundcloud" del telefono lette con
gli stessi tipi (id Long, mi_piace e playlist Int), con una prova che legge un file vero; collegamento SoundCloud sul
PC. **Telefono:** verifica completa, foto del pannello SoundCloud con nome e conteggi uguali; mai Aggiorna o Scollega
sui dati veri.

### W13. Dissolvenza vera e Successivo rapido (L8)
Sovrapposizione fra i brani come sul telefono (precarica del successivo), "Successivo" a metà brano senza i 2,9 s di
apertura a freddo. Solo pc.

### W14. Il telefono adotta StatoNavigazione e la cronologia (facoltativa)
Si fa solo se le prove della W2 e della W5b passano identiche sul codice del telefono: ordine del tasto indietro
(sotto-pagina del player, player, pila, Home), pila in remember, foto nei tre temi, AutoTest con i dati salvati e
rimessi. Se qualcosa cambia, la fetta si ferma e il telefono resta com'è.
Nella W14 va portata sul telefono anche la regola della W7d (cronologia solo dei secondi suonati): sul telefono oggi non c'è.
**Dopo la W14: anteprima finale per Claudio e resoconto della fase 2.**

## Verifica di ogni fetta (dettagli in `fase2-strumenti\regole.md`)

- Chi implementa: tutte le prove, le build (compresa la misura), controlla_api.py, lint del comune, dipendenze.
- Verificatore del PC: foto della finestra (`:pc:scatti`), prova di fumo, controlli della fetta.
- Verificatore del telefono, se la fetta tocca il comune o l'app: procedura completa (dati salvati, installazione
  sopra, foto nei tre temi, prove strumentali, misura, dati rimessi con md5).
- Revisione a tre lenti (telefono e dati; correttezza sul PC e YouTube; piano e qualità), poi correzioni.

## Rischi principali (dalle mappe e dai critici)

- Telefono: ordine del tasto indietro, pila salvabile che fa chiudere l'app, parametri senza il predefinito di oggi,
  file con lo stesso nome in comune e app, seconda Preferenze in ServizioFonoteca.kt:585 (non va spostata in una
  fabbrica che crea un altro DataStore), testi cambiati, gesti delle righe (doppio clic che ritarda il tocco), difetti
  visibili solo con R8.
- Dati: cartella vera del PC toccata dalle prove; dati dell'emulatore non rimessi dopo le foto.
- PC: alCambioBrano fuori dal thread dell'interfaccia; richieste a YouTube sommate a quelle del telefono; indirizzi
  scaduti rimessi dalla cache; prove "verdi" senza aver provato niente (istanza già aperta, foto prima dei dati); bug
  noti di Compose su Windows (strisce al ridimensionamento, lampo bianco in schermo intero, zoom al 125 %, due schermi):
  si annotano e si provano con Claudio nelle anteprime.
