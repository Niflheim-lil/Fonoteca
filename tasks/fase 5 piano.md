# Fase 5: telefono e PC allineati da soli sulla rete di casa (piano del 08/12/2026)

Richiesta di Claudio (risposta 4 del 26/11, `tasks/app PC 2026-11-26.md`): "con l'app unica, telefono e PC si allineano
da soli (preferiti, playlist, cronologia, impostazioni)". Strada scelta: la rete Wi-Fi di casa, senza servizi in rete.

**Obiettivo della fase:** Claudio abbina una volta telefono e PC con un codice di 6 cifre; da quel momento, quando
sono sulla stessa rete, preferiti, playlist, cronologia e impostazioni diventano uguali in pochi secondi, senza
perdere niente di quello che c'era prima su nessuno dei due.

**Prova di riuscita:** sulla stessa macchina, emulatore e PC abbinati: un cuore, una playlist nuova, un brano tolto,
un tema cambiato su uno compaiono sull'altro in meno di 5 secondi; le modifiche fatte "fuori casa" su tutti e due si
uniscono al rientro; una prima unione fra due librerie piene non crea doppioni e non perde niente.

Strumenti e prove della fase in `Musica personale\fase5-strumenti\` (accanto al repository, come per le altre fasi).

## Scelte già fatte da Claudio

- Allineamento sulla rete Wi-Fi di casa, da solo, in pochi secondi quando i due dispositivi sono sulla stessa rete.
  Niente servizi in rete né server.
- Abbinamento una volta sola con un codice di 6 cifre.
- Si allineano preferiti, playlist, cronologia e impostazioni.
- Per ogni elemento vale l'ultima modifica; ciò che si cancella su un dispositivo si cancella anche sull'altro.
- Fuori casa le modifiche restano e si allineano al rientro.
- Ogni amico abbina i propri dispositivi.
- Già decise prima: solo Windows, sul PC solo streaming (niente scaricamenti).

## Regole di tutta la fase

Valgono le regole della fase 2 (`fase2-strumenti\regole.md`), con queste differenze e aggiunte:

- **Database:** lo schema passa da 4 a 5 **solo nella fetta Z2**, con una migrazione scritta a mano e provata. Nessuna
  altra fetta cambia lo schema.
- **Il telefono resta identico** finché la Z8 non accende la sezione "Telefono e PC": le fette prima aggiungono
  codice che lavora in silenzio (inneschi del database) o che non parte (rete).
- **Dati veri mai abbinati:** l'app `it.fonoteca.prova` dell'emulatore (dati veri di Claudio) e la cartella
  `%APPDATA%\Brotify` non si abbinano mai nelle prove. Per l'allineamento si usano solo la variante misura
  sull'emulatore (dati finti) e le cartelle `%APPDATA%\Brotify-prova\<fetta>-<n>` sul PC.
- **Nessuna richiesta a YouTube o SoundCloud** in nessuna prova della fase: l'allineamento non va su internet. La riga
  del Vigile della prova di fumo deve restare quella di prima.
- **Nuova dipendenza dichiarata:** Bouncy Castle (solo nella Z5), anche nell'APK. Ogni altra fetta lascia le
  dipendenze dell'APK identiche.
- **Il PC non apre mai porte di rete in ascolto** (resta solo il socket locale dell'istanza singola, che non è una
  porta di rete).

---

## 1. Cosa si allinea e cosa no

Letto nel codice di oggi (`comune/src/commonMain/kotlin/it/fonoteca/dati/Entita.kt`, `Dao.kt`, `Preferenze.kt`,
`Copia.kt`, `pc/.../ImpostazioniPc.kt`, `app/.../FonotecaApp.kt`, `Account.kt`).

### Si allinea

| Cosa | Dove sta oggi | Come si riconosce "lo stesso" su due dispositivi |
|---|---|---|
| Brani preferiti (cuore) | tabella `preferiti_brani` (chiave del brano e ora) | la chiave del brano, "yt:..." o "sc:...", uguale ovunque |
| Album preferiti | `preferiti_album` più i dati dell'album in `album` | l'id dell'album |
| Playlist create a mano | `playlist` (nome, immagine, ora) e `voci_playlist` (brani in ordine) | un codice nuovo della playlist (`uid`, vedi 2.2) |
| Immagine scelta a mano di una playlist | file in `immagini-playlist`, indirizzo "file:" nella playlist | viaggia dentro la playlist, come già fa la copia di sicurezza |
| Playlist importate o seguite (Spotify, SoundCloud) | stesse tabelle, `seguita` e `idEsterno` | il loro `idEsterno` ("spotify:...", "sc:pl:..."): se tutti e due le hanno importate, diventano una |
| Cronologia degli ascolti | `ascolti`, scritta dal lettore del telefono (`ServizioFonoteca.kt:267`), del PC (`MemoriaLettore.kt:103`) e dall'importazione di Spotify | brano più ora di inizio: è la stessa regola che l'importazione usa già per non contare due volte un ascolto (`MotoreImportaSpotify.kt:405`) |
| Abbinamenti con Spotify | `abbinamenti_spotify` | la chiave di Spotify. Proposta: si allineano, così "Togli" nella pagina Importa vale su tutti e due e un'altra importazione dello stesso zip non rifà le ricerche su YouTube (meno richieste dalla rete di casa) |
| Impostazioni di Aspetto | DataStore: modo, tema fisso, temi in rotazione, tipo di rotazione, tema per fascia, Riduci animazioni | il nome del gruppo "aspetto" |
| Impostazioni audio condivise | volume uniforme, compressione, dissolvenza | gruppo "audio" |
| Modo della radio | `coda_modo_radio` | gruppo "radio" |

I dati dei brani e degli album (titolo, artisti, copertina) non sono elementi a sé: viaggiano insieme al preferito,
alla playlist o all'ascolto che li usa, e si aggiungono solo se mancano (come fa oggi `inserisciSeMancano`).

### Resta su un solo dispositivo

| Cosa | Dove sta | Perché |
|---|---|---|
| Equalizzatore (acceso, curve, preset) | `audio_eq`, `audio_guadagni`, `audio_preset` | dipende da cuffie e casse: quelle del telefono e quelle del PC suonano diverse. È una proposta: spostarlo fra le cose allineate costa poco |
| Precarica e "Scarica solo con il Wi-Fi" | `audio_precarica`, `scaricamenti_solo_wifi` | esistono solo sul telefono (dati mobili) |
| Coda e punto di ascolto | tabella `coda`, `coda_indice`, `coda_posizione_ms`; sul PC la coda salvata del lettore | ogni dispositivo ha la sua musica in corso |
| Contatore delle aperture e ultimo tema della rotazione | `aspetto_aperture`, `aspetto_ultimo_tema` | servono alla rotazione di quel dispositivo |
| Impostazioni del PC | chiavi `pc_*` in `ImpostazioniPc.kt`: finestra, volume dell'app, area di notifica, motore grafico, tasti multimediali, ultimo controllo degli aggiornamenti | sono proprie della finestra e di Windows |
| Scaricamenti del telefono | tabella `catalogo` (numeri, file) e cartella `archivio` | il PC ascolta solo in streaming |
| Accesso a YouTube Music | telefono: `account_ytm.bin` e preferenze "account"; PC: file cifrato con DPAPI | vedi sotto |
| Profilo SoundCloud collegato | preferenze "soundcloud" sul telefono, archivio del PC | è un collegamento del dispositivo; le playlist arrivate da SoundCloud invece si allineano (sono nel database) |
| Stato dell'importazione da Spotify | lavoro "importa-spotify" del telefono, `importa\lavoro.json` del PC, lo zip, `spotify_ascolti_fino_a` | è il lavoro in corso su quel dispositivo; i **risultati** (preferiti, playlist, cronologia, abbinamenti) si allineano |
| Home, testi salvati, copertine | `home.json`, `testi`, cache | si rifanno da soli. Dopo un allineamento la Home **non** si rifà subito (si rifarebbe da YouTube): aspetta il suo turno di sempre |
| Aggiornamenti, novità, primo avvio | preferenze "aggiornamenti", "primo_avvio" | sono del dispositivo |
| Abbinamenti e chiavi dell'allineamento | nuovi, cartella `allineamento` | mai nella copia di sicurezza né nel backup di Google |

### Perché l'accesso a YouTube Music non si allinea

1. I cookie sono la chiave dell'account Google: mandarli da un dispositivo all'altro vuol dire una copia in più da
   proteggere.
2. Google vedrebbe la stessa sessione usata da due dispositivi diversi e potrebbe chiedere di rientrare su tutti e due.
3. Si romperebbe la regola della fase 3: "scollegare il PC non scollega il telefono".
4. L'accesso sul PC c'è già (fase 3) e si fa una volta sola.

In più: **un cuore che arriva con l'allineamento non si manda a YouTube Music.** Il "mi piace" lo manda solo il
dispositivo dove hai toccato il cuore (oggi `Libreria.cambiaPreferito`). L'allineamento scrive nel database
direttamente, senza passare da lì: niente richieste doppie.

---

## 2. Modello dei dati per l'allineamento

### 2.1 Come si segnano modifiche e cancellazioni

**Scelta: ogni elemento ricorda l'ora della sua ultima modifica, e chi si cancella lascia un marcatore.** Non si usa un
registro delle operazioni.

Perché:
- Se un allineamento si interrompe a metà o si ripete, rifarlo non cambia niente. Un registro invece va riletto
  nell'ordine giusto, una volta sola.
- Funziona con tre o più dispositivi in qualunque ordine (telefono, PC, secondo PC).
- La prima unione funziona anche con i dati di prima dell'aggiornamento, che un registro non avrebbe.
- Non cresce senza fine: un elemento è una riga, anche se lo cambi cento volte.

**Chi scrive i segni: il database da solo.** Si usano gli "inneschi" di SQLite (trigger): a ogni aggiunta, modifica o
cancellazione nelle tabelle allineate, il database scrive da sé il segno. Oggi ci sono circa 40 punti nel codice che
scrivono queste tabelle (cuore, playlist, importazione da Spotify, SoundCloud, lettore del telefono e del PC,
pagina Importa, ripristino della copia). Con gli inneschi non se ne dimentica nessuno, neanche in futuro.

Tabelle nuove (schema 5):

| Tabella | Cosa contiene |
|---|---|
| `allinea_righe` | una riga per elemento: tipo, chiave, ora della modifica, numero progressivo locale, segno di cancellazione |
| `allinea_stato` | una riga sola: ultimo orologio e ultimo numero progressivo del dispositivo |
| `allinea_dispositivi` | per ogni dispositivo abbinato: nome, fino a quale numero ha già ricevuto, ultimo allineamento. Le chiavi segrete NON stanno qui |
| `allinea_impostazioni` | il valore dei gruppi di impostazioni allineate (aspetto, audio, radio), scritto da `Preferenze` quando cambiano |

Il numero progressivo serve a chiedere "dammi solo quello che è cambiato dall'ultima volta". Ogni dispositivo
ricorda, per ciascun altro, fin dove è arrivato.

Le impostazioni stanno nel DataStore, non nel database. Per allinearle, `Preferenze.salvaAspetto`, `salvaAudio` (solo la
parte condivisa) e `salvaModoRadio` scrivono anche in `allinea_impostazioni`, e l'innesco fa il resto. Questo avviene
tramite un parametro nuovo con predefinito null: senza abbinamenti il telefono si comporta come oggi.

### 2.2 Le chiavi degli elementi

| Elemento | Chiave |
|---|---|
| Preferito | chiave del brano |
| Album preferito | id dell'album |
| Playlist | colonna nuova `uid` nella tabella `playlist`. È l'unico cambio a una tabella esistente. Importate o seguite: "ext:" più `idEsterno`. Create a mano prima dell'aggiornamento: "p:" più ora di creazione più numero della playlist. Così la copia del telefono già ripristinata sul PC (fase 2, W3) ha lo stesso codice, perché la copia conserva numero e ora di creazione. Nuove dopo l'aggiornamento: "p:" più ora di creazione e numero, come quelle di prima (lo scrive l'innesco `allinea_pl_ins`); suffisso a caso solo se il codice c'è già (vedi 2.7) |
| Brano dentro una playlist | codice della playlist più chiave del brano (se la risposta alla domanda 1 è "per brano") |
| Ordine dei brani di una playlist | codice della playlist |
| Ascolto | chiave del brano più ora di inizio |
| Abbinamento con Spotify | chiave di Spotify |
| Gruppo di impostazioni | "aspetto", "audio", "radio" |

**Playlist, elemento per elemento (domanda 1).** Proposta: nelle playlist create a mano l'elemento è il singolo brano
(c'è o non c'è, con la sua ora), più l'ordine e il nome, ciascuno con la sua ora. Così, se aggiungi un brano sul
telefono e un altro sul PC mentre sono lontani, restano tutti e due. Se rinomini sul PC e aggiungi sul telefono, valgono
tutte e due le cose. Le playlist seguite (Spotify, SoundCloud), che si riscrivono intere a ogni aggiornamento, valgono
come un blocco unico. "Riordina" e "Togli dalla playlist" (oggi riscrivono tutta la playlist con `impostaBrani`)
passano da una funzione nuova che segna solo i brani davvero tolti e l'ordine. Altrimenti un riordino sul PC farebbe
tornare un brano tolto nel frattempo sul telefono.

### 2.3 Gli orologi che non coincidono

- **Orologio ibrido:** ogni modifica prende l'ora più grande fra l'ora del dispositivo e l'ultima ora conosciuta più
  uno. Quando arrivano modifiche dall'altro, l'orologio locale si porta oltre la più recente. Quindi **una modifica
  fatta dopo aver ricevuto vince sempre**, anche con l'orologio indietro.
- L'ora decide solo fra due modifiche fatte mentre i dispositivi erano lontani. A parità vince il codice del
  dispositivo più alto, così tutti e due decidono uguale.
- **Controllo all'inizio di ogni allineamento:** i due si scambiano l'ora.
  - Oltre 2 minuti di differenza: avviso ("controlla data e ora"), ma l'allineamento si fa.
  - Una modifica con l'ora oltre 24 ore nel futuro: l'allineamento si ferma e lo dice. Un telefono con la data
    sbagliata di un anno vincerebbe per sempre su tutto.

### 2.4 Migrazione del database dalla versione 4 alla 5

È la parte più delicata: arriva sui telefoni degli amici (0.9.0) con l'aggiornamento da GitHub. Si fa in una sola
transazione. O passa tutta, o il database resta com'era.

1. `ALTER TABLE playlist ADD COLUMN uid TEXT`, poi i codici come in 2.2 e un indice unico. Nel codice il campo è
   `uid: String? = null`, in fondo a `PlaylistEntita`. La copia di sicurezza lo porta da sola: le 0.9.0 ignorano i
   campi che non conoscono (`ignoreUnknownKeys`).
2. Le quattro tabelle nuove.
3. I segni di tutti gli elementi che ci sono già, con le ore che il database conosce:
   - preferiti e album preferiti: `quando`;
   - playlist e loro brani: `modificataIl`;
   - ascolti: nessun segno (la tabella `ascolti` è già il registro, vedi 2.7);
   - abbinamenti: `quando`;
   - impostazioni: ora zero.
4. Solo alla fine, gli inneschi.

Regole:
- **Solo SQL che gira su Android 8** (SQLite 3.18). Vietati: `ON CONFLICT ... DO UPDATE`, `RENAME COLUMN`,
  `DROP COLUMN`, funzioni finestra. Sì: `INSERT OR REPLACE`, `randomblob`, `julianday`. Il PC usa uno SQLite molto
  più nuovo: le prove sul PC non bastano, serve l'emulatore con Android 8 (Z0 e Z2).
- **Un solo elenco di migrazioni**, usato sia da `FonotecaDb.di` (telefono) sia da `apriDatabasePc` (PC), con una
  prova che lo controlla. Una migrazione dimenticata in uno dei due vuol dire un'app che non si apre più.
- Gli inneschi si ricreano a ogni apertura se mancano (`CREATE TRIGGER IF NOT EXISTS`), sia sui database nuovi che su
  quelli migrati.
- Si va solo avanti: una 0.9.0 non apre un database 5. Gli amici aggiornano solo in avanti. Nelle prove, per tornare
  indietro si reinstalla l'APK vecchio con i dati salvati.
- Gli inneschi lavorano anche senza abbinamenti. Così, quando un amico abbina per la prima volta, il database sa
  già cosa ha cancellato dopo l'aggiornamento.
- **Copia prima della migrazione (Z10, 09/12/2026):** `Migrazione4a5` comincia con `CopiaPrimaDellaCinque.fai`: dentro
  la transazione esclusiva, prima di ogni scrittura, copia `fonoteca.db` e il suo `-wal` in `fonoteca-prima-della-5.db`
  (e `-wal`) accanto all'originale (telefono: databases/, PC: cartella dei dati). Il `-shm` no (SQLite lo rifà; su
  Windows è bloccato). Solo per `fonoteca.db` alla 4 (mai per migrazione5.db e gli altri database delle prove, mai per
  database nuovi o già alla 5); una copia che c'è già non si tocca; se la copia non riesce la migrazione non parte.
  Esclusa dal backup di Google e dal passaggio a un telefono nuovo. Prove: `CopiaPrimaDellaCinqueTest`.

### 2.5 La prima unione

È il primo allineamento fra due dispositivi che hanno già dati. Il caso vero di Claudio: il PC ha la copia del
telefono ripristinata nella fase 2, poi tutti e due sono andati avanti per conto loro.

- **Prima di tutto, un'anteprima sul PC**, senza toccare niente: "Sul telefono: 19 playlist, 412 preferiti, 8.200
  ascolti. Sul PC: 17 playlist, 390 preferiti, 7.950 ascolti. Dopo l'unione: 21 playlist, 431 preferiti, 8.370
  ascolti. Queste playlist hanno lo stesso nome e diventano una sola: Estate, Corsa." Tasti "Unisci" e "Non ora".
- **Copia automatica** su tutti e due prima di unire (vedi 2.6).
- Regole:
  - preferiti: tutti quelli dei due (unione); quelli tolti dopo l'aggiornamento si tolgono anche sull'altro, e
    l'anteprima li elenca;
  - cronologia: tutti gli ascolti dei due, lo stesso ascolto (stesso brano, stessa ora di inizio) una volta sola. Niente
    doppioni dalla copia ripristinata sul PC;
  - playlist con lo stesso codice: una sola;
  - playlist create a mano con lo stesso nome (senza badare a maiuscole e spazi) ma codice diverso: diventano una
    sola, con i brani di tutte e due. Prima l'ordine di quella modificata più di recente, poi in fondo i brani che
    mancavano. L'altra sparisce con un segno di cancellazione, così un terzo dispositivo fa lo stesso;
  - abbinamenti con Spotify: il più recente;
  - impostazioni: quelle cambiate per ultime dopo l'aggiornamento; se nessuno le ha cambiate, quelle del telefono.
- **L'unione la calcola il PC** (ha lo schermo grande e, dopo aver ricevuto, tutti e due i dati). La scrive come
  modifiche sue, che poi tornano al telefono con l'allineamento normale.

### 2.6 Copia di sicurezza, copie automatiche e freno

- **Copia di sicurezza:** porta anche i codici delle playlist (da soli, vedi 2.4) e le ore degli elementi, in un campo
  nuovo facoltativo. `VERSIONE` resta 1, le copie vecchie si leggono come oggi. Il ripristino conserva quelle ore:
  una copia vecchia ripristinata non "vince" sulle modifiche più nuove degli altri dispositivi. Mai abbinamenti né
  chiavi.
- **Copie automatiche:** in `copie-allineamento` nella cartella dei dati. Si fanno prima della prima unione con un
  dispositivo e prima di ogni volta che scatta il freno. Si tengono le ultime 5.
- **Freno di sicurezza:** se un allineamento toglierebbe più di 20 elementi dello stesso tipo, oppure almeno 3 elementi e
  più del 10 % dei preferiti o delle playlist, si ferma e chiede: "Il PC vuole togliere 150 preferiti da questo telefono.
  Va bene?" [Sì, togli] [No, tienili].
  - **Decisione di Claudio, 08/12/2026: "va bene da 3 elementi in su".** La domanda del freno scatta solo con almeno 3
    elementi tolti E oltre il 10 %: con 5 preferiti e 1 tolto non scatta, con 20 preferiti e 3 tolti scatta (`Freno.minimo`
    in `RegoleAllineamento.kt`). Più di 20 dello stesso tipo ferma sempre.
  - Con "No" quegli elementi tornano presenti con l'ora di adesso, e tornano anche sull'altro.
  - Sul telefono in secondo piano la domanda aspetta l'apertura dell'app, con una notifica.
- **Emergenza:** nella sezione "Telefono e PC" l'elenco delle copie automatiche con "Torna a questa copia". C'è solo
  senza abbinamenti attivi, chiede conferma due volte e sostituisce la libreria in una transazione.

**Com'è fatta (Z3, 08/12/2026):**
- La copia porta, in un campo nuovo `allineamento` (`SegnoInCopia`), i segni di tutti gli elementi (tipo, chiave, ora, autore
  della versione, cancellato, valore) tranne le impostazioni; i codici delle playlist viaggiano già dentro `PlaylistEntita`.
  Mai `allinea_stato.dispositivo` (l'identità di chi ripristina resta sua), mai `allinea_dispositivi`, mai chiavi.
- Ripristino: i segni tornano con la loro ora originale (numero progressivo nuovo di chi ripristina, orologio portato oltre
  le ore arrivate; ore oltre 24 ore nel futuro ignorate). Una copia della 0.9.0 non li ha: codici "p:creataIl:id" e segni
  con l'ora di adesso, come prima.
- Copie automatiche: `CopieAutomatiche(cartellaDati, versioneApp).fai(db, MotivoCopia)` (motivi: prima unione, freno,
  torna), `elenco()`, `tornaAQuesta(db, copia)`; nome `copia-AAAA-MM-GG-HHmmss-mmm-motivo.json` in UTC; ultime 5. La Z4 e
  la Z8 le chiamano; nessuna schermata. La cartella è esclusa dal backup di Google.
- "Torna a questa copia" (`Copia.tornaAQuesta`): in una transazione svuota la parte personale e rimette quella della copia.
  Quello che cambia rispetto a prima ha un segno NUOVO (ora di adesso: cancellazione per ciò che nella copia non c'è,
  presenza per ciò che torna); quello che resta uguale riprende il suo segno di prima. Niente cancellazioni di massa con ore
  vecchie. Per la Z4: questi segni valgono come tutti gli altri, e il freno dell'altro dispositivo misura le cancellazioni
  nuove (3 elementi in su e oltre il 10 %) prima di applicarle. Il catalogo dei brani scaricati e la coda non si toccano.

### 2.7 Un solo vocabolario fra regole e database (fetta Z2u, 08/12/2026)

Le regole (Z1) e il database (Z2) erano state scritte in parallelo, ciascuna con i suoi codici. Dalla Z2u:

- **Un solo posto:** `comune/.../allineamento/VocabolarioAllineamento.kt` definisce i codici dei tipi (`TipoElemento`,
  gli stessi di prima: pb pa pl vp op as sp im), il separatore (carattere 31) e il segno del null (carattere 30), i
  prefissi dei codici delle playlist ("ext:", "p:"), i gruppi di impostazioni e il formato delle chiavi (voce = uid,
  separatore, brano; ascolto = brano, separatore, inizio) e dell'ordine (brani uniti dal separatore). Le stesse cose in
  SQL (`VocabolarioSql`) le usano la migrazione e gli inneschi. `TipiAllineati` della Z2 non c'è più. Lo SQL degli
  inneschi è rimasto identico carattere per carattere: i database già migrati non rifanno niente.
- **Lettura:** `statoAllineato()` (pacchetto dei dati) legge il database come lo vogliono le regole, un segno per
  elemento, con i valori presi dalle tabelle quando la riga non li porta; `RigaAllineamento.comeSegno()` è l'unica
  traduzione da riga a segno. La Z4 la usa per vista, impronta, prima unione e freno. Una prova lega le due parti: per
  ogni tipo i segni scritti dagli inneschi si leggono con le funzioni delle regole, e due database con gli stessi
  contenuti scritti in modi diversi (e un database migrato dalla 4 contro uno nuovo) danno la stessa impronta.
- **Contratti riconciliati** (KDoc di `Segno`), dove la Z1 e le deviazioni della Z2 dicevano cose diverse, con la
  strada che non perde dati:
  - *Ordine con valore null.* La Z1 voleva il valore dell'ordine sempre scritto nella riga; la Z2 lo lascia null
    ("le voci di adesso") per non scrivere migliaia di copie in un'importazione. Vale la Z2, perché il database lo
    fissa (`fissaOrdini`, innesco `allinea_pl_fissa`) prima che le voci possano cambiare senza un segno nuovo: il
    contenuto di una versione che un altro dispositivo ha già letto non cambia più. Chi manda un ordine null lo
    riempie dalle voci.
  - *Ascolti nuovi senza segno.* Le regole costruiscono la cronologia dai segni; la Z2 non ne scrive per gli ascolti
    nuovi. Lo stato letto dal database prende gli ascolti dalla tabella. Un ascolto che ha la riga e un segno di
    cancellazione (tolto e poi aggiunto di nuovo: l'aggiunta non lascia segno) **c'è**: è la strada che non perde
    ascolti, ed è quello che l'app mostra. Per la Z4: chi riceve applica prima i segni e poi gli ascolti nuovi
    (inseriti solo se mancano), così l'ascolto aggiunto di nuovo resta anche dall'altra parte.
  - *Codice delle playlist nuove.* "p:" più ora di creazione e numero anche per quelle nuove (non a caso: la tabella di
    2.2 è stata corretta): una copia vecchia ripristinata darebbe altrimenti due codici alla stessa playlist e la prima unione la
    raddoppierebbe. Suffisso a caso solo se il codice c'è già.
  - *Immagine scelta a mano.* Il suo indirizzo `file:` è un percorso locale, diverso su ogni dispositivo: nel
    vocabolario (valore di `Valore.Playlist` e segno di una playlist cancellata) al posto del percorso c'è solo
    `file:`, così due dispositivi con le stesse playlist hanno la stessa impronta. L'immagine viaggia a parte (Z4,
    "con le immagini", come nella copia) e chi la riceve scrive il proprio percorso locale.
  - *Segni da mandare (Z4).* Le righe di `daInviare` hanno valore null per ordini, playlist, abbinamenti, impostazioni
    e ascolti modificati: ogni segno presente si manda col valore letto dalle tabelle, come fa `statoAllineato`
    (ordine dalle voci, playlist da `DatiPlaylist.di(...).comeValore()`, ascolto e abbinamento da `comeValore()`,
    impostazioni da `allinea_impostazioni`), mai come arriva dalla riga. Per salvare un segno di cancellazione ricevuto
    o prodotto dalla prima unione: `DatiPlaylist.da(valore).comeTesto()`.
  - *Cancellazione di una playlist.* Coerente con la Z1: solo il suo segno, con nome e dati; voci e ordine restano,
    l'ordine fissato con la stessa versione.
  - *Segno d'ordine in sospeso.* Resta il limite accettato nella Z2 (l'ordine non ancora partito tiene l'ora della
    prima modifica): si può perdere solo un riordino fatto lontano su tutti e due, mai un brano.
- **migrazione5.db:** non lo crea l'app ma la prova strumentale `CaricoTest.migrazioneDa4a5ConservaIDati`
  (MigrationTestHelper), come `migrazione.db`, `migrazione3.db` e `migrazione4.db`, che nei dati dell'emulatore ci
  sono dal 27/11 e non si tolgono. Si fa lo stesso: resta.

---

## 3. Scoperta e trasporto in rete

### 3.1 Chi chiama chi: il telefono aspetta, il PC chiama

Il firewall di Windows blocca le connessioni in arrivo verso i programmi che non hanno una regola. Per dare il
permesso servono i diritti di amministratore, e Brotify si installa per utente, senza amministratore
(`PrivilegesRequired=lowest` in `brotify.iss`). Se il PC aprisse una porta in ascolto, Windows mostrerebbe la
finestra "Windows Defender Firewall ha bloccato alcune funzionalità" e servirebbe un amministratore per sbloccarla.
Un amico che preme "Annulla" non si allineerebbe mai, senza capire perché.

**Quindi il PC fa solo connessioni in uscita (sempre permesse) e il telefono è quello che aspetta.** Android non
blocca le connessioni in arrivo delle app (vedi 3.2 per Android 17).

Controllato sul PC di Claudio l'08/12 (solo lettura):
- l'unica regola che lascia entrare l'mDNS (porta 5353) vale per il servizio DNS di Windows (`svchost.exe`, servizio
  `dnscache`), attiva sulle reti private, pubbliche e di dominio;
- "avvisa quando un programma si mette in ascolto" è acceso;
- la rete di adesso si chiama "REDMI Note 17 Pro 5G 3" ed è "Pubblica": è l'hotspot del telefono (domanda 2).

### 3.2 Come si trovano

**Telefono:** `NsdManager.registerService` con tipo `_brotify._tcp`, porta scelta dal telefono (la stessa dell'ultima
volta se è libera). Nelle informazioni pubblicate (TXT):
- un codice a caso del dispositivo (non il nome);
- la versione del protocollo;
- solo durante l'abbinamento, "abbina=1" e il modello ("Redmi 12").

Con `targetSdk` 36 di oggi non servono permessi nuovi. **Da ricordare:** con Android 17, le app che passano a
`targetSdk` 37 devono chiedere a chi usa il permesso `ACCESS_LOCAL_NETWORK` (gruppo "Dispositivi nelle vicinanze"),
anche per accettare connessioni in arrivo. Quando l'app passerà a 37, il permesso si chiede al momento
dell'abbinamento. Si scrive in `tasks/todo.md`.

**PC:** le funzioni di Windows `DnsServiceBrowse` e `DnsServiceResolve` (`dnsapi.dll`, Windows 10 dalla 1903),
chiamate con JNA, che il PC ha già. Passano dal servizio DNS di Windows, che ha già la sua regola nel firewall: nessuna
finestra. Non si usa JmDNS: ascolterebbe lui sulla porta 5353, e il firewall lo bloccherebbe.

**Strade di riserva del PC**, provate in questo ordine:
1. l'ultimo indirizzo che ha funzionato per quel telefono;
2. quello che trova la ricerca;
3. se il PC è sull'hotspot del telefono, l'indirizzo del "gateway" del PC, che è proprio il telefono, con l'ultima porta.

### 3.3 Sicurezza

- **Abbinamento:** J-PAKE classico di Bouncy Castle (`JPAKEParticipant`, gruppo NIST_3072 e SHA-256), un metodo fatto
  apposta per accordarsi su una chiave forte partendo da un codice corto. Decisione della Z0b: non si usa EC J-PAKE
  (`ECJPAKEParticipant`), perché il suo costruttore completo non è pubblico e servirebbe la riflessione; il J-PAKE
  classico ha tutta l'API pubblica.
  - Chi non conosce il codice ha un solo tentativo per abbinamento (una possibilità su un milione). Anche registrando
    tutto il traffico non può provare i codici dopo, con calma.
  - Il codice lo genera il PC (`SecureRandom`) e vale 5 minuti. Dopo un errore ne esce uno nuovo; dopo 3 errori il
    telefono esce dall'abbinamento.
  - Il risultato è una chiave segreta di 32 byte per ogni coppia di dispositivi.
- **Dove sta la chiave:**
  - telefono: file nella cartella `allineamento`, cifrato con una chiave del Keystore di Android come fa già
    `Account.kt`, escluso dal backup di Google (`backup_regole.xml` e `estrazione_dati.xml`);
  - PC: file cifrato con DPAPI come `ArchivioAccountPc.kt`.
- **Ogni connessione:**
  - numeri a caso da tutti e due, uno scambio ECDH P-256 nuovo e la chiave dell'abbinamento, da cui due chiavi di
    sessione (HKDF-SHA256);
  - ognuno dimostra all'altro di avere la chiave;
  - poi ogni messaggio è cifrato con AES-256-GCM e numerato: un messaggio cambiato, ripetuto o fuori ordine chiude la
    connessione.
  - Chi fa cosa: Bouncy Castle (solo API leggera, nessun provider registrato) per J-PAKE, ECDH P-256 e HKDF; dalla
    piattaforma (Android 8 e Java 21) AES-GCM, HMAC, SHA-256 e `SecureRandom`.
- **Chi è sulla rete senza abbinamento** vede solo che lì c'è un Brotify; non legge e non scrive niente. Una
  connessione senza prova valida si chiude entro 2 secondi; al massimo 5 tentativi al minuto per indirizzo.
- Niente HTTP: un collegamento TCP diretto. La configurazione di rete del telefono (`rete.xml`, solo HTTPS) riguarda
  HTTP e non si tocca.
- Le chiavi non finiscono mai nel registro: una prova cerca nei registri.

### 3.4 Il telefono in secondo piano e a schermo spento

Da Android 8 un'app in secondo piano non può tenere servizi accesi né ricevere l'avviso "Wi-Fi collegato"; da
Android 14 le app ferme in secondo piano vengono congelate. Quindi il telefono è raggiungibile:

1. **quando Brotify è aperto sullo schermo**;
2. **quando suona musica** (il servizio in primo piano esiste già);
3. **con un lavoro breve di WorkManager ogni 15-30 minuti** (domanda 4):
   - parte solo se il telefono è su un Wi-Fi o ha l'hotspot acceso;
   - pubblica il servizio, aspetta il PC per 60 secondi, allinea e chiude;
   - è un lavoro normale (meno di 10 minuti), senza notifica.

   Con il telefono fermo e lo schermo spento Android lo sposta alle sue "finestre di manutenzione", anche di ore, e
   alcune marche (Xiaomi) lo fermano di più. L'esenzione dal risparmio batteria che l'app chiede già per la musica aiuta.

I "pochi secondi" sono quindi garantiti quando Brotify è aperto o suona sul telefono e Brotify è aperto (anche
nell'area di notifica) sul PC. Altrimenti l'allineamento arriva al lavoro successivo. Niente permessi nuovi;
`FOREGROUND_SERVICE_DATA_SYNC` non serve.

**PC:** mentre Brotify è aperto cerca sempre. Quando trova un telefono abbinato lo chiama e resta collegato finché ci
sono tutti e due, con un controllo ogni 30 secondi. Una modifica su uno arriva all'altro in 1-3 secondi.

### 3.5 Più PC o più telefoni

- Ogni dispositivo ha un codice a caso (nella cartella `allineamento`, fuori dalla copia e dal backup di Google) e un
  nome che si può cambiare ("PC di casa", "Redmi 12").
- Un PC con più telefoni li chiama tutti. Un telefono con più PC li accetta tutti.
- Due telefoni non si parlano direttamente (aspettano tutti e due): si allineano passando da un PC (domanda 3). Due PC
  neanche. Con i segni e le ore (2.1) il risultato è lo stesso in qualunque ordine.
- Ogni abbinamento vale solo fra i due dispositivi che si sono scambiati il codice: il telefono di un amico non si
  allinea mai con il PC di Claudio senza il codice mostrato da quel PC.

### 3.6 Come si svolge un allineamento

1. Il PC trova il telefono e lo chiama. Si riconoscono con la chiave e confrontano versione del protocollo e ora.
2. Il PC chiede "cosa è cambiato da quando mi hai mandato fino al numero N"; il telefono manda blocchi da 500
   elementi, con i dati dei brani e degli album che servono e le immagini delle playlist.
3. Il PC applica ogni blocco in una transazione, insieme al numero fin dove è arrivato. Se tutto si interrompe,
   ricomincia da lì e rifare un blocco non cambia niente.
4. Poi lo stesso al contrario.
5. Restano collegati: a ogni modifica, uno avvisa l'altro, che chiede le novità.

I dati viaggiano compressi. La prima volta, la libreria di Claudio (circa 2.000 brani e qualche migliaio di ascolti)
sono pochi megabyte: qualche secondo.

---

## 4. Interfaccia

Sezione nuova **"Telefono e PC"** nelle Impostazioni, prima di "Informazioni", sul telefono e sul PC. Arriva tramite
`PartiPiattaforma` come le altre sezioni dei dispositivi, con il predefinito null fino alla Z8.

**Senza abbinamenti:**
> **Telefono e PC**
> Preferiti, playlist, cronologia e impostazioni restano uguali sul telefono e sul PC, quando sono sulla stessa rete
> Wi-Fi.
> [Abbina un PC] (sul PC: [Abbina un telefono])

**Abbinare, sul telefono:**
> Apri Brotify sul PC: Impostazioni, Telefono e PC, Abbina un telefono.
> Questo telefono si chiama «Redmi 12». [Cambia nome]
> (in attesa) Il PC «PC di casa» vuole abbinarsi. Scrivi il codice di 6 cifre che vedi sul PC.
> [ _ _ _ _ _ _ ] [Abbina]

**Abbinare, sul PC:**
> Sul telefono apri Brotify: Impostazioni, Telefono e PC, Abbina un PC.
> Telefoni pronti: «Redmi 12» [Scegli]
> (poi, grande) **482 913**
> Scrivilo sul telefono. Il codice vale 5 minuti.

Errori:
- "Codice sbagliato. Sul PC c'è un codice nuovo: riprova."
- "Troppi tentativi: ricomincia dall'inizio."

**Prima unione (sul PC):** l'anteprima di 2.5, con la frase "Prima di unire, Brotify salva una copia di tutti e due."
[Unisci] [Non ora].

**Come si vede che sono allineati:**
- Nella sezione, una riga per dispositivo abbinato:
  - «PC di casa»: Allineato adesso
  - «PC di casa»: Allineato oggi alle 21:14
  - «PC di casa»: Non raggiungibile. Ultimo allineamento ieri alle 22:03
  - «PC di casa»: Allineo… 1.200 di 3.400
- Sul PC anche una riga piccola in fondo alla barra laterale ("Allineato con Redmi 12") e nel suggerimento dell'area
  di notifica.
- Sul telefono niente altro, per non riempire le schermate.

**Toccando un dispositivo abbinato:** [Allinea adesso] [Cambia nome] [Togli abbinamento].

**Togliere l'abbinamento:**
> Togli l'abbinamento con «PC di casa»? Su tutti e due resta tutto quello che c'è adesso; da ora le modifiche non
> passano più. [Togli] [Annulla]

Se l'altro è raggiungibile lo sa subito, altrimenti alla prossima volta: "«Redmi 12» non riconosce più questo PC:
abbinamento tolto."

**Altri messaggi:**
- "L'ora del PC e quella del telefono sono diverse di 3 ore: controlla data e ora."
- "La differenza supera un giorno: non allineo finché non la sistemi."
- "Il telefono ha una versione di Brotify troppo vecchia per allinearsi: aggiornalo."
- "Il telefono e il PC non si vedono: sono sullo stesso Wi-Fi? Alcune reti per ospiti tengono separati i dispositivi."
- Freno: vedi 2.6.
- "Copie automatiche": elenco con data, [Torna a questa copia] (solo senza abbinamenti), sul PC anche
  [Apri la cartella].

---

## 5. Le fette

Ogni fetta segue la verifica della fase 2 (chi implementa, verificatore del PC, verificatore del telefono quando tocca
comune o app, tre revisori), con le regole di questa fase.

### Z0. Prove di fattibilità (Opus)
- **Cosa:** niente codice del prodotto. Quattro prove, risultati in `fase5-strumenti\prove-Z0.md`:
  - a) **PC:** un programmino di prova con JNA:
    - pubblica un finto `_brotify._tcp` con `DnsServiceRegister` e lo ritrova con `DnsServiceBrowse` e
      `DnsServiceResolve`;
    - conta le regole del firewall prima e dopo (devono restare uguali) e controlla che non compaia nessuna finestra;
    - **solo in Windows Sandbox** controlla che una porta in ascolto su tutte le reti faccia invece comparire la
      finestra (conferma della scelta in 3.1). Mai sul PC di Claudio: lascerebbe regole.
  - b) **Bouncy Castle:**
    - EC J-PAKE fra due partecipanti in una prova JVM;
    - APK di rilascio con R8: `controlla_api.py` a 26, quanto cresce l'APK, confronto delle dipendenze;
    - quanto cresce `installDist` del PC.
  - c) **Room:** quale metodo di migrazione e di apertura chiama Room sul telefono (senza driver) e sul PC (con
    `BundledSQLiteDriver`). Gli inneschi di prova girano su Android 8: emulatore con immagine API 26, da scaricare
    dal gestore dell'SDK se manca.
  - d) **Emulatore**, variante misura: `NsdManager.registerService` e un `ServerSocket`, raggiunto dal PC con
    `adb forward`.
- **Verifica:** le prove girano e il resoconto le spiega. Il repository non cambia.
- **Rischio:** basso. Serve a non scoprire a metà fase che una strada non regge.
- **Parallelo:** sì, a), b) e c)+d) in tre worktree.

### Z1. Regole dell'allineamento, senza database (Opus)
- **Cosa:** file nuovo nel comune `allineamento/RegoleAllineamento.kt`, funzioni pure:
  - confronto fra due versioni (ora, poi codice del dispositivo);
  - elemento contro segno di cancellazione, e un elemento aggiunto di nuovo dopo una cancellazione;
  - brani di una playlist e ordine (domanda 1);
  - prima unione (stesso nome);
  - freno;
  - controllo degli orologi;
  - "impronta" del contenuto allineato (un riassunto che è uguale solo se due librerie sono uguali).
- **Prove automatiche (JVM):**
  - una tabella di circa 40 casi;
  - una prova a caso: tre dispositivi, 1.000 modifiche a caso, allineamenti in ordine a caso; alla fine le tre
    impronte devono essere identiche (ripetuta con 50 semi diversi).
- **Verifica emulatore e PC:** non serve (niente cambia nell'app).
- **Rischio:** medio. Qui c'è tutta la logica di chi vince.
- **Parallelo:** sì, worktree `app-android-pc-Z1` (solo file nuovi).

### Z2. Database 5 (Opus)
- **Cosa:**
  - colonna `uid` in `playlist`, le quattro tabelle nuove e gli inneschi (2.1-2.4);
  - un solo elenco di migrazioni usato dai due costruttori, inneschi ricreati se mancano;
  - `5.json` esportato;
  - "Riordina" e "Togli dalla playlist" con la funzione nuova (2.2).
- **Prove automatiche:**
  - migrazione da 4 a 5 e da 1 a 5 (`MigrationTestHelper` del comune);
  - il database vero dell'emulatore (dal tar salvato nella fase 1) migrato sul PC: in ogni tabella gli stessi numeri
    di prima;
  - ogni funzione dei DAO che scrive lascia esattamente il segno atteso (una prova per funzione);
  - la cancellazione di una playlist lascia il suo segno di cancellazione e NON toglie i segni dei brani e dell'ordine
    (contratto di Segno della Z1, commit 111ef89: l'ordine "da leggere dalle voci" si fissa prima, innesco `allinea_pl_fissa`);
  - una prova controlla che i due costruttori usino lo stesso elenco di migrazioni;
  - tempo dell'importazione di 2.000 brani e di `CaricoTest` al massimo il 20 % in più; crescita del database
    misurata.
- **Verifica sull'emulatore:**
  - variante misura installata sopra la 0.9.0 con i dati finti: si apre, stessi numeri;
  - su Android 8 (immagine API 26): migrazione e inneschi girano;
  - variante prova (dati veri) solo con la procedura delle regole: tar prima; installazione sopra; Libreria 2/0/19;
    poi dati rimessi con md5 e reinstallazione dell'APK di prima con `-d`;
  - foto nei tre temi identiche.
- **Verifica sul PC:** prova di fumo con il database del modello di prova migrato.
- **Rischio:** alto (dati degli amici).
- **Parallelo:** sì con Z1 e Z5; no con Z3 e Z4.

**Deviazioni e regole decise dalla Z2 (revisione del 08/12/2026), da rispettare nelle Z1, Z4, Z5 e Z7:**
- **Ascolti.** Gli ascolti nuovi NON lasciano segno (un segno per ascolto costava quattro volte la cronologia di
  `CaricoTest`); la tabella `ascolti` fa da registro (id AUTOINCREMENT mai riusato). Il motore (Z4) manda gli ascolti
  nuovi con `AllineamentoDao.ascoltiDopo(DispositivoAllineato.ascoltiFino)` e le modifiche e cancellazioni con i segni.
  Gli ascolti ricevuti si inseriscono solo se manca (chiaveBrano, inizio), altrimenti, avendo un id locale nuovo,
  supererebbero `ascoltiFino` e tornerebbero indietro a chi li ha mandati. Nella vista e nei conteggi della prima
  unione (Z1/Z4) gli ascolti si prendono dalla tabella, non dai segni (`statoAllineato`, vedi 2.7).
- **Tetto dell'importazione.** Il tempo dell'importazione di 2.000 brani con playlist da 2.000 voci cresce di
  +23..+28 % sulla sola parte di database (circa 6.000 segni nuovi, circa 50 ms su 210), contro il +20 % del piano;
  `CaricoTest` resta sotto il +20 %. **Deciso: accettato** (08/12/2026, con le ricerche vere l'importazione dura
  minuti); il tetto della prova di misura resta +35 %.
- **Segno d'ordine in sospeso.** Finché il segno `op` di una playlist non è partito, le modifiche successive non lo
  toccano: ha l'ora della prima modifica dopo l'ultimo invio, non dell'ultima. I brani non si perdono (le voci hanno
  segni propri), si può perdere solo il riordino più recente se l'altro dispositivo ha riordinato nel frattempo.
  Limite accettato.
- **Codice delle playlist nuove.** "p:creataIl:id", con un suffisso casuale solo se c'è già un urto: un codice del
  tutto casuale darebbe due codici diversi alla stessa playlist ripristinata da una copia vecchia.
- **Playlist seguite.** Non hanno segni per le voci (valgono come un blocco, segno `op`/`pl`): per questo i segni `vp`
  della migrazione sono meno delle voci.
- **Backup di Google.** `allinea_stato.dispositivo`, i contatori e `allinea_dispositivi` stanno in `fonoteca.db`, che il
  backup di Google include. Regola per la Z5/Z7: il codice del dispositivo si conferma con una copia nella cartella
  `allineamento`, esclusa dal backup; se manca o è diverso, all'avvio si rigenera `allinea_stato.dispositivo` e si
  svuota `allinea_dispositivi` (abbinamento da rifare).
- **API del motore.** `AllineamentoDao` (`daInviare`, `segniDopo`, `ascoltiDopo`, `fissaOrdini`, `scriviRicevuti`) e
  `DatiPlaylist.daValore` fanno parte della Z2 e la Z4 li usa; restano senza chiamanti nell'app finché c'è solo la Z2.
- **Migrazione.** Sul telefono popola subito `allinea_righe` (una riga per ogni playlist `pl` e `op`, e le impostazioni).

### Z3. Copia di sicurezza e copie automatiche (Sonnet, revisione Opus)
- **Cosa:**
  - la copia porta codici e ore; il ripristino le conserva;
  - copie automatiche (ultime 5);
  - "Torna a questa copia" come funzione (svuota e ripristina in una transazione), senza schermata.
- **Prove automatiche:**
  - `copia-F12.json` (formato di oggi) si ripristina con gli stessi numeri di oggi (19 playlist, 1.939 brani);
  - una copia nuova letta con la classe della 0.9.0 (copiata nella prova) non dà errori;
  - ripristino con le ore originali;
  - quinta e sesta copia automatica: resta il numero giusto;
  - "Torna a questa copia" che fallisce a metà lascia la libreria intatta.
- **Verifica:** telefono completa (la sezione Copia non cambia aspetto); PC: salva e ripristina in una cartella di prova.
- **Rischio:** medio.
- **Parallelo:** no (dopo Z2, stessi file di Z4).

### Z4. Motore dell'allineamento, senza rete (Opus)
- **Cosa:** `allineamento/MotoreAllineamento.kt` nel comune:
  - "dammi le modifiche dal numero N" a blocchi, con brani, album e immagini;
  - "applica il blocco" in una transazione, con il punto di arrivo;
  - prima unione, freno, impostazioni (aggancio in `Preferenze` con predefinito null);
  - controllo degli orologi;
  - mai chiamate a YouTube (il cuore ricevuto non chiama `mettiMiPiace`).
- **Prove automatiche (JVM, due e tre database veri con lo SQLite incluso):**
  - modifiche su tutti e due mentre sono lontani;
  - cancellazioni e riaggiunte;
  - rinomina sul PC e brano aggiunto sul telefono;
  - stessa playlist creata su tutti e due;
  - copia ripristinata sul PC più modifiche (numeri di ascolti e playlist senza doppioni, con i dati veri del tar e di
    `copia-F12.json`);
  - freno;
  - orologio avanti di 3 ore e di 2 giorni;
  - interruzione dopo ogni blocco, poi ripresa: stesso risultato;
  - tre dispositivi in catena;
  - immagine di playlist;
  - nessuna richiesta al Vigile.
- **Verifica:** telefono completa (niente di visibile cambia); PC: prova di fumo.
- **Rischio:** alto.
- **Parallelo:** no (dopo Z1, Z2, Z3).

### Z5. Protocollo e sicurezza (Opus)
- **Cosa:**
  - messaggi a pacchetti;
  - abbinamento J-PAKE classico (NIST_3072, SHA-256) con il codice;
  - apertura di sessione (ECDH, HKDF, prova reciproca);
  - cifratura AES-GCM numerata, messaggi JSON compressi, versione del protocollo.
  - Bouncy Castle nel catalogo e nel comune (dipendenza dichiarata), solo l'API leggera, nessun "provider" registrato.
- **Prove automatiche (coppie di socket locali):**
  - codice giusto: chiave uguale sui due;
  - codice sbagliato: nessuna chiave salvata;
  - 3 errori: abbinamento chiuso;
  - un intermediario che passa e cambia i messaggi: fallisce;
  - una sessione registrata e rimandata: fallisce;
  - dispositivo non abbinato: respinto;
  - messaggio oltre 8 MB: respinto;
  - 10.000 pacchetti di byte a caso: nessun crollo e memoria stabile;
  - nessuna chiave nei registri.
- **Verifica:** APK di rilascio, `controlla_api.py`, confronto delle dipendenze (solo Bouncy Castle in più), dimensione
  di APK e pacchetto del PC. Revisione con la lente "sicurezza".
- **Rischio:** alto (sicurezza).
- **Parallelo:** sì dal primo giorno, worktree `app-android-pc-Z5`.

### Z6. Il PC cerca e chiama (Opus)
- **Cosa:** `pc/allineamento`:
  - ricerca con `DnsServiceBrowse` e `DnsServiceResolve` (JNA, i richiami tenuti vivi in memoria);
  - strade di riserva (ultimo indirizzo, gateway dell'hotspot);
  - un collegamento per telefono, attese 2, 4, 8 fino a 60 secondi, controllo ogni 30 secondi;
  - avvio in `ServiziPc`, chiusura ordinata all'uscita;
  - nel socket di prova, la risposta STATO aggiunge stato dell'allineamento e impronta;
  - indirizzo fisso con `-Dbrotify.allinea.indirizzo`, solo nelle cartelle di prova.
- **Prove automatiche:**
  - ricerca di un servizio pubblicato sullo stesso PC (se la Z0 dice che funziona);
  - finto telefono su 127.0.0.1;
  - riserve in ordine;
  - regole del firewall uguali prima e dopo una corsa intera.
- **Verifica sul PC:** prova di fumo con la riga del Vigile invariata; nessuna finestra di Windows.
- **Rischio:** medio.
- **Parallelo:** sì con Z7 (dopo Z5; per l'allineamento vero serve Z4, prima si usa il motore finto).

### Z7. Il telefono si fa trovare (Opus)
- **Cosa:** `app/allineamento`:
  - pubblicazione NSD e `ServerSocket`;
  - acceso e spento come in 3.4 (app visibile, musica, lavoro "allineamento" ogni 15-30 minuti solo con Wi-Fi o
    hotspot);
  - spento quando si perde il Wi-Fi;
  - chiavi con il Keystore, cartella `allineamento` esclusa dal backup;
  - porta fissa 47123 solo nelle varianti prova e misura, con un interruttore di prova;
  - collegare `LimiteTentativi` (5 connessioni al minuto per indirizzo) prima di `RisponditoreAllineamento.rispondi`, e creare l'id con `IdentitaDispositivo.nuovoId`;
  - `chiediCodice` deve restituire (null compreso) entro `DURATA_CODICE_MS`: lo sportello resta occupato finché non torna;
  - collegare le impostazioni: le Preferenze dell'app costruite con l'aggancio dei segni (`Preferenze(ds) { g, v -> db.allineamento().cambiaImpostazione(g, v) }`, secondo parametro della fabbrica androidMain, predefinito null) e la stessa istanza passata a `MotoreAllineamento` e a `MotoreTemi` (vedi il KDoc del motore).
- **Prove automatiche:**
  - regole pure di acceso e spento;
  - sulla variante misura, una sessione completa dal PC attraverso `adb forward`.
- **Verifica sull'emulatore:**
  - completa (foto nei tre temi uguali, prove strumentali, misura);
  - `dumpsys jobscheduler` mostra il lavoro con i suoi vincoli;
  - nessuna notifica nuova;
  - nessun permesso nuovo nel manifesto (solo il servizio di WorkManager che c'è già).
- **Rischio:** medio-alto (Android in secondo piano).
- **Parallelo:** sì con Z6.

### Z8. Interfaccia (Sonnet, revisione Opus dei testi e del "telefono identico")
- **Cosa:**
  - la sezione "Telefono e PC" e le pagine della parte 4: abbinamento, anteprima della prima unione, stato, togli,
    freno, orologio, versione, copie automatiche;
  - riga in fondo alla barra laterale e suggerimento dell'area di notifica sul PC.
- **Prove automatiche:** testi delle righe di stato (adesso, oggi alle, ieri alle, non raggiungibile), passaggi
  dell'abbinamento su servizi finti.
- **Verifica:**
  - foto del PC (`:pc:scatti`) a tutte le misure e nei tre temi;
  - foto del telefono nei tre temi delle pagine nuove;
  - le schermate di prima uguali, salvo la sezione nuova.
- **Rischio:** basso-medio.
- **Parallelo:** in parte (le pagine su dati finti possono partire dopo la Z4).

### Z9. Prova completa con due istanze sulla stessa macchina (Sonnet come verificatore, Opus se qualcosa non va)
- **Cosa:** script `fase5-strumenti\due-istanze.ps1`.
  - Emulatore con la variante **misura** (dati finti, mai prova) e il PC da `installDist` con cartella
    `Brotify-prova\Z9-<n>`.
  - L'emulatore è dietro la sua rete interna e l'mDNS non arriva al PC: porta fissa 47123, `adb forward tcp:47123
    tcp:47123` e indirizzo fisso sul PC. La ricerca vera si prova nella Z10.
- **Passi:**
  1. abbinamento: codice letto dalla risposta STATO del PC e scritto sul telefono con `adb shell input text`;
  2. anteprima e prima unione, poi impronte uguali;
  3. su tutti e due cuore, playlist nuova, rinomina, brano aggiunto, brano tolto, playlist cancellata, tema cambiato:
     impronte uguali entro 5 secondi;
  4. "fuori casa": `adb forward --remove`, modifiche su tutti e due, ricollegamento: impronte uguali e regole
     rispettate;
  5. PC chiuso a metà di un allineamento grande (5.000 ascolti), poi riaperto: uguali e senza doppioni;
  6. lo stesso chiudendo l'app del telefono;
  7. 50 preferiti tolti sul PC: il telefono chiede (freno);
  8. abbinamento tolto: niente passa più, dati intatti su tutti e due;
  9. tre codici sbagliati;
  10. un secondo PC (seconda cartella di prova) abbinato allo stesso telefono: tre impronte uguali.
- In tutta la prova nessuna richiesta a YouTube in più rispetto alla prova di fumo.
- **Rischio:** è la verifica di tutta la fase.
- **Parallelo:** no.

### Z10. Anteprima per Claudio e pubblicazione (Sonnet)
- **Cosa:**
  - APK di anteprima e `Brotify-anteprimaN` del PC;
  - prima, una copia salvata a mano sul telefono vero e le copie automatiche;
  - un foglio di prove a mano: abbinamento; prima unione (i numeri dell'anteprima hanno senso?); Wi-Fi di casa;
    hotspot del telefono (domanda 2); schermo spento 30 minuti; musica che suona; PC chiuso e riaperto; avviso
    dell'orologio.
  - Pubblicazione solo con il sì di Claudio (domanda 5), con le novità "Telefono e PC".
- **Rischio:** dati veri di Claudio. Copie prima di tutto.
- **Parallelo:** no.

### Ordine, parallelismo e modelli

| Fetta | Modello | Dipende da | Dove |
|---|---|---|---|
| Z0 prove di fattibilità | Opus | nessuna | tre worktree (a, b, c+d) |
| Z1 regole | Opus | nessuna | worktree `app-android-pc-Z1` |
| Z5 protocollo e sicurezza | Opus | Z0 b | worktree `app-android-pc-Z5` |
| Z2 database 5 | Opus | Z0 c | ramo del PC |
| Z3 copia | Sonnet (+ revisione Opus) | Z2 | ramo del PC |
| Z4 motore | Opus | Z1, Z2, Z3 | ramo del PC |
| Z6 il PC cerca e chiama | Opus | Z0 a, Z5 (Z4 per il vero) | worktree `app-android-pc-Z6` |
| Z7 il telefono si fa trovare | Opus | Z0 d, Z5 | worktree `app-android-pc-Z7` |
| Z8 interfaccia | Sonnet (+ revisione Opus) | Z4, Z6, Z7 | ramo del PC |
| Z9 due istanze | Sonnet verificatore | tutte | ramo del PC |
| Z10 anteprima e pubblicazione | Sonnet | Z9, Claudio | |

Insieme dal primo giorno: Z0, Z1, Z5 e poi Z2. Più avanti Z6 e Z7 insieme. Un Gradle alla volta per cartella,
come sempre.

---

## 6. Rischi e contromisure

| Rischio | Contromisura |
|---|---|
| **Gli amici perdono la libreria con l'aggiornamento** (migrazione sbagliata o dimenticata in uno dei due costruttori: l'app non si apre) | Un solo elenco di migrazioni con una prova; migrazione da 1 e da 4; database vero migrato con gli stessi numeri; Android 8 sull'emulatore; installazione sopra la 0.9.0; nessuna cancellazione automatica di un database che non si apre (come oggi); pubblicazione dopo una settimana di uso di Claudio |
| SQL che non gira su Android 8 | Elenco delle istruzioni vietate (2.4); prova sull'emulatore con Android 8 |
| Una scrittura che sfugge e non si allinea | Inneschi nel database invece che nel codice; una prova per ogni funzione che scrive; impronte uguali nella Z9 |
| Un allineamento che cancella quello che non doveva (orologio sbagliato, unione sbagliata) | Orologio ibrido e stop oltre 24 ore; freno; copie automatiche; anteprima della prima unione; prova a caso con tre dispositivi che devono arrivare uguali |
| Doppioni dopo la prima unione (la copia già ripristinata sul PC) | Chiavi prese dai dati (brano più ora, numero più ora di creazione); prova con i dati veri del tar e di `copia-F12.json` |
| Abbinare per sbaglio il dispositivo di un'altra persona (le librerie si uniscono) | Testo chiaro nell'anteprima; copie automatiche; "Torna a questa copia" |
| Qualcuno sulla rete legge o scrive | J-PAKE per il codice, ECDH e AES-GCM per ogni connessione; prove con l'intermediario e con i pacchetti a caso; revisione con la lente sicurezza; chiavi fuori dalla copia e dal backup di Google |
| Il firewall di Windows blocca | Il PC non ascolta mai; la ricerca passa dal servizio DNS di Windows; regole contate prima e dopo nelle prove |
| Reti che tengono separati i dispositivi (Wi-Fi per ospiti, alcuni router) | Non si può aggirare: messaggio chiaro (parte 4) |
| Il telefono in secondo piano non risponde (Doze, Xiaomi) | Promessa chiara nei testi: "subito con Brotify aperto o con la musica, altrimenti entro poco"; lavoro periodico; esenzione dal risparmio batteria già chiesta |
| Android 17 (`targetSdk` 37) blocca la rete locale | Nota in `todo.md`: il permesso `ACCESS_LOCAL_NETWORK` si chiede all'abbinamento quando l'app passa a 37; prova con il flag di compatibilità `RESTRICT_LOCAL_NETWORK` |
| Gli inneschi rallentano l'importazione da Spotify | Misura nella Z2, tetto del 20 % in più; l'importazione misura +23..+28 % (circa 50 ms su 2.000 brani): accettato, tetto di prova +35 %, vedi Z2 |
| Richieste in più a YouTube | Il cuore ricevuto non va a YouTube Music; la Home non si rifà per un allineamento; riga del Vigile controllata nella Z9 |
| Versioni diverse su telefono e PC | Numero del protocollo all'inizio; messaggi che crescono solo aggiungendo campi; messaggio "aggiorna" |
| I segni di cancellazione si accumulano | Poche righe (qualche migliaio al massimo), misurate; nessuna pulizia in questa fase |
| Il backup di Google copia l'identità su un telefono nuovo | Cartella `allineamento` esclusa; le chiavi del Keystore non passano comunque |
| Riordino sul PC e brano tolto sul telefono nello stesso momento | Funzione nuova per riordina e togli (2.2) e una prova apposta nella Z4 |

---

## 7. Domande per Claudio

1. **Playlist cambiata su tutti e due mentre sono lontani: cosa è "l'elemento"?** (a) il singolo brano: se aggiungi un
   brano sul telefono e un altro sul PC restano tutti e due; (b) la playlist intera: vince l'ultima versione e
   l'altra aggiunta si perde.
   *Consiglio: (a).* Costa qualche giorno in più nelle Z1, Z2 e Z4, ma non fa perdere brani.

2. **Il PC usa l'hotspot del telefono?** L'08/12 il PC era collegato alla rete "REDMI Note 17 Pro 5G 3". Va bene che
   l'allineamento funzioni anche così, oltre che sul Wi-Fi di casa?
   *Consiglio: sì.* Costa poco (il PC prova anche l'indirizzo del telefono come "gateway") e si prova nella Z10 con
   il telefono vero.

3. **Due telefoni (per esempio telefono e tablet) devono allinearsi anche senza PC acceso?**
   *Consiglio: no in questa fase.* Si allineano passando dal PC. Farlo direttamente vuol dire che un telefono deve
   anche cercare e chiamare gli altri, con più casi di Android da provare.

4. **Allineamento in sottofondo sul telefono ogni 15-30 minuti quando è sul Wi-Fi?** Senza, il telefono si allinea
   solo quando apri Brotify o ascolti musica.
   *Consiglio: sì.* Consuma pochissimo (al massimo 60 secondi in attesa, solo sul Wi-Fi) e le modifiche del PC
   arrivano anche se non apri l'app.

5. **Pubblicazione agli amici:** l'aggiornamento cambia il database dei loro telefoni e non si torna indietro.
   *Consiglio:* una settimana di uso tuo con telefono e PC abbinati, poi un solo rilascio di telefono e PC insieme,
   con una riga nelle novità: "Telefono e PC: abbina il telefono al PC e restano uguali da soli".

### Risposte di Claudio (08/12/2026)

1. Playlist: **brano per brano** (a): restano tutte le aggiunte.
2. Hotspot: **sì**, l'allineamento funziona anche col PC sull'hotspot del telefono.
3. Due telefoni: **no in questa fase**, si allineano passando dal PC.
4. Sottofondo: **sì**, ogni 15-30 minuti sul Wi-Fi.
5. Pubblicazione: resta la regola di sempre, solo col via di Claudio (consiglio: una settimana di uso suo prima).

## Fonti

- Permesso della rete locale in Android 17: https://developer.android.com/privacy-and-security/local-network-permission
- `DnsServiceBrowse` di Windows: https://learn.microsoft.com/en-us/windows/win32/api/windns/nf-windns-dnsservicebrowse
- EC J-PAKE di Bouncy Castle: https://downloads.bouncycastle.org/java/docs/bcprov-jdk18on-javadoc/org/bouncycastle/crypto/agreement/ecjpake/ECJPAKEParticipant.html
- Firewall: controllo in sola lettura sul PC di Claudio, 08/12/2026 (`Get-NetFirewallRule -DisplayGroup mDNS`,
  `Get-NetFirewallProfile`, `Get-NetConnectionProfile`).
