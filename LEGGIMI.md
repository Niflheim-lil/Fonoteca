# Brotify

Fino al 26/11/2026 si chiamava Brotify: il nome interno `it.fonoteca`, il repository e la chiave di firma
restano quelli, così gli aggiornamenti arrivano anche a chi l'aveva già.

App di musica per Android, autonoma: cerca e suona da YouTube Music e SoundCloud, archivia i brani sul telefono
con il loro numero BTY (si ascoltano anche senza rete), playlist, Home con consigli e raccolte della settimana,
equalizzatore, testi a tempo, Android Auto. Non serve nessun PC acceso e nessun account.

La prima parte è per chi riceve l'app; la seconda è per Claudio (pubblicare gli aggiornamenti).

---

## 1. Installare Brotify

1. Apri il link dell'ultima versione (o il file `brotify-x.y.z.apk` ricevuto) dal telefono.
2. Android chiede di consentire l'installazione da quell'app (browser, WhatsApp o Gestione file): consenti.
3. Se compare Play Protect ("app non verificata"), tocca *Altri dettagli* e poi *Installa comunque*: Brotify non è
   sul Play Store, per questo Android avvisa.
4. Al primo avvio consenti le notifiche: servono ai comandi della musica sulla schermata di blocco.

Serve Android 8 o più recente.

## 2. Musica a schermo spento (soprattutto Xiaomi, Redmi, POCO)

Alcuni telefoni chiudono le app in sottofondo per risparmiare batteria e la musica si ferma. Brotify ha una guida
dentro l'app (icona delle regolazioni in alto a destra, pagina *Aspetto*, sezione *Musica a schermo spento*); in breve, su Xiaomi con MIUI o HyperOS:

- *Impostazioni*, *App*, *Gestisci app*, *Brotify*: **Avvio automatico** acceso;
- nella stessa pagina, *Risparmio batteria*: **Nessuna restrizione**;
- nelle app recenti tieni premuto su Brotify e tocca il **lucchetto**.

## 3. Aggiornamenti

Arrivano da soli: quando esce una versione nuova, all'apertura di Brotify compare un avviso con le novità e il tasto
*Aggiorna*. Il controllo si fa al massimo ogni 6 ore. La prima volta Android chiede di consentire a Brotify di
installare app: consenti, poi torna indietro e l'installazione parte. Libreria, playlist e brani archiviati restano.

Se ricerca o riproduzione smettono di funzionare (YouTube cambia spesso), di solito entro un giorno esce da sola una
versione corretta: l'avviso lo dice.

## 3b. Coda, radio e scaricamenti

- **Un brano trovato con la ricerca** parte da solo e poi la musica continua con brani simili (la radio), senza le
  altre versioni dello stesso brano. Gli album e le playlist invece suonano nel loro ordine, poi parte la radio.
- **Poi continua con** (in alto nella *Coda*, e in Impostazioni): *Stesso genere* (artisti diversi, alternati, la
  scelta di partenza), *Stesso artista* (album diversi dello stesso artista), *Scoperte* (artisti simili che non ascolti
  mai), *Dai preferiti* (preferiti e scaricati mescolati, anche senza rete) oppure *Spenta*. Cambiando scelta, la radio
  già in coda si rifà subito, o sparisce se la spegni.
- **Radio da questo brano** (menu ⋯ di un brano): scegli il modo e parte quel brano seguito dalla radio.
- **Passaggio tra i brani** (Audio o Impostazioni): con i secondi, il brano che finisce si abbassa piano, poi parte il
  successivo che si alza piano; niente sovrapposizioni. *Senza pause* passa da un brano all'altro senza silenzi.
- Nella *Coda* la riga **Dalla radio** separa i brani suggeriti da quelli scelti da te; **Togli i suggerimenti** li
  toglie tutti insieme e lascia i tuoi.
- **Trascina un brano verso destra** in qualunque elenco per metterlo in coda: va subito dopo il brano in ascolto e
  dopo quelli già messi in coda, prima della radio. Lo stesso fa *In coda* nel menu ⋯.
- La musica non si ferma a fine coda: se la radio non era ancora arrivata (rete lenta), riparte da lì.
- **Scarica l'album** (pagina dell'album), **Scarica tutto** (playlist), **Scarica tutti** (Preferiti): i brani si
  scaricano tre alla volta in sottofondo, anche ad app chiusa, ognuno con il suo numero BTY. Li trovi in *Libreria*,
  *Album scaricati*, e si ascoltano senza rete.

## 3b-bis. Impostazioni

Tutto in una pagina sola, dall'ingranaggio in alto a destra (Home, Cerca, Libreria), divisa in sezioni:
**Aspetto** (tema, riduci animazioni), **Audio** (equalizzatore, volume uniforme, compressione, passaggio tra i brani),
**Radio e coda** (stesso genere, stesso artista, spenta), **Scaricamenti** (solo con il Wi-Fi, spazio usato, riprova i
mancanti), **Libreria** (copia di sicurezza, importazione da Spotify), **Account** (YouTube Music), **Aggiornamenti**
(versione, controlla adesso), **Musica a schermo spento** (guida per Xiaomi e simili), **Informazioni**.

- **Copia di sicurezza:** *Salva una copia* crea un file (preferiti, playlist, brani scaricati con i numeri BTY,
  cronologia, abbinamenti di Spotify; la musica no). Su un telefono nuovo, o dopo aver reinstallato l'app,
  *Ripristina* rimette tutto e riscarica i brani con i loro numeri. Su una libreria già piena il ripristino non si fa:
  unire due librerie non è previsto.
- **Pagina dell'album o della playlist:** dopo *Scarica l'album* compare l'avanzamento ("Scarico… 12 di 17", "in
  attesa del Wi-Fi") e, se qualche brano manca, *Riprova i mancanti*.

## 3b-ter. Account: YouTube Music e SoundCloud

- **YouTube Music**: Impostazioni → Account → *Collega*, poi l'accesso di Google. Se Google riporta su YouTube invece
  che su YouTube Music, l'app completa da sola l'accesso. Se non riesce compare un riquadro con il motivo e *Riprova*;
  in Impostazioni → Account → *Ultimo tentativo di accesso* restano le tappe (senza password né chiavi): una schermata
  di quella pagina basta per capire dove si ferma.
- **SoundCloud**: Impostazioni → Account → SoundCloud, scrivi il nome del profilo o incolla il suo link (va bene anche
  il link di un brano o di una playlist del profilo) e tocca *Collega*. Non serve la password: i *Mi piace* e le
  playlist pubbliche arrivano in Libreria tra le playlist seguite ("Mi piace su SoundCloud" e una per playlist), da
  ascoltare e scaricare come le altre. *Aggiorna* le rilegge, *Scollega* le toglie. Limite: i Mi piace nascosti e le
  playlist private non si vedono.

## 3c. Rete e YouTube

- **Quante richieste:** dal 26/11 tutte le richieste a YouTube passano da un solo "vigile" che tiene un ritmo comune
  (al massimo una ogni 0,4 secondi, con una scorta per i momenti di punta) e dà la precedenza a quello che chiedi tu:
  la ricerca e il brano da suonare passano prima della Home, della radio, dell'importazione e degli scaricamenti.
  Se YouTube chiede di rallentare (risposta 429 o pagina "Sorry" di Google) l'app si ferma per qualche minuto invece di
  insistere: così non si fa bloccare tutta la rete di casa come la notte del 26/11.
- **La ricerca** mentre scrivi fa una sola richiesta (due se in cima c'è un brano); le sezioni Artisti, Album, Brani e
  Playlist si caricano quando le apri. Le ricerche degli ultimi 10 minuti non si richiedono.
- **Senza rete** la Home dice "Sei offline", propone i brani scaricati e si prepara da sola quando la rete torna.
- **Aggiornamenti:** prima di installare, l'app controlla che il file sia completo, che sia Brotify, che sia più
  nuovo e che abbia la stessa firma; se qualcosa non va lo dice e non apre l'installazione.

## 4. Android Auto

Android Auto mostra solo le app del Play Store, finché non si attivano le "origini sconosciute" (una volta sola):

1. sul telefono apri le impostazioni di Android Auto, scorri fino a *Versione* e toccala 10 volte: si attivano le
   impostazioni sviluppatore (conferma con OK);
2. menu con i tre puntini in alto, *Impostazioni sviluppatore*, spunta **Origini sconosciute**;
3. collega il telefono all'auto: Brotify compare tra le app di musica (icona delle cuffie sul cruscotto).

Sul cruscotto: *Per te* (ascoltati di recente, consigliati, raccolte della settimana, fuori tema), *Preferiti*,
*Playlist*, *Album*; la lente cerca su YouTube Music; anche a voce ("Ok Google, metti Salmo su Brotify").

## 5. Portare la musica da Spotify

*Libreria*, sezione *Playlist*, *Importa* (oppure dalla Libreria vuota). La pagina spiega come chiedere a Spotify il
file con i propri dati (arriva per email in pochi giorni): brani piaciuti, playlist, album salvati e brani più
ascoltati vengono cercati su YouTube Music, con calma per non farsi bloccare da YouTube (2000 brani: circa mezz'ora,
anche ad app chiusa). Gli abbinamenti incerti restano in un elenco da controllare.

Una singola playlist, album o brano: incolla il link di Spotify nella ricerca (le playlist fino a 100 brani, limite
della pagina pubblica di Spotify).

---

## 6. Per Claudio: pubblicare gli aggiornamenti su GitHub (una volta sola)

Finché il repository non c'è, gli APK si fanno sul PC e si mandano a mano (cartella `APK da provare\1 Ultima versione`)
e l'avviso di aggiornamento è spento. Per accenderlo:

1. **Repository.** Su github.com crea un repository **pubblico** chiamato `fonoteca` (pubblico perché l'app scarica
   gli aggiornamenti senza password; dentro c'è solo il codice, nessun dato personale).
2. **Codice.** Da questa cartella (`app-android`), con Git installato:
   ```
   git remote add origin https://github.com/<tuo-utente>/fonoteca.git
   git push -u origin main
   ```
   La chiave di firma NON viene caricata: `keystore/*.jks` e `keystore/*.properties` sono esclusi da `.gitignore`.
3. **Segreti** (Settings, Secrets and variables, Actions, *New repository secret*), presi da `keystore\firma.properties`:
   - `FONOTECA_KEYSTORE_B64`: il file `keystore\fonoteca.jks` in base64. In PowerShell:
     `[Convert]::ToBase64String([IO.File]::ReadAllBytes("keystore\fonoteca.jks")) | Set-Clipboard`
     e poi incolla;
   - `FONOTECA_KEYSTORE_PASSWORD` = `storePassword`;
   - `FONOTECA_KEY_ALIAS` = `keyAlias`;
   - `FONOTECA_KEY_PASSWORD` = `keyPassword`.
4. **Primo rilascio.** *Actions*, *Rilascio*, *Run workflow*, versione `0.6.0` (deve essere più alta di quella
   installata, oggi la 0.5.1). In circa 10 minuti compare in *Releases* con l'APK firmato.
5. **Installa a mano quell'APK** sul Redmi (e mandalo agli altri): è il primo che sa dove guardare. Da lì in poi gli
   aggiornamenti arrivano da soli. Il link da dare a chi vuole l'app:
   `https://github.com/<tuo-utente>/fonoteca/releases/latest`

Da quel momento:

- **un aggiornamento nostro**: *Actions*, *Rilascio*, *Run workflow* con la versione nuova e le novità in italiano
  (compaiono nell'avviso dell'app); oppure un'etichetta `git tag -a v0.3.1 -m "Novità" && git push --tags`;
- **le correzioni di NewPipe** (la libreria che legge YouTube): l'azione *Controllo librerie* gira ogni mattina; se
  c'è una versione nuova la prova e pubblica da sola un rilascio. Se le prove non passano apre una segnalazione
  (*Issues*) e GitHub ti manda un'email. Ogni rilascio, anche questo, si ferma se l'APK chiama funzioni di Java che
  mancano sui telefoni con Android 8 a 12 (passo "Controllo per i telefoni con Android vecchio"): lì l'app si
  chiuderebbe al primo brano, come è successo con la 0.8.0.

La chiave di firma (`keystore\fonoteca.jks`) va custodita: senza, nessun aggiornamento si installa più sopra la
versione vecchia. Copie: `keystore\`, `_copia_chiave_firma\`, chiavetta esterna, segreti di GitHub. Mai su WhatsApp
o per email.

## 7. Per chi sviluppa

- Progetto Android in Kotlin (Compose, Media3, Room, WorkManager); modulo `sorgenti` in Kotlin puro (YouTube Music,
  SoundCloud, Spotify, testi) con le prove sulle risposte vere salvate in `sorgenti/src/test/resources`.
- `gradlew :sorgenti:test :suono:test :comune:jvmTest :app:testDebugUnitTest` prove senza rete; `-Pdalvivo` aggiunge
  quelle dal vivo; `gradlew :app:connectedDebugAndroidTest` prove sull'emulatore (database, carico, Android Auto).
- `python scripts/controlla_api.py <file.apk>`: cerca nell'APK le chiamate a funzioni di Java più nuove di Android 8
  (minSdk 26), che sui telefoni vecchi chiudono l'app; la libreria di compatibilità è `desugar_jdk_libs_nio`, non
  quella normale, perché NewPipe usa `URLEncoder`/`URLDecoder` con `Charset` (Android 13).
- Variante `misura`: si installa accanto all'app vera con 2000 brani finti e i comandi per le prove di carico
  (cronologia, importazione Spotify da 2000 piaciuti).
- Piano e stato dei compiti: `tasks/todo.md`; specifica: `SPEC.md`.
- **Brotify per il PC** (in costruzione, ramo `app-pc`; piano in `tasks/app PC 2026-11-26.md`):
  - modulo `suono`: effetti e dissolvenza in Kotlin puro, comuni a telefono e PC (`gradlew :suono:test`);
  - modulo `pc`: motore del suono per Windows (FFmpeg separato, versione fissa in `libs.versions.toml`, estratto al
    primo avvio in `%LOCALAPPDATA%\Brotify\ffmpeg`; uscita Java Sound). `gradlew :pc:test` prove senza rete (toni
    finti: passaggi, dissolvenza, pausa, salto, nessun FFmpeg rimasto aperto);
  - `gradlew :pc:run -Dbrotify.dati=<cartella> -Dskiko.renderApi=SOFTWARE_FAST` apre la finestra (fase 2, ancora
    senza suono) con i dati in `<cartella>`; senza `-Dbrotify.dati` i dati vanno in `%APPDATA%\Brotify-prova`, mai in
    `%APPDATA%\Brotify`. Il registro è `registro.txt` nella cartella dei dati, le copertine in
    `%LOCALAPPDATA%\Brotify\copertine` (con i dati di prova in `copertine-prova`). `gradlew :pc:installDist` prepara
    `pc/build/install/pc` con `bin\pc.bat` (stesse proprietà in `PC_OPTS`): lo script passa solo `pc.jar`, che elenca
    gli altri jar nel manifest, perché cmd non legge righe oltre 8191 caratteri;
  - `gradlew :pc:scatti -Pfoto=<cartella>` fotografa la finestra senza schermo e senza rete (dati di prova del comune,
    tre temi, sei misure, densità 1, 1,25 e 1,5; Home, Cerca, Libreria, album, artista, playlist, Impostazioni);
    `-Ptemi=`, `-Pmisure=`, `-Pdensita=`, `-Pschermate=` ne fanno meno;
  - `gradlew :pc:run -PprincipaleBrotify=it.fonoteca.pc.suono.ProvaSuonoKt` prova completa del suono con YouTube e
    SoundCloud veri, casse mute, registrazione e analisi in `pc/build/prova-suono/` (rapporto.txt, uscita.wav); per
    ascoltare aggiungere `--args="--ad-alta-voce"`;
  - `gradlew :pc:run -PprincipaleBrotify=it.fonoteca.pc.suono.MisuraApertureKt` misura apertura e salti di FFmpeg.
