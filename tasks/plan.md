# Piano: Fonoteca per Android, senza server

Riferimento: `..\SPEC.md` (approvata il 25/11/2026). Compiti in `todo.md`. Stato: **da approvare**.

## In breve

Un'app Kotlin + Compose in due moduli: `sorgenti` (Kotlin puro, senza Android: parla con YouTube Music, SoundCloud,
Spotify, lrclib; si prova sul PC senza telefono) e `app` (interfaccia, player Media3, database, Android Auto,
aggiornamenti). Si parte da una prova di fattibilità sulle sorgenti, perché è la parte più a rischio; poi si arriva
il prima possibile a un APK che cerca e suona a schermo spento, e da lì si aggiunge un pezzo alla volta.

## Decisioni tecniche

| Decisione | Perché |
|---|---|
| Modulo `sorgenti` in Kotlin puro (JVM) | Si testa sul PC con `gradlew test`, anche contro YouTube vero, senza emulatore. È anche ciò che la catena automatica su GitHub ricompila quando esce un NewPipe Extractor nuovo. |
| **NewPipe Extractor v0.27.x** (JitPack) per gli URL audio di YouTube e per SoundCloud | È mantenuto dal team NewPipe, che segue i cambi di YouTube (firma, parametro n, token); NewPipe 0.27/0.28 lo usa in produzione. |
| Client InnerTube scritto da noi (WEB_REMIX) per ricerca, album, artisti, radio, account di YouTube Music | NewPipe non copre bene le funzioni di YouTube Music. La logica si porta da `ytm.py` e da ytmusicapi (licenza MIT), che conosciamo già dal server. |
| Media3 1.11 (ExoPlayer + MediaLibraryService) | Riproduzione in sottofondo, notifica, schermata di blocco, Bluetooth, gapless; la stessa classe serve per Android Auto. |
| URL audio risolti al momento della riproduzione (ResolvingDataSource) | Gli URL di YouTube scadono dopo qualche ora: la coda salva solo gli id, l'URL si chiede quando serve. |
| Equalizzatore come AudioProcessor nostro (10 filtri biquad) | L'Equalizer di Android cambia da telefono a telefono (spesso 5 bande); il nostro suona uguale ovunque, streaming compreso. |
| Volume uniforme dal valore `loudnessDb` che YouTube dà per ogni brano; compressione leggera per SoundCloud | Niente misure lunghe sul telefono; per i brani archiviati il valore si salva nel database. |
| Crossfade con due player dietro un'unica facciata verso la sessione Media3 | Media3 non fa crossfade da solo. È la parte audio più delicata: va in un compito a sé, con il gapless come ripiego sicuro. |
| Brani archiviati nella memoria privata dell'app, metadati in Room, etichette scritte anche nel file | Decisione di Claudio (privati). Le etichette nel file servono se un giorno si esporta. |
| Cookie dell'account cifrati con il Keystore di Android | Mai in chiaro, mai nei log. |
| Aggiornamenti dai rilasci GitHub: l'app legge `releases/latest`, scarica l'APK, apre l'installazione | Gratis, senza server. Serve un repository pubblico (vedi Domande). |
| Niente esportazione dal server attuale | `data\playlists.json` è vuoto e la Libreria è vuota; lo zip Spotify si reimporta direttamente nell'app. |
| Progettazione grafica prima del codice dell'interfaccia | Il restyling rimandato: tre schermate di prova da approvare (compito 3), poi il tema Compose le segue. |

## Fasi

| Fase | Compiti | Alla fine Claudio ha |
|---|---|---|
| 0. Prova di fattibilità | 1 | La conferma, dal PC, che ricerca e stream di YouTube Music e SoundCloud funzionano senza server |
| 1. Fondamenta | 2-4 | Il progetto che compila, la grafica approvata, il database |
| 2. Cerca e suona | 5-10 | **APK 0.1**: cerca, suona a schermo spento con il PC spento, coda, radio, avviso di aggiornamento, guida Xiaomi |
| 3. Fonoteca e playlist | 11-14 | **APK 0.2**: archivio FNT, sei viste, offline in modalità aereo, playlist, testi |
| 4. Audio | 15-17 | **APK 0.3**: EQ 10 bande, volume uniforme, timer, crossfade |
| 5. Account e import | 18-21 | **APK 0.4**: login YouTube Music, piaciuti e cronologia, import Spotify |
| 6. Android Auto | 22-23 | **APK 0.5**: Fonoteca sul cruscotto |
| 7. Aggiornamenti automatici | 24-27 | **1.0**: rilasci su GitHub, aggiornamento automatico quando cambia NewPipe Extractor, LEGGIMI |

Dopo ogni fase c'è un punto di controllo: test verdi, APK consegnato, prove a mano di Claudio, suo via per proseguire.

## Come provo io e come prova Claudio

- **Io, sul PC:** test unitari e `lint`; per il modulo `sorgenti` anche test contro YouTube e SoundCloud veri.
  Per l'app serve un **emulatore Android** (immagine di sistema circa 2 GB) e, per Android Auto, il **simulatore
  Desktop Head Unit** di Google (pochi MB, dal SDK). Li installo solo con il tuo via (Domande).
- **Claudio, sul Redmi 12:** a ogni fase ricevi l'APK (prima della fase 7 te lo metto in una cartella da copiare sul
  telefono o da mandarti su WhatsApp; dopo, arriva da solo) e una lista breve di prove da fare.

## Rischi

| Rischio | Impatto | Contromisura |
|---|---|---|
| YouTube blocca o cambia gli stream | Alto | Fase 0 prima di tutto; NewPipe Extractor aggiornato in automatico (fase 7); messaggio chiaro nell'app con invito ad aggiornare |
| Sui server di GitHub YouTube risponde "sei un bot" (IP da datacenter) | Medio | Nella catena automatica i test contro YouTube vero sono informativi, non bloccanti; bloccano solo i test offline |
| MIUI/HyperOS ferma la musica a schermo spento | Alto sul Redmi | Servizio in primo piano Media3 + guida al primo avvio (compito 10) + prova di 30 minuti a schermo spento |
| Crossfade con due player instabile con la sessione Media3 | Medio | Compito isolato (17); se non regge, il gapless resta predefinito e il crossfade si migliora dopo, come deciso |
| Android Auto non mostra le app installate da APK | Medio | "Origini sconosciute" nelle impostazioni sviluppatore di Android Auto, spiegate nel LEGGIMI; prova con il simulatore |
| Persa la chiave di firma | Alto | Due copie (cartella `keystore\` e una copia in un posto che sceglie Claudio) e segreto su GitHub; senza chiave nessun aggiornamento si installa sopra |
| Il login YouTube Music nella WebView viene rifiutato da Google | Medio | Ripiego già noto: incollare la richiesta copiata da music.youtube.com, come fa oggi il server |

## Domande per Claudio

1. **GitHub**: hai già un account? Il repository deve essere **pubblico** perché l'app scarichi gli aggiornamenti
   senza password. Ti propongo un solo repository pubblico con il codice e i rilasci: è il più semplice e rispetta la
   licenza GPL di NewPipe. Dentro non c'è nulla di personale; si vede solo il nome dell'account.
2. **Emulatore e simulatore di Android Auto** sul PC (circa 2 GB in tutto, nel SDK Android che c'è già): posso installarli?
3. **Grafica**: va bene il passaggio con tre schermate di prova (Cerca, Player, Fonoteca) da approvare prima di
   costruire l'interfaccia?
