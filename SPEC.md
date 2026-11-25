# Spec: Fonoteca per Android, senza server

Stato: **approvata con le risposte di Claudio** (25/11/2026, vedi Decisioni in fondo). Prossimo passo: piano.

## Obiettivo

Oggi la Fonoteca funziona solo se il PC di casa è acceso: il telefono è uno schermo che chiede tutto al server FastAPI
via Tailscale. Claudio non vuole tenere il PC acceso giornate intere per ascoltare musica, e vuole poterla dare a
qualche conoscente senza fargli installare server, Tailscale o password.

Costruiamo un'**app Android nativa e autonoma**: cerca, suona, scarica e gestisce la musica interamente sul telefono,
parlando direttamente con YouTube Music e SoundCloud. Nessun server, nessun PC, nessuna configurazione iniziale.

Utenti: Claudio (Android) e alcuni conoscenti (solo Android, confermato). Uso personale, distribuzione con file APK.

Il server attuale resta com'è in `..\server\` come riserva; non viene modificato salvo l'esportazione dei dati (M8).

## Assunzioni (correggere ora se sbagliate)

1. Linguaggio Kotlin, interfaccia Jetpack Compose, Android 8.0 o successivo (minSdk 26), target Android 16 (SDK 36).
2. YouTube Music tramite la sua API interna (InnerTube) per ricerca, album, artisti, radio e account; URL audio
   e SoundCloud tramite **NewPipe Extractor**, la libreria usata da NewPipe. Le versioni esatte e lo stato attuale
   di queste librerie si verificano sulle fonti ufficiali in fase di piano, prima di scrivere codice.
3. Riproduzione con **Media3 / ExoPlayer** in un servizio in primo piano: musica a schermo spento, notifica,
   schermata di blocco, tasti delle cuffie e del Bluetooth dell'auto.
4. Dati in un database locale (Room). Ogni telefono ha la sua libreria, le sue playlist, il suo account.
5. Il **telecomando tra dispositivi** sparisce (richiedeva il server). Al suo posto **Android Auto** (modulo `auto`).
6. La libreria su disco del PC è vuota: non c'è musica da trasferire, solo playlist e abbinamenti Spotify (pochi KB).
7. Nome **Fonoteca**, numero di catalogo FNT come firma. Grafica (decisione di Claudio, 25/11/2026): **tre temi
   animati** tra cui scegliere, **Cromo**, **Segnale** e **Frequenza** (prototipi in `design\opzioni-animate\`),
   più un'opzione **A rotazione** (dettagli in "Aspetto" più sotto). I tre temi condividono lo scheletro delle schermate; cambiano colori, caratteri,
   materiali, movimenti e alcuni componenti "firma" (tasto play, targhetta FNT, cornice della copertina, transizione
   al cambio brano). Geometria a spigoli vivi o smussati, niente forme a pillola; unica eccezione voluta da Claudio:
   in Cromo e Frequenza il **tasto play è rotondo** (in Segnale resta il blocco a gradini). Versioni approvate: le
   rifinite nella radice di ogni cartella tema (le `v1\` sono solo per confronto). Movimenti con le animazioni di
   Compose e shader AGSL (Android 13+), versione semplificata sui telefoni più vecchi, ferme a schermo spento,
   opzione "Riduci animazioni".

## Mappa dei moduli

| Id | Cosa fa | Dipende da |
|---|---|---|
| `fondamenta` | Progetto Gradle, tema grafite/ottone, font, navigazione a schede, database, firma dell'APK | nessuno |
| `sorgenti` | Ricerca, album, artisti, link incollati, URL audio da YouTube Music e SoundCloud | `fondamenta` |
| `player` | Riproduzione in sottofondo, coda, gapless, notifica e blocco schermo, radio a fine coda | `sorgenti` |
| `audio` | Equalizzatore 10 bande con preset, volume uniforme, crossfade, timer di spegnimento | `player` |
| `fonoteca` | Archiviazione (download con etichette e numero FNT), offline, cronologia degli ascolti | `sorgenti`, `player` |
| `playlist` | Playlist proprie, riordino, coda salvata, testi a tempo (lrclib) | `fondamenta`, `player` |
| `libreria` | Scheda Libreria a **sezioni** (25/11): Generale (con i Preferiti e un colpo d'occhio sul resto), Album scaricati (offline, FNT), Album preferiti, Playlist mie e seguite (filtrabili); ordinamenti e ricerca locale in ogni sezione | `fonoteca`, `playlist` |
| `home` | Scheda Home, la prima che si apre (25/11, stile Spotify): ascoltati di recente, consigliati, Novità, "Fuori tema", raccolte settimanali (In ripetizione, Scoperte della settimana) generate il lunedì e salvate in locale; senza account, più ricca con l'account | `fonoteca`, `sorgenti` |
| `account` | Accesso a YouTube Music dentro l'app (pagina di login, niente più "Copy as cURL"), piaciuti, cronologia, consigli | `sorgenti`, `playlist` |
| `importa` | Zip dell'esportazione Spotify, link Spotify, importazione dei dati dal server attuale | `sorgenti`, `playlist` |
| `auto` | Android Auto: sfoglia fonoteca, playlist e ricerca dal cruscotto, comandi del volante | `player`, `fonoteca`, `playlist` |
| `aggiornamenti` | Catena automatica su GitHub (vedi sotto) e avviso all'apertura dell'app con installazione in un tocco, dati conservati | `fondamenta` |

Ordine di costruzione: `fondamenta` → `sorgenti` → `player` → `fonoteca`, `playlist` → `audio`, `account`, `importa`
→ `auto` → `aggiornamenti`. La parte dell'app che controlla gli aggiornamenti arriva presto (subito dopo `player`),
così anche i primi APK di prova si aggiornano da soli.

### Aggiornamenti che arrivano da soli

Richiesta di Claudio: quando qualcosa va aggiornato **anche senza un intervento nostro** (tipicamente YouTube cambia e
la libreria NewPipe Extractor pubblica la correzione), chi usa l'app deve vederlo all'apertura e aggiornare con un tocco.

1. **Su GitHub** un controllo automatico gira ogni giorno: se esce una versione nuova di NewPipe Extractor (o di
   un'altra libreria critica), aggiorna la dipendenza, compila, esegue i test e, se tutto è verde, pubblica una nuova
   versione dell'APK firmata tra i rilasci. Se i test falliscono non pubblica nulla e avvisa Claudio.
2. **Nell'app**, a ogni apertura (e al massimo una volta ogni qualche ora), si legge l'ultimo rilascio. Se è più nuovo
   compare un avviso a schermo: "È disponibile un aggiornamento" con le novità in italiano, *Aggiorna* e *Più tardi*.
   *Aggiorna* scarica l'APK e apre l'installazione di Android, che lo mette sopra la versione attuale mantenendo i dati.
   La prima volta Android chiede di consentire a Fonoteca di installare app: il LEGGIMI lo spiega.
3. Se la riproduzione o la ricerca falliscono ripetutamente e c'è un aggiornamento, l'avviso lo dice chiaro
   ("probabilmente risolve il problema").
4. Le nostre versioni passano dalla stessa strada: noi pubblichiamo, l'app avvisa.

Per firmare gli APK su GitHub la chiave di firma va custodita nei segreti del repository (mai nel codice). Dopo `player` c'è già un'app usabile (cerca e suona a schermo spento): primo APK da provare
sul telefono di Claudio. Ogni modulo avrà il suo dettaglio in fase di piano (`tasks/plan.md`).

### Aspetto: temi fissi o a rotazione (richiesta di Claudio, 25/11/2026)

Impostazioni → Aspetto:

- **Tema fisso**: si sceglie Cromo, Segnale o Frequenza e resta quello.
- **A rotazione**: i temi si alternano da soli.
  - **Quali temi ruotano**: tre interruttori, uno per tema, per togliere un tema dalla rotazione e rimetterlo quando
    si vuole (almeno due devono restare attivi; con uno solo la rotazione equivale al tema fisso e l'app lo dice).
  - **Tipo di rotazione**, a scelta:
    - *Ogni giorno*: un tema al giorno, a mezzanotte cambia;
    - *A ogni apertura*: il tema cambia ogni volta che si apre l'app;
    - *Secondo l'ora*: si assegna un tema a mattina, pomeriggio, sera e notte (proposta iniziale: Frequenza di giorno,
      Cromo la sera, Segnale di notte);
    - *A ogni brano*: il tema cambia al cambio di brano, con la transizione del tema in uscita;
    - *Casuale*: come "a ogni apertura" ma senza ordine fisso e senza ripetere il tema appena usato.
- Un'anteprima animata di ogni tema accanto alla scelta. Il cambio vale subito, senza riavviare.
- **Riduci animazioni** vale per tutti i temi.

## Tecnologie

| Cosa | Scelta |
|---|---|
| Linguaggio, UI | Kotlin, Jetpack Compose, Material 3 con tema proprio (non quello predefinito) |
| Player | AndroidX Media3 (ExoPlayer, MediaSessionService) |
| Sorgenti | Client InnerTube per YouTube Music; NewPipe Extractor per URL audio e SoundCloud |
| Rete | OkHttp |
| Dati | Room (SQLite), DataStore per le impostazioni |
| Immagini | Coil |
| Etichette dei file | tag MP4/ID3 scritti nei file archiviati |
| Build | Gradle wrapper, JDK 21 e SDK Android già presenti sul PC |

## Comandi

Dalla cartella `app-android\` in PowerShell:

```
Build di prova:     .\gradlew.bat assembleDebug
Test:               .\gradlew.bat testDebugUnitTest
Controlli:          .\gradlew.bat lint
APK da distribuire: .\gradlew.bat assembleRelease      (firmato con la chiave in keystore\, vedi Confini)
Installa sul tel.:  adb install -r app\build\outputs\apk\release\fonoteca.apk
```

## Struttura

```
app-android\
  SPEC.md                 questa specifica
  tasks\plan.md, todo.md  piano e compiti (fase successiva)
  app\src\main\java\it\fonoteca\
    ui\                   schermate Compose (cerca, fonoteca, playlist, coda, player, impostazioni)
    ui\tema\              colori, font, forme
    sorgenti\             youtubemusic\, soundcloud\, spotify\, lrclib\
    player\               servizio Media3, coda, audio (EQ, volume, crossfade)
    dati\                 Room: brani, album, playlist, coda, catalogo FNT
    archivio\             download, etichette, offline
    aggiornamenti\
  app\src\test\           test unitari (parser, abbinamenti, numerazione, coda)
  app\src\androidTest\    test sul dispositivo (database, servizio)
  keystore\               chiave di firma (NON si perde: senza, niente aggiornamenti)
  LEGGIMI.md              istruzioni per Claudio e per chi riceve l'APK
```

## Stile del codice

Nomi del dominio in italiano (come nel server), nomi tecnici Android in inglese. Funzioni piccole, errori di rete
sempre gestiti e mostrati con frasi comprensibili, niente dettagli tecnici a schermo.

```kotlin
class CercaViewModel(private val ytm: YouTubeMusic, private val sc: SoundCloud) : ViewModel() {
    private val _stato = MutableStateFlow<StatoRicerca>(StatoRicerca.Vuoto)
    val stato: StateFlow<StatoRicerca> = _stato

    fun cerca(testo: String) = viewModelScope.launch {
        if (testo.isBlank()) return@launch
        _stato.value = StatoRicerca.InCorso
        _stato.value = runCatching { ytm.cerca(testo) to sc.cerca(testo) }
            .fold(
                onSuccess = { (brani, soundcloud) -> StatoRicerca.Risultati(brani, soundcloud) },
                onFailure = { StatoRicerca.Errore("Ricerca non riuscita. Controlla la connessione e riprova.") },
            )
    }
}
```

## Test

- **Unitari (JUnit)** su tutto ciò che non tocca la rete: lettura dello zip Spotify, abbinamento dei brani,
  numerazione FNT, gestione della coda (mescola, riordina, radio), preset EQ, lettura dei link incollati.
  Le risposte di YouTube e SoundCloud si salvano come file di prova, così i parser si testano senza rete.
- **Prova reale delle sorgenti**: un test separato, lanciato a mano, che cerca e apre uno stream vero, per accorgersi
  quando YouTube cambia qualcosa.
- **Sul telefono**: dopo ogni modulo un APK installato via `adb` e una breve lista di prove a mano (vedi Criteri).
- Prima di ogni APK consegnato: `testDebugUnitTest` e `lint` verdi.

## Confini

- **Sempre:** test e lint verdi prima di ogni APK; dati dell'utente conservati tra un aggiornamento e l'altro
  (migrazioni del database, mai cancellazioni); chiave di firma con copia di riserva; LEGGIMI aggiornato.
- **Chiedere prima:** aggiungere librerie oltre a quelle in tabella; installare emulatori o immagini di sistema sul PC
  (circa 2 GB); pubblicare qualunque cosa online (aggiornamenti, sorgente); toccare il server attuale.
- **Mai:** password o cookie dell'account nel codice o nei log; inviare dati a servizi diversi da YouTube, SoundCloud,
  Spotify (solo pagine pubbliche) e lrclib; pubblicità o tracciamento; cancellare file archiviati senza conferma.

## Criteri di riuscita

1. Con il PC di casa **spento** e il telefono su rete mobile, si cerca un brano e parte in meno di 3 secondi.
2. Schermo spento per 30 minuti: la musica continua; dalla schermata di blocco e dalle cuffie Bluetooth si mette in
   pausa e si cambia brano.
3. Si archivia un album, si attiva la modalità aereo, l'album suona; il file ha titolo, artista, album e copertina.
4. Un conoscente riceve l'APK (per esempio su WhatsApp), lo installa e usa l'app **senza configurare nulla**.
5. Le funzioni di oggi ci sono tutte, tranne il telecomando: ricerca YouTube Music e SoundCloud, link incollati,
   archivio con FNT, Libreria a raccolte, playlist, coda persistente, radio, testi, EQ 10 bande, volume uniforme,
   crossfade, timer, account YouTube Music, importazione Spotify. La ricerca è divisa in sezioni (Generale per
   rilevanza, Artisti, Album, Brani, Playlist; niente utenti).
6. Una versione nuova viene segnalata nell'app e si installa sopra la vecchia senza perdere libreria e playlist.
7. Le playlist e gli abbinamenti Spotify del server attuale si ritrovano nell'app dopo l'importazione.
8. APK sotto i 30 MB; avvio a freddo sotto i 2 secondi su un telefono di fascia media (riferimento: Redmi 12).
9. In auto, con Android Auto, si sfogliano fonoteca e playlist, si cerca con la voce o dal cruscotto e i tasti del
   volante cambiano brano.
10. Dopo una nuova versione di NewPipe Extractor, entro un giorno l'app mostra l'avviso di aggiornamento senza che
    Claudio o io facciamo nulla.
11. Da Impostazioni → Aspetto si sceglie un tema fisso o la rotazione, si toglie o rimette un tema nella rotazione e
    si sceglie il tipo di rotazione (ogni giorno, a ogni apertura, secondo l'ora, a ogni brano, casuale); il cambio è
    immediato e i movimenti del tema (fondo, ritmo, cambio brano, tocco) girano fluidi sul Redmi 12.
12. All'apertura c'è la Home: ascoltati di recente, consigliati in base agli ascolti, Novità (prima gli artisti
    ascoltati), "Fuori tema" (nessun artista già noto), e il lunedì le raccolte In ripetizione e Scoperte della
    settimana (nessun brano già ascoltato); funziona senza account e si apre anche offline con l'ultima versione.
13. La Libreria è divisa in sezioni (Generale con i Preferiti, Album scaricati, Album preferiti, Playlist mie e
    seguite) e regge 2000 brani per sezione senza scatti.
14. Tre schede: Home (si apre all'avvio), Cerca, Libreria; la Coda si apre dal player e dal mini player.

## Rischi noti

- **YouTube cambia spesso**: ogni tanto la ricerca o la riproduzione smettono di funzionare finché non si aggiorna la
  libreria. È il motivo del modulo `aggiornamenti`: la correzione arriva a tutti con un tocco.
- **Termini di servizio**: scaricare da YouTube e SoundCloud li viola, come fanno NewPipe e simili. Per questo niente
  Play Store, solo APK e uso privato.
- **Licenza**: NewPipe Extractor è GPL 3. Per un uso tra conoscenti non cambia nulla in pratica; se un giorno si
  distribuisse più largamente, il codice sorgente andrebbe reso disponibile a chi riceve l'app.

- **Xiaomi (MIUI/HyperOS)** ferma le app in sottofondo per risparmiare batteria: al primo avvio l'app guida a
  escluderla dall'ottimizzazione batteria e ad attivare l'avvio automatico, altrimenti la musica si ferma a schermo spento.
- **Android Auto e APK**: Android Auto mostra solo le app del Play Store, a meno di attivare una volta le
  "Origini sconosciute" nelle impostazioni sviluppatore di Android Auto. Il LEGGIMI lo spiega passo per passo.

## Decisioni (risposte di Claudio, 25/11/2026)

1. **Aggiornamenti** da GitHub, automatici anche senza intervento nostro, con avviso all'apertura (sezione dedicata sopra).
2. **Installazione con APK**, niente debug USB. Telefono di riferimento Redmi 12 (Android 13 o successivo);
   compatibile con la fascia media e alta, minSdk 26.
3. **Brani archiviati privati** nell'app (memoria interna dell'app, non nella cartella Musica).
4. **Android Auto sì**, modulo `auto`. Si prova sul PC con il simulatore di Google (Desktop Head Unit) e poi in auto.
5. **Crossfade nella prima versione**, da migliorare in seguito se serve.
6. La seconda richiesta di Claudio era Android Auto: già compresa.

## Domande aperte

1. **Account GitHub**: ce l'hai già? Serve per il repository dei rilasci e per la catena automatica.
