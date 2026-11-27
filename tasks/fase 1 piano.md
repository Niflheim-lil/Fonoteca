# Fase 1: il codice comune fra telefono e PC (piano del 26-27/11/2026)

Richiesta di Claudio: "continua con la fase 1". Piano costruito da un workflow: cinque lettori hanno mappato tutto il
codice Android (file per file: dipendenze da Android, destinazione, astrazioni, rischi), un ricercatore ha verificato
sulla documentazione e sui sorgenti delle librerie i punti delicati, un progettista ha scritto il piano a fette e tre
critici lo hanno attaccato (dati degli utenti, telefono identico, compilazione e riuso sul PC). Mappe e ricerca complete
nello scratchpad della sessione (`fase1\*.json`).

**Regola di tutta la fase:** l'app Android resta identica (aspetto, comportamento, dati di chi aggiorna). Ogni fetta
lascia l'app compilabile e pubblicabile e si verifica da sola. Il lavoro sta nel ramo `app-pc`; main resta la 0.8.1.

## Correzioni dai critici (27/11, notte)

I tre critici (dati, telefono, compilazione) non hanno trovato nulla di bloccante nel piano; due punti gravi e alcuni
minori cambiano le fette così:

- **Base (grave).** La correzione per Android 12 è arrivata su main (05d9f09, dall'altra sessione) dopo la stesura del
  piano: unita in app-pc prima della F1 (c70bafc). Da ora ogni fetta fa anche
  `python scripts/controlla_api.py app/build/outputs/apk/release/brotify-0.1.0.apk 26` (e sull'APK di misura): il
  comune porta librerie nuove nell'APK e nessuna deve chiamare funzioni di Java più nuove di Android 8.
- **Dipendenze, regola precisa (tutte le fette).** Fra prima e dopo la fetta (`:app:dependencies --configuration
  releaseRuntimeClasspath`) tutti gli androidx.* restano identici, tranne androidx.navigationevent e
  navigationevent-compose da 1.1.0 a 1.1.1 (innocuo). Nuovi moduli ammessi solo org.jetbrains.compose.* e
  org.jetbrains.androidx.{lifecycle,savedstate,navigationevent}.*, dopo aver visto che i loro AAR non hanno codice
  (classes.jar con il solo .kotlin_module) né provider nel manifest. Sono ammessi anche i salti di versione dei gusci
  org.jetbrains.compose.* già presenti (per esempio quando una fetta aggiunge material3 e porta gli altri gusci alla
  stessa versione), con lo stesso controllo degli AAR. Qualunque altra voce ferma la fetta.
- **Visibilità `internal` (tutte le fette).** I membri `internal` del comune nel bytecode prendono il suffisso
  `$Fonoteca_comune` e dall'app non si vedono: tutto ciò che l'app o le prove dell'app usano va reso pubblico, oppure
  la prova si sposta nel comune.
- **F1.** Nel comune solo runtime, foundation e ui di Compose Multiplatform: Rotazione, Forme e Icone non usano
  Material3. Il Material3 di Compose Multiplatform entra nella F3, la prima fetta che usa Text e Icon. Il vincolo
  `constraints { implementation("androidx.graphics:graphics-shapes") { version { strictly("1.0.1") } } }` è già
  nell'app dalla F1 (19a97fe), perché graphics-shapes 1.1.0 lo chiede anche il foundation di Compose Multiplatform
  1.13.0-rc01, non solo il suo Material3: la F3 non lo aggiunge.
- **F4, F5, F7 (file veri nelle prove JVM).** fonoteca.db (con -wal e -shm), impostazioni.preferences_pb e home.json
  di prova vanno in `comune/src/jvmTest/resources/`, presi dalla variante di prova con dati FINTI (mai dal Redmi);
  home.json invece è scritto a mano con brani inventati (vedi F7), e in
  `.gitattributes` *.db, *.db-wal, *.db-shm e *.preferences_pb diventano binary. Nelle prove si copiano in una cartella
  temporanea prima di aprirli (SQLite e DataStore li modificano). Per estrarli: am force-stop, poi da Bash (non
  PowerShell, che ricodifica) `adb -s emulator-5554 exec-out run-as it.fonoteca.prova cat databases/fonoteca.db`.
- **F4 (formato della copia di sicurezza).** Una copia vera fatta con l'APK di prima della fetta (dati finti) resta
  come `comune/src/jvmTest/resources/copia-0.8.json`; CopiaPcTest la legge e la ripristina controllando brani, numeri
  FNT anche tolti, playlist seguite con l'autore, ordine, preferiti, ascolti e abbinamenti. I valori salvati
  (`fonoteca`, `fonoteca-copia`, `fonoteca.db`, `yt:`, `sc:`, `album|`) NON passano da Marchio.
- **F6.** LocalNavigazione e LocalAzioniBrano con un predefinito che fallisce (`error("... non fornito")`), come gli
  altri locali nuovi; LocalRiproduzione resta nullabile, con il KDoc per il guscio del PC.
- **F9 e F12.** Gli ingressi delle funzioni solo del telefono si nascondono dove si entra, non solo dove si arriva:
  Scaricati e Album scaricati solo con `servizi.scaricamenti != null`, Importa da Spotify solo se c'è la pagina
  dello zip, Collega e Ricollega di YouTube Music solo se c'è la pagina di accesso. Sul telefono ci sono sempre:
  nessun cambiamento. In F9 lo dicono due Boolean provvisori di ServiziApp, `accessoYtmDisponibile` e
  `importaSpotifyDisponibile` (la pagina Destinazione.ImportaSpotify, non l'`importatoreSpotify` della F10); in F12
  diventano `LocalPartiPiattaforma.current.accessoYtm != null` e `.importaSpotify != null` e i due membri si tolgono
  da ServiziApp e da FonotecaApp nello stesso commit, così la fonte resta una sola.
- **F11 (grave).** Gli effetti dei temi riscritti in expect/actual vanno provati anche su un emulatore Android 10 o 11
  (API 29 o 30, senza RenderEffect): cambio di brano con il player aperto nei tre temi, animazioni accese, prova e
  misura, e niente effetti con Riduci animazioni. Anche Android 8.1 (AVD Brotify_Android81, API 27) con l'APK di
  rilascio R8: `context.mainExecutor` è corretto in app-pc dall'unione di main (91f20ca), e il cast a `RuntimeShader`
  dopo `remember` si vede solo con R8 (compito 57): il controllo della versione resta fuori da `remember`.
  Le schermate Coda, Testo, Audio, Timer, Player e Aspetto ricevono `indietroAttivo: Boolean = true` per il gesto
  indietro: sul PC i pannelli passano false (Esc deve chiudere prima menu e viste sovrapposte).
- **F12 (prova finale di aggiornamento).** Release di prova con `FONOTECA_VERSION_CODE=801` e
  `FONOTECA_VERSION_NAME=0.8.1`, installata con `adb install -r` (senza -d) sopra la 0.8.0 scaricata da GitHub con dati
  di prova; serve il via di Claudio per usare la chiave di firma, da chiedere prima (almeno dopo F4 e F5).
- **Emulatori.** L'altra sessione usa un secondo emulatore (emulator-5556): ogni comando adb usa
  `-s emulator-5554` (o `ANDROID_SERIAL`); mai `connectedDebugAndroidTest` (disinstalla e gira su tutti i
  dispositivi collegati) né ImportaSpotifyTest (svuota la libreria) né AutoTest (scrive brani, una playlist, preferiti
  e ascolti finti nel database vero e non li toglie: è successo nella verifica della F1): le prove strumentali si
  lanciano con `am instrument -e notClass it.fonoteca.importa.ImportaSpotifyTest,it.fonoteca.auto.AutoTest`. Dove le
  fette chiedono AutoTest (F4, F7, F8 e le altre che toccano lettore, Home o database), si lancia solo dopo aver salvato
  i dati con `exec-out run-as it.fonoteca.prova tar -cf - databases files/datastore shared_prefs` e si rimettono subito
  dopo (app ferma), controllando che la Libreria torni a 2 album scaricati, 0 preferiti, 19 playlist.

## Decisioni

- **Versione di Compose Multiplatform nel modulo comune** 1.13.0-rc01 adesso (runtime, foundation e ui 1.13.0-rc01 dalla F1, material3 1.13.0-rc01 dalla F3, con le coordinate dirette nel catalogo, niente alias compose.* e niente plugin org.jetbrains.compose nel comune). Si passa alla 1.13.0 appena esce, comunque prima di distribuire il programma per Windows. Nell'app restano il BOM 2026.11.01 e le dipendenze Compose dirette.  
  *Perché:* Sul telefono il codice di Compose è sempre quello androidx: le varianti Android di CMP sono gusci vuoti e Gradle prende la versione più alta. Quindi con tutte e due le scelte l'APK resta con Compose 1.13.0 e Material3 1.5.0 come oggi. Con la 1.12.2 però il comune compilerebbe contro Compose 1.12.1 e Material3 1.5.0-alpha22, le cui API sperimentali (il ModalBottomSheet del menu ⋯) sono cambiate prima della 1.5.0: un errore così si vede solo usando l'app. La rc01 ha le API definitive di Compose 1.13.0 e Material3 1.5.0, dà al PC lo stesso Material3 del telefono e porta le correzioni delle risorse. In cambio chiede compileSdk 37.1 (il comune passa a 37.2 come l'app), Kotlin 2.4.20 (siamo a 2.4.21) e minSdk 24 (siamo a 26).
- **Caratteri: risorse Compose o R.font su Android** Su Android resta Font(R.font.x, peso), tramite internal expect fun carattere(file: FileCarattere, peso: FontWeight): Font con un when esaustivo sulle 20 costanti R.font del comune (it.fonoteca.comune.R). I 20 TTF vanno in comune/src/androidMain/res/font, con le risorse Android abilitate nel comune. La stessa cartella entra nel jar del PC, dove carattere() usa androidx.compose.ui.text.platform.Font(resource = 'font/<nome>.ttf', peso). Niente risorse Compose (Res).  
  *Perché:* Il telefono tiene lo stesso caricamento bloccante, la stessa scelta del peso e lo stesso grassetto sintetico di VT323. Caratteri, Temi e il predefinito di LocalTema restano val non @Composable (con Font(Res.font.x) andrebbero ristrutturati). I file esistono in un solo originale. Il when esplicito serve perché R8 con isShrinkResources toglierebbe i font cercati per nome.
- **Driver SQLite su Android e apertura del database** Su Android nessun driver: Room resta in modalità compatibile, con lo SQLite di sistema. In androidMain FonotecaDb.Companion.di(context) usa il builder di oggi carattere per carattere (fonoteca.db, applicationContext, nessuna opzione). BundledSQLiteDriver e setQueryCoroutineContext(Dispatchers.IO) stanno solo nel jvmMain (apriDatabasePc). Niente @ConstructedBy e nessun fallback distruttivo. Si resta su Room 2.8.5: gli esempi delle pagine attuali sono di Room 3 e non vanno copiati.  
  *Perché:* Su Android cambia solo il modulo in cui KSP genera FonotecaDb_Impl: stesso file, stesso identityHash, stesso open helper, stessi thread delle query. Con soli bersagli JVM (android e jvm) il room-compiler 2.8.5 non chiede @ConstructedBy.
- **Transazioni della copia di sicurezza (withTransaction esiste solo su Android)** Nel comune c'è internal expect suspend fun <R> FonotecaDb.inTransazione(blocco: suspend () -> R): R. Su Android è withTransaction(blocco), cioè quello di oggi; sul PC useWriterConnection { it.immediateTransaction { blocco() } }. Copia.esporta e Copia.ripristina restano come sono, con return@inTransazione.  
  *Perché:* Il telefono tiene esattamente lo stesso percorso, già provato da CopiaTest. Il PC ha la sua transazione tutto o niente, provata da CopiaPcTest.
- **Schemi e prove del database** Gli schemi passano in comune/schemas/it.fonoteca.dati.FonotecaDb, in una sola copia, con room { schemaDirectory } nel comune. Le prove strumentali restano nell'app, con gli schemi del comune aggiunti agli asset di androidTest. Le prove nuove del codice comune vanno in comune/src/jvmTest. RotazioneTest passa al comune e il CI aggiunge :suono:test e :comune:jvmTest.  
  *Perché:* MigrationTestHelper legge gli schemi dagli asset del modulo in cui gira, e il plugin Room li copia solo dove è applicato. CaricoTest, DatabaseTest e CopiaTest provano il percorso vero di Android. Le copie JVM provano che il database e le copie del telefono si aprono sul PC.
- **Come si crea il DataStore** Nel comune c'è class Preferenze(private val ds: DataStore<Preferences>), con chiavi, tipi, predefiniti, enumO e ImpostazioniAudio invariati. Su Android il delegato preferencesDataStore(name = 'impostazioni') si sposta tale e quale in androidMain, con una funzione omonima fun Preferenze(context: Context) che lo usa. Sul PC preferenzePc(file) usa PreferenceDataStoreFactory.create su un file .preferences_pb ed è chiamata una sola volta. Non serve nessuna interfaccia ArchivioAspetto: MotoreTemi si sposta così com'è.  
  *Perché:* Il file resta files/datastore/impostazioni.preferences_pb e il DataStore resta uno solo per processo, anche con la seconda Preferenze creata da ServizioFonoteca. Le chiamate Preferenze(this) dell'app restano identiche. Si evitano filesDir.resolve(nome) dell'esempio KMP (sarebbe un altro file e le impostazioni sembrerebbero azzerate) e due DataStore sullo stesso file (IllegalStateException).
- **Interfaccia del lettore** Nel comune (pacchetto it.fonoteca.player) c'è interface Lettore con stato, coda, inAscolto, modoRadio, alCambioBrano e i comandi usati dalle schermate. StatoPlayer, StatoCoda e Ripeti si spostano tali e quali. LocalRiproduzione tiene lo stesso nome ed è tipizzato Lettore?. class Riproduzione : Lettore resta nell'app sopra Media3, senza cambi di logica. collega() resta fuori dall'interfaccia.  
  *Perché:* I 12 file che leggono LocalRiproduzione non cambiano import. Il PC fornirà un LettorePc sopra il motore FFmpeg nella fase 2.
- **Gesto indietro** @Composable expect fun GestoIndietro(attivo: Boolean, alIndietro: () -> Unit), senza valori predefiniti, più l'overload comune GestoIndietro(alIndietro). Su Android è androidx.activity.compose.BackHandler come oggi; sul PC NavigationBackHandler di navigationevent, che risponde a Esc. Va chiamato sempre, mai dentro un if. I due BackHandler di Guscio restano nel guscio del telefono.  
  *Perché:* Sul telefono restano gli stessi punti di registrazione e lo stesso ordine (vince l'ultimo attivo). Non si usano API deprecate o sperimentali: il BackHandler di CMP è deprecato. Sul PC Esc arriva già dalla finestra.
- **Come le schermate ricevono Context e servizi** Le schermate comuni non vedono mai un Context. interface ServiziApp ha db, preferenze, temi, libreria, home, scaricamenti?, account, soundCloud, rete, importatoreSpotify?, cartellaDati e versione (più i due Boolean provvisori accessoYtmDisponibile e importaSpotifyDisponibile, dalla F9 alla F12: vedi i rischi "F9 e F12"). Si fornisce con LocalServizi, il cui predefinito fallisce, e la implementa FonotecaApp con gli stessi lazy di oggi. I membri non hanno valori predefiniti.  
  *Perché:* LocalContext.current.applicationContext as FonotecaApp diventa LocalServizi.current, con gli stessi nomi dei membri. Il compilatore obbliga ogni piattaforma a dichiarare tutto, così nessuna funzione sparisce in silenzio dal telefono.
- **Toast** fun interface Avvisatore { fun avvisa(testo: String) } con LocalAvvisi, il cui predefinito fallisce. Su Android fa Toast.makeText(Activity, testo, Toast.LENGTH_SHORT).show(); si crea una volta in MainActivity.onCreate, fuori da setContent, e si chiama solo dove oggi c'è il Toast (thread principale).  
  *Perché:* Restano lo stesso contesto, la stessa durata e gli stessi testi. Un provider dimenticato si vede subito. Un valore ricreato a ogni ricomposizione farebbe ricomporre tutto l'albero, perché è uno staticCompositionLocalOf.
- **Link e scelta dei file** Link: nelle schermate che si spostano non ce ne sono; gli Intent stanno in Avvisi, Accesso e Aggiornamenti, che restano Android. Se serviranno, si userà LocalUriHandler di Compose. Scelta dei file (copia di sicurezza, zip di Spotify): in questa fase resta nelle parti Android, con il codice di oggi (CreateDocument, OpenDocument, openOutputStream(uri, 'wt')). Per il PC, nelle fasi 2-3, rememberApriFile e rememberSalvaFile expect/actual con FileDialog.  
  *Perché:* Niente astrazioni senza utenti, e la copia di sicurezza del telefono non cambia di una riga.
- **Pezzi solo Android dentro schermate condivise (per esempio Scarica)** Tre canali. (1) Servizi facoltativi in ServiziApp: scaricamenti o importatoreSpotify a null vogliono dire che la funzione non c'è. PulsanteScarica e AvanzamentoScaricamento escono subito; le voci Scarica e Togli dall'archivio e il tasto Importa tutta come playlist non compaiono. (2) Le parti d'interfaccia di una sola piattaforma stanno in PartiPiattaforma, con LocalPartiPiattaforma: le pagine Importa e Accesso e le sezioni Scaricamenti, Libreria con la copia, Aggiornamenti e Schermo spento. (3) I pezzi del guscio del telefono (TarghettaFnt, BarraSchede) restano in Guscio.kt.  
  *Perché:* Sul telefono tutto è presente, quindi aspetto e comportamento non cambiano. Sul PC (Claudio ha deciso: niente scaricamenti) le stesse schermate si costruiscono senza tasti che non fanno niente.
- **Registro (android.util.Log nel codice comune)** object Registro con w(etichetta, testo, errore = null), i e d nel comune, che chiama internal expect fun scriviRegistro. Su Android scrive con android.util.Log e le stesse etichette (Copia, Libreria, Radio, Home, Cerca): Log.w(tag, testo) senza errore, Log.w(tag, testo, errore) con l'errore. Sul PC scrive su System.err.  
  *Perché:* adb logcat -s <etichetta> continua a funzionare. Si usa expect fun e non expect object, che è ancora Beta.
- **Nomi di pacchetti e file** I pacchetti non cambiano. I file interi si spostano con git mv e tengono il nome. I file divisi prendono un nome nuovo nel comune (Navigazione.kt, AzioniBrano.kt, Finestre.kt, Testata.kt, AzioneTesto.kt, Interruttore.kt, Lettore.kt, Diagnostica.kt, Scaricamenti.kt, ServiziAccount.kt, MiniPlayer.kt) o nell'app (LavoroHome.kt, Smistamento.kt, ImpostazioniTelefono.kt). I file di piattaforma si chiamano Nome.android.kt e Nome.jvm.kt. Ogni dichiarazione si toglie dall'app nello stesso commit in cui entra nel comune, mai copiata. Un commit per fetta sul ramo app-pc.  
  *Perché:* Lo stesso nome completo lascia invariati gli import e i riferimenti di WorkManager, del manifest e delle prove. Nomi di file diversi evitano classi XxxKt doppie (Duplicate class). Un doppione dimenticato darebbe in silenzio i valori predefiniti (tema sempre Frequenza, menu che non si apre).
- **Lifecycle, Coil e Reorderable nel comune** Nel comune le stesse coordinate dell'app: androidx.lifecycle 2.11.1 (che ha la variante per il PC), coil-compose 3.6.3, reorderable 3.1.0. coil-network-okhttp e kotlinx-coroutines-swing solo nel jvmMain. Nessuna configurazione dell'ImageLoader nel comune; viewModel() di Cerca resta com'è.  
  *Perché:* Sul telefono nessuna versione cambia. Il PC ha Dispatchers.Main (Swing) per viewModelScope e per Coil.
- **Effetti dei temi sulla copertina** Effetti.kt si divide. Nel comune: CopertinaConEffetti, disegni, durate e testi degli shader. Nell'actual Android, identici a oggi: RenderEffect, RuntimeShader, createChainEffect, asComposeRenderEffect e il sensore, con @RequiresApi e il controllo della versione dentro. Sul PC: BlurEffect di Compose, nessuno shader (il ripiego righeDisturbo), inclinazione ferma.  
  *Perché:* Le classi android.graphics nuove non devono finire nel codice comune, che gira anche su Android 8-12. Il PC si rifinisce nella fase 2.
- **Motori della Home e della radio, libreria** MotoreHome(db: () -> FonotecaDb, file: File) con File(filesDir, 'home.json'); LavoroHome resta nell'app con lo stesso nome completo. CostruttoreRadio riceve db: FonotecaDb non nullo. Libreria riceve accountCollegato: () -> Boolean, obbligatorio.  
  *Perché:* Restano gli stessi percorsi e lo stesso database aperto solo quando serve. WorkManager ritrova i lavori salvati per nome di classe. Un predefinito { false } smetterebbe in silenzio di mandare i mi piace a YouTube Music.
- **Testi visibili** Nella fase 1 nessun testo visibile cambia, nemmeno quelli che parlano del telefono. Le varianti per il PC (Sul telefono, Tocca, scaricati) si decidono nella fase 2. Le scritte con il vecchio nome si correggono a parte, con l'ok di Claudio.  
  *Perché:* La regola è un'app Android identica, e il confronto delle schermate resta pixel per pixel.
- **Ordine delle fette** F1-F3 temi e componenti (rischio basso). F4-F5 dati, con la prova di aggiornamento (rischio alto). F6-F7 tipi del lettore e motori. F8-F12 schermate a gruppi, ognuno con le astrazioni che gli servono. Fra una fetta e l'altra l'app resta compilabile e pubblicabile; main resta la 0.8.1.  
  *Perché:* Ogni file del comune può usare solo ciò che è già nel comune, mai l'app; le dipendenze fra le schermate (Pagine, Home, Libreria, MenuBrano, Schermate) obbligano a quest'ordine.
- **Routine di verifica di ogni fetta** Prima della fetta: si salvano l'elenco delle dipendenze di rilascio, gli APK debug e misura della fetta precedente in prove/fase1/apk e le schermate di riferimento. Dopo la fetta, nell'ordine: gradlew :sorgenti:test :suono:test :pc:test :comune:jvmTest :app:testDebugUnitTest; gradlew :comune:compileKotlinJvm :app:assembleDebug :app:assembleRelease :app:assembleMisura; confronto di :app:dependencies --configuration releaseRuntimeClasspath; emulatore Fonoteca_Redmi12 (API 34). Se la fetta tocca database, impostazioni o file salvati: prova di aggiornamento con adb install -r. Se tocca temi o schermate: confronto pixel per pixel. Per ultimo :app:connectedDebugAndroidTest, che disinstalla la variante di prova (e ImportaSpotifyTest svuota la sua libreria).  
  *Perché:* Così ogni fetta resta compilabile, identica e verificabile da sola.
- **Cosa resta per la fase 2** Guscio del PC, contenitore ServiziPc e LettorePc; StatoNavigazione estratta da Guscio; righe da 52 dp e altri adattamenti come parametri con i valori di oggi come predefiniti; scala degli sfondi per il desktop; testi per il PC; regole pure del lettore (cronologia, radio a fine coda) estratte con prove che fissano il comportamento di oggi; nel pacchetto per Windows le licenze dei caratteri (CARATTERI.txt e OFL-Oxanium.txt, oggi solo in app/src/main/assets/licenze), perché il jar del comune porta i 20 TTF senza i testi che la clausola 2 della SIL OFL 1.1 chiede in ogni copia distribuita.  
  *Perché:* Toccano il telefono o decidono cose del PC: meglio farle con il guscio del PC davanti.

## Le fette

| Fetta | Cosa | Rischio | Dipende da |
|---|---|---|---|
| F1 | Compose nel modulo comune e primi pezzi dei temi | basso | - |
| F2 | Caratteri e modello dei temi | medio | F1 |
| F3 | Componenti di base | basso | F2 |
| F4 | Database e copia di sicurezza | alto | F1 |
| F5 | Impostazioni salvate e motore dei temi | alto | F1, F4 |
| F6 | Lettore, navigazione e azioni sul brano | basso | F1, F4 |
| F7 | Motori della radio e della Home | medio | F4 |
| F8 | Servizi dell'app, elenchi, menu del brano e pagine di album, artista e playlist | medio | F3, F5, F6, F7 |
| F9 | Home e Libreria | medio | F8 |
| F10 | Cerca | medio | F8 |
| F11 | Lettore a schermo intero e pagine del lettore | medio | F8, F9 |
| F12 | Impostazioni, smistamento delle pagine e radice del tema | medio | F9, F10, F11 |

### F1. Compose nel modulo comune e primi pezzi dei temi

**Obiettivo.** Portare Compose Multiplatform 1.13.0-rc01 nel modulo comune e spostarci i pezzi dei temi senza dipendenze: IdTema (estratto da Tema.kt), Rotazione, Forme e Icone. RotazioneTest diventa una prova del comune. Si verifica che la catena di compilazione regga (Compose nel comune, compileSdk 37.2) senza toccare niente di visibile.

**File da spostare.**

- enum IdTema da app/src/main/java/it/fonoteca/ui/tema/Tema.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/IdTema.kt (costanti, ordine, nomi e descrizioni invariati: i nomi sono salvati nel DataStore e l'ordine decide le rotazioni)
- app/src/main/java/it/fonoteca/ui/tema/Rotazione.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/Rotazione.kt
- app/src/main/java/it/fonoteca/ui/tema/Forme.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/Forme.kt
- app/src/main/java/it/fonoteca/ui/tema/Icone.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/Icone.kt
- app/src/test/java/it/fonoteca/ui/tema/RotazioneTest.kt -> comune/src/jvmTest/kotlin/it/fonoteca/ui/tema/RotazioneTest.kt

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/ui/tema/IdTema.kt

**Astrazioni.**

- Nessuna: spostamenti tali e quali con git mv, stesso pacchetto it.fonoteca.ui.tema. RotazioneTest usa solo membri pubblici di Rotazione (allApertura, nelTempo, alCambioBrano)

**Modifiche alla build.**

- gradle/libs.versions.toml: versione composeMultiplatform = 1.13.0-rc01; librerie cmp-runtime (org.jetbrains.compose.runtime:runtime), cmp-foundation (org.jetbrains.compose.foundation:foundation) e cmp-ui (org.jetbrains.compose.ui:ui). Material3 arriva nella F3
- comune/build.gradle.kts: plugin kotlin-compose (org.jetbrains.kotlin.plugin.compose 2.4.21, opzioni predefinite come nell'app); nel blocco android compileSdk { version = release(37) { minorApiLevel = 2 } } al posto di compileSdk = 36; commonMain.dependencies con api di cmp-runtime, cmp-foundation e cmp-ui; jvmTest.dependencies con junit; task jvmTest con lo stesso testLogging degli altri moduli
- Niente plugin org.jetbrains.compose nel comune (servirà al modulo pc per l'installatore) e niente alias compose.*
- Nel comando delle prove di .github/workflows/controllo-librerie.yml (riga 44) e di rilascio.yml (riga 96) si aggiungono :suono:test e :comune:jvmTest
- app/build.gradle.kts riceve solo il vincolo strictly 1.0.1 su androidx.graphics:graphics-shapes (lo chiede il foundation di Compose Multiplatform); il BOM 2026.11.01 e le dipendenze Compose dirette restano e decidono le versioni nell'APK

**Modifiche all'app.**

- Tema.kt perde solo l'enum IdTema; il resto resta nell'app fino alla F2
- Preferenze, MotoreTemi, Effetti, Aspetto e Impostazioni leggono IdTema, Rotazione, Forme e Icone dal comune con gli stessi import (stesso pacchetto); nessuna riga di logica o d'interfaccia cambia

**Verifiche.**

- Prima di iniziare (procedura che vale per tutte le fette): salvare gradlew :app:dependencies --configuration releaseRuntimeClasspath in prove/fase1/dipendenze-prima.txt e gli APK debug e misura della versione di partenza in prove/fase1/apk/
- Preparare le schermate di riferimento sull'emulatore Fonoteca_Redmi12 (API 34), in queste condizioni: barra di sistema in modalità demo (adb shell settings put global sysui_demo_allowed 1, poi i comandi demo per orologio alle 12:00, batteria piena, niente notifiche), dati di prova fissi, Riduci animazioni acceso, modalità aereo con la Home già salvata e le copertine già in cache, tema fisso Cromo, poi Segnale, poi Frequenza
- Schermate da catturare in ogni tema: Home, Libreria Generale e Playlist, una playlist propria, la pagina di un album, il player in pausa, Coda, Testo, Audio, Timer, Impostazioni in alto, a metà e in fondo, Aspetto, il menu ⋯ aperto, la finestra Nuova playlist; con adb exec-out screencap -p, nella variante di prova e nella misura (R8)
- Prove: gradlew :sorgenti:test :suono:test :pc:test :comune:jvmTest :app:testDebugUnitTest tutte verdi. RotazioneTest passa 8/8 in :comune:jvmTest, :app:testDebugUnitTest ne ha 8 in meno, il totale non cambia
- Compilazioni: gradlew :comune:compileKotlinJvm :app:assembleDebug :app:assembleRelease :app:assembleMisura
- Dipendenze, confronto con l'elenco di prima: compose ui, foundation e runtime 1.13.0, material3 1.5.0, activity 1.13.0, lifecycle 2.11.1 e coil 3.6.3 restano uguali. Possono comparire solo i gusci org.jetbrains.compose.* senza codice e, al massimo, navigationevent-compose 1.1.1
- Schermate di nuovo, nelle stesse condizioni, in prova e in misura: differenza di 0 pixel con uno script di confronto (Pillow, ImageChops.difference)
- Emulatore: rotazione A ogni apertura per tre aperture e rotazione Secondo l'ora con un tema per fascia danno gli stessi temi della versione di partenza
- Alla fine (vale per tutte le fette): APK debug e misura della fetta in prove/fase1/apk/ per la prova di aggiornamento delle fette successive; un commit sul ramo app-pc


### F2. Caratteri e modello dei temi

**Obiettivo.** Spostare nel comune i 20 caratteri incorporati e il modello dei temi: Caratteri, ColoriTema, CaratteriTema, Tema, Temi, LocalTema, LocalLivelloAudio e LocalAnimazioniRidotte. Su Android Font(R.font.x) resta identico; sul PC i file si leggono dal classpath.

**File da spostare.**

- app/src/main/res/font/*.ttf, 20 file (archivo_400-700, chakra_petch_400-700, jetbrains_mono_400, 500 e 700, oxanium_500, 700 e 800, plex_condensed_400-700, silkscreen_400, vt323_400) -> comune/src/androidMain/res/font/ con gli stessi nomi
- app/src/main/java/it/fonoteca/ui/tema/Caratteri.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/Caratteri.kt (le 7 FontFamily scritte con carattere(...), gli stessi 20 abbinamenti fra file e peso)
- app/src/main/java/it/fonoteca/ui/tema/Tema.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/Tema.kt (tale e quale)

**File nuovi.**

- comune/src/androidMain/kotlin/it/fonoteca/ui/tema/Caratteri.android.kt
- comune/src/jvmMain/kotlin/it/fonoteca/ui/tema/Caratteri.jvm.kt
- comune/src/jvmTest/kotlin/it/fonoteca/ui/tema/CaratteriPcTest.kt

**Astrazioni.**

- internal enum class FileCarattere con 20 voci, da OXANIUM_500 a JETBRAINS_MONO_700; il nome del file è name.lowercase()
- internal expect fun carattere(file: FileCarattere, peso: FontWeight): Font
- actual per Android: Font(when (file) { OXANIUM_500 -> R.font.oxanium_500 ... }, peso) con R = it.fonoteca.comune.R. Il when è esaustivo (il compilatore segnala una voce mancante); niente getIdentifier né riflessione
- actual per il PC: androidx.compose.ui.text.platform.Font(resource = 'font/' + file.name.lowercase() + '.ttf', weight = peso)
- Caratteri e Temi restano oggetti con val non @Composable

**Modifiche alla build.**

- comune: nel blocco android androidResources { enable = true }, che crea la classe R it.fonoteca.comune.R
- comune: kotlin.sourceSets.jvmMain { resources.srcDir('src/androidMain/res') }, così i TTF entrano nel jar come font/<nome>.ttf e i file restano in un solo originale per i due bersagli
- app: nessuna; la cartella res/font si svuota

**Modifiche all'app.**

- Nessun file Kotlin da toccare: MainActivity, Impostazioni.kt (riga 314, Caratteri.jetbrainsMono) e tutte le schermate leggono Temi, LocalTema e Caratteri dallo stesso pacchetto, ora nel comune
- assets/licenze resta nell'app e accompagna i font nell'APK; sul PC i TTF entrano nel jar senza licenze, che vanno aggiunte al pacchetto per Windows (vedi Cosa resta per la fase 2)

**Verifiche.**

- Prove come nella F1, più CaratteriPcTest (jvmTest): per ognuno dei 20 FileCarattere esiste font/<nome>.ttf nel classpath del bersaglio jvm
- Compilazioni come nella F1; elenco delle dipendenze invariato
- APK di rilascio e di misura: 20 file .ttf con le stesse dimensioni di prima, controllati con unzip -lv (R8 può accorciare i percorsi delle risorse, quindi si contano e si confrontano le dimensioni)
- Schermate con la procedura della F1, in prova e in misura: 0 pixel di differenza. Contano soprattutto Aspetto con le tre anteprime, i numeri BTY nella Libreria (Silkscreen, VT323, JetBrains Mono), linguette ed etichette di Segnale (VT323 con il grassetto sintetico), i tempi del player e le Impostazioni (Archivo, Chakra Petch)
- Avvio a freddo con adb shell am start -W -n it.fonoteca.prova/it.fonoteca.MainActivity: TotalTime simile a prima (Font da R.font resta bloccante)


### F3. Componenti di base

**Obiettivo.** Spostare i componenti nello stile del tema che non hanno nulla di Android: Componenti.kt, Sfondi.kt, Finestra e Bottone degli avvisi, Testata, StatoVuoto, Scheda, Pagina, AzioneTesto e Interruttore.

**File da spostare.**

- app/src/main/java/it/fonoteca/ui/tema/Componenti.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/Componenti.kt
- app/src/main/java/it/fonoteca/ui/tema/Sfondi.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/Sfondi.kt (misure in pixel invariate)
- Finestra e Bottone da app/src/main/java/it/fonoteca/ui/Avvisi.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/Finestre.kt (da private a pubbliche, stesso corpo)
- enum Scheda, enum Pagina, le due Testata e StatoVuoto da app/src/main/java/it/fonoteca/ui/Guscio.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/Testata.kt
- AzioneTesto da app/src/main/java/it/fonoteca/ui/player/Coda.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/player/AzioneTesto.kt
- Interruttore da app/src/main/java/it/fonoteca/ui/schermate/Aspetto.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/schermate/Interruttore.kt

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/ui/Finestre.kt
- comune/src/commonMain/kotlin/it/fonoteca/ui/Testata.kt
- comune/src/commonMain/kotlin/it/fonoteca/ui/player/AzioneTesto.kt
- comune/src/commonMain/kotlin/it/fonoteca/ui/schermate/Interruttore.kt

**Astrazioni.**

- Nessuna. Finestra(chiudi, contenuto: @Composable ColumnScope.() -> Unit) e Bottone(testo, principale = false, alTocco) diventano pubbliche; il Dialog è quello comune di Compose, su Android lo stesso di oggi

**Modifiche alla build.**

- gradle/libs.versions.toml: versione composeMultiplatformMaterial3 = 1.13.0-rc01 e libreria cmp-material3 (org.jetbrains.compose.material3:material3); comune/build.gradle.kts: api di cmp-material3 in commonMain.dependencies. Il vincolo su graphics-shapes nell'app c'è già dalla F1

**Modifiche all'app.**

- Avvisi.kt, Guscio.kt, Coda.kt e Aspetto.kt perdono le dichiarazioni spostate nello stesso commit. I nomi dei file nuovi sono diversi, quindi non nascono classi AvvisiKt o GuscioKt doppie
- Import invariati: i pacchetti restano it.fonoteca.ui, it.fonoteca.ui.player e it.fonoteca.ui.schermate; Scheda e Pagina salvate con rememberSaveable hanno lo stesso nome completo

**Verifiche.**

- Prove e compilazioni come nella F1; elenco delle dipendenze invariato
- Schermate con la procedura della F1, in prova e in misura: 0 pixel di differenza su pannelli, pulsanti, tasti icona e play, titoli televideo, testate, Coda vuota e Cerca vuota (StatoVuoto), interruttori delle Impostazioni e di Aspetto, sfondi fermi dei tre temi
- Finestre: avviso di aggiornamento con il finto rilascio della versione di prova (adb reverse tcp:8099 tcp:8099 e latest.json servito dal PC) e guida della batteria aperta dalle Impostazioni. Stesso aspetto; Più tardi e Ho finito chiudono
- Con le animazioni accese, controllo a occhio: le gocce di Cromo, lo statico e la fascia di luce di Segnale e le onde di Frequenza si muovono con la musica


### F4. Database e copia di sicurezza

**Obiettivo.** Spostare nel comune il database Room (entità, DAO, FonotecaDb, schemi), le conversioni, il generatore dei brani di prova, la copia di sicurezza e le operazioni sulla libreria. Restano lo stesso file fonoteca.db, lo stesso schema e la stessa apertura su Android. Si aggiunge il Registro comune.

**File da spostare.**

- app/schemas/it.fonoteca.dati.FonotecaDb/1.json, 2.json, 3.json e 4.json -> comune/schemas/it.fonoteca.dati.FonotecaDb/ (senza toccarli)
- app/src/main/java/it/fonoteca/dati/Entita.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/Entita.kt (git mv, nessuna riformattazione: tabelle, colonne, DEFAULT, indici e chiavi formano l'identityHash)
- app/src/main/java/it/fonoteca/dati/Dao.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/Dao.kt (tutti suspend o Flow, ammessi dal room-compiler per il bersaglio jvm)
- app/src/main/java/it/fonoteca/dati/Conversioni.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/Conversioni.kt
- app/src/main/java/it/fonoteca/dati/GeneratoreBrani.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/GeneratoreBrani.kt
- app/src/main/java/it/fonoteca/dati/Database.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/Database.kt: stesso @Database, version 4, autoMigrations 1→2, 2→3, 3→4 e nove DAO; il companion object resta vuoto e di(context) passa in androidMain
- app/src/main/java/it/fonoteca/dati/Copia.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/Copia.kt: withTransaction diventa inTransazione e android.util.Log.w diventa Registro.w; FORMATO fonoteca-copia, VERSIONE 1, nomi dei campi e testi invariati
- app/src/main/java/it/fonoteca/dati/Libreria.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/Libreria.kt: Account diventa un parametro e Log.w diventa Registro.w; origine fonteca delle playlist e 'Nuova playlist' invariati

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/Registro.kt
- comune/src/androidMain/kotlin/it/fonoteca/Registro.android.kt
- comune/src/jvmMain/kotlin/it/fonoteca/Registro.jvm.kt
- comune/src/androidMain/kotlin/it/fonoteca/dati/Database.android.kt (FonotecaDb.Companion.di e inTransazione con withTransaction)
- comune/src/jvmMain/kotlin/it/fonoteca/dati/Database.jvm.kt (apriDatabasePc e inTransazione con useWriterConnection)
- comune/src/jvmTest/kotlin/it/fonoteca/dati/DatabasePcTest.kt: numeri BTY con 50 archiviazioni insieme, numero tolto mai riusato, cascata delle playlist, coda salvata, apertura di una copia vera di fonoteca.db
- comune/src/jvmTest/kotlin/it/fonoteca/dati/CopiaPcTest.kt: andata e ritorno della copia, libreria non vuota, file rovinato o incoerente che non tocca niente

**Astrazioni.**

- object Registro { fun w(etichetta: String, testo: String, errore: Throwable? = null); fun i(etichetta: String, testo: String); fun d(etichetta: String, testo: String) }, che chiama internal expect fun scriviRegistro(livello: LivelloRegistro, etichetta: String, testo: String, errore: Throwable?). Su Android android.util.Log.w/i/d con le stesse etichette (Log.w(tag, testo) senza errore, Log.w(tag, testo, errore) con l'errore); sul PC una riga su System.err con la traccia
- fun FonotecaDb.Companion.di(context: Context): FonotecaDb in androidMain, con il corpo di oggi: @Volatile istanza e synchronized(FonotecaDb), poi Room.databaseBuilder(context.applicationContext, FonotecaDb::class.java, 'fonoteca.db').build(). Niente setDriver, setQueryCoroutineContext o fallback
- fun apriDatabasePc(file: File): FonotecaDb in jvmMain: Room.databaseBuilder<FonotecaDb>(name = file.absolutePath).setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build(), da chiamare una sola volta
- internal expect suspend fun <R> FonotecaDb.inTransazione(blocco: suspend () -> R): R. Su Android withTransaction(blocco); sul PC useWriterConnection { it.immediateTransaction { blocco() } }
- class Libreria(db: FonotecaDb, ambito: CoroutineScope, accountCollegato: () -> Boolean), senza valore predefinito
- Niente @ConstructedBy: il room-compiler 2.8.5 non lo chiede con soli bersagli android e jvm

**Modifiche alla build.**

- gradle/libs.versions.toml: versione sqlite = 2.6.2 (quella richiesta da Room 2.8.5) e libreria sqlite-bundled (androidx.sqlite:sqlite-bundled)
- comune/build.gradle.kts: plugin kotlin-serialization, ksp e room; room { schemaDirectory('$projectDir/schemas') }
- Dipendenze del comune: commonMain con api(project(':sorgenti')), api(libs.room.runtime), api(libs.kotlinx.coroutines.core) e implementation(libs.kotlinx.serialization.json); jvmMain con implementation(sqlite-bundled); jvmTest con kotlinx-coroutines-test; nel blocco dependencies add('kspAndroid', libs.room.compiler) e add('kspJvm', libs.room.compiler)
- app/build.gradle.kts: si tolgono i plugin ksp e room, il blocco room {}, ksp(libs.room.compiler) e room-ktx (vuoto dalla 2.7); restano room-runtime e, per androidTest, room-testing
- app/build.gradle.kts: gli schemi del comune vanno negli asset delle prove con androidComponents { onVariants { v -> v.androidTest?.sources?.assets?.addStaticSourceDirectory(rootProject.file('comune/schemas').path) } }

**Modifiche all'app.**

- FonotecaApp: import it.fonoteca.dati.di; FonotecaDb.di(this) resta uguale e pigro (SeminaAllAvvio lo usa prima di onCreate)
- FonotecaApp: libreria = Libreria(db, ambito) { it.fonoteca.account.Account.stato.value.collegato }
- Prove androidTest (DatabaseTest, CopiaTest, CaricoTest, AutoTest, ImportaSpotifyTest) e variante misura (Semina, SeminaAllAvvio, SeminaAscolti) invariate: pacchetti e nomi uguali

**Verifiche.**

- Subito dopo la prima compilazione: git status pulito su comune/schemas, con 4.json identico (identityHash 9e37a5ed1aa6f7b583d608c27fbdaa78); il controllo del plugin Room fra gli schemi di kspAndroid e kspJvm non segnala differenze
- Prove come nella F1, più DatabasePcTest e CopiaPcTest con il driver incluso. In DatabasePcTest anche una copia di fonoteca.db (con i file -wal e -shm) presa dall'emulatore con la versione di partenza si apre con apriDatabasePc: Room la accetta e i conteggi coincidono. Le stesse prove devono passare anche sul CI Linux
- Compilazioni come nella F1. Dipendenze: room 2.8.5 invariato, nessun SQLite nuovo sul telefono, sqlite-bundled solo nel bersaglio jvm
- Prova di aggiornamento con la variante di prova: installare l'APK della fetta precedente e creare dati veri (3 preferiti, un album preferito, una playlist riordinata di 4 brani, 2 brani scaricati con BTY 0001 e 0002, qualche ascolto, una coda di 6 brani ferma a metà del terzo); poi Impostazioni > Salva una copia
- Installare sopra la nuova con adb install -r. Tutto c'è, la coda riparte ferma sullo stesso punto e una nuova copia è uguale alla prima tranne creataIl
- Prova di aggiornamento in R8: misura della fetta precedente con i 2000 brani di SeminaAllAvvio, poi la nuova sopra: Libreria, Scaricati e un album scaricato si aprono
- Emulatore, dopo le prove di aggiornamento: gradlew :app:connectedDebugAndroidTest (CaricoTest con le migrazioni 1→2, 2→3 e 3→4 lette dagli schemi del comune, DatabaseTest, CopiaTest 4/4, AccountTest, ControlloApkTest, AutoTest, ImportaSpotifyTest)
- Registro: dopo il ripristino di un file incoerente adb logcat -s Copia mostra la stessa riga di prima


### F5. Impostazioni salvate e motore dei temi

**Obiettivo.** Spostare nel comune Preferenze (DataStore 'impostazioni') e MotoreTemi. Su Android restano lo stesso file e un solo DataStore; sul PC c'è una fabbrica da chiamare una volta.

**File da spostare.**

- app/src/main/java/it/fonoteca/dati/Preferenze.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/Preferenze.kt: class Preferenze(private val ds: DataStore<Preferences>); chiavi, tipi, predefiniti, enumO e ImpostazioniAudio invariati
- app/src/main/java/it/fonoteca/ui/tema/MotoreTemi.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/MotoreTemi.kt (tale e quale)

**File nuovi.**

- comune/src/androidMain/kotlin/it/fonoteca/dati/Preferenze.android.kt
- comune/src/jvmMain/kotlin/it/fonoteca/dati/Preferenze.jvm.kt
- comune/src/jvmTest/kotlin/it/fonoteca/dati/PreferenzeTest.kt

**Astrazioni.**

- androidMain: private val Context.archivioPreferenze by preferencesDataStore(name = 'impostazioni'), spostato tale e quale, e fun Preferenze(context: Context): Preferenze = Preferenze(context.applicationContext.archivioPreferenze)
- Su Android il file resta files/datastore/impostazioni.preferences_pb e il DataStore resta uno solo per processo, anche con la seconda Preferenze di ServizioFonoteca
- jvmMain: fun preferenzePc(file: File): Preferenze = Preferenze(PreferenceDataStoreFactory.create(produceFile = { file })), con un file .preferences_pb; il contenitore del PC la chiama una sola volta
- Nessuna interfaccia ArchivioAspetto: con Preferenze nel comune, MotoreTemi si sposta così com'è

**Modifiche alla build.**

- gradle/libs.versions.toml: libreria datastore-preferences-core (androidx.datastore:datastore-preferences-core, versione datastore 1.3.0)
- comune: commonMain api(libs.datastore.preferences.core); androidMain implementation(libs.datastore.preferences), da cui viene il delegato
- app invariata (tiene datastore-preferences)

**Modifiche all'app.**

- Nessuna riga: Preferenze(this) in FonotecaApp e it.fonoteca.dati.Preferenze(this@ServizioFonoteca) chiamano la funzione omonima del comune; MotoreTemi(preferenze, ambito), MainActivity, Pagine e Impostazioni restano uguali

**Verifiche.**

- PreferenzeTest (jvmTest): un DataStore di prova scrive i valori con le chiavi di oggi; poi il suo scope si cancella e il file si riapre con Preferenze, che li rilegge giusti. Le chiavi: aspetto_modo, aspetto_tema_fisso, aspetto_in_rotazione, aspetto_tipo_rotazione, le quattro aspetto_fascia_*, aspetto_riduci_animazioni, aspetto_aperture, aspetto_ultimo_tema, le sei audio_*, scaricamenti_solo_wifi, coda_modo_radio, coda_indice, coda_posizione_ms, spotify_ascolti_fino_a
- PreferenzeTest controlla anche che i nomi sconosciuti tornino ai predefiniti, che contaApertura restituisca le aperture di prima e che si legga un impostazioni.preferences_pb vero copiato dall'emulatore
- Prove e compilazioni come nella F1; dipendenze: datastore 1.3.0 invariato
- Prova di aggiornamento, prima con la variante di prova e poi con la misura, partendo da impostazioni non predefinite: rotazione Secondo l'ora con Segnale escluso e un tema per fascia, Riduci animazioni acceso, equalizzatore con un preset e poi una banda a mano, volume uniforme spento, compressione accesa, dissolvenza 6 s, Solo con il Wi-Fi, radio Scoperte, coda a metà
- Dopo adb install -r: Impostazioni, Aspetto, Audio e Coda mostrano le stesse scelte, il tema è quello della fascia e la coda riparte dal punto
- Fine della coda con la radio accesa (passa dalla seconda Preferenze di ServizioFonoteca): i brani nuovi arrivano e l'app non si chiude per DataStore multipli
- Rotazione A ogni apertura: il contatore continua e dà lo stesso tema che avrebbe dato la versione di partenza
- Emulatore: connectedDebugAndroidTest dopo le prove di aggiornamento


### F6. Lettore, navigazione e azioni sul brano

**Obiettivo.** Mettere nel comune i tipi che quasi tutte le schermate usano: l'interfaccia Lettore con StatoPlayer, StatoCoda, Ripeti e LocalRiproduzione; Destinazione, Navigazione e LocalNavigazione; AzioniBrano e LocalAzioniBrano; Diagnostica.

**File da spostare.**

- StatoPlayer, StatoCoda, Ripeti e LocalRiproduzione da app/src/main/java/it/fonoteca/player/Riproduzione.kt -> comune/src/commonMain/kotlin/it/fonoteca/player/Lettore.kt
- Destinazione, Navigazione e LocalNavigazione da app/src/main/java/it/fonoteca/ui/pagine/Pagine.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/pagine/Navigazione.kt
- AzioniBrano e LocalAzioniBrano da app/src/main/java/it/fonoteca/ui/libreria/MenuBrano.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/libreria/AzioniBrano.kt (il predefinito AzioniBrano({}, {}) non cambia)
- object Diagnostica da app/src/main/java/it/fonoteca/aggiornamenti/Aggiornamenti.kt -> comune/src/commonMain/kotlin/it/fonoteca/aggiornamenti/Diagnostica.kt

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/player/Lettore.kt
- comune/src/commonMain/kotlin/it/fonoteca/ui/pagine/Navigazione.kt
- comune/src/commonMain/kotlin/it/fonoteca/ui/libreria/AzioniBrano.kt
- comune/src/commonMain/kotlin/it/fonoteca/aggiornamenti/Diagnostica.kt

**Astrazioni.**

- interface Lettore (pacchetto it.fonoteca.player), stati: val stato: StateFlow<StatoPlayer>, val coda: StateFlow<StatoCoda>, val inAscolto: StateFlow<String?>, val modoRadio: Flow<ModoRadio>, val alCambioBrano: MutableList<(Brano?) -> Unit>
- interface Lettore, comandi: fun suona(brani: List<Brano>, indice: Int = 0); playPausa(); successivo(); precedente(); vaiA(ms: Long); vaiAlBrano(indice: Int); suonaDopo(b: Brano); aggiungiInCoda(b: Brano); aggiungiInCoda(brani: List<Brano>); avviaRadio(b: Brano, m: ModoRadio); togliSuggerimenti(); cambiaModoRadio(m: ModoRadio); togli(indice: Int); sposta(da: Int, a: Int); casuale(); cambiaRipeti(); mescolaIlResto(); svuota()
- Nel KDoc di Lettore: i comandi si danno dal thread principale e gli indici si riferiscono a StatoCoda.brani
- val LocalRiproduzione = staticCompositionLocalOf<Lettore?> { null }, stesso nome e stesso pacchetto
- collega() resta solo in Riproduzione: MainActivity la chiama sul tipo concreto app.riproduzione

**Modifiche alla build.**

- Nessuna

**Modifiche all'app.**

- Riproduzione.kt: class Riproduzione(context, ambito, db, preferenze) : Lettore, con override su ogni membro; suona(brani, indice) perde il predefinito, che arriva dall'interfaccia. Nessun cambio di logica
- Cerca.kt riga 525: private var riproduzioneCorrente: it.fonoteca.player.Lettore?
- Pagine.kt, MenuBrano.kt e Aggiornamenti.kt perdono le dichiarazioni spostate; gli import di Guscio, schermate, Avvisi, ServizioFonoteca e Cerca restano gli stessi

**Verifiche.**

- Prove e compilazioni come nella F1
- Emulatore, in prova e in misura: suonare da Home, Libreria, album e Cerca; play e pausa dal mini player; successivo; precedente (oltre 3 s riparte da capo); barra trascinata e toccata; casuale; ripeti NO, TUTTO, UNO
- Coda: salto, togli, sposta, Mescola, Svuota, Togli i suggerimenti, cambio di modo della radio. Menu ⋯: Suona dopo, Aggiungi in coda, Radio da questo brano
- Nelle liste il brano in ascolto ha il titolo colorato e le tre barre; il tema A ogni brano cambia una volta per ogni brano diverso; notifica e cuffie comandano il lettore come prima
- Emulatore: connectedDebugAndroidTest, AutoTest compreso


### F7. Motori della radio e della Home

**Obiettivo.** Spostare nel comune CostruttoreRadio e MotoreHome, con la Home salvata in home.json. Il lavoro giornaliero LavoroHome resta nell'app con lo stesso nome completo.

**File da spostare.**

- app/src/main/java/it/fonoteca/player/CostruttoreRadio.kt -> comune/src/commonMain/kotlin/it/fonoteca/player/CostruttoreRadio.kt: db: FonotecaDb non nullo al posto di app: FonotecaApp? = null; Log.w diventa Registro.w('Radio', ...); QUANTI = 25 invariato; il ricorso alla conversione dei brani scaricati diventa it.brano()
- app/src/main/java/it/fonoteca/home/MotoreHome.kt -> comune/src/commonMain/kotlin/it/fonoteca/home/MotoreHome.kt: Raccolta, ContenutoHome, BranoAscoltato.brano(), ProblemaHome e MotoreHome; costruttore MotoreHome(db: () -> FonotecaDb, file: File); Log.w diventa Registro.w('Home', ...)
- class LavoroHome da app/src/main/java/it/fonoteca/home/MotoreHome.kt -> app/src/main/java/it/fonoteca/home/LavoroHome.kt (stesso pacchetto e stesso nome: WorkManager ritrova il lavoro 'home' già in coda)
- BranoArchiviato.brano() da app/src/main/java/it/fonoteca/ui/libreria/Libreria.kt -> comune/src/commonMain/kotlin/it/fonoteca/dati/Conversioni.kt (stessi campi, fonte ricavata dal prefisso, senza albumId)

**File nuovi.**

- app/src/main/java/it/fonoteca/home/LavoroHome.kt
- comune/src/jvmTest/kotlin/it/fonoteca/player/CostruttoreRadioTest.kt: modo Dai preferiti senza rete (solo preferiti e scaricati con file, non quelli già in coda, al massimo 25); modo Spenta vuoto
- comune/src/jvmTest/kotlin/it/fonoteca/home/MotoreHomeTest.kt: salvata() legge un home.json, anche con campi sconosciuti; riletto e riscritto con la serializzazione di MotoreHome dà lo stesso testo
- comune/src/jvmTest/resources/home.json: scritto a mano con brani inventati, non preso dall'emulatore (la Home della variante di prova contiene i brani veri di YouTube Music). Il confronto con il home.json scritto davvero dalla 0.8.x è affidato alla prova di aggiornamento sull'emulatore (Verifiche)

**Astrazioni.**

- MotoreHome(db: () -> FonotecaDb, file: File): il database si apre solo quando serve, come oggi. Android passa { db } e File(filesDir, 'home.json'), lo stesso percorso
- CostruttoreRadio.brani(seme: Brano, presenti: List<Brano>, modo: ModoRadio, db: FonotecaDb)

**Modifiche alla build.**

- Nessuna

**Modifiche all'app.**

- FonotecaApp: val home by lazy { it.fonoteca.home.MotoreHome({ db }, java.io.File(filesDir, 'home.json')) }
- Riproduzione.cambiaModoRadio: CostruttoreRadio.brani(seme, presenti, m, db). ServizioFonoteca.radioSeServe: CostruttoreRadio.brani(seme, presenti, modo, (application as FonotecaApp).db)
- ui/home/Home.kt: l'import con alias diventa it.fonoteca.dati.brano as branoArchiviato al posto di it.fonoteca.ui.libreria.brano. Libreria.kt (ui) perde la funzione spostata e la trova con import it.fonoteca.dati.*
- AlberoAuto, ImportaSpotify e SeminaAscolti invariati: it.fonoteca.home.brano e app.home hanno gli stessi nomi

**Verifiche.**

- Prove come nella F1, più CostruttoreRadioTest e MotoreHomeTest
- Compilazioni come nella F1
- Prova di aggiornamento: con l'APK della fetta precedente aprire la Home online, che salva home.json; installare la nuova con adb install -r e mettere la modalità aereo: c'è la Home dell'ultima volta con SEI OFFLINE
- WorkManager: adb shell am broadcast -a androidx.work.diagnostics.REQUEST_DIAGNOSTICS -p it.fonoteca.prova e poi adb logcat. Il lavoro periodico home c'è ancora con la classe it.fonoteca.home.LavoroHome, anche dopo un riavvio dell'emulatore
- Radio, con poche richieste a YouTube (il 26/11 ha bloccato la rete di casa per troppe ricerche): Radio da questo brano nei modi Genere, Artista, Scoperte e Dai preferiti, e una coda portata fino alla fine con la radio accesa
- Emulatore: connectedDebugAndroidTest; AutoTest legge la Home salvata


### F8. Servizi dell'app, elenchi, menu del brano e pagine di album, artista e playlist

**Obiettivo.** Dare alle schermate comuni i servizi senza Context (ServiziApp), gli avvisi brevi senza Toast e gli scaricamenti dietro un'interfaccia. Spostare Schermate.kt (righe dei brani, copertine, linguette), MenuBrano.kt (menu ⋯, scelta della playlist, finestre) e le pagine di album, artista e playlist.

**File da spostare.**

- app/src/main/java/it/fonoteca/ui/schermate/Schermate.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/schermate/Schermate.kt: il Toast diventa LocalAvvisi; si tolgono gli import inutili (FonotecaApp, BranoArchiviato, BranoEntita, Scheda, StatoVuoto, Testata, LocalContext)
- app/src/main/java/it/fonoteca/ui/libreria/MenuBrano.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/libreria/MenuBrano.kt: LocalContext e FonotecaApp diventano LocalServizi, i 5 Toast diventano LocalAvvisi, Archivio diventa servizi.scaricamenti
- app/src/main/java/it/fonoteca/ui/pagine/Pagine.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/pagine/Pagine.kt: Intestazione, PaginaAlbumVista, PaginaArtistaVista, FilaAlbum, PaginaPlaylistVista, AzioniAlbum, AvanzamentoScaricamento e PulsanteScarica; le tre pagine diventano pubbliche
- PaginaDestinazione e Caricamento da Pagine.kt -> app/src/main/java/it/fonoteca/ui/pagine/Smistamento.kt: restano nell'app finché tutte le loro destinazioni non sono comuni (F12)
- enum StatoLavoro da app/src/main/java/it/fonoteca/archivio/Archivio.kt -> comune/src/commonMain/kotlin/it/fonoteca/archivio/Scaricamenti.kt

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/ServiziApp.kt
- comune/src/commonMain/kotlin/it/fonoteca/ui/Avvisatore.kt
- comune/src/commonMain/kotlin/it/fonoteca/archivio/Scaricamenti.kt
- app/src/main/java/it/fonoteca/archivio/ScaricamentiAndroid.kt
- app/src/main/java/it/fonoteca/ui/pagine/Smistamento.kt

**Astrazioni.**

- interface ServiziApp (pacchetto it.fonoteca): val db: FonotecaDb; val preferenze: Preferenze; val temi: MotoreTemi; val libreria: Libreria; val home: MotoreHome; val scaricamenti: Scaricamenti?, dove null indica una piattaforma senza scaricamenti. Nessun membro ha un valore predefinito
- val LocalServizi = staticCompositionLocalOf<ServiziApp> { error('ServiziApp non fornito') }
- fun interface Avvisatore { fun avvisa(testo: String) } e val LocalAvvisi = staticCompositionLocalOf<Avvisatore> { error('LocalAvvisi non fornito') }
- interface Scaricamenti (pacchetto it.fonoteca.archivio): fun archivia(brani: List<Brano>); fun togli(chiave: String); fun stato(): Flow<StatoLavoro>; fun riprovaMancanti(). enum StatoLavoro { IN_CORSO, IN_ATTESA, FERMO } invariato
- Su Android ScaricamentiAndroid(app) chiama l'object Archivio di oggi con l'applicationContext: archivia, togli, stato e avviaLavoro(sostituisci = true). È lo stesso contesto che Archivio usa già al suo interno
- Nelle schermate PulsanteScarica e AvanzamentoScaricamento escono subito se scaricamenti è null; nel menu ⋯ Scarica e Togli dall'archivio compaiono solo se c'è. Sul telefono c'è sempre

**Modifiche alla build.**

- comune: commonMain implementation(libs.coil.compose), 3.6.3 come l'app; jvmMain implementation(libs.coil.okhttp) per le copertine dalla rete sul PC (sul telefono la dà già l'app)

**Modifiche all'app.**

- FonotecaApp : Application(), ServiziApp: i lazy di oggi diventano override con gli stessi nomi (db, preferenze, temi, libreria, home), più override val scaricamenti by lazy { ScaricamentiAndroid(this) }; riproduzione e ambito restano come sono
- MainActivity: val avvisatore = Avvisatore { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() } creato una volta in onCreate. Nel CompositionLocalProvider di oggi si aggiungono LocalServizi provides app e LocalAvvisi provides avvisatore
- Guscio.kt e le schermate ancora nell'app non cambiano: Copertina, RigaBrano, OspiteAzioniBrano, PulsanteScarica, FilaAlbum, FinestraNome e PaginaDestinazione hanno gli stessi nomi completi

**Verifiche.**

- Prove e compilazioni come nella F1, compreso :comune:compileKotlinJvm; dipendenze: coil 3.6.3 invariato
- Emulatore in prova e in misura. In misura il menu ⋯ prova che il ModalBottomSheet compilato nel comune giri con il material3 1.5.0 del BOM
- Riga trascinata a destra oltre la soglia: vibrazione e avviso In coda: <titolo>; funziona anche l'azione di accessibilità Aggiungi in coda
- Menu ⋯: tutte le voci con i loro avvisi (Suona dopo questo, Aggiunto in coda, Radio: ..., Scaricamento avviato, Togli dall'archivio · BTY nnnn, Tolto dall'archivio), Vai all'album e Vai all'artista
- Aggiungi a playlist: Nuova playlist con l'avviso Playlist «nome» creata; una playlist esistente con Aggiunto a oppure Già presente in
- Pagina di un album: cuore, Casuale, Scarica (avviso Scarico N brani in sottofondo), In coda, In una playlist, riga di avanzamento (Scarico… x di y, Tutto scaricato, in attesa del Wi-Fi, Riprova i mancanti). Si aprono anche la pagina di un artista e una playlist di YouTube
- Schermate con la procedura della F1, in prova e in misura, 0 pixel: pagina album, pagina artista, menu ⋯ aperto, finestra Nuova playlist, elenco con i numeri BTY
- Emulatore: connectedDebugAndroidTest


### F9. Home e Libreria

**Obiettivo.** Spostare le schede Home e Libreria, con le pagine della raccolta, della playlist propria e dell'album scaricato e con il pannello dell'account. Account, SoundCloud e ritorno della rete passano dai servizi del comune.

**File da spostare.**

- app/src/main/java/it/fonoteca/ui/home/Home.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/home/Home.kt: si usa LocalServizi, il richiamo della rete diventa servizi.rete e si toglie il ctx inutile della riga 206
- app/src/main/java/it/fonoteca/ui/libreria/Libreria.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/libreria/Libreria.kt: si usa LocalServizi, Account e SoundCloudProfilo diventano servizi.account e servizi.soundCloud, launchCrea riceve la Libreria
- data class StatoAccount da app/src/main/java/it/fonoteca/account/Account.kt e data class StatoSoundCloud da app/src/main/java/it/fonoteca/account/SoundCloudProfilo.kt -> comune/src/commonMain/kotlin/it/fonoteca/account/ServiziAccount.kt

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/account/ServiziAccount.kt
- comune/src/commonMain/kotlin/it/fonoteca/home/OsservatoreRete.kt
- app/src/main/java/it/fonoteca/account/ServiziAccountAndroid.kt
- app/src/main/java/it/fonoteca/home/OsservatoreReteAndroid.kt

**Astrazioni.**

- interface ServizioAccount { val stato: StateFlow<StatoAccount>; val diario: StateFlow<String?>; fun esci() }; su Android: Account.stato, Account.diario e Account.esci(app)
- interface ServizioSoundCloud { val stato: StateFlow<StatoSoundCloud>; fun collega(testo: String); fun aggiorna(); fun scollega() }; su Android: SoundCloudProfilo con l'applicationContext
- fun interface OsservatoreRete { fun allaRiconnessione(azione: () -> Unit): AutoCloseable }. Su Android sono le righe 56-63 di oggi: registerDefaultNetworkCallback dentro runCatching e unregisterNetworkCallback alla chiusura
- ServiziApp aggiunge val account: ServizioAccount, val soundCloud: ServizioSoundCloud e val rete: OsservatoreRete
- ServiziApp aggiunge anche val accessoYtmDisponibile: Boolean e val importaSpotifyDisponibile: Boolean, provvisori fino alla F12 (sul telefono true): nascondono Collega e Ricollega e il tasto Importa da Spotify dove la pagina non c'è

**Modifiche alla build.**

- comune: commonMain implementation(libs.reorderable), 3.1.0 come l'app, per il riordino della playlist propria

**Modifiche all'app.**

- FonotecaApp: override di account, soundCloud e rete con gli adattatori Android
- Account.kt e SoundCloudProfilo.kt perdono le data class spostate (stessi nomi completi)
- Impostazioni.kt, ancora nell'app, chiama it.fonoteca.ui.libreria.PannelloAccount() dal comune; Smistamento.kt chiama PaginaPlaylistLocale, PaginaAlbumScaricato e PaginaRaccolta dal comune
- Testi invariati sul telefono (Sul telefono, Tocca, scaricati)

**Verifiche.**

- Prove e compilazioni come nella F1; dipendenze: reorderable 3.1.0 invariato
- Home online: Ascoltati di recente, raccolte, Consigliati, Novità, Fuori tema e scaffali
- Home in modalità aereo: SEI OFFLINE con Ascolta gli scaricati e Riprova; tolta la modalità aereo, la Home si prepara da sola senza toccare Riprova. Pagina di una raccolta con Casuale, Salva come playlist e Scarica tutto
- Libreria, scorciatoie: Scaricati con i brani in arrivo, Album preferiti, Playlist, YouTube Music (Collega apre l'accesso), SoundCloud
- Libreria, sezioni: Brani preferiti con Riproduci, Casuale e Scarica tutti; ricerca e ordine; linguette Album scaricati, Album preferiti e Playlist con i filtri e Nuova
- Playlist propria: rinomina, elimina (si torna indietro), riordino trascinando, togli; album scaricato con i numeri BTY
- Impostazioni, ancora nell'app: il pannello YouTube Music arriva dal comune e Esci chiede conferma
- Schermate con la procedura della F1, in prova e in misura, 0 pixel: Home offline, Libreria Generale e Playlist, playlist propria, album scaricato (in misura con i 2000 brani)
- Emulatore: connectedDebugAndroidTest


### F10. Cerca

**Obiettivo.** Spostare la scheda Cerca con il suo ViewModel (la ricerca resta quando si cambia scheda), usando il lifecycle multipiattaforma e mettendo l'importazione da link dietro un'interfaccia.

**File da spostare.**

- app/src/main/java/it/fonoteca/ui/schermate/Cerca.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/schermate/Cerca.kt: CercaViewModel e vm = viewModel() invariati; i due android.util.Log.w diventano Registro.w('Cerca', ..., e); ImportaSpotify.daLink diventa servizi.importatoreSpotify

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/importa/ImportatoreSpotify.kt

**Astrazioni.**

- fun interface ImportatoreSpotify { fun daLink(tipo: String, id: String) }
- ServiziApp aggiunge val importatoreSpotify: ImportatoreSpotify?; se è null il tasto Importa tutta come playlist non compare
- Su Android: ImportatoreSpotify { tipo, id -> ImportaSpotify.daLink(this, tipo, id) }, lo stesso lavoro WorkManager 'importa-spotify'
- Lifecycle: nessuna astrazione, androidx.lifecycle 2.11.1 ha la variante per il PC

**Modifiche alla build.**

- gradle/libs.versions.toml: libreria kotlinx-coroutines-swing (org.jetbrains.kotlinx:kotlinx-coroutines-swing, versione kotlinxCoroutines)
- comune: commonMain implementation(libs.lifecycle.viewmodel.compose) e implementation(libs.lifecycle.runtime.compose), 2.11.1 come l'app; jvmMain implementation(kotlinx-coroutines-swing)
- Se la compilazione per il PC segnala un conflitto con il runtime di Compose: org.jetbrains.androidx.lifecycle 2.11.0 nel comune, che sul telefono diventa comunque 2.11.1

**Modifiche all'app.**

- FonotecaApp: override val importatoreSpotify
- Guscio.kt chiama SchermataCerca dal comune, con lo stesso nome

**Verifiche.**

- Prove e compilazioni come nella F1, compreso :comune:compileKotlinJvm; dipendenze: lifecycle-runtime-compose e lifecycle-viewmodel-compose restano 2.11.1
- Emulatore, ricerca: parte dopo la pausa e con il tasto cerca della tastiera; linguette Artisti, Album, Brani e Playlist con i loro ordini
- Il ViewModel tiene lo stato: dopo Home e ritorno, dopo un album aperto dalla ricerca e indietro e dopo una rotazione dello schermo testo e risultati sono ancora lì
- Link: YouTube e SoundCloud si aprono; una playlist Spotify piccola con Importa tutta come playlist compare tra le Seguite; un brano trovato parte da solo e poi continua la radio
- Errore di rete in modalità aereo, con Riprova; adb logcat -s Cerca mostra la stessa riga di prima
- Schermate: Cerca vuota a 0 pixel di differenza; i risultati si guardano a occhio perché cambiano da un giorno all'altro
- Emulatore: connectedDebugAndroidTest


### F11. Lettore a schermo intero e pagine del lettore

**Obiettivo.** Spostare player, Coda, Testo, Audio, Timer, Aspetto, il cuore e il mini player. Il gesto indietro e gli effetti dei temi si dividono fra codice comune e parti di piattaforma.

**File da spostare.**

- app/src/main/java/it/fonoteca/ui/player/Player.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/player/Player.kt (BackHandler diventa GestoIndietro)
- app/src/main/java/it/fonoteca/ui/player/Effetti.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/player/Effetti.kt: CopertinaConEffetti, durata, lampoStella, riflesso, righeDisturbo, sintonia e i testi DISTURBO e ONDA; Build.VERSION diventa sfocaturaDisponibile e shaderDisponibili
- Shaders, effettoContenuto e rememberInclinazione da Effetti.kt -> comune/src/androidMain/kotlin/it/fonoteca/ui/player/Effetti.android.kt (il codice di oggi)
- app/src/main/java/it/fonoteca/ui/player/Coda.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/player/Coda.kt
- app/src/main/java/it/fonoteca/ui/player/Testo.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/player/Testo.kt (CacheTesti riceve la cartella dei dati al posto del Context)
- app/src/main/java/it/fonoteca/ui/player/AudioTimer.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/player/AudioTimer.kt: usa servizi.preferenze; la sua RigaInterruttore resta diversa da quella delle Impostazioni (12,5 sp contro 13 sp)
- app/src/main/java/it/fonoteca/ui/schermate/Aspetto.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/schermate/Aspetto.kt
- CuorePlayer e MiniPlayerVuoto da app/src/main/java/it/fonoteca/ui/Guscio.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/MiniPlayer.kt (pubblici, stesso corpo, servizi.libreria)

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/ui/GestoIndietro.kt
- comune/src/androidMain/kotlin/it/fonoteca/ui/GestoIndietro.android.kt
- comune/src/jvmMain/kotlin/it/fonoteca/ui/GestoIndietro.jvm.kt
- comune/src/androidMain/kotlin/it/fonoteca/ui/player/Effetti.android.kt
- comune/src/jvmMain/kotlin/it/fonoteca/ui/player/Effetti.jvm.kt
- comune/src/commonMain/kotlin/it/fonoteca/ui/MiniPlayer.kt

**Astrazioni.**

- @Composable expect fun GestoIndietro(attivo: Boolean, alIndietro: () -> Unit), senza valori predefiniti, più @Composable fun GestoIndietro(alIndietro: () -> Unit) = GestoIndietro(true, alIndietro) nel comune
- GestoIndietro su Android: androidx.activity.compose.BackHandler(enabled = attivo, onBack = alIndietro), nello stesso punto e nello stesso ordine di registrazione di oggi. Sul PC: NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = attivo, onBackCompleted = alIndietro), che risponde a Esc
- Effetti, dichiarazioni comuni: internal expect val sfocaturaDisponibile: Boolean (Android: SDK_INT >= 31, letto ogni volta); internal expect val shaderDisponibili: Boolean (Android: SDK_INT >= 33); internal interface ShaderTema; internal expect fun creaShaderTema(id: IdTema): ShaderTema?; internal expect fun effettoContenuto(id: IdTema, p: Float, shader: ShaderTema?, w: Float, h: Float): RenderEffect?; @Composable internal expect fun rememberInclinazione(): State<Offset>
- Effetti su Android: RenderEffect, RuntimeShader, createChainEffect(sfocatura, onda), asComposeRenderEffect e sensore come oggi, con @RequiresApi e il controllo della versione dentro gli actual
- Effetti sul PC: BlurEffect di Compose, nessuno shader (il ripiego righeDisturbo dei telefoni sotto Android 13), inclinazione ferma
- ServiziApp aggiunge val cartellaDati: File (su Android filesDir). CacheTesti.testo(cartellaDati, brano) usa File(cartellaDati, 'testi') e gli stessi nomi di file (fonte_hashCode con .lrc, .txt e .nessuno)

**Modifiche alla build.**

- comune: androidMain implementation(libs.activity.compose), 1.13.0 come l'app
- gradle/libs.versions.toml: libreria navigationevent-compose (org.jetbrains.androidx.navigationevent:navigationevent-compose:1.1.0); nel comune solo come jvmMain implementation
- comune: commonMain implementation(project(':suono')) per BANDE, Preset e TimerSpegnimento

**Modifiche all'app.**

- FonotecaApp: override val cartellaDati get() = filesDir
- Guscio.kt tiene Guscio(), i suoi due BackHandler, BarraSchede e TarghettaFnt; SchermataPlayer, SchermataCoda, SchermataTesto, SchermataAudio, SchermataTimer, CuorePlayer e MiniPlayerVuoto arrivano dal comune con gli stessi nomi
- Smistamento.kt chiama SchermataAudio e SchermataAspetto dal comune; Impostazioni.kt usa Interruttore dal comune

**Verifiche.**

- Prove e compilazioni come nella F1, compreso :comune:compileKotlinJvm; dipendenze: activity 1.13.0 invariata, navigationevent solo nel bersaglio jvm
- Indietro, con il tasto e con il gesto predittivo: da Timer, Audio, Testo e Coda si torna al player, poi il player si chiude; dalle Impostazioni ad Aspetto e indietro, ad Audio e indietro; pila delle pagine e ritorno a Home come prima
- Effetti al cambio di brano nei tre temi su API 34: lampo e riflesso di Cromo, che segue i sensori virtuali dell'emulatore; disturbo RGB e CERCO BTY in Segnale; sintonia di Frequenza
- Su un emulatore con l'immagine API 31, già installata: sfocatura sì e shader no, con le righe disegnate in Segnale. Con Riduci animazioni nessun effetto
- Coda: trascinamento con la maniglia, togli, Mescola, Svuota, modi della radio, Togli i suggerimenti, Salva. Testo sincronizzato con la riga nel terzo alto e tocco per saltare
- Audio: preset, bande, interruttori e dissolvenza salvati. Timer: 15 minuti e fine del brano. Mini player e cuore nel player
- Prova di aggiornamento: un testo aperto con la versione precedente si rivede in modalità aereo dopo adb install -r (cartella testi e nomi dei file invariati)
- Schermate con la procedura della F1, in prova e in misura, 0 pixel: player in pausa, Coda, Testo, Audio, Timer, Aspetto con le anteprime, mini player
- Emulatore: connectedDebugAndroidTest


### F12. Impostazioni, smistamento delle pagine e radice del tema

**Obiettivo.** Spostare tre ultimi pezzi. La pagina Impostazioni con le sezioni comuni: quelle solo del telefono arrivano dall'app e vanno negli stessi punti. PaginaDestinazione, con le pagine solo del telefono dietro un oggetto di piattaforma. Il blocco radice dei temi di MainActivity. Alla fine il comune contiene tutte le schermate che il guscio del PC userà nella fase 2.

**File da spostare.**

- app/src/main/java/it/fonoteca/ui/impostazioni/Impostazioni.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/impostazioni/Impostazioni.kt: SchermataImpostazioni; i mattoni Sezione, RigaApri, RigaInterruttore, RigaScelta e Nota diventano pubblici; SezioneAspetto, SezioneAudio, SezioneRadio, PannelloSoundCloud, DiarioAccesso e SezioneInformazioni
- SezioneScaricamenti, SezioneLibreria (copia di sicurezza con CreateDocument e OpenDocument, riga Importa da Spotify), SezioneAggiornamenti e SezioneSchermoSpento da Impostazioni.kt -> app/src/main/java/it/fonoteca/ui/impostazioni/ImpostazioniTelefono.kt (il codice di oggi)
- app/src/main/java/it/fonoteca/ui/pagine/Smistamento.kt -> comune/src/commonMain/kotlin/it/fonoteca/ui/pagine/Smistamento.kt: Aspetto prende servizi.temi; ImportaSpotify e AccessoYtm arrivano dalle parti di piattaforma, sempre sotto la riga Indietro; le tre pagine di Pagine.kt tornano internal
- Blocco radice di app/src/main/java/it/fonoteca/MainActivity.kt (fondo scuro finché il tema non è pronto, LocalTema, LocalAnimazioniRidotte, LocalLivelloAudio) -> comune/src/commonMain/kotlin/it/fonoteca/ui/tema/RadiceTema.kt

**File nuovi.**

- comune/src/commonMain/kotlin/it/fonoteca/ui/PartiPiattaforma.kt
- comune/src/commonMain/kotlin/it/fonoteca/ui/tema/RadiceTema.kt
- app/src/main/java/it/fonoteca/ui/impostazioni/ImpostazioniTelefono.kt

**Astrazioni.**

- class PartiPiattaforma(val importaSpotify: (@Composable () -> Unit)?, val accessoYtm: (@Composable () -> Unit)?, val sezioneScaricamenti: (@Composable () -> Unit)?, val sezioneLibreria: (@Composable () -> Unit)?, val sezioneAggiornamenti: (@Composable () -> Unit)?, val sezioneSchermoSpento: (@Composable () -> Unit)?), senza valori predefiniti; null indica una parte che su questa piattaforma non c'è
- val LocalPartiPiattaforma = staticCompositionLocalOf<PartiPiattaforma> { error('PartiPiattaforma non fornite') }
- SchermataImpostazioni nell'ordine di oggi: Aspetto, Audio, Radio, [scaricamenti], [libreria], Account con PannelloAccount, DiarioAccesso e PannelloSoundCloud, [aggiornamenti], [schermo spento], Informazioni
- ServiziApp aggiunge val versione: String (su Android BuildConfig.VERSION_NAME, con -prova e -misura)
- @Composable fun RadiceTema(temi: MotoreTemi, animazioniDiSistemaSpente: Boolean, livello: () -> Float, contenuto: @Composable () -> Unit). Legge pronto, tema e impostazioni con collectAsStateWithLifecycle; finché non è pronto mostra Box con fondo 0xFF08071A; poi fornisce LocalTema = Temi.di(id), LocalAnimazioniRidotte = riduciAnimazioni || animazioniDiSistemaSpente e LocalLivelloAudio = livello

**Modifiche alla build.**

- Nessuna

**Modifiche all'app.**

- FonotecaApp: override val versione get() = BuildConfig.VERSION_NAME
- Via i Boolean provvisori della F9: Libreria.kt usa LocalPartiPiattaforma.current.accessoYtm != null e LocalPartiPiattaforma.current.importaSpotify != null, e accessoYtmDisponibile e importaSpotifyDisponibile si tolgono da ServiziApp e da FonotecaApp nello stesso commit
- MainActivity: PartiPiattaforma creato una volta in onCreate, con SchermataImporta, SchermataAccesso e le quattro sezioni di ImpostazioniTelefono.kt
- MainActivity: setContent { RadiceTema(app.temi, sistemaSenzaAnimazioni, { LivelloAudio.valore }) { CompositionLocalProvider(LocalRiproduzione provides app.riproduzione, LocalServizi provides app, LocalAvvisi provides avvisatore, LocalPartiPiattaforma provides parti) { Guscio(); AvvisoAggiornamento(); GuidaBatteria() } } }. enableEdgeToEdge, collega() e il permesso delle notifiche restano dove sono
- Importa.kt e Accesso.kt restano nell'app e si raggiungono dalle parti di piattaforma

**Verifiche.**

- Prove e compilazioni come nella F1, compreso :comune:compileKotlinJvm
- Schermate con la procedura della F1, in prova e in misura, 0 pixel: Impostazioni in alto, a metà e in fondo nei tre temi, con le stesse sezioni nello stesso ordine
- Impostazioni, sezioni comuni: Tema apre Aspetto; Riduci animazioni; Equalizzatore apre Audio; interruttori audio; passaggio tra i brani; modi della radio; SoundCloud collega, aggiorna e scollega; Informazioni con la versione e lo stato di YouTube
- Impostazioni, sezioni del telefono: Solo con il Wi-Fi e Riprova i mancanti; Salva una copia e Ripristina su un'installazione pulita (i brani tornano con i numeri BTY e si riscaricano); Controlla adesso con il finto rilascio; guida della batteria
- Pagine raggiunte dalle Impostazioni: Importa da Spotify si apre sotto la riga Indietro; YouTube Music Collega apre l'accesso
- Avvio a freddo: fondo scuro e poi il tema giusto, come prima. Se manca un provider in MainActivity, l'errore 'non fornito' compare subito
- Regressione finale: connectedDebugAndroidTest e il giro manuale delle fette 1-11
- Prova di aggiornamento finale dalla 0.8.x di main, in prova e in misura; con il via di Claudio anche la release firmata sopra la 0.8.0 pubblicata, sull'emulatore
- Nel comune ci sono tutte le schermate che userà il guscio del PC nella fase 2

## Cosa resta solo Android

- `app/src/main/java/it/fonoteca/MainActivity.kt`: L'Activity: disegno bordo a bordo, permesso delle notifiche e collega() del lettore Media3. Fornisce servizi, avvisi con Toast e parti di piattaforma; sul PC al suo posto ci sarà main() con Window.
- `app/src/main/java/it/fonoteca/FonotecaApp.kt`: L'Application e l'implementazione Android di ServiziApp. All'avvio prepara account, SoundCloud e Rete, collega i file archiviati al Risolutore, riprende gli scaricamenti in sospeso e pianifica LavoroHome; il PC avrà un contenitore suo nella fase 2.
- `app/src/main/java/it/fonoteca/ui/Guscio.kt`: È lo scheletro del telefono: AnimatedContent a tutto schermo, due BackHandler, tastiera, barra delle schede in basso, TarghettaFnt con l'archivio BTY. Il PC ha un guscio diverso (barra laterale, pannelli, barra del lettore).
- `app/src/main/java/it/fonoteca/ui/Avvisi.kt`: AvvisoAggiornamento (APK, permesso di installare, FileProvider) e guida della batteria (PowerManager, impostazioni di sistema, pagine MIUI). Finestra e Bottone sono già nel comune.
- `app/src/main/java/it/fonoteca/ui/account/Accesso.kt`: Usa WebView, CookieManager e Keystore. Sul PC l'accesso a YouTube Music arriva dopo la fase 3, oppure si porta dal telefono.
- `app/src/main/java/it/fonoteca/ui/importa/Importa.kt`: Usa i WorkInfo di WorkManager e la scelta dello zip con OpenDocument. Per il PC l'importazione è della fase 3, quando se ne estrae il motore comune.
- `app/src/main/java/it/fonoteca/ui/impostazioni/ImpostazioniTelefono.kt`: Nuovo file con le sezioni solo del telefono: scaricamenti (niente scaricamenti sul PC, decisione di Claudio), copia di sicurezza con lo Storage Access Framework, aggiornamenti dell'APK, musica a schermo spento.
- `app/src/main/java/it/fonoteca/player/Riproduzione.kt`: È il MediaController di Media3 verso il servizio e implementa Lettore. Sul PC al suo posto ci sarà LettorePc sopra il motore FFmpeg (fase 2).
- `app/src/main/java/it/fonoteca/player/ServizioFonoteca.kt`: MediaLibraryService con ExoPlayer, notifica, cuffie, cronologia e radio a fine coda; il manifest lo nomina. Le sue regole pure si estraggono nella fase 2, con prove che fissano il comportamento di oggi.
- `app/src/main/java/it/fonoteca/player/Risolutore.kt`: ResolvingDataSource di Media3, con gli indirizzi fonoteca:// e i file archiviati.
- `app/src/main/java/it/fonoteca/player/AlberoAuto.kt`: Android Auto (MediaLibrarySession.Callback e Guava): sul PC non esiste.
- `app/src/main/java/it/fonoteca/player/ProviderCopertine.kt`: ContentProvider che dà le copertine content:// al cruscotto di Android Auto.
- `app/src/main/java/it/fonoteca/player/audio/Audio.kt`: AudioProcessor di Media3 e LivelloAudio. Gli effetti sono già nel modulo suono; ProcessoreFonotecaTest resta nell'app.
- `app/src/main/java/it/fonoteca/archivio/Archivio.kt`: Scaricamenti con WorkManager, notifica e file privati; LavoroArchivio deve tenere il nome completo. Sul PC niente scaricamenti (decisione di Claudio). Le schermate lo vedono attraverso ScaricamentiAndroid.
- `app/src/main/java/it/fonoteca/archivio/ScaricamentiAndroid.kt`: Nuovo adattatore dell'interfaccia comune Scaricamenti sopra l'object Archivio.
- `app/src/main/java/it/fonoteca/importa/ImportaSpotify.kt`: CoroutineWorker LavoroImportaSpotify (WorkManager ne salva il nome completo), notifica, Uri e contentResolver. Il motore comune si estrae nella fase 3.
- `app/src/main/java/it/fonoteca/home/LavoroHome.kt`: Lavoro periodico 'home' di WorkManager, con lo stesso nome completo di prima. Sul PC basterà un timer di coroutine.
- `app/src/main/java/it/fonoteca/home/OsservatoreReteAndroid.kt`: Nuovo: ConnectivityManager per il richiamo 'è tornata la rete'.
- `app/src/main/java/it/fonoteca/account/Account.kt`: Keystore di Android, SharedPreferences 'account' e CookieManager. Per il PC si farà più avanti (DPAPI di Windows o accesso portato dal telefono).
- `app/src/main/java/it/fonoteca/account/SoundCloudProfilo.kt`: SharedPreferences 'soundcloud' e Context. La logica è pura e potrà passare al comune nella fase 3; per ora le schermate la vedono attraverso ServizioSoundCloud.
- `app/src/main/java/it/fonoteca/account/ServiziAccountAndroid.kt`: Nuovi adattatori di ServizioAccount e ServizioSoundCloud con l'applicationContext.
- `app/src/main/java/it/fonoteca/aggiornamenti/Aggiornamenti.kt`: Aggiornamenti da GitHub con l'APK: PackageManager, firme, FileProvider e Intent. Il PC avrà un aggiornatore suo nella fase 4; Diagnostica è già nel comune.
- `app/src/misura/`: BroadcastReceiver, ContentProvider SeminaAllAvvio e manifest della variante di misura: comandi adb solo Android.
- `app/src/androidTest/`: DatabaseTest, CopiaTest e CaricoTest provano il percorso vero di Android: SQLite di sistema e MigrationTestHelper con gli schemi del comune negli asset. AccountTest, ControlloApkTest, AutoTest e ImportaSpotifyTest provano Keystore, PackageManager, MediaBrowser e WorkManager. Le copie JVM stanno in comune/src/jvmTest.
- `app/src/test/`: ProcessoreFonotecaTest, ProcessoreVecchio e AggiornamentiTest provano codice che resta nell'app. RotazioneTest passa al comune.
- `app/src/main/res/, app/src/main/AndroidManifest.xml, app/src/main/assets/licenze/`: Icone, tema di sistema Theme.Fonoteca, colori, nome, regole di backup e di rete, FileProvider, Android Auto, licenze dei caratteri nell'APK. I font passano al comune.
- `app/build.gradle.kts e app/proguard-rules.pro`: Firma, varianti debug, release e misura, BuildConfig (AGGIORNAMENTI_URL, versione), BOM di Compose. Le regole R8 valgono per tutto l'APK, compreso il codice del comune.

## Esito della fase 1 (F12, 28/11)

**Schermate nel comune** (comune/src/commonMain/kotlin/it/fonoteca/ui), pronte per il guscio del PC della fase 2:

- Home con la pagina della raccolta (home/Home.kt); Libreria con la playlist propria, l'album scaricato e il pannello
  dell'account (libreria/Libreria.kt), menu ⋯ del brano e azioni sul brano (MenuBrano.kt, AzioniBrano.kt); Cerca con
  il suo ViewModel (schermate/Cerca.kt); righe, copertine e selettori (schermate/Schermate.kt, Interruttore.kt).
- Pagine di album, artista e playlist (pagine/Pagine.kt, di nuovo `internal`) e lo smistamento delle pagine aperte
  sopra le schede, PaginaDestinazione (pagine/Smistamento.kt); navigazione e destinazioni (pagine/Navigazione.kt).
- Lettore a schermo intero, Coda, Testo, Audio e Timer, effetti della copertina (player/*.kt con gli actual
  Effetti.android.kt ed Effetti.jvm.kt); Aspetto (schermate/Aspetto.kt); mini player e mini player vuoto (MiniPlayer.kt).
- Impostazioni con le sezioni comuni Aspetto, Audio, Radio e coda, Account (YouTube Music, ultimo tentativo di
  accesso, SoundCloud) e Informazioni, e i mattoni Sezione, RigaApri, RigaInterruttore, RigaScelta e Nota pubblici
  (impostazioni/Impostazioni.kt).
- Testata, Scheda e StatoVuoto (Testata.kt), finestre e bottoni (Finestre.kt), gesto indietro (GestoIndietro.kt con
  gli actual), avvisi brevi (Avvisatore.kt), parti di piattaforma (PartiPiattaforma.kt) e la radice dei temi
  RadiceTema (tema/RadiceTema.kt) con tutti i temi, i caratteri, gli sfondi e il motore dei temi.

**Solo Android** (app/src/main/java/it/fonoteca): MainActivity, FonotecaApp, ui/Guscio.kt, ui/Avvisi.kt,
ui/account/Accesso.kt, ui/importa/Importa.kt, ui/impostazioni/ImpostazioniTelefono.kt (Scaricamenti, Libreria con la
copia di sicurezza e la riga Importa da Spotify, Aggiornamenti, Musica a schermo spento), player/Riproduzione.kt,
ServizioFonoteca.kt, Risolutore.kt, AlberoAuto.kt, ProviderCopertine.kt, ScudoCuffie.kt, player/audio/Audio.kt,
archivio/Archivio.kt e ScaricamentiAndroid.kt, importa/ImportaSpotify.kt, home/LavoroHome.kt e
OsservatoreReteAndroid.kt, account/Account.kt, SoundCloudProfilo.kt e ServiziAccountAndroid.kt,
aggiornamenti/Aggiornamenti.kt.

**Confronto con "Cosa resta solo Android".** Coincide file per file, con una sola aggiunta: player/ScudoCuffie.kt,
arrivato da main dopo la stesura del piano (cuffie che rimandano pausa, compito 58). Fa parte del servizio di
riproduzione di Media3 come ServizioFonoteca e resta Android per lo stesso motivo; sul PC il lettore della fase 2
avrà le sue regole. Le pagine Importa e Accesso e le quattro sezioni del telefono arrivano alle schermate comuni da
MainActivity con LocalPartiPiattaforma; i due Boolean provvisori della F9 (`accessoYtmDisponibile` e
`importaSpotifyDisponibile`) non ci sono più: Libreria guarda `accessoYtm != null` e `importaSpotify != null`.

**Differenze rispetto al piano della F12.** ServiziApp ha anche `versione` (le Informazioni comuni non vedono il
BuildConfig dell'app). Il comune dichiara `implementation(libs.okhttp)` (la stessa 5.5.1 di sorgenti e dell'app):
le Informazioni leggono Rete.vigile, che è un Interceptor di OkHttp, e senza il tipo il comune non compila;
nell'elenco delle dipendenze di rilascio compare solo il ramo comune -> okhttp 5.5.1 verso un modulo già presente.

**Dipendenze di rilascio dalla F1 alla F12** (stessi 217 moduli dopo la F12 come prima, 212 prima della F1): F1
porta i gusci org.jetbrains.compose (animation, foundation, runtime, ui) da 1.12.0 (li portava già reorderable) a
1.13.0-rc01 e il vincolo `strictly 1.0.1` di graphics-shapes; F3 aggiunge i gusci material3, material3-ripple e
material-ripple 1.13.0-rc01; F4 toglie androidx.room:room-ktx 2.8.5 (vuoto dalla 2.7, deciso nella F4). Nessun
androidx cambia versione: navigationevent resta 1.1.0.

## Rischi trovati dalle mappe (da tenere presenti nelle fette)

### dati

- Lo spostamento di Entita.kt cambia anche di poco lo schema: ordine o tipo di un campo, un'annotazione, un DEFAULT, un indice. L'identityHash non è più 9e37a5ed1aa6f7b583d608c27fbdaa78 e su tutti i telefoni già installati Room si rifiuta di aprire fonoteca.db ('Room cannot verify the data integrity'). I dati non si perdono, perché non c'è fallback distruttivo, ma l'app non parte.  
  *Contromisura:* Spostare Entita.kt, Dao.kt e Database.kt con git mv, senza riformattarli. Dopo la prima compilazione di comune il 4.json rigenerato deve essere identico: git diff vuoto e stesso identityHash. Poi installare la nuova build sopra quella attuale (stesso applicationId, stessa firma) su un dispositivo con dati veri e controllare libreria, playlist, preferiti, cronologia e impostazioni.
- Le AutoMigration 1→2, 2→3 e 3→4 si generano solo se KSP trova 1.json, 2.json e 3.json. Se in comune manca room { schemaDirectory } o gli schemi restano in app/schemas, la build si ferma. La scorciatoia di togliere autoMigrations farebbe crollare l'apertura per chi ha ancora un database versione 1, 2 o 3 (app 0.1.1, 0.1.2-0.1.4, 0.2).  
  *Contromisura:* Spostare i quattro file in comune/schemas/it.fonoteca.dati.FonotecaDb/ senza toccarli. Applicare in comune il plugin room con schemaDirectory("$projectDir/schemas"). Lasciare autoMigrations e version = 4 come sono. Tenere una sola copia degli schemi: niente doppioni in app/schemas che possano divergere.
- CaricoTest usa MigrationTestHelper, che legge gli schemi dagli assets delle prove androidTest; oggi ce li mette da solo il plugin Room applicato in app. Tolto il plugin da app, le tre prove di migrazione falliscono e si perde la garanzia che l'aggiornamento non cancelli niente.  
  *Contromisura:* Nel build di app aggiungere comune/schemas come cartella assets delle prove androidTest. Lanciare CaricoTest per intero sull'emulatore a ogni passo che tocca il database.
- Un builder unico per le due piattaforme porterebbe su Android setDriver(BundledSQLiteDriver()) o setQueryCoroutineContext: il motore SQLite sarebbe quello incluso invece di quello di sistema e le query girerebbero in un altro modo. Un fallbackToDestructiveMigration aggiunto 'per sicurezza' cancellerebbe la libreria degli utenti al primo problema di migrazione.  
  *Contromisura:* In androidMain il builder Android resta identico a oggi: nome fonoteca.db, applicationContext, nessuna opzione. Driver e contesto delle query vanno solo nel builder del PC. Nessun fallback distruttivo su nessuna piattaforma, come dice già il commento di FonotecaDb.
- withTransaction non compila nel commonMain. Toglierlo senza un sostituto equivalente renderebbe il ripristino non più 'tutto o niente': una copia incoerente lascerebbe la libreria a metà, e l'esportazione non sarebbe più una fotografia coerente.  
  *Contromisura:* Usare metodi @Transaction nel CopiaDao, oppure useWriterConnection con immediateTransaction. Poi rilanciare le quattro prove di CopiaTest e verificare che passino uguali a prima.
- DataStore: con un nome diverso da "impostazioni", un percorso diverso da files/datastore/impostazioni.preferences_pb, una chiave rinominata o di tipo diverso (per esempio coda_indice da Int a Long) si perdono in silenzio tema, rotazione, equalizzatore, dissolvenza, modo radio e posizione della coda, oppure parte un'eccezione. Inoltre ServizioFonoteca (riga 255) crea una seconda Preferenze: se la fabbrica Android non usasse più il delegato singleton, l'app crollerebbe con 'There are multiple DataStores active for the same file'.  
  *Contromisura:* Tenere in androidMain il delegato preferencesDataStore(name = "impostazioni") e una fabbrica Preferenze(context) che lo riusa. Spostare le chiavi senza cambiarne nomi e tipi. Aggiungere una prova JVM che apre un file .preferences_pb scritto con le chiavi di oggi e controlla i valori letti. Sul PC tenere un solo DataStore per processo.
- Le impostazioni salvano i nomi delle costanti enum (ModoAspetto, IdTema, TipoRotazione, ModoRadio), e il nome di ogni fascia entra nel nome della chiave (aspetto_fascia_mattina e seguenti). La colonna brani.fonte salva YOUTUBE_MUSIC o SOUNDCLOUD. Rinominare una costante durante lo spostamento riporta in silenzio al predefinito, oppure fa ricadere Fonte.valueOf su YOUTUBE_MUSIC anche per i brani SoundCloud.  
  *Contromisura:* Spostare Rotazione.kt, IdTema e ModoRadio senza toccare i nomi delle costanti, e scriverlo in un commento accanto a ogni enum.
- Alcuni valori salvati contengono 'fonoteca': origine = "fonoteca" delle playlist create nell'app, FORMATO = "fonoteca-copia" delle copie, il file fonoteca.db. Applicare a questi la regola 'mai Fonoteca nell'interfaccia' romperebbe le playlist esistenti e renderebbe illeggibili le copie già salvate.  
  *Contromisura:* La regola vale solo per i testi mostrati, che passano da Marchio; i valori salvati restano come sono. Lo stesso vale per esito CERTO, INCERTO, NESSUNO e SCARTATO, per i prefissi yt:, sc: e album| e per il separatore U+001F.
- Se l'account entra in Libreria con un valore predefinito { false }, su Android il cuore smette in silenzio di arrivare su YouTube Music.  
  *Contromisura:* Rendere accountCollegato un parametro obbligatorio, senza predefinito: il compilatore costringe FonotecaApp a passare { Account.stato.value.collegato }.
- Sostituire android.util.Log con println nel codice comune fa sparire da logcat i messaggi 'Copia' e 'Libreria', che servono per capire i problemi sul telefono.  
  *Contromisura:* Usare expect/actual Registro: la versione Android scrive con android.util.Log e le stesse etichette.
- Durante lo spostamento a metà, lo stesso pacchetto it.fonoteca.dati vive in due moduli (consentito), ma una classe presente in entrambi dà 'Duplicate class'. I membri internal non si vedono più dall'altro modulo. App e prove non compilano se comune non espone con api room-runtime, kotlinx-coroutines-core, datastore-preferences-core e :sorgenti. Un file di piattaforma con lo stesso nome di quello comune dà 'Duplicate JVM class name'.  
  *Contromisura:* Spostare con git mv, mai copiare, un passo alla volta in quest'ordine: (1) schemi, Entita, Dao, Conversioni, GeneratoreBrani e Database con @ConstructedBy; (2) Registro, Copia e Libreria; (3) tipi del tema (Rotazione.kt, IdTema), Preferenze e poi MotoreTemi; (4) ServiziApp. Dopo ogni passo: compilazione, prove JVM e poi CaricoTest, DatabaseTest e CopiaTest sull'emulatore.
- Nella release, con R8 attivo, FonotecaDb_Impl e i DAO generati arrivano dal modulo comune. Un problema di regole di conservazione si vedrebbe solo nell'APK pubblicato.  
  *Contromisura:* Provare la variante misura, che usa R8 come la release: SeminaAllAvvio semina 2000 brani e la Libreria deve aprirsi. Prima di pubblicare, installare la release firmata sopra la versione 0.8.x.
- Preferenze dipende dai tipi del tema (Fascia, ModoAspetto, TipoRotazione e ImpostazioniAspetto in Rotazione.kt; IdTema in Tema.kt, che usa Compose), e MotoreTemi dipende da Preferenze: spostare Preferenze da sola non compila. RotazioneTest in app/src/test usa membri internal di Rotazione (giornaliero, orario, casuale), che da un altro modulo non si vedono.  
  *Contromisura:* Spostare insieme Rotazione.kt, IdTema (o Tema.kt intero) e Preferenze, e portare RotazioneTest tra le prove di comune.
- Solo PC: DataStore non regge due processi sugli stessi file, e su Windows salva rinominando un file temporaneo. Due copie di Brotify aperte, o un antivirus che blocca il file .tmp, possono far perdere impostazioni. Inoltre la DLL dello SQLite incluso va estratta all'avvio.  
  *Contromisura:* Mettere nel guscio PC un blocco a istanza singola (il secondo avvio porta in primo piano la finestra esistente). Provare su Windows a scrivere, chiudere e riaprire DataStore e database. Usare una sola cartella dati, %APPDATA%\Brotify.
- ImportaSpotifyTest svuota il database dell'app installata (app.db.clearAllTables()) e AutoTest scrive nel database vero. Lanciate sul telefono di Claudio con la variante di prova (it.fonoteca.prova), cancellano quella libreria.  
  *Contromisura:* Lanciare le prove androidTest solo sull'emulatore. La release it.fonoteca non viene toccata perché ha un altro applicationId.

### lettore-e-motori

- Lavori di WorkManager già in coda sui telefoni: sono salvati con il nome completo della classe (it.fonoteca.home.LavoroHome, it.fonoteca.archivio.LavoroArchivio, it.fonoteca.importa.LavoroImportaSpotify). Se spostando MotoreHome, Archivio o ImportaSpotify una classe cambia pacchetto o nome, dopo l'aggiornamento WorkManager non la trova più. Il periodico 'home' con KEEP non viene sostituito e fallisce ogni giorno, quindi la Home non si aggiorna più in sottofondo; anche gli scaricamenti a metà e un'importazione interrotta falliscono.  
  *Contromisura:* I tre Worker restano in app con pacchetto e nome identici, con gli stessi nomi unici ('home', 'archivio', 'importa-spotify') e le stesse chiavi di inputData ('zip', 'tipo', 'id') e di uscita. Prova: con la 0.8.x mettere in coda uno scaricamento e lasciare un'importazione a metà, aggiornare e verificare che finiscano.
- Due DataStore sullo stesso file: ServizioFonoteca.radioSeServe crea it.fonoteca.dati.Preferenze(this@ServizioFonoteca). Oggi è innocuo, perché il delegato preferencesDataStore è un oggetto unico per processo. Se nel comune Preferenze crea il DataStore con PreferenceDataStoreFactory nel costruttore, la seconda istanza lancia IllegalStateException ('multiple DataStores active for the same file') dentro un launch senza gestore: il servizio va in crash proprio a fine coda, quando deve partire la radio.  
  *Contromisura:* Prima dello spostamento sostituire con (application as FonotecaApp).preferenze. Nel comune un solo DataStore per processo (fabbrica con istanza unica). Su Android lo stesso file di oggi, filesDir/datastore/impostazioni.preferences_pb.
- Aggiornamenti: FileProvider accetta solo i file in cacheDir/aggiornamenti/ (res/xml/file_paths.xml, autorità ${applicationId}.file). Se scarica() nel comune usa un'altra cartella, installa() lancia IllegalArgumentException e gli aggiornamenti non si installano più: il problema si scoprirebbe solo al rilascio successivo.  
  *Contromisura:* Su Android CartelleApp.cache = cacheDir con la sottocartella 'aggiornamenti' invariata. ControlloApkTest e prova a mano di un aggiornamento con il finto rilascio della versione di prova (127.0.0.1:8099).
- Account di YouTube Music: se cambiano l'alias della chiave (fonoteca_account_ytm), il nome del file (account_ytm.bin), il formato del cifrato o il file SharedPreferences 'account', chi è collegato si ritrova scollegato dopo l'aggiornamento. Inoltre backup_regole.xml ed estrazione_dati.xml escludono dal backup proprio account_ytm.bin e account.xml (oltre a archivio/ e importa/): file con nomi nuovi finirebbero nel backup di Google.  
  *Contromisura:* CassettaSegreta Android con alias, file e formato identici, e PreferenzeSemplici sullo stesso 'account'. Se un nome cambia, aggiornare insieme le regole di backup. Prova: telefono collegato con la 0.8.x, aggiornamento, account ancora collegato; AccountTest spostato sulla nuova classe.
- Impostazioni in SharedPreferences con tipi fissi: 'soundcloud' (id Long, mi_piace e playlist Int), 'aggiornamenti' (ultimo Long), 'account' (ricollegare Boolean). Un archivio comune che legge con un altro tipo dà ClassCastException. Uno che migra a DataStore senza copiare i valori fa sembrare SoundCloud scollegato e azzera il limite delle 6 ore.  
  *Contromisura:* PreferenzeSemplici con le stesse letture tipizzate di oggi e nessuna migrazione di formato nella fase 1. Prova con le SharedPreferences di un telefono vero copiate nell'emulatore.
- La Home salvata: MotoreHome legge filesDir/home.json all'apertura, anche senza rete. Un percorso diverso o un cambio nella forma di ContenutoHome, Raccolta o Scaffale fa partire l'app con la Home vuota; senza rete compare solo l'avviso, senza contenuti.  
  *Contromisura:* Costruttore MotoreHome(db, File(filesDir, 'home.json')) e classi @Serializable con gli stessi nomi di campo (ignoreUnknownKeys resta). Prova con un home.json della 0.8.x: la prova di aggiornamento della F7 sull'emulatore (il home.json delle prove JVM è scritto a mano).
- Thread del lettore: MediaController si usa solo dal thread principale, altrimenti lancia IllegalStateException. Oggi tutte le chiamate arrivano dai clic di Compose o passano da Dispatchers.Main (avviaRadio, cambiaModoRadio). Codice comune nuovo che chiama Lettore da una coroutine su Default o IO (per esempio dopo una ricerca) romperebbe il telefono. Sul PC il Motore gira sul suo thread, e alCambioBrano arriverebbe fuori dal thread dell'interfaccia (MotoreTemi non è protetto: ultimoBrano è una variabile semplice).  
  *Contromisura:* Scrivere nel KDoc di Lettore 'da chiamare dal thread principale'. Nel comune chiamate sempre con withContext(Dispatchers.Main). LettorePc riporta stato e alCambioBrano su Dispatchers.Main (Swing).
- CostruttoreRadio con il parametro nullo: oggi è app: FonotecaApp? = null. Se diventa db: FonotecaDb? e un chiamante dimentica il database, PREFERITI restituisce una lista vuota e SCOPERTE perde il filtro degli artisti già noti, senza errori: la radio si ferma o propone artisti già ascoltati.  
  *Contromisura:* Parametro db non nullo, con i chiamanti (Riproduzione.cambiaModoRadio e ServizioFonoteca.radioSeServe) aggiornati nello stesso passo. Prova della radio nei cinque modi sull'emulatore.
- Classi di facciata doppie e visibilità fra moduli. Comune e app usano gli stessi pacchetti (it.fonoteca.player, it.fonoteca.home, it.fonoteca.aggiornamenti). Un file con lo stesso nome e con funzioni o valori di primo livello in entrambi i moduli (per esempio Riproduzione.kt con LocalRiproduzione, MotoreHome.kt con BranoAscoltato.brano()) genera due RiproduzioneKt o MotoreHomeKt, e la build si ferma alla fusione del dex. Inoltre internal non passa da comune ad app: AccountTest usa Account.cifra e decifra, ImportaSpotifyTest usa LavoroImportaSpotify.chiaveAlbum. E un override non può ripetere il predefinito indice = 0 di suona.  
  *Contromisura:* File comuni con nomi nuovi (Lettore.kt; MotoreHome.kt solo nel comune e LavoroHome.kt in app; InstallatoreAndroid.kt e simili). Membri provati dai test resi pubblici o delegati. Compilazione di debug e di rilascio (R8) a ogni passo.
- Nomi usati dal manifest e dalle prove: .FonotecaApp, .MainActivity, .player.ServizioFonoteca, .player.ProviderCopertine (autorità ${applicationId}.copertine) e AlberoAuto.RADICE in AutoTest. Spostarli o rinominarli spegne notifica, Android Auto e copertine sul cruscotto senza nessun errore di compilazione.  
  *Contromisura:* Restano in app con lo stesso pacchetto. AutoTest sull'emulatore dopo ogni passo che tocca il lettore, la Home o il database.
- Registro e versioni di prova: oggi il tracciamento di ogni richiesta a YouTube (Rete.vigile.traccia, etichetta Vigile) e il diario della Dissolvenza sono accesi solo con BuildConfig.DEBUG. Se InfoApp.prova fosse vero nella versione pubblicata, ogni ricerca finirebbe nel registro (app più lenta e dati personali nel log). Se le etichette cambiano, adb logcat -s Vigile e le misure non trovano più niente.  
  *Contromisura:* Su Android InfoApp.prova = BuildConfig.DEBUG ed etichette identiche nel Registro. Controllo con la versione 'misura' (R8) che il registro resti muto.
- Ritmo verso YouTube e rete di casa: Vigile e Ritmo (800 ms, pausa di 60 s dopo un rifiuto) contano solo le richieste del proprio processo. Con importazione e Home anche sul PC, telefono e PC sulla stessa rete raddoppiano il ritmo. Il 26/11 YouTube ha bloccato tutta la rete di casa per oltre mezz'ora, riproduzione del telefono compresa.  
  *Contromisura:* Sul PC l'importazione parte solo a richiesta, mai da sola, e non mentre il telefono importa, almeno fino all'allineamento della fase 5, che potrà coordinarli. Nel motore comune gli stessi intervalli del telefono.
- Spostare la logica del lettore cambierebbe il comportamento del telefono. Regole come la ripartenza da capo oltre i 3 s, il brano già in ascolto che non riparte al tocco, il salvataggio della coda dopo 500 ms e della posizione ogni 10 s, la scelta del seme della radio e la soglia di 5 s della cronologia stanno oggi dentro Riproduzione e ServizioFonoteca. Riscritte nel comune possono cambiare di poco, ma in modo che si sente.  
  *Contromisura:* Primo passo: nel comune solo i tipi (Ripeti, StatoPlayer, StatoCoda, Lettore, LocalRiproduzione), e Riproduzione implementa Lettore senza altri cambi. Le regole comuni si estraggono dopo, con prove che fissano il comportamento di oggi, e il telefono le adotta solo se le prove passano identiche; altrimenti restano per il solo PC.
- Schermate comuni sul PC senza account e senza scaricamenti: Guscio, MenuBrano, Pagine e Impostazioni chiamano Archivio, e Libreria apre AccessoYtm (WebView). Senza Scaricamenti.disponibili e senza nascondere AccessoYtm, sul PC comparirebbero tasti che non fanno niente, oppure il comune non compilerebbe.  
  *Contromisura:* Scaricamenti con disponibili = true su Android (schermate identiche) e false sul PC. AccessoYtm resta in app, dietro una Destinazione che esiste solo su Android.

### schermate-lettore

- Cambia l'ordine del tasto indietro (oggi: sotto-pagina del player, poi player, poi pagine della pila, poi scheda Home), per esempio usando il BackHandler comune di Compose Multiplatform su Android o spostando i BackHandler fuori dalle schermate.  
  *Contromisura:* GestoreIndietro su Android = androidx.activity BackHandler, chiamato negli stessi punti e nello stesso ordine (in SchermataAudio prima del 'return' iniziale). Prova a mano: Timer, Audio, Testo, Coda tornano al player e poi lo chiudono; Impostazioni, Aspetto, indietro, Impostazioni, indietro; scheda Cerca torna a Home; gesto indietro predittivo.
- Rendere salvabile la pila (rememberSaveable) durante lo spostamento in StatoNavigazione: Destinazione contiene Album e liste di Brano che non vanno in un Bundle, l'app si chiude alla rotazione o andando in sottofondo.  
  *Contromisura:* Pila con remember come oggi (alla rotazione si azzera, come adesso); solo scheda e pagina con rememberSaveable.
- Effetti sui telefoni Android 8-12: se RenderEffect, RuntimeShader o asComposeRenderEffect finiscono nel codice comune o le soglie 31 e 33 cambiano, su API 26-30 le classi non esistono e il player si chiude; sotto 33 sparirebbe il ripiego righeDisturbo.  
  *Contromisura:* Classi android.graphics solo nell'actual Android con @RequiresApi, sfocaturaDisponibile = SDK_INT >= 31 e shaderDisponibili = SDK_INT >= 33 letti a run-time; prova del cambio brano nei tre temi su emulatori API 26, 30 e 34.
- Sensore di gravita' lasciato acceso o acceso anche fuori dal tema Cromo: consumo di batteria.  
  *Contromisura:* Actual Android identico (DisposableEffect con unregisterListener) e chiamata solo con tema Cromo e animazioni non ridotte, come oggi.
- Classi doppie nello stesso package: un file diviso con lo stesso nome nel comune e nell'app (Guscio.kt, Impostazioni.kt, Effetti.kt) genera due GuscioKt, ImpostazioniKt o EffettiKt; la build si ferma con 'Duplicate class' oppure una funzione copre l'altra.  
  *Contromisura:* Nomi di file diversi per le due meta' (es. Testata.kt nel comune e Guscio.kt nell'app; Effetti.kt, Effetti.android.kt, Effetti.jvm.kt; ImpostazioniTelefono.kt), stesso package per non toccare gli import, e ogni file tolto dall'app nello stesso passo in cui entra nel comune (git mv).
- Testi salvati persi o riscaricati se CacheTesti cambia cartella o nome dei file.  
  *Contromisura:* Cartella File(filesDir, "testi") e nomi fonte_hashCode.lrc, .txt, .nessuno invariati; prova: un testo gia' aperto si rivede senza rete dopo l'aggiornamento.
- Copia di sicurezza rovinata o non apribile: senza la modalita' wt, sovrascrivere un file piu' lungo lascia byte in coda (JSON non valido); con tipi mime diversi i file arrivati da WhatsApp o Drive non si vedono nel selettore.  
  *Contromisura:* L'actual Android di rememberSalvaFile e rememberApriFile riprende esattamente CreateDocument("application/json"), OpenDocument con application/json, application/octet-stream, text/plain e openOutputStream(uri, "wt"); prova salva e ripristina su un'installazione pulita (CopiaTest).
- Versione sbagliata nella copia e nelle Informazioni: nel comune non c'e' il BuildConfig dell'app (il modulo KMP non ha versione).  
  *Contromisura:* InfoApp riempita da FonotecaApp con BuildConfig.VERSION_NAME e AGGIORNAMENTI_URL dell'app; nessun BuildConfig nel comune.
- Messaggi sbagliati nell'importazione da Spotify se la conversione da WorkInfo sbaglia (progress solo in RUNNING, outputData negli altri stati, 'In pausa' con ENQUEUED e runAttemptCount maggiore di 0, chiave "preferiti" scritta a mano).  
  *Contromisura:* Conversione WorkInfo in StatoImportazione nell'app con una prova per ogni stato e frasi identiche; ImportaSpotifyTest su emulatore.
- LocalServizi non fornito in un punto (per esempio un avviso fuori dal provider): l'app si chiude all'apertura di quella schermata.  
  *Contromisura:* LocalServizi provides app nello stesso CompositionLocalProvider di MainActivity che avvolge Guscio, AvvisoAggiornamento e GuidaBatteria; giro di tutte le schermate sull'emulatore a ogni passo.
- Aspetto diverso per le versioni di Compose: il comune compila con Compose Multiplatform 1.12.2 mentre il telefono usa androidx Compose 1.13.0 e material3 1.5.0 dal BOM; se Gradle risolvesse versioni piu' basse cambierebbero disegno e misure.  
  *Contromisura:* dependencyInsight su :app per confermare 1.13.0 e 1.5.0; nel comune nessuna API solo 1.13; confronto di schermate prima e dopo (player nei tre temi, coda, testo, audio, timer, impostazioni, aspetto, importa).
- Caratteri diversi: Caratteri (R.font) diventa risorsa Compose; il diario in JetBrains Mono e tutti i testi del tema potrebbero cambiare o arrivare in ritardo al primo fotogramma.  
  *Contromisura:* Confronto di schermate con i font del gruppo temi; nel diario la stessa FontFamily anche se diventa @Composable.
- Trasformare Riproduzione in interfaccia rompe ServizioFonoteca, AlberoAuto, CostruttoreRadio, FonotecaApp e le prove (AutoTest), o perde il collegamento alCambioBrano verso la rotazione dei temi e la cronologia.  
  *Contromisura:* Interfaccia con gli stessi nomi dei membri, classe Media3 rinominata (RiproduzioneMedia3) solo nei punti di costruzione; collega() e alCambioBrano in FonotecaApp invariati; le 94 prove, AutoTest e una prova del tema 'a ogni brano'.
- Player o coda cambiati sul telefono per servire il PC (copertina limitata in altezza, righe da 52 dp).  
  *Contromisura:* Ogni adattamento PC entra come parametro o CompositionLocal con valore predefinito uguale a oggi (fillMaxWidth().aspectRatio(1f), righe 64 dp); il telefono non passa nulla.
- Ordine o presenza delle sezioni delle Impostazioni diversi dopo la divisione in comune e slot Android.  
  *Contromisura:* Slot disegnati negli stessi punti (Radio, Scaricamenti, Libreria; SoundCloud, Aggiornamenti, Schermo spento, Informazioni) e confronto della pagina intera prima e dopo.
- Correggere la scritta 'DA SPOTIFY A FONOTECA' (Importa.kt, riga 60) cambia l'interfaccia Android, contro la regola 'identica'.  
  *Contromisura:* E' una correzione dovuta alla regola del marchio: passo separato, con l'ok di Claudio, fuori dallo spostamento.
- Accesso a YouTube Music rotto se Accesso.kt o Account si spostano adesso (WebView, cookie, Keystore; flusso corretto il 26/11).  
  *Contromisura:* Accesso.kt resta nell'app nella fase 1 e Pagine.kt la raggiunge con LocalPaginePiattaforma; dopo lo spostamento di Pagine.kt prova completa di Collega, Ricollega ed Esci su telefono vero.
- Versione di rilascio (R8) che si rompe per classi spostate in una libreria (Copia con kotlinx.serialization, Room).  
  *Contromisura:* Regole consumer nel comune per serializzazione e Room; build release e misura e aggiornamento sopra la versione installata a ogni passo, come gia' previsto nel piano.

### schermate-sfoglia

- Dipendenze circolari fra i cinque file e i vicini: Pagine.kt chiama PaginaRaccolta (Home.kt), PaginaPlaylistLocale e PaginaAlbumScaricato (Libreria.kt); Home, Libreria, Cerca e MenuBrano usano Destinazione e LocalNavigazione di Pagine.kt; Schermate.kt usa LocalAzioniBrano di MenuBrano.kt e MenuBrano usa Copertina di Schermate.kt; tutti usano Scheda, Testata, StatoVuoto (Guscio.kt) e AzioneTesto (Coda.kt). Il comune non vede l'app: spostando un file intero alla volta la compilazione si rompe.  
  *Contromisura:* Prima i pezzi puri con lo stesso package (Destinazione, Navigazione, LocalNavigazione; AzioniBrano, LocalAzioniBrano; Scheda, Testata, StatoVuoto; AzioneTesto; StatoLavoro, Diagnostica, StatoAccount, StatoSoundCloud; interfaccia Riproduzione con StatoPlayer), poi un file per passo, con le prove e l'emulatore a ogni passo: Schermate.kt, MenuBrano.kt, Pagine.kt senza PaginaDestinazione, Libreria.kt, Home.kt (dopo MotoreHome), Cerca.kt, infine PaginaDestinazione con PaginePiattaforma.
- Classi doppie quando un file si divide fra app e comune con lo stesso nome e package: le funzioni di primo livello finiscono in classi come it.fonoteca.ui.pagine.PagineKt, it.fonoteca.ui.libreria.LibreriaKt, it.fonoteca.player.RiproduzioneKt, it.fonoteca.ui.GuscioKt; se esistono in tutti e due i moduli la build si ferma con 'Duplicate class'. Lo stesso se una dichiarazione spostata (Diagnostica, StatoLavoro, StatoAccount, AzioneTesto) resta anche nell'app. Cambiare package invece rompe gli import di fuori (Impostazioni.kt riga 66, CostruttoreRadio.kt righe 17 e 74, Accesso.kt riga 21, Guscio.kt righe 41-47).  
  *Contromisura:* Package invariati; la parte che resta nell'app prende un altro nome di file (PagineAndroid.kt, RiproduzioneMedia3.kt, GuscioAndroid.kt) o @file:JvmName; ogni dichiarazione si toglie dall'app nello stesso commit in cui entra nel comune; dopo ogni passo build di debug e di rilascio con R8.
- Funzioni del telefono che spariscono senza errori: archivio e importatoreSpotify a null vogliono dire 'non c'è'. Se l'implementazione Android li lasciasse null per sbaglio (o se si usasse un CompositionLocal con null predefinito), sul telefono sparirebbero 'Scarica', l'avanzamento, 'Togli dall'archivio · BTY', la linguetta 'Album scaricati', 'Ascolta gli scaricati' e 'Importa tutta come playlist', senza crash; nessuna delle 94 prove copre queste schermate.  
  *Contromisura:* Membri dell'interfaccia Servizi senza valore predefinito (il compilatore obbliga FonotecaApp a dichiararli); i CompositionLocal obbligatori con errore come valore predefinito; a ogni passo sull'emulatore l'elenco: Libreria con 'Scaricati' e 'Album scaricati', album con 'Scarica' e avanzamento, menu ⋯ con 'Scarica' o 'Togli dall'archivio · BTY', Home offline con 'Ascolta gli scaricati', link Spotify con 'Importa tutta come playlist', Toast dopo 'Aggiungi in coda'; meglio ancora una prova strumentata che controlli che FonotecaApp.archivio non sia null.
- La ricerca perde lo stato: oggi CercaViewModel vive nel ViewModelStore dell'Activity e sopravvive al cambio di scheda, al ritorno da un album aperto dalla ricerca e alla rotazione. Sostituirlo con un remember o con uno stato della schermata farebbe ripartire la ricerca ogni volta.  
  *Contromisura:* Tenere ViewModel con gli artefatti multipiattaforma JetBrains 2.11.0 (su Android diventano gli androidx 2.11.1 di oggi) e `viewModel { CercaViewModel() }`; controllare con :app:dependencies che lifecycle resti 2.11.1; sull'emulatore cercare, andare in Home e tornare, aprire un album e tornare indietro: testo e risultati devono esserci ancora.
- Versioni e dipendenze del comune: oggi comune/build.gradle.kts non ha né Compose né dipendenze. Il comune compila con Compose Multiplatform 1.12.2 (API androidx 1.12) mentre il telefono gira con il BOM 2026.11.01 (Compose 1.13.0, material3 1.5.0): a runtime Gradle prende le versioni più alte e il telefono resta identico, ma se l'app perde il BOM o le dipendenze dirette scende alla 1.12 e cambiano dettagli (ModalBottomSheet, ripple, testi).  
  *Contromisura:* Nel comune plugin org.jetbrains.compose e kotlin.plugin.compose, compose runtime, foundation, ui e material3, lifecycle JetBrains, reorderable 3.1.0, coroutines e project(':sorgenti'); nell'app restano BOM e dipendenze dirette; dopo ogni passo confrontare :app:dependencies (compose-ui, foundation, material3, lifecycle) con quello di oggi; niente API successive alla 1.12 nel comune; passare a CMP 1.13 quando è stabile.
- Avvisi diversi o crash: i Toast di oggi partono dal thread principale con il contesto dell'Activity; un Avviso Android scritto con un altro contesto, o chiamato da un thread di sottofondo (per esempio da dentro Libreria o Archivio), cambierebbe comportamento o farebbe cadere l'app (Toast fuori dal thread principale).  
  *Contromisura:* Creare l'Avviso Android in MainActivity.setContent con l'Activity (stesso tema Theme.Fonoteca dell'applicazione) e chiamarlo solo dove oggi c'è il Toast (lambda dei clic e coroutine di rememberCoroutineScope, sul thread principale); stessi testi e LENGTH_SHORT.
- Home che non si aggiorna più da sola al ritorno della rete (punto 5 del piano del 26/11) se l'osservatore non si registra, o callback che resta registrato se close() non viene chiamato.  
  *Contromisura:* Implementazione Android copiata riga per riga (registerDefaultNetworkCallback, che chiama subito onAvailable se c'è rete, dentro runCatching; unregister in onDispose); prova sull'emulatore: modalità aereo, Home con 'SEI OFFLINE', rete di nuovo, la Home si prepara senza toccare 'Riprova'.
- Smistamento delle pagine: spostando PaginaDestinazione si può perdere un dettaglio: Impostazioni, Aspetto e Audio senza la riga 'Indietro'; Audio con daImpostazioni = true e chiudi = nav.indietro; Aspetto con app.temi; ImportaSpotify e AccessoYtm sotto la riga 'Indietro'.  
  *Contromisura:* Implementazione Android di PaginePiattaforma con il codice di oggi copiato senza modifiche; prova sull'emulatore: ingranaggio, Aspetto, indietro, Audio, indietro; Libreria, 'Importa da Spotify', indietro; 'Collega' YouTube Music, indietro; album da Cerca, indietro.
- Queste schermate leggono il database direttamente (app.db.catalogo(), playlistViste(), preferiti(), ascolti()): non possono andare nel comune prima di FonotecaDb; un database spostato con nome, versione o schema diversi farebbe sparire libreria e playlist degli utenti dopo l'aggiornamento.  
  *Contromisura:* Spostarle solo dopo il passo del database (Room KMP con lo stesso file fonoteca.db, le stesse entità e la versione 4, schemi esportati confrontati, prova di aggiornamento da un database della 0.8.x con dati veri).
- Testi del telefono cambiati per sbaglio mentre si rendono dipendenti dalla piattaforma: 'Sul telefono' e 'sul telefono restano' (Libreria 288 e 238), avviso offline di Home righe 156-157, conferma di eliminazione Libreria riga 350, Libreria righe 148 e 166.  
  *Contromisura:* Sul telefono stesse stringhe carattere per carattere: le varianti del PC solo nel ramo 'archivio == null' o con Piattaforma.dispositivo = 'telefono'; nel diff di ogni passo controllare tutte le stringhe fra virgolette dei cinque file.
- Sul PC (fase 2) alcune cose comuni vanno provate prima di fidarsi: ViewModelStoreOwner nella finestra, Dispatchers.Main, Invio che chiama onSearch, Esc che chiude Dialog e ModalBottomSheet, Rete.inizializza() all'avvio, OspiteAzioniBrano attorno al contenuto (altrimenti il menu ⋯ non fa nulla), LazyRow e righe con horizontalScroll che col mouse scorrono solo con Maiusc+rotella.  
  *Contromisura:* Una prova minima del guscio PC con SchermataCerca, MenuBrano e una PaginaAlbumVista prima di portare il resto; fornire LocalViewModelStoreOwner se manca; Rete.inizializza() nel main del PC come FonotecaApp.onCreate riga 27; OspiteAzioniBrano e i CompositionLocal forniti alla radice della finestra.

### tema

- Caratteri passati alle risorse Compose: su Android cambia il caricamento (asset composeResources invece di res/font), Font(Res.font.x) è @Composable e, se nel modulo comune le risorse Android non sono abilitate, i font non entrano nell'APK e l'app si chiude al primo testo (MissingResourceException). Né la compilazione né le prove JVM se ne accorgono.  
  *Contromisura:* Usare l'expect/actual con Font(R.font.x) nell'actual Android (stesso caricamento di oggi). Se si scelgono comunque le risorse Compose: android { androidResources { enable = true } } in comune, Temi e predefinito di LocalTema riscritti, font in un solo posto, avvio dell'APK debug e release sull'emulatore e confronto delle schermate prima di andare avanti.
- Una differenza di aspetto che nessuna prova automatica vede (font, pesi, forme, sfondi, colori).  
  *Contromisura:* Schermate prima e dopo ogni passo sull'emulatore con 'Riduci animazioni' acceso: lo sfondo è fermo (tempo 12), in Segnale spariscono puntini e sfarfallio, le barre del brano in ascolto sono ferme, quindi il confronto può essere pixel per pixel. Per i tre temi: Impostazioni > Aspetto (mostra le tre anteprime con titolo, colori e tasto play nei loro caratteri), Home, Libreria con righe e numeri BTY, player e mini player; anche sulla build release (R8 e isShrinkResources).
- Impostazioni dei temi degli utenti perse o cambiate: Preferenze salva i nomi delle costanti (CROMO, SEGNALE, FREQUENZA, FISSO, ROTAZIONE, GIORNALIERA, APERTURA, ORARIA, BRANO, CASUALE e le fasce in aspetto_fascia_<nome minuscolo>) ed enumO torna in silenzio al predefinito se un nome non c'è più; l'ordine di IdTema.entries decide quale tema esce con le rotazioni a giorno, ad apertura e a brano.  
  *Contromisura:* Spostare gli enum senza rinominare né riordinare le costanti (cambia solo il file); stesso file DataStore 'impostazioni' e stesse chiavi aspetto_*; prova di aggiornamento sopra la 0.8.x con impostazioni non predefinite (rotazione secondo l'ora, Segnale escluso, riduci animazioni acceso) e controllo che tema e scelte restino.
- Due DataStore sullo stesso file nello stesso processo (per esempio uno creato in comune e uno dal delegato preferencesDataStore dell'app): DataStore si ferma con IllegalStateException all'avvio.  
  *Contromisura:* Una sola Preferenze, creata in FonotecaApp come oggi; MotoreTemi riceve solo ArchivioAspetto. Se Preferenze passa in comune, il DataStore le arriva da fuori, su Android sempre quello del delegato (files/datastore/impostazioni.preferences_pb).
- Dipendenze all'indietro: comune non può vedere app, quindi MotoreTemi (Preferenze) e Schermate.kt (Riproduzione, MenuBrano, Toast) non compilano in comune finché ciò che usano è nell'app.  
  *Contromisura:* Ordine a piccoli passi, ognuno con prove ed emulatore: 1) IdTema estratto in un file suo, Rotazione.kt e RotazioneTest; 2) Forme.kt e Icone.kt (qui arriva Compose in comune); 3) caratteri (expect/actual e TTF) e Tema.kt; 4) Componenti.kt e Sfondi.kt; 5) ArchivioAspetto e MotoreTemi.kt; 6) Lettore, StatoPlayer, LocalRiproduzione, AzioniBrano e LocalAvvisi in comune; 7) Schermate.kt; 8) Finestra e Bottone da Avvisi.kt.
- Doppioni silenziosi: se in un passo intermedio LocalTema, LocalRiproduzione o LocalAzioniBrano esistessero in due copie con package diversi, chi legge prenderebbe il valore predefinito (tema sempre Frequenza, nessun brano evidenziato, menu ⋯ che non si apre) senza errori.  
  *Contromisura:* Spostare con git mv mantenendo package e nome del file (stesso nome completo: un doppione dà subito l'errore Duplicate class). Per i file divisi usare nomi nuovi in comune (Finestre.kt, AzioniBrano.kt, Lettore.kt): con lo stesso nome e package nascerebbero due classi AvvisiKt o MenuBranoKt.
- Il messaggio 'In coda: <titolo>' sparisce se LocalAvvisi non viene fornito in MainActivity (un predefinito vuoto non darebbe errori).  
  *Contromisura:* Predefinito che fallisce (error('LocalAvvisi non fornito')) e provider in MainActivity accanto a LocalTema con il Toast di oggi; prova del trascinamento a destra e dell'azione di accessibilità 'Aggiungi in coda' su una riga.
- Prove che smettono di girare: RotazioneTest nel jvmTest di comune esce da :app:testDebugUnitTest, l'unico comando del CI insieme a :sorgenti:test (controllo-librerie.yml riga 44, rilascio.yml riga 96).  
  *Contromisura:* Aggiungere :comune:jvmTest ai due workflow e al comando locale delle prove; il conteggio delle 94 prove deve restare uguale.
- Versioni di Compose su Android cambiate dal modulo comune: Compose Multiplatform 1.12.2 porta per Android androidx.compose 1.12 e il suo material3; se non vince la BOM 2026.11.01 dell'app (ui e foundation 1.13.0, material3 1.5.0), cambiano misure dei testi e componenti. Lo stesso vale per Coil (Copertina) se comune dichiarasse un'altra versione.  
  *Contromisura:* Confrontare :app:dependencies --configuration releaseRuntimeClasspath prima e dopo il passo in cui arriva Compose in comune: androidx.compose.*, material3 e coil devono restare quelli di oggi; in comune usare le stesse voci del catalogo libs.
- Compilatore Compose diverso nel modulo comune (plugin mancante o opzioni diverse da quelle dell'app).  
  *Contromisura:* Applicare org.jetbrains.kotlin.plugin.compose della stessa versione di Kotlin (2.4.21) con le opzioni predefinite come in app; lasciare @Immutable su Tema, ColoriTema e CaratteriTema.
- Import Android inutilizzati in Schermate.kt (FonotecaApp, BranoEntita, BranoArchiviato, Scheda, StatoVuoto, Testata) impediscono la compilazione in comune.  
  *Contromisura:* Toglierli nello stesso passo dello spostamento: non cambiano niente nell'app.
- La chiave del brano in ascolto è ricalcolata a mano in più punti (Schermate.kt riga 159, Guscio.kt riga 253, MotoreHome.kt riga 124, Riproducibile.chiave in player/Risolutore.kt, Brano.chiave() in dati/Conversioni.kt) e deve coincidere con il mediaId pubblicato da Riproduzione.inAscolto: se un lato cambia formato il titolo non si colora più e le barre non compaiono.  
  *Contromisura:* Spostare Schermate.kt senza toccare il formato; poi una sola funzione comune per la chiave (yt:<id> e sc:<id>) con una prova. Il lettore del PC deve pubblicare lo stesso formato.
- Font tolti solo dalla release: una mappa da nome a font fatta con riflessione o con getIdentifier verrebbe ripulita da R8 con isShrinkResources.  
  *Contromisura:* when esplicito sulle costanti R.font nell'actual Android; provare anche l'APK release e la variante misura sull'emulatore.
- Sfondi tarati in pixel: correggerli in dp nel codice comune per farli tornare sul PC cambierebbe il telefono (puntini, righe del monitor, fascia di luce, onde).  
  *Contromisura:* In fase 1 nessun cambio; in fase 2 un fattore di scala solo per il desktop (parametro di SfondoTema o CompositionLocal con predefinito 1, cioè il comportamento di oggi).

## Domande aperte per Claudio

- Compose Multiplatform: confermi la 1.13.0-rc01 adesso e il passaggio alla 1.13.0 appena esce, comunque prima di distribuire il programma per Windows? La rc serve solo a compilare il codice comune: sul telefono restano le librerie stabili del BOM. L'alternativa è la 1.12.2 stabile, che però compila il menu ⋯ (ModalBottomSheet, API sperimentale) contro una alpha di Material3; il rischio è una chiusura dell'app che si vede solo usandola.
- Il ramo correzione-android12 (desugar_jdk_libs_nio e scripts/controlla_api.py) non è ancora in main e tocca, come la fase 1, il catalogo e rilascio.yml. Lo porto in main e poi in app-pc prima della fetta 1? controlla_api.py servirebbe anche come controllo a ogni fetta che aggiunge librerie al comune.
- C'è un difetto già presente: Riproduzione.collega() usa context.mainExecutor, che esiste solo da Android 9, mentre l'app dichiara Android 8 (minSdk 26). Su Android 8.0 e 8.1 l'app si chiuderebbe all'apertura. Lo correggo con ContextCompat.getMainExecutor in un commit a parte su main, fuori dalla fase 1?
- Restano scritte con il vecchio nome: «DA SPOTIFY A FONOTECA» nella pagina Importa (Importa.kt riga 60, visibile), «Fonoteca prova 2000» come nome della variante di misura e «Caratteri incorporati in Fonoteca» in assets/licenze/CARATTERI.txt (non visibile). Le correggo con Marchio in un passo a parte? La fase 1 non cambia nessun testo visibile.
- Per provare gli effetti dei temi sui telefoni vecchi (fetta 11): posso creare un emulatore con l'immagine Android 12 (API 31) già installata e scaricare quella di Android 8 o 10 (circa 2 GB)?
- Copia di sicurezza sul PC: nella fase 1 la parte con la scelta dei file resta solo sul telefono. Ti serve sul PC già nella fase 2, come ponte dal telefono al PC finché non arriva l'allineamento automatico (fase 5)?
- Mentre la fase 1 è in corso, conviene non modificare su main i file che si spostano (temi, schermate, dati) e portare poi in app-pc le correzioni urgenti per il telefono. Va bene?
- Per la prova finale di aggiornamento (fetta 12): posso usare la chiave in keystore/ per costruire una release firmata di prova, solo da installare sull'emulatore sopra la 0.8.0 pubblicata e mai da pubblicare?
