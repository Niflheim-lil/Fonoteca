# Compiti: Fonoteca per Android

Piano in `plan.md`. Ogni compito: test verdi (`.\gradlew.bat testDebugUnitTest`), build verde
(`.\gradlew.bat assembleDebug`), più la verifica indicata. Dimensioni: S = 1-2 file, M = 3-5 file.

## Fase 0. Prova di fattibilità

- [x] **1. Sorgenti dal PC, senza server** (M) · dipende da: nessuno
  - ESITO 25/11/2026, tutto verde (`.\gradlew.bat :sorgenti:test -Pdalvivo`):
    ricerca YouTube Music 1,3 s per brani + album + artisti (in sequenza; in parallelo sarà meno);
    flusso YouTube risolto da NewPipe Extractor v0.27.1 in 1,9 s, Opus 160 kbps progressivo, Range 206 ok,
    volume percepito -18,24 dB dal client iOS; SoundCloud ricerca ok, flusso m4a 96 kbps in HLS (Media3 lo suona).
    Da ricordare: il client ANDROID_VR di YouTube chiede "conferma di non essere un bot", IOS no; SoundCloud
    restituisce anche anteprime da 30 s dei brani a pagamento, da filtrare.
  - Modulo Kotlin puro `sorgenti` con NewPipe Extractor v0.27.x e un client InnerTube minimo.
  - Accettazione: ricerca "brani" su YouTube Music restituisce titolo, artista, album, durata, copertina, id;
    per un id si ottiene un URL audio (m4a/opus) e `loudnessDb`; per un brano SoundCloud si ottiene un URL audio;
    i primi 256 KB si scaricano con Range.
  - Verifica: `.\gradlew.bat :sorgenti:test --tests *Live*` dal PC; esito riportato a Claudio.
  - File: `settings.gradle.kts`, `sorgenti\build.gradle.kts`, `sorgenti\...\youtubemusic\InnerTube.kt`, `...\Stream.kt`, test.

## Fase 1. Fondamenta

- [x] **2. Progetto Android e firma** (M) · dipende da: 1
  - ESITO 25/11: AGP 9.5.2, Gradle 9.9.2, compileSdk 37.2 (richiesto da core-ktx 1.19, Compose 1.13, OkHttp 5.5),
    minSdk 26, target 36; APK di rilascio firmato v2, 2,2 MB; chiave RSA 4096 in keystore\ con copia in
    `_copia_chiave_firma\` (manca la copia fuori dal PC). Installazione su emulatore in sospeso: virtualizzazione
    spenta nel BIOS. APK provvisorio (solo ricerca) in `Musica personale\APK da provare\`.
  - Modulo `app` (minSdk 26, target 36), catalogo versioni, chiave di firma creata con copia di riserva, `.gitignore`.
  - Accettazione: `assembleDebug` e `assembleRelease` verdi; APK firmato sotto i 10 MB; si installa sull'emulatore.
  - File: `app\build.gradle.kts`, `gradle\libs.versions.toml`, `AndroidManifest.xml`, `MainActivity.kt`, `keystore\LEGGIMI.txt`.
- [x] **3. Grafica: tre schermate di prova** (M)
  - ESITO 25/11: scelti Cromo, Segnale, Frequenza (rifiniti, meno tondi; play rotondo in Cromo e Frequenza),
    tutti e tre nell'app con tema fisso o rotazione (compito 4b). · dipende da: nessuno (in parallelo a 1-2)
  - Cerca, Player, Fonoteca in grafite e ottone, Fraunces + IBM Plex, numero FNT come firma; resa a misura di telefono.
  - Accettazione: PNG delle tre schermate approvati da Claudio; controllo con le critique visive prima di mostrarle.
  - File: `design\schermate\*.html`, `design\schermate\*.png`.
- [x] **4. Tema, guscio e database** (M) · dipende da: 2, 3
  - ESITO 25/11: caratteri OFL incorporati (TTF completi da google/fonts, pesi fissi con fontTools), temi Cromo,
    Segnale, Frequenza (colori, caratteri, forme, materiali, titoli cromati con lama di luce, sfondi vivi su Canvas),
    guscio con 4 schede e indicatore a molla, mini player segnaposto, Room v1 (brani, catalogo FNT, playlist, voci,
    coda) con schema esportato in app\schemas. Test sull'emulatore: 5/5 verdi (50 archiviazioni contemporanee =
    FNT 1..50). APK 0.1.1 firmato 3,15 MB, installato SOPRA la 0.1.0 senza problemi. Scatti in
    `prove\2026-11-25 compito 4\`.
  - Tema Compose dalle schermate approvate, font incorporati, quattro schede (Cerca, Playlist, Fonoteca, Coda) e
    spazio per il mini player; Room v1 (brani, album, artisti, playlist, voci, coda, archivio FNT) con schema esportato.
  - Accettazione: l'app si apre con le quattro schede vuote nello stile approvato; test del database verdi.
  - File: `ui\tema\*.kt`, `ui\Guscio.kt`, `dati\Database.kt`, `dati\Entita.kt`, test.

- [x] **4b. Tre temi e pagina Aspetto** (M) · dipende da: 4
  - ESITO 25/11: pagina Aspetto con anteprime vive, tema fisso o rotazione (5 tipi, interruttori per tema, fasce
    orarie), Riduci animazioni (anche automatico se Android ha le animazioni spente). RotazioneTest 8/8 verdi.
  - PROVA DI CARICO CON 2000 BRANI (25/11, richiesta di Claudio: circa mille preferiti a testa su Spotify).
    `CaricoTest` sull'emulatore (database su file, build di prova), 6/6 verdi, insieme ai 5 di DatabaseTest:
    salvataggio 2000 brani in una transazione 0,4-0,6 s, a gruppi da 100 0,4-0,5 s, uno per uno 4,5-4,8 s (da
    evitare: import sempre a blocchi); accenti ed emoji conservati identici. Playlist "Piaciuti" da 2000 voci:
    creazione 0,12-0,18 s, riordino 0,14 s, eliminazione in mezzo 0,14 s, aggiunta in testa 0,14 s, lettura
    0,03 s; posizioni sempre 0..1999 senza buchi. Catalogo FNT: 2000 archiviazioni contemporanee una per una
    corrette (1..2000, nessun doppione) ma lente, 6-24 s; aggiunta `archiviaTutti` in blocco: 0,35 s, stessi
    numeri, riattiva i brani tolti, ignora i doppioni. Viste con 2000 righe (indici nuovi su titolo e data,
    database versione 2 con migrazione automatica 1 → 2 provata): per titolo 0,09 s, per artista 0,10 s, per data
    0,10 s, ricerca locale 0,013-0,014 s (anche "città"), artisti 0,004 s, album 0,04 s, vista Brani 0,11 s.
    Variante "misura" (ottimizzata come il rilascio, con comando nascosto per seminare dati, mai distribuita):
    avvio a freddo 1,0-1,5 s sia vuota sia con 2000 brani archiviati; scorrimento della Fonoteca con 2000 righe e
    sfondi vivi: Cromo 0% fotogrammi a scatti, Frequenza 0%, Segnale 2,6% poi 0,6% dopo aver sostituito le
    righe del monitor con una trama ripetuta; mediana 23-26 ms per fotogramma sull'emulatore (limite della sua
    grafica: con "Riduci animazioni" non cambia), memoria 53-60 MB. Da confermare sul Redmi 12 con l'APK vero.
    Scatti in `prove\2026-11-25 carico 2000\`.
  - Rimandato a **4c**: shader AGSL (Android 13+) per glitch vero di Segnale, gocce liquide e vetro di Cromo,
    onda e sintonia di Frequenza; transizioni al cambio brano (servono il player del compito 6).
  - Cromo, Segnale, Frequenza (prototipi rifiniti in `design\opzioni-animate\`) come temi intercambiabili sullo
    stesso scheletro; tema fisso oppure A rotazione con interruttori per togliere o rimettere ogni tema e tipo di
    rotazione (ogni giorno, a ogni apertura, secondo l'ora, a ogni brano, casuale); anteprima animata; Riduci animazioni.
  - Accettazione: il cambio di tema è immediato; la logica di rotazione è testata (nessun tema escluso esce, con
    "casuale" non si ripete il tema appena usato, "secondo l'ora" rispetta le fasce).
  - File: `ui\tema\Temi.kt`, `ui\tema\Rotazione.kt`, `ui\impostazioni\Aspetto.kt`, test.

- [x] **4c. Effetti dei temi con il player** (M) · dipende da: 6, 4b
  - ESITO 26/11 notte: al cambio di brano Cromo accende un lampo a stella e le cifre FNT ruotano; Segnale disturbo RGB a righe (shader AGSL da Android 13, righe disegnate sui telefoni più vecchi) con "CERCO FNT…" finché la copertina arriva; Frequenza la copertina si sintonizza (sfocata e ondulata, poi nitida). In Cromo un riflesso segue l'inclinazione del telefono (sensore di gravità, acceso solo col player aperto). Il livello audio vero del motore ora arriva agli sfondi (prima valeva sempre 0). Con Riduci animazioni niente effetti. Scatti rallentati in `prove\2026-11-26 notte compiti 20-22 e 4c\` (07, 09, 10). Da misurare: 60 fps sul Redmi.
  - Shader AGSL con ripiego Canvas sui telefoni vecchi; transizione di cambio brano per ogni tema (lampo a stella e
    cifre FNT che ruotano in Cromo, glitch RGB con "CERCO FNT" in Segnale, copertina che si sintonizza in
    Frequenza); livello audio vero dal motore (niente permesso microfono); inclinazione dal giroscopio in Cromo.
  - Accettazione: 60 fotogrammi al secondo sul Redmi 12; con Riduci animazioni solo dissolvenze.

- [x] **4d. Nuova barra delle schede** (S) · dipende da: 4b, **conferma di Claudio**
  - **Deciso da Claudio il 25/11: tre schede, Home, Cerca, Libreria** (con dentro le playlist). La **Coda** non è
    più una scheda: si apre dal player e con un tasto sul mini player, come su Spotify. Home è la scheda che si
    apre all'avvio. Stesso stile per tema (placca, blocchi, lineetta); in Segnale le pagine diventano P100 Home,
    P200 Cerca, P300 Libreria, P400 Coda.
  - Accettazione: tre schede; Home all'avvio; indietro riporta alla Home; dal mini player la Coda si apre con un tocco.
  - ESITO 25/11: fatto in 0.1.3. Barre più morbide e meno marcate su richiesta di Claudio (foto dal Redmi in
    `prove\2026-11-25 prova Redmi 0.1.2\`): niente blocco pieno in Segnale, velo leggero e linea sottile; placca
    traslucida in Cromo; lineetta più sottile in Frequenza; bordi di Segnale più tenui. Tastiera aperta: spariscono
    mini player e schede.
  - File: `ui\Guscio.kt`, `ui\schermate\*.kt`.

### Punto di controllo: fondamenta
- [ ] Test e build verdi, aspetto approvato da Claudio.

## Fase 2. Cerca e suona (APK 0.1)

- [x] **5. Schermata Cerca e link incollati** (M) · dipende da: 4
  - Brani, album, artisti di YouTube Music e sezione SoundCloud; link YouTube, YouTube Music, SoundCloud riconosciuti.
  - **Requisito di Claudio (25/11, dalla prova 0.1.0 con "salmo")**: ricerca divisa in sezioni **Generale**, Artisti,
    Album, Brani, Playlist, ognuna ordinabile. **Niente utenti né profili**, né come sezione né dentro Generale
    (correzione di Claudio del 25/11). Generale è la prima e quella aperta e **capisce cosa si cerca**
    (seconda precisazione di Claudio, 25/11: "artista, album, brani, playlist" era solo l'esempio di "salmo"):
    1) in cima il **risultato principale** di qualunque tipo: corrispondenza migliore (esatta, parola intera,
    parziale; maiuscole, accenti, punteggiatura, "feat."/"con" e parentesi normalizzati), a parità quello che
    YouTube Music mette in cima nella ricerca senza filtri (popolarità, refusi), poi l'ordine di YouTube Music;
    2) i **collegati**: brano → il suo album, il suo artista, altre versioni; album → artista e brani dell'album;
    artista → i suoi album e i brani più ascoltati; playlist → i suoi brani; 3) il **resto** per grado di
    corrispondenza; 4) "titolo + artista" insieme riconosciuti ("ho paura di uscire salmo" → quel brano).
    Cinque chiamate InnerTube in parallelo (senza filtri + brani, album, artisti, playlist); SoundCloud a parte.
    Le sezioni Artisti, Album, Brani, Playlist sono filtri ordinabili.
  - FATTO NEL MODULO SORGENTI (25/11): `Rilevanza.generale`, `RicercaMista` (scheda in cima, correlati,
    correzione refusi, lista mista, pagine album e playlist), `Link`. Batteria `RicercaTest` 14/14 verdi su risposte
    vere salvate (`scripts\scarica_esempi_ricerca.py`): salmo → artista; ho paura di uscire → brano di Salmo, poi album
    "Playlist" e Salmo, altre versioni; flop → album FLOP; midnite → album; 90min → brano (non il video); salmmo →
    corretto in salmo → artista; ho paura di uscire salmo → brano; lucio dalla → artista. "Playlist" come album era
    giusto: è un vero album di Salmo del 2018 (nei sottotitoli si scrive il tipo, "album Playlist"). Difetti da eliminare: "Playlist" mostrato come album; brani di altri artisti che contengono solo la
    parola (es. "Salmo 91" di Pino Colizzi) in cima. Prove in `prove\2026-11-25 prova Redmi 0.1.0\` e
    `prove\2026-11-25 emulatore 0.1.0\`.
  - Copertine vere (Coil). Con la tastiera aperta nascondere mini player e barra delle schede.
  - Accettazione: risultati entro 2 s; errore di rete con frase chiara; parser dei link testato con esempi salvati.
  - ESITO 25/11: interfaccia in 0.1.3 (`ui\schermate\Cerca.kt`): ricerca mentre si scrive, sezioni Generale, Artisti,
    Album, Brani, Playlist con ordinamenti, copertine (Coil), SoundCloud a parte, link incollati (brano, album e
    playlist di YouTube; brano SoundCloud), tasto Riprova. Corretto un errore: l'annullamento di una ricerca
    superata veniva mostrato come errore di rete. Altre versioni solo dello stesso artista (o col suo nome nel
    titolo). Scatti in `prove\2026-11-25 compito 5\`.
  - File: `ui\cerca\CercaScreen.kt`, `CercaViewModel.kt`, `sorgenti\...\Link.kt`, test.
- [x] **6. Servizio di riproduzione** (M) · dipende da: 5
  - MediaLibraryService + ExoPlayer, URL risolti al momento, notifica, schermata di blocco, tasti Bluetooth,
    focus audio (pausa con chiamate e cuffie staccate), gapless.
  - Accettazione: un brano cercato suona; a schermo spento continua; dalla notifica pausa e brano successivo.
  - ESITO 25/11 (0.1.4): MediaLibraryService + ExoPlayer, indirizzi fonoteca:// risolti al momento (Risolutore, cache
    4 ore) e il successivo preparato in anticipo; SoundCloud in HLS. Sull'emulatore: suona, 60 s a schermo spento
    continua, notifica di riproduzione, Fonoteca è la sessione dei tasti multimediali (successivo, pausa, play,
    precedente provati come da cuffie); focus audio e pausa con cuffie staccate attivi. Un 403 occasionale di
    YouTube su un indirizzo: ora si riprova il brano con un indirizzo nuovo e solo al secondo errore si salta.
    Tocco su un brano nella ricerca = suona quello, gli altri della lista diventano la coda; play grande = brano,
    album intero, playlist o brani più ascoltati dell'artista. Mini player vero con avanzamento. Scatti in
    `prove\2026-11-25 compito 6\`. Da provare sul Redmi: 30 minuti a schermo spento con MIUI (compito 10).
  - File: `player\ServizioFonoteca.kt`, `player\RisolviStream.kt`, `AndroidManifest.xml`, test.
- [x] **7. Player, mini player e coda** (M) · dipende da: 6
  - ESITO 25/11: player a schermo intero, mini player con avanzamento, coda riordinabile trascinando, suona dopo, aggiungi in coda, mescola il resto, svuota, salva come playlist; coda e posizione ripristinate alla riapertura (provato sull'emulatore).
  - Player a schermo intero, mini player, coda con riordino, mescola, suona dopo, aggiungi in coda, svuota;
    coda e posizione salvate e ripristinate alla riapertura.
  - Accettazione: chiudere e riaprire l'app riporta coda e brano; test della logica della coda verdi.
  - File: `ui\player\*.kt`, `ui\coda\*.kt`, `player\Coda.kt`, test.
- [x] **8. Album, artisti e radio a fine coda** (M) · dipende da: 7
  - ESITO 25/11: pagine album e artista (più ascoltati, album, singoli, simili); a fine coda parte la radio del brano (fino a 25 brani alla volta; prova: coda da 16 a 41).
  - Pagine album e artista; a fine coda continua con brani simili (YouTube Music).
  - Accettazione: da un album si suona tutto; finita la coda parte la radio.
  - File: `sorgenti\...\Album.kt`, `Radio.kt`, `ui\album\*.kt`, `ui\artista\*.kt`.
- [x] **8b. Cronologia degli ascolti** (S) · dipende da: 7 · *serve alla Home (compiti 28-30)*
  - ESITO 26/11: ogni ascolto in Room (da 5 s; saltato sotto 30 s o meno di metà brano); classifiche per periodo; prova con 50.000 ascolti verde (CaricoTest); database v3 con preferiti e playlist seguite.
  - Il player registra in Room ogni ascolto: brano, quando, secondi ascoltati, saltato sì/no (sotto i 30 s o
    meno di metà brano). Da qui: brani e artisti più ascoltati (per settimana, mese, sempre), ascoltati di recente.
    Database v3 insieme a preferiti di brani e album e playlist seguite (compito 12), una sola migrazione.
  - Accettazione: classifiche corrette su dati di prova (anche 50.000 ascolti: un anno di uso), saltati esclusi.
  - File: `dati\Entita.kt`, `dati\Dao.kt`, `player\Cronologia.kt`, test.
- [x] **9. Avviso di aggiornamento nell'app** (M) · dipende da: 4
  - ESITO 26/11: avviso con novità, Aggiorna e Più tardi, download con avanzamento, permesso di installare, installazione; provato da capo a fondo con un rilascio finto (0.1.0-prova verso 0.1.99-prova). Si accende con il repository GitHub (compito 24): nelle versioni fatte sul PC il controllo è spento.
  - All'apertura (al massimo ogni 6 ore) legge l'ultimo rilascio; se più nuovo, avviso con novità, *Aggiorna* e
    *Più tardi*; scarica l'APK e apre l'installazione di Android.
  - Accettazione: con un rilascio finto più nuovo compare l'avviso e l'installazione parte; confronto versioni testato.
  - File: `aggiornamenti\ControlloAggiornamenti.kt`, `ui\AvvisoAggiornamento.kt`, `res\xml\file_paths.xml`, test.
- [ ] **10. Primo avvio e telefoni Xiaomi** (S) · dipende da: 6
  - ESITO 26/11: guida "Musica a schermo spento" (pagina Aspetto) con la richiesta di esclusione dall'ottimizzazione della batteria e le scorciatoie alle pagine MIUI/HyperOS. 26/11 sera: Claudio ha provato sul Redmi 30 minuti a schermo spento, la musica non si ferma. Resta da vedere solo la guida Xiaomi (l'emulatore è un telefono Google, le pagine Xiaomi non ci sono).
  - Guida a escludere Fonoteca dall'ottimizzazione batteria e ad attivare l'avvio automatico su MIUI/HyperOS.
  - Accettazione: su un telefono Xiaomi la guida apre la pagina giusta delle impostazioni.
  - File: `ui\PrimoAvvio.kt`.

### Punto di controllo: APK 0.1 a Claudio
- [ ] Redmi 12 con PC spento e rete mobile: cerca, suona, 30 minuti a schermo spento, comandi da blocco schermo e Bluetooth.

## Fase 3. Fonoteca e playlist (APK 0.2)

- [x] **11. Archivia con numero FNT** (M) · dipende da: 8
  - ESITO 26/11: numero FNT subito, download in sottofondo (WorkManager, blocchi da 2 MB, notifica), album e playlist interi; album FLOP (17 brani, 46 MB) suonato in modalità aereo; 2000 numeri in blocco in 0,35 s senza doppioni. I brani che YouTube non riconosce escono dall'attesa invece di riprovare per sempre. SoundCloud si archivia solo se offre il file intero.
  - Download in memoria privata in sottofondo, con avanzamento; etichette e copertina; numero FNT progressivo;
    archiviazione di un album o di una playlist intera.
  - Accettazione: un album archiviato suona in modalità aereo; numerazione FNT testata (nessun doppione, nessun salto).
  - File: `archivio\Archivia.kt`, `archivio\Etichette.kt`, `dati\Catalogo.kt`, test.
- [x] **12. Libreria a raccolte** (M) · dipende da: 11, 13 · *riscritto il 25/11 su richiesta di Claudio*
  - ESITO 26/11: sezioni Generale (account YouTube Music, Preferiti, colpo d'occhio), Album scaricati, Album preferiti, Playlist (Tutte, Mie, Seguite); ricerca e ordine (Recenti, Titolo, Artista) per sezione; con 1992 preferiti importati la ricerca "vasco" risponde subito (20 di 1992).
  - La scheda Fonoteca diventa **Libreria**, divisa in **sezioni come la ricerca** (precisazione di Claudio, 25/11),
    ma con sezioni sue, fatte di raccolte (non le sezioni Artisti/Album/Brani della ricerca, né le vecchie "sei viste"):
    - **Generale**: la prima, aperta all'avvio della scheda. Dentro i **Preferiti** (brani col cuore, salvati in
      locale anche senza account) e un colpo d'occhio sul resto (ultimi album scaricati, album preferiti, playlist).
    - **Album scaricati**: album archiviati con numero FNT, disponibili offline, con spazio occupato.
    - **Album preferiti**: album salvati col cuore, anche se non scaricati.
    - **Playlist**: quelle create da Claudio e quelle che **segue** (di altri, YouTube Music, importate da Spotify),
      distinguibili con un'etichetta e filtrabili (Tutte, Mie, Seguite).
  - Ogni sezione: ordinamento (titolo, artista, data di aggiunta, numero FNT dove c'è) e ricerca locale (già
    provata con 2000 brani: 0,01 s). Elimina con conferma; eliminare un archiviato libera lo spazio.
  - Database v3 (una sola migrazione 2 → 3, insieme alla cronologia del compito 8b): tabella `preferiti_brani`
    (brano, quando), tabella `album` (id, titolo, artista, anno, copertina) e `preferiti_album` (album, quando),
    colonna `seguita` (sì/no) e `autore` sulle playlist. Migrazione provata con dati veri della v2.
  - Accettazione: le sezioni si aggiornano subito (cuore su brano o album, archiviazione, nuova playlist); con 2000
    preferiti la Generale scorre fluida; il filtro Mie/Seguite è corretto; eliminare un archiviato libera lo spazio.
  - File: `ui\libreria\*.kt`, `dati\Entita.kt`, `dati\Dao.kt`, test.
- [x] **13. Playlist proprie** (M) · dipende da: 7
  - ESITO 25-26/11: crea, rinomina, aggiungi dal menu ⋯, riordina trascinando, togli, elimina con conferma, salva la coda come playlist; restano dopo il riavvio.
  - Crea, rinomina, aggiungi dal menu di un brano, riordina trascinando, elimina; salva la coda come playlist.
  - Accettazione: le playlist restano dopo il riavvio; riordino testato.
  - File: `ui\playlist\*.kt`, `dati\Playlist.kt`, test.
- [x] **14. Testi a tempo** (S) · dipende da: 7
  - ESITO 26/11: testi di lrclib con la riga in corso evidenziata e scorrimento a tempo; cache sul telefono.
  - Testi da lrclib con scorrimento a tempo e cache locale.
  - Accettazione: un brano noto mostra il testo sincronizzato; senza rete usa la cache.
  - File: `sorgenti\...\Lrclib.kt`, `ui\player\Testo.kt`.

## Fase 3b. Home (richiesta di Claudio del 25/11, stile Spotify)

La Home è la prima scheda che si apre. Funziona **senza account**; con l'account (compito 19) si aggiungono i
consigli dell'account. Tutto ciò che si può viene salvato in locale, così la Home si apre subito e anche offline.

- [x] **28. Home: ascoltati di recente e consigliati** (M) · dipende da: 8b, 4d
  - ESITO 26/11 notte: Home con ascoltati di recente, Consigliati (radio dei brani più ascoltati, senza doppioni né già sentiti di recente), scaffali di YouTube Music; salvata in home.json (si apre subito e offline); senza cronologia una frase spiega che si riempie ascoltando. Provata con 792 ascolti veri seminati.
  - Riga in alto con gli ascoltati di recente; "Consigliati per te" dai semi (brani e artisti più ascoltati) passati
    a InnerTube: radio/automix del brano (watch playlist, endpoint `next`), "correlati" del brano, feed home di
    YouTube Music (`FEmusic_home`, anonimo). Da verificare sulle risposte vere prima di scrivere il lettore.
  - Accettazione: con una cronologia di prova i consigli sono pertinenti e senza doppioni; senza cronologia la Home
    mostra il feed di YouTube Music; senza rete mostra l'ultima Home salvata.
  - File: `ui\home\*.kt`, `sorgenti\...\Consigli.kt`, `dati\HomeSalvata.kt`, test.
- [x] **29. Novità e "Fuori tema"** (M) · dipende da: 28
  - ESITO 26/11 notte: Novità (prima gli artisti ascoltati, con il nome dell'artista sotto), Fuori tema (simili dei simili, esclusi gli artisti già ascoltati).
  - **Novità**: uscite recenti (`FEmusic_new_releases`), prima quelle degli artisti ascoltati.
  - **Fuori tema**: scoperte lontane dai gusti abituali, per esempio i correlati dei correlati escludendo gli
    artisti già noti e i generi più ascoltati.
  - Accettazione: nelle Novità gli artisti ascoltati vengono prima; nel Fuori tema nessun artista già ascoltato.
  - File: `sorgenti\...\Novita.kt`, `ui\home\*.kt`, test.
- [x] **30. Raccolte settimanali** (M) · dipende da: 28
  - ESITO 26/11 notte: In ripetizione, Scoperte della settimana (mai ascoltati), Riscoperte; settimana ISO, rigenerate il lunedì da WorkManager (giornaliero) e salvate.
  - "**In ripetizione**": i brani sentiti di più nelle ultime settimane. "**Scoperte della settimana**": brani
    simili, nuovi per Claudio (mai ascoltati). Altre a piacere, per esempio "Riscoperte" (amati mesi fa, non più
    ascoltati). Generate da WorkManager il lunedì, salvate in locale (si aprono offline e si possono archiviare).
  - Accettazione: il lunedì compaiono le nuove; le Scoperte non contengono brani già ascoltati; la generazione
    regge 50.000 ascolti di cronologia.
  - File: `home\RaccolteSettimanali.kt`, `dati\Dao.kt`, test.

### Punto di controllo: APK 0.2
- [ ] Archivio, Libreria a raccolte, offline in modalità aereo, playlist, testi e Home provati sul Redmi.

## Fase 4. Audio (APK 0.3)

- [x] **15. Equalizzatore 10 bande** (M) · dipende da: 6
  - ESITO 26/11: equalizzatore a 10 bande (filtri RBJ testati), 8 preset, pagina Audio; suona senza errori sull'emulatore (che non ha audio: l'ascolto vero va fatto in cuffia).
  - 31 Hz a 16 kHz, più o meno 12 dB, preset Piatto, Bassi, Pop, Rock, Elettronica, Voce, Acustico, Notte; pagina Audio.
  - Accettazione: le bande si sentono in streaming e offline; coefficienti dei filtri testati.
  - File: `player\audio\Equalizzatore.kt`, `ui\audio\PaginaAudio.kt`, test.
- [x] **16. Volume uniforme e timer** (S) · dipende da: 15
  - ESITO 26/11: volume uniforme dal loudness di YouTube (salvato per gli archiviati), compressione leggera, timer 15/30/45/60 minuti o fine brano con dissolvenza.
  - Livello da `loudnessDb` (salvato per i brani archiviati), compressione leggera per SoundCloud; timer 15, 30, 45,
    60 minuti o fine brano, con dissolvenza.
  - Accettazione: due brani con volume molto diverso suonano allo stesso livello; il timer ferma la musica.
  - File: `player\audio\VolumeUniforme.kt`, `player\Timer.kt`, test.
- [x] **17. Crossfade** (M) · dipende da: 7, 16
  - ESITO 26/11 (fine notte): CROSSFADE VERO. Un secondo player senza focus audio riprende il brano che finisce dallo stesso punto (stesso equalizzatore e volume), il principale passa al successivo che entra sfumando, quello di coda sfuma e si chiude; notifica e Android Auto mostrano già il brano nuovo; pausa o salto chiudono la coda. Provato con due brani di SoundCloud: due flussi audio attivi insieme, coda chiusa dopo 6,1 s con 6 s impostati. Prima era: per ora DISSOLVENZA (il brano sfuma in uscita e il successivo in entrata, un solo player, senza sovrapporli), come deciso: "implementiamolo, poi se va migliorato lo faremo". Il crossfade vero con due player sovrapposti resta da fare.
  - Da 2 a 10 secondi o spento (gapless), due player dietro una sola facciata per notifica e Android Auto.
  - Accettazione: il passaggio è morbido; notifica e blocco schermo mostrano sempre il brano giusto; spento = gapless.
  - File: `player\Crossfade.kt`, `player\ServizioFonoteca.kt`, test.

### Punto di controllo: APK 0.3
- [ ] EQ, volume, timer e crossfade provati in cuffia e in Bluetooth.

## Fase 5. Account e import (APK 0.4)

- [ ] **18. Accesso a YouTube Music** (M) · dipende da: 5
  - ESITO 26/11 notte: accesso con la pagina di Google dentro l'app (verificato che si apre), cookie salvati CIFRATI con una chiave del Keystore e cancellati dal browser interno, firma SAPISIDHASH, esci, "ricollega" se scadono; esclusi dai backup. Prove: firma, lettura del nome, cifratura (AccountTest). Manca la prova con l'account vero di Claudio.
  - Pagina di login dentro l'app; cookie cifrati; esci dall'account; ripiego con richiesta incollata.
  - Accettazione: dopo il login il nome dell'account compare; nessun cookie nei log.
  - File: `ui\account\Accesso.kt`, `sorgenti\...\Autenticazione.kt`, `dati\Segreti.kt`.
- [ ] **19. Libreria dell'account** (M) · dipende da: 18, 13
  - ESITO 26/11 notte: playlist della libreria dell'account in Libreria (Playlist, "Da YouTube Music"), Piaciuti, cronologia, cuore che manda il "mi piace" a YouTube Music; Home personalizzata dall'account. Da provare con l'account vero.
  - Playlist di YouTube Music, piaciuti, cronologia, "per te", cuore nel player; nella Home i consigli
    dell'account si aggiungono a quelli calcolati in locale (compito 28).
  - Accettazione: le playlist dell'account si aprono e suonano; il cuore si riflette su music.youtube.com.
  - File: `sorgenti\...\Libreria.kt`, `ui\playlist\Account.kt`.
- [x] **20. Import dallo zip di Spotify** (M) · dipende da: 13
  - ESITO 26/11 notte: zip letto a flusso (YourLibrary, Playlist1..., cronologia breve ed estesa, file locali, podcast esclusi); abbinatore con 11 prove su pagine vere; lavoro in WorkManager ripetibile e ripreso. PROVA CON 2000 PIACIUTI VERI: chiusura forzata a metà (circa 900) e ripresa da lì, 1994 certi, 4 non trovati, 1992 preferiti, 3 playlist, 316 ascolti in cronologia, nessun doppione (chiavi uniche, playlist per idEsterno). ATTENZIONE: a 10 ricerche al secondo, dopo circa 2200, YouTube ha bloccato tutta la rete di casa (403, anche la riproduzione) per più di 4 ore (dalle 01:49, alle 06:05 ancora bloccata): ora una ricerca ogni 0,8 s, pausa di un minuto al primo rifiuto e lavoro sospeso e ripreso più tardi se insiste. Ricerche fatte da anonimo, mai con l'account. PROVA STRUMENTALE `importa\ImportaSpotifyTest` (senza rete, abbinamenti già nel database): stesso zip due volte → stessi preferiti, playlist (stessi id, nessuna doppia), album, 0 ascolti nuovi; zip più recente → solo le novità (+20 preferiti, playlist cambiata e nuova, 15 ascolti).
  - Scelta del file, lettura delle playlist, piaciuti e più ascoltati, abbinamento in parallelo, incerti elencati.
  - Con 1000-2000 piaciuti l'abbinamento fa altrettante ricerche su YouTube Music: parallelismo limitato (4-6),
    pausa e nuovo tentativo se YouTube rifiuta (429), avanzamento visibile, lavoro in WorkManager che riprende dopo
    la chiusura dell'app, salvataggio progressivo a blocchi (`salvaTutti`, `impostaBrani`, mai uno per uno).
  - Accettazione: con uno zip di prova le playlist si ricreano; abbinatore testato su esempi salvati; **prova con
    2000 piaciuti**: arriva in fondo senza blocchi, riprende se si chiude l'app a metà, nessun doppione.
  - File: `sorgenti\...\spotify\Esportazione.kt`, `Abbinatore.kt`, `ui\importa\*.kt`, test.
- [x] **21. Link di Spotify incollati** (S) · dipende da: 20
  - ESITO 26/11 notte: link di brano, album, playlist letti dalla pagina embed di Spotify (provata su pagine vere salvate); primi 25 brani abbinati subito, tasto "Importa tutta come playlist" (seguita). Limite di Spotify: 100 brani per playlist via link; per di più si usa lo zip.
  - Brano, album, playlist pubblica: fino a 25 brani subito, oltre in sottofondo come playlist.
  - Accettazione: un link di playlist lunga crea la playlist con avanzamento visibile.
  - File: `sorgenti\...\spotify\Embed.kt`, test.

### Punto di controllo: APK 0.4
- [ ] Account e import provati con l'account vero di Claudio.

## Fase 6. Android Auto (APK 0.5)

- [x] **22. Fonoteca sul cruscotto** (M) · dipende da: 12, 13, 6
  - ESITO 26/11 notte: albero Per te (recenti, consigliati, raccolte, fuori tema), Preferiti, Playlist, Album; tocco su un brano = tutta la sua lista da lì; ricerca a testo e a voce; copertine servite da content:// (solo immagini messe dall'app); ripresa della coda dai comandi di sistema. Prova AutoTest (MediaBrowser come il cruscotto) verde. Desktop Head Unit non provato (serve Android Auto sul telefono).
  - Albero da sfogliare (Recenti, Fonoteca, Playlist, Offline), ricerca vocale, copertine, comandi del volante.
  - Accettazione: nel simulatore Desktop Head Unit si sfoglia, si cerca e si suona.
  - File: `player\AlberoAuto.kt`, `res\xml\automotive_app_desc.xml`, `AndroidManifest.xml`.
- [ ] **23. Prova in auto** (S) · dipende da: 22
  - ESITO 26/11: istruzioni per le "Origini sconosciute" in LEGGIMI.md. Manca la prova in auto.
  - Istruzioni per le "Origini sconosciute" di Android Auto; prova di Claudio in auto.
  - Accettazione: Fonoteca compare sul cruscotto dell'auto di Claudio.
  - File: `LEGGIMI.md`.

### Punto di controllo: APK 0.5
- [ ] Android Auto provato in auto.

## Fase 7. Aggiornamenti automatici e 1.0

- [x] **24. Repository e rilasci firmati** (M) · dipende da: 2, account GitHub
  - ESITO 26/11 mattina: repository pubblico `Niflheim-lil/Fonoteca`, 4 segreti messi da Claudio, primo rilascio 0.6.0 riuscito (il primo tentativo falliva con exit code 126: `gradlew` senza bit eseguibile, corretto con `git update-index --chmod=+x`). APK firmato con la stessa chiave della 0.5.1 (versionCode 600) e indirizzo degli aggiornamenti verificato nel codice.
  - ESITO 26/11 notte: pronte `.github\workflows\rilascio.yml` (etichetta o tasto: prove, APK firmato con la chiave nei segreti, rilascio con le novità, versione automatica 0.2.0 = 200) e i passi in LEGGIMI.md. Il ramo è ora `main`. Manca: repository di Claudio, 4 segreti, primo rilascio.
  - Repository pubblico; azione che su ogni etichetta di versione compila, testa, firma con la chiave nei segreti e
    pubblica l'APK con le novità in italiano; numero di versione automatico.
  - Accettazione: un'etichetta di prova produce un rilascio con l'APK; l'app sul Redmi lo vede.
  - File: `.github\workflows\rilascio.yml`, `app\build.gradle.kts`.
- [ ] **25. Aggiornamento automatico di NewPipe Extractor** (M) · dipende da: 24
  - ESITO 26/11 notte: pronti `controllo-librerie.yml` e `scripts\aggiorna_librerie.py` (provato: oggi niente da aggiornare; con una versione vecchia finta aggiorna il file e calcola la prossima versione). Si attiva con il repository.
  - Controllo giornaliero: versione nuova, aggiorna, compila, test offline obbligatori, test dal vivo informativi,
    rilascio automatico; se fallisce, avviso a Claudio (segnalazione su GitHub con email).
  - Accettazione: simulando una versione nuova si arriva da soli a un rilascio e all'avviso nell'app.
  - File: `.github\workflows\controllo-librerie.yml`, `scripts\aggiorna_librerie.py`.
- [x] **26. Errori e aggiornamenti collegati** (S) · dipende da: 9
  - ESITO 26/11: se ricerca o riproduzione falliscono più volte e c'è un aggiornamento, l'avviso dice che probabilmente lo risolve; ricerca bloccata da YouTube ora spiegata con una frase sua.
  - Se ricerca o riproduzione falliscono più volte e c'è un aggiornamento, l'avviso dice che probabilmente risolve.
  - Accettazione: con errori simulati compare l'avviso con la frase dedicata.
  - File: `aggiornamenti\ControlloAggiornamenti.kt`, test.
- [ ] **27. LEGGIMI e versione 1.0** (S) · dipende da: tutti
  - ESITO 26/11 notte: LEGGIMI.md scritto (installare, Xiaomi, aggiornamenti, Android Auto, Spotify, pubblicare su GitHub). Versione 0.5.1 in `APK da provare\1 Ultima versione\` (la 0.5.0 si installa sopra la 0.1.4: provato, database 2 → 4; la 0.5.1 aggiunge crossfade vero e lo stop dopo tre brani che non si aprono). La 1.0 dopo le prove sul Redmi e il primo rilascio da GitHub.
  - Per Claudio e per chi riceve l'app: installazione, permesso di installare app, Xiaomi, aggiornamenti, Android Auto.
  - Accettazione: i 10 criteri della SPEC verificati e annotati; rilascio 1.0 pubblicato.
  - File: `LEGGIMI.md`, `SPEC.md`.

### Punto di controllo finale
- [ ] I 10 criteri di riuscita della SPEC soddisfatti; prova di un conoscente che installa da zero.

## Riscontri di Claudio sulla 0.6.0 (26/11) → 0.6.1

- [x] **31. Accesso a YouTube Music che restava su YouTube** · ESITO: l'accesso si riconosce su qualunque pagina di
  youtube.com (i cookie valgono per tutto .youtube.com), anche nei cambi di pagina senza ricarica; gli inviti ad aprire
  l'app di YouTube o il Play Store non portano più fuori; indirizzo con "next" codificato come nei client che
  funzionano; frase che spiega perché Google scrive "YouTube". Test `AccountTest` (3 nuovi). Pagina provata
  sull'emulatore ("Continua su YouTube Music"); l'accesso con l'account vero lo prova Claudio.
- [x] **32. Dopo una ricerca solo versioni dello stesso brano** · ESITO: un brano trovato parte da solo e continua con
  la radio (`Radio.diversifica`: niente altre versioni, remix, live, "pt. 2", doppioni; artisti alternati). Scelta
  **Poi continua con: Stesso genere / Stesso artista** nella Coda (preferenza salvata; cambiando, la radio in coda si
  rifà dal brano in ascolto; "Stesso artista" aggiunge i brani più ascoltati e due album a caso dell'artista).
  `RadioTest` 7/7 sulla radio vera salvata. Emulatore: "ho paura di uscire" → 25 brani con artisti alternati, nessuna
  altra versione; Stesso artista → solo Salmo da più album.
- [x] **33. Coda che si fermava da sola** · ESITO: se la radio non rispondeva il seme restava "usato" e non si
  riprovava più; ora si riprova, e a coda finita (STATE_ENDED) la radio riparte sempre e la musica continua.
  Emulatore: coda di un solo brano portato alla fine → 13 brani aggiunti, riproduzione continuata.
- [x] **34. Trascinare a destra per mettere in coda** · ESITO: su `RigaBrano` (tutti gli elenchi): soglia 96 dp,
  vibrazione alla soglia, icona della coda nello spazio che si apre, azione anche per TalkBack. "In coda" (anche menu e
  album) mette dopo il brano in ascolto e dopo gli altri messi a mano, prima della radio (`Radio.posizioneInCoda`).
- [x] **35. Scaricare un album intero** · ESITO: pulsante con icona "Scarica l'album" / "Scarica tutto" / "Scarica
  tutti" su album, playlist di YouTube, playlist proprie, Preferiti, raccolte della Home; download tre alla volta
  (Semaphore). Emulatore: FLOP, 17 brani, 46 MB in 18 secondi. "Archivia" diventa "Scarica" nelle scritte.
- [x] **36. Interfacce delle impostazioni** · decisione del 26/11: una pagina sola divisa in sezioni → fatta nella
  0.7.0 (compito 44).
- [x] **37. Controllo incrociato con ChatGPT** · ESITO 26/11: due giri (alla cieca, poi con i fatti dal codice), piano
  comune in tre ondate in `tasks\brainstorming 2026-11-26.md`; 4 decisioni per Claudio (radio all'inizio, copia di
  sicurezza, account Brand, forma delle impostazioni). Nel primo giro la sandbox di Codex sotto Windows non lasciava
  leggere i file: per un prossimo confronto passare il codice nel testo della domanda.

## Piano del 26/11 (brainstorming con ChatGPT), prima ondata → 0.6.2

Decisioni di Claudio del 26/11: radio **accesa** di predefinito con la possibilità di spegnerla; impostazioni in **una
pagina sola a sezioni**; nessun account Brand (usa un nome utente, non serve gestirlo); copia di sicurezza: da
spiegare meglio (vedi brainstorming), si parte comunque dal solo ripristino.

- [x] **38. Un vigile per tutte le richieste a YouTube** · ESITO: `sorgenti\Vigile.kt`, intercettore di OkHttp su
  `Rete.client` (quindi anche NewPipe): secchio di 24 gettoni, uno ogni 0,4 s (massimo 150 al minuto, contro le ~550 del
  blocco); il sottofondo (Home, radio, importazione, scaricamenti: `Vigile.sottofondo()`) passa solo se restano più di
  12 gettoni, tenuti per ricerca e riproduzione; pausa comune solo su 429 o pagina "Sorry" (2 minuti, raddoppia fino a
  30, si azzera alla prima risposta buona), durante la quale si fallisce subito con `YouTubeInPausa`; un 403 isolato
  non ferma nulla; flussi audio e copertine esclusi. Misurato: aprire un brano = 6-7 richieste, una ricerca = 1.
  `VigileTest` 10/10. Nelle build di prova ogni richiesta va nel registro (`adb logcat -s Vigile`).
- [x] **39. Ricerca con meno richieste** · ESITO: sola ricerca mista (1 richiesta), più la sezione Brani solo se in
  cima c'è un brano (serve per "Dall'album"): 1 o 2 richieste invece di 5-6. Sezioni caricate quando le apri;
  ricerche degli ultimi 10 minuti riusate (20 al massimo); richieste annullate davvero scrivendo altro
  (`Call.attendi`), anche mentre aspettano il vigile. La batteria `RicercaTest` ora passa dal flusso dell'app: stessi
  risultati principali sulle 8 ricerche salvate. Emulatore: "salmo" 1 richiesta, Artisti 1, ritorno 0; "ho paura di
  uscire" 2 con "Dall'album: Playlist"; ricerca ripetuta 0.
- [x] **40. Controllo dell'aggiornamento prima di installarlo** · ESITO: `Aggiornamenti.verifica`: dimensione
  dichiarata da GitHub, pacchetto, versionCode più alto, firma (SHA-256 dei certificati, GET_SIGNING_CERTIFICATES o
  GET_SIGNATURES sotto Android 9); messaggio chiaro e APK cancellato se qualcosa non va. Test JVM (quattro problemi,
  quattro messaggi) e `ControlloApkTest` sull'emulatore (Android legge pacchetto, versione e firma; un APK troncato non
  si apre).
- [ ] **41. Prova dell'account YouTube Music vero** · tocca a Claudio sul Redmi (accesso, riapertura, uscita).
- [x] **42. Home senza rete** · ESITO: difetto trovato: un'apertura offline salvava una Home vuota "nuova" che per 6
  ore non si rifaceva. Ora una richiesta di prova: se YouTube non risponde si tiene la Home salvata e compare il
  riquadro "Sei offline" (o "YouTube chiede una pausa") con "Ascolta gli scaricati" e "Riprova"; tornata la rete la Home
  si prepara da sola. Emulatore in modalità aereo, a memoria vuota: riquadro, 17 scaricati suonati offline, rete
  riaccesa → Home completa senza toccare nulla.
- [x] **43. Radio spegnibile e riconoscibile** (dalla seconda ondata, per la decisione di Claudio) · ESITO: terza scelta
  **Spenta**; riga "Dalla radio" nella Coda con "Togli i suggerimenti" (restano i brani messi a mano). Emulatore: con
  Spenta la radio sparisce, a fine coda la musica si ferma e non parte nessuna richiesta.

## Seconda ondata del piano → 0.7.0 (26/11 pomeriggio, "procedi con le prossime task")

Decisione di Claudio: copia di sicurezza **solo ripristino** (l'unione di due librerie solo se servirà).

- [x] **44. Impostazioni in una pagina sola** · ESITO: `ui\impostazioni\Impostazioni.kt`, dall'ingranaggio (prima
  apriva solo Aspetto): Aspetto, Audio, Radio e coda, Scaricamenti, Libreria, Account, Aggiornamenti, Musica a schermo
  spento, Informazioni (con lo stato del vigile). Tema ed equalizzatore si aprono con una riga (`Destinazione.Aspetto`,
  `Destinazione.Audio`, ora nella stessa pila delle altre pagine); la guida per lo schermo spento passa qui da Aspetto;
  "Controlla adesso" per gli aggiornamenti (`Aggiornamenti.cercaAdesso`, avviso condiviso `Aggiornamenti.trovato`).
  Le scelte già fatte restano: stesse preferenze. Emulatore: pagina, Tema → Aspetto → indietro, Equalizzatore → Audio
  → "Torna alle impostazioni".
- [x] **45. Copia di sicurezza (solo ripristino)** · ESITO: `dati\Copia.kt` (`CopiaDao`, entità @Serializable, JSON
  versionato `fonoteca-copia` v1): brani, album, catalogo FNT (anche i numeri riservati dei brani tolti), playlist con
  l'ordine, preferiti, ascolti, abbinamenti Spotify; niente musica né chiavi dell'account. Ripristino in una
  transazione solo su libreria vuota (catalogo, playlist e preferiti; gli ascolti fatti prima non contano), poi
  riscaricamento con gli stessi FNT. `CopiaTest` 4/4 sull'emulatore (tutto torna, libreria non vuota rifiutata, file
  rovinati o incoerenti senza effetti). Prova completa sull'emulatore: copia salvata in Download con la finestra dei
  file di Android, dati dell'app azzerati, ripristino → 111 brani, 35 da riscaricare.
- [x] **46. Scaricamenti visibili dalla pagina dell'album** · ESITO: `AvanzamentoScaricamento` su album e playlist
  ("Scarico… 9 di 18", "in attesa del Wi-Fi", "Tutto scaricato: 18 brani, 48 MB", "Riprova i mancanti"); opzione
  **Solo con il Wi-Fi** (`Preferenze.soloWifi`, vincolo UNMETERED su WorkManager, vale anche per i nuovi tentativi; se
  cambia, il lavoro in coda si rifà col nuovo vincolo). Emulatore: Wi-Fi spento e dati mobili, MACHETE MIXTAPE 4 → "0 di
  18 · in attesa del Wi-Fi"; Wi-Fi acceso → parte da solo, 18/18.
- [x] **47. Radio più pulita** · ESITO: in `Radio.diversifica`, tra un video caricato (senza album) e la versione
  ufficiale dello stesso brano si tiene l'ufficiale al suo posto; un video senza equivalente resta; nessuna richiesta
  in più. `RadioTest` 9/9.
- [ ] **48. Due prove su emulatore in GitHub** · non fatto: serve pubblicare su GitHub per provarle (bloccato in attesa
  del via di Claudio).

## Riscontri di Claudio sulla 0.7.0 (26/11 sera) → 0.8.0

Provato da Claudio sul Redmi: **musica a schermo spento per mezz'ora: funziona**.

- [x] **49. Accesso a YouTube Music fermo su YouTube** · Claudio: "ti connette a YouTube e non YouTube Music e rimane
  bloccato con YouTube aperto". ESITO: controllo della chiave anche a tempo (ogni 1,5 s, non solo a fine pagina); se
  su YouTube la chiave manca si ripassa una volta dall'accesso di YouTube Music (con la sessione Google aperta si
  completa da solo); la verifica accetta l'account anche se il nome non si legge, purché la libreria risponda; un
  tentativo fallito non fa più comparire "ricollega"; errore in un riquadro con "Riprova"; diario delle tappe
  (`Account.tappa`, senza cookie né parametri degli indirizzi) in Impostazioni → Account → "Ultimo tentativo di
  accesso". Provato sull'emulatore fino alla pagina di Google; **l'accesso vero lo prova Claudio** (se fallisce:
  schermata del diario).
- [x] **50. Rifacimento grafico con ChatGPT** · ESITO: `tasks\estetica 2026-11-26.md` (due giri sulle 14 schermate,
  decisioni con i numeri, tabella prima/dopo); angoli 8/10/12 dp in tutti i temi; `IntestazioneSezione` e `Pulsante`
  comuni (tutti i vecchi link azzurri sono pulsanti tonali); linguette a chip; righe da 64 dp con numero di traccia
  negli album e BTY tenue; velo sulle onde; mini player solo con un brano; Libreria a scorciatoie; player, Testo,
  Coda, Audio, Timer, Cerca riordinati. Schermate prima e dopo in `prove\2026-11-26 estetica\`; provati anche Cromo e
  Segnale.
- [x] **51. Collegamento a SoundCloud che non si blocca** · ESITO: dal profilo pubblico, senza password
  (`sorgenti\ProfiloSoundCloud.kt`, `account\SoundCloudProfilo.kt`): Mi piace (a pagine da 200, fino a 1000) e
  playlist (i brani ridotti si chiedono a gruppi di 50) diventano playlist seguite. `ProfiloSoundCloudTest` 6/6 sulle
  risposte vere salvate; dal vivo sul profilo "soundcloud": 870 Mi piace e 18 playlist importati, un brano suonato.
  Trovato e corretto un difetto: un campo `null` di SoundCloud fermava tutta l'importazione.

## Riscontri di Claudio sulla 0.8.0 (26/11 sera) → 0.8.1

- [x] **52. Dissolvenza sporca** · Claudio: "abbassa il volume tutto insieme, le canzoni si incrociano, l'audio è
  sporco, rialza il volume quasi a caso". Cause: (1) il crossfade suonava due lettori insieme, il secondo
  ricaricando il brano vecchio a metà; (2) volume a gradini 10 volte al secondo, lineare; (3) il volume uniforme del
  brano nuovo arrivava fino a 2,5 s dopo e scattava. ESITO: niente più secondo lettore; `Dissolvenza` (Audio.kt):
  curva in decibel fino a -45 dB con partenza e arrivo morbidi, il brano che finisce scende negli ultimi N secondi
  (mai più di un terzo del brano), il successivo parte dal silenzio e sale con lo stesso passo; volume sul lettore
  (allineato a ciò che si sente), aggiornato fino a 30 volte al secondo; dopo un cambio a mano entrata breve (350 ms);
  il guadagno del volume uniforme nel processore insegue il nuovo valore in 0,4 s invece di saltare.
  `DissolvenzaTest` 6/6 (mai salti oltre 1,5 dB per passo, silenzio esatto in fondo, simmetria). Emulatore con 4 s:
  brano 1 da 0,98 a 0,001 negli ultimi 4 s, brano 2 da 0,007 a 1,0 nei primi 4 s, un solo lettore.
- [x] **53. Più modi per la radio e radio dal menu del brano** · scelte di Claudio: "più modi di cercare" e "dal menu
  del brano". ESITO: modi nuovi **Scoperte** (radio senza gli artisti che si ascoltano già, più i brani più ascoltati
  di 4 artisti simili) e **Dai preferiti** (preferiti e scaricati mescolati, senza rete); nella Coda i cinque modi come
  linguette con la spiegazione sotto; in Impostazioni tutti con la spiegazione; nel menu ⋯ **Radio da questo brano**
  con la scelta del modo. `RadioTest` 12/12. Emulatore: Scoperte da "Ho paura di uscire 2" → 25 brani di artisti mai
  ascoltati (Annalisa, Tananai, Mahmood…); Dai preferiti → scaricati con artisti alternati.
- [x] **54. Tema che cambiava più volte toccando lo stesso brano** · ESITO: il tema "a ogni brano" cambia solo con un
  brano diverso (`MotoreTemi.cambioBrano(chiave)`); il brano già in ascolto toccato di nuovo non riparte; nelle liste
  il brano in ascolto ha il titolo nel colore d'accento e tre barre che si muovono (`BarreInAscolto`), più un tocco
  leggero di vibrazione alla scelta. Emulatore: A, A, A → un solo cambio; B, B → un solo cambio.
- [ ] **55. Brotify per il PC, in pari con il telefono** · piano in `tasks\app PC 2026-11-26.md` (strada A consigliata:
  una sola app Kotlin con parte comune; fase 0 = prototipo audio con FFmpeg). Claudio: app unica, solo Windows,
  niente scaricamenti sul PC, telefono e PC allineati da soli sulla rete di casa, vecchia app Python da archiviare.
  26/11 sera, ramo `app-pc` (cartella `app-android-pc`):
  - [x] scelta del motore audio con ChatGPT e ricerche sui rischi del passaggio (prove di fattibilità del modulo comune);
  - [x] effetti nel modulo comune `suono`, telefono identico campione per campione;
  - [x] **fase 0**: motore del suono per Windows (FFmpeg separato, Java Sound): salti 0,6-0,9 s su YouTube e 1,6 s su
    SoundCloud, passaggi senza silenzio, nessun clic, prove automatiche 6/6;
  - [x] layout della finestra con ChatGPT (`tasks\layout PC 2026-11-26.md`, tela "Brotify per Windows");
  - [ ] Claudio: ascoltare il prototipo, provare il cambio di cuffie, guardare i disegni del layout;
  - [ ] fase 1: modulo comune Compose Multiplatform (temi e componenti, poi database e impostazioni, poi schermate);
  - [ ] fase 2: finestra del PC; fase 3: le altre funzioni; fase 4: installatore e aggiornamenti; fase 5: allineamento.
- [x] **56. L'app si chiudeva a ogni brano sul telefono di un amico** · Claudio: "ogni volta che prova a riprodurre un
  brano l'applicazione si chiude". Causa: NewPipe Extractor (`Utils.decodeUrlUtf8`/`encodeUrlUtf8`) usa
  `URLDecoder.decode` e `URLEncoder.encode` con `Charset`, che esistono solo da Android 13: su Android 12 e precedenti
  ogni brano finiva in `NoSuchMethodError` sul thread di ExoPlayer e l'app si chiudeva (il Redmi con Android 14/15 e
  gli emulatori 34/35 non lo vedevano). ESITO: libreria di compatibilità `desugar_jdk_libs_nio` al posto di
  `desugar_jdk_libs` (porta quelle funzioni, e `InputStream.transferTo`, fino ad Android 8); in `Flussi.kt` un
  `LinkageError` diventa un errore del brano invece di chiudere l'app; `scripts\controlla_api.py` cerca nell'APK le
  chiamate Java più nuove di Android 8 e ferma il rilascio (passo "Controllo per i telefoni con Android vecchio" in
  `rilascio.yml`, vale anche per gli aggiornamenti automatici di NewPipe). Emulatore Android 12 (API 31, 27/11 notte):
  la 0.8.0 si chiude premendo Riproduci su "Oh Rosa! Oh Rosa" (`NoSuchMethodError` su `URLDecoder.decode` nel
  registro); la versione corretta suona lo stesso brano (in riproduzione, posizione che avanza, nessun crash). Da
  chiedere all'amico: modello del telefono e versione di Android, per conferma.
- [x] **57. Altri due crash sui telefoni vecchi, trovati dalla revisione della 56** · (1) `Riproduzione.collega()`
  chiamava `context.mainExecutor` (Android 9) a ogni avvio: su Android 8.0/8.1 l'app non si apriva; ora
  `ContextCompat.getMainExecutor`. (2) `Effetti.kt`: dopo `remember { if (SDK_INT >= 33) … }` Kotlin aggiunge un cast a
  `RuntimeShader` che gira su ogni telefono; fino ad Android 10 la classe non c'è e il player a schermo intero si
  chiudeva (solo nelle build di rilascio: in quelle di prova D8 aggiunge una classe finta). Ora il controllo della
  versione sta fuori da `remember`. ESITO: lint `NewApi` è "fatal" (`lint { fatal += "NewApi"; checkDependencies =
  true }`): la build di rilascio si ferma, provato sul codice di prima (fermo su `Riproduzione.kt:104`).
  `controlla_api.py` rinforzato su indicazione della revisione: tipi e campi oltre alle chiamate, classi dell'APK che
  estendono classi Java (`Coda : ArrayList` → `removeFirst`, API 35), "da quando" della classe e dei legami
  extends/implements, `invoke-polymorphic` (VarHandle), Java che Android non ha (errore se è NewPipe o il nostro codice),
  e si ferma se dexdump fallisce o mancano gli strumenti su GitHub; provato su un dex finto con 6 casi a rischio.
  GitHub: il controllo della firma ora fallisce davvero (`set -o pipefail`), e `Controllo librerie` apre una
  segnalazione anche se si ferma il rilascio. Restano fuori dal controllo automatico i cast impliciti come quello di
  `RuntimeShader`: per quelli serve provare l'APK di rilascio su un emulatore con Android 8 (vedi compito 48).
- [x] **58. Sul Redmi i brani si fermano subito e non partono** · Claudio (27/11 mattina, 0.8.0 da GitHub, Wi-Fi):
  "seleziono le canzoni, vedo che le seleziona ma si stoppano in automatico e non partono", nessun messaggio.
  Verificato: YouTube non blocca la rete di casa; prove dal vivo di `sorgenti` passano (YouTube, SoundCloud,
  ricerca); la 0.8.1 sugli emulatori suonava. Da chiedere: account YouTube Music collegato sul telefono? Da fare:
  emulatore `Brotify_Android14` (API 34, `-port 5556`) con la 0.8.0, poi la 0.8.1, logcat; se non si riproduce,
  registro dal telefono via USB.
  **Causa trovata (27/11, registro del Redmi via USB, Redmi 23053RN02Y Android 15, 0.8.0, account YTM collegato):**
  non è la rete né YouTube (nessun errore di apertura, nessun "Servizio: Errore su"). Sono le **cuffie Bluetooth JBL
  Tune 530BT**: ogni volta che il lettore passa a PLAYING, entro 50-100 ms arriva dalle cuffie il comando AVRCP PAUSE
  (`AvrcpTargetService: sendMediaKeyEvent ... key=70 pushed=true to it.fonoteca`, poi `KEYCODE_MEDIA_PAUSE` dal servizio
  Bluetooth), quindi il brano parte e si ferma subito. Successo solo dalle 09:49 alle 10:00 (dal 20/11 mai altrove),
  subito dopo che WhatsApp aveva preso il focus audio per un video/vocale (09:46:53 e 09:49:01): le cuffie sono rimaste
  in uno stato "in pausa" e rispondevano con PAUSE a ogni avvio; alle 10:07 è tornato tutto normale da solo.
  Emulatore Android 14 con la 0.8.0 senza account: suona. Difesa possibile nell'app (0.8.2): in
  `MediaSession.Callback.onMediaButtonEvent` (c'è in Media3 1.11.1) ignorare un PAUSE dalle cuffie che arriva entro
  ~1,5 s da un avvio chiesto nell'app. Notato anche: dopo il focus restituito da WhatsApp (09:47:07) la 0.8.0 non è
  ripartita da sola (restava PAUSED a 64 s): da verificare con la 0.8.1.
  **Fatto (0.8.2, Claudio: "procedi con entrambe"):** (1) `player\ScudoCuffie.kt` + `ScudoCuffieTest` (5 prove): un
  KEYCODE_MEDIA_PAUSE che non viene da Brotify e arriva entro 1,5 s da quando il lettore suona si ignora (PLAY_PAUSE e
  HEADSETHOOK restano a Media3 per il doppio tocco); collegato in `AlberoAuto.onMediaButtonEvent` tramite
  `ServizioFonoteca.tastoDaIgnorare`. Nel registro ogni tasto ricevuto (`Servizio: Tasto ... da <pacchetto>`) e ogni
  pausa ignorata. Provato con l'APK di rilascio su Android 14 e 8.1 (`input keyevent` arriva come pacchetto "android"):
  pausa a 0,5-1,4 s ignorata, pausa dopo 3 s valida; pausa dalla notifica subito dopo l'avvio valida; player a schermo
  intero su 8.1 senza crash. (2) Ripresa dopo WhatsApp: **non è un difetto**, alle 09:42:17 Brotify era già in pausa
  (messa da Claudio), quindi al focus restituito è giustamente rimasto fermo; sull'emulatore con una chiamata finta
  (`adb emu gsm call` / `gsm cancel`, focus GAIN_TRANSIENT della suoneria) la 0.8.0 riparte da sola.
  Da notare: subito dopo l'aggiornamento, con l'app appena aperta, un PLAY esterno (cuffie) non ha fatto partire nulla
  finché non si è suonato dall'app (preesistente? da verificare con la 0.8.1).

## Appunti di Claudio per DOPO le fasi dell'app PC (27/11 mattina), in ordine di importanza

- [ ] **59. (LA PIÙ IMPORTANTE) La Coda deve aggiornarsi quando si cambia sezione** · Claudio: "la coda quando cambi
  sezione, esempio da casuale ad autore, deve aggiornarsi, sennò è inutile". Cambiando linguetta nella Coda (modi della
  radio: Stesso genere, Stesso artista, Scoperte, Dai preferiti; "casuale" detto da lui) i brani in arrivo devono
  cambiare subito e visibilmente. Pista: `Riproduzione.cambiaModoRadio` ricostruisce solo se
  `togliRadioDopoIlCorrente` ha tolto qualcosa (`if (!togliRadioDopoIlCorrente(c) || ...) return`): con una coda senza
  brani della radio dopo il corrente, o mentre la radio sta ancora arrivando, non succede niente; e i nuovi arrivano in
  ritardo senza nessun segno di attesa. Chiarire con Claudio cosa intende per "casuale" prima di cominciare.
- [ ] **60. Dissolvenza ancora irregolare all'attacco** · Claudio: "a volte quando la canzone attacca arriva subito con
  il volume al massimo, o a volte attacca in ritardo e si sente il vuoto". Pista: entrata calcolata in
  `onMediaItemTransition` con `player.duration` che al cambio può essere ancora sconosciuta (C.TIME_UNSET → durata 0 →
  niente entrata = volume pieno); il vuoto può venire dalla risoluzione dell'indirizzo del successivo non pronta in
  tempo o dall'uscita che arriva a -45 dB prima della fine vera. Già annotato (memoria, 0.8.1): sul telefono il ciclo
  del volume gira sul thread principale; se servono, spostare la dissolvenza nel processore audio. Misurare con
  `adb logcat -s Dissolvenza` nella build di prova su più passaggi, anche a mano.
- [ ] **61. Migliorare il cambio dei temi** · Claudio: "dobbiamo migliorare lo switch dei temi". Precisato (27/11): con
  la rotazione "a ogni brano" il tema cambia di colpo e, siccome i temi hanno caratteri e grandezze delle scritte molto
  diversi, titoli, testi e liste dei brani **si spostano** (cambiano altezza e a capo): "sembra tutto così meccanico e
  sporco". Da fare: passaggio morbido tra un tema e l'altro (colori e sfondi in dissolvenza) e niente salti di
  impaginazione: le righe devono tenere la stessa altezza e posizione in tutti i temi (misure comuni per titoli e
  righe delle liste, caratteri scalati per occupare lo stesso spazio), oppure cambiare carattere solo con una
  transizione che non faccia saltare il contenuto. `ui\tema\MotoreTemi.kt`, `ui\tema` (tipografia dei temi),
  `ui\player\Effetti.kt`. Solo DOPO le fasi dell'app PC.
- [ ] **62. Immagini delle playlist: modificarle e importarle** · Claudio (27/11): poter cambiare l'immagine di una
  playlist e importare quelle delle playlist esportate o collegate da Spotify, YouTube Music e SoundCloud. Oggi
  `PlaylistEntita.copertina` c'e' gia' (colonna, NULL = si usa la copertina del primo brano, vedi `PlaylistRiassunto`
  in `dati\Dao.kt`). Da fare: (a) nel menu della playlist "Cambia immagine" (dalla galleria del telefono, con
  ritaglio quadrato, file copiato nella memoria dell'app; anche "Torna all'automatica"); (b) all'importazione
  prendere l'immagine originale: Spotify dalla pagina embed della playlist (`sorgenti\spotify\Embed.kt`; lo zip di
  esportazione di Spotify probabilmente non contiene immagini: verificare), YouTube Music dalle miniature della
  playlist (InnerTube), SoundCloud da artwork_url (`sorgenti\ProfiloSoundCloud.kt`); (c) le immagini scelte a mano
  devono entrare nella copia di sicurezza (`dati\Copia.kt`) e, con l'app unica, nell'allineamento telefono-PC.
  Solo DOPO le fasi dell'app PC.
- [ ] **63. Android 17: permesso della rete locale per l'allineamento** · piano della fase 5, 3.2 (fetta Z7, 08/12):
  con `targetSdk` 36 il telefono pubblica `_brotify._tcp` e accetta il PC con il solo INTERNET. Quando l'app passa a
  `targetSdk` 37, Android chiede `ACCESS_LOCAL_NETWORK` (gruppo "Dispositivi nelle vicinanze") anche per accettare
  connessioni in arrivo: chiederlo al momento dell'abbinamento ("Abbina un PC") e provarlo con il flag di
  compatibilità `RESTRICT_LOCAL_NETWORK` (`app\...\allineamento\AllineamentoTelefono.kt`, `ReteTelefono.kt`).
